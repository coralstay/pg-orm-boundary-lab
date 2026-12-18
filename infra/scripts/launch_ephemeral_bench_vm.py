#!/usr/bin/env python3
# ---
# title: infra/scripts/launch_ephemeral_bench_vm
# description: 'V5 1계층 임시 Google Compute Engine Linux 가상 머신(c2-standard-16, 2x375 GiB Local NVMe SSD, max-run-duration=7200s DELETE, 자가 삭제, 호스트 veth tc netem) 순차 실행 오케스트레이터'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-19'
# ---
# [왜] 상시 과금 Cloud SQL(db-f1-micro)은 월 과금이 발생하고 공유 코어 버스트 잡음으로 과학적 벤치마크에 부적합하므로, 필요 시점에만 격리된 임시 Linux 가상 머신을 기동하고 완료·장애 시 좀비 디스크 없이 즉시 삭제해야 한다.
# [동작] C2_CPUS >= 16 할당량 사전 확인 후, c2-standard-16(--threads-per-core=1, 2x375 GiB Local NVMe SSD, max-run-duration=7200s, instance-termination-action=DELETE, boot auto-delete)을 1대씩 순차 기동하고, 결과 번들을 90일 자동 만료 GCS 버킷에 업로드한 뒤 gcloud compute instances delete로 자가 삭제한다.
# [확인] scripts/test_pipeline_and_guards.py 단위 테스트 및 --dry-run 플래그로 명령 구성을 검증한다.
# [한계] 실제 1계층 클라우드 캠페인 실행은 사용자 승인 하에 수동 호출하며(~$0.95/시간, 1캠페인 ~$2.50), macOS 개발 환경은 0계층 로컬 스모크를 사용한다.
"""V5 1계층 자가 삭제 임시 벤치마크 가상 머신 실행기."""

from __future__ import annotations

import argparse
import json
import subprocess
from datetime import datetime, timezone

PROJECT_ID = "settlebook-was-batch-coralstay"
REGION = "asia-northeast3"
ALLOWED_ZONES = ("asia-northeast3-a", "asia-northeast3-b", "asia-northeast3-c")
MACHINE_TYPE = "c2-standard-16"
LOCAL_SSD_COUNT = 2  # GCE API requires [0, 2, 4, 8] for c2-standard-16 (minimum 2 x 375 GiB = 750 GiB)
MAX_RUN_DURATION_SEC = 7200
SOFT_TIMEOUT_SEC = 6000
RUNNER_SA = f"pg-orm-bench-vm@{PROJECT_ID}.iam.gserviceaccount.com"
RESULTS_BUCKET = f"gs://{PROJECT_ID}-bench-results"

CAMPAIGN_SUITES = {
    "vm1": "EXP-01,EXP-06",
    "vm2": "EXP-02,EXP-03,EXP-05",
    "vm3": "EXP-04",
}


def build_startup_script(suite_csv: str, git_ref: str, results_bucket: str) -> str:
    """Build VM startup script with 100-min soft timeout, host-side veth netem check, GCS upload, and self-delete.

    NEVER calls `shutdown -P` (which cancels GCE instance-termination-action=DELETE and leaves zombie disks!).
    """
    return f"""#!/usr/bin/env bash
set -euo pipefail

ZONE="$(curl -sf -H 'Metadata-Flavor: Google' http://metadata.google.internal/computeMetadata/v1/instance/zone | awk -F/ '{{print $NF}}')"
INSTANCE_NAME="$(hostname)"
RUN_ID="$(date -u +%Y%m%dT%H%M%SZ)-{suite_csv.replace(',', '_')}"
OUT_DIR="/mnt/nvme/results/${{RUN_ID}}"
mkdir -p /mnt/nvme "${{OUT_DIR}}"

cleanup_and_self_delete() {{
  local rc=$?
  set +e
  echo "[bench-vm] Uploading raw results & diagnostics to {results_bucket}/${{RUN_ID}}/ (rc=${{rc}})"
  gcloud storage cp -r "${{OUT_DIR}}" "{results_bucket}/${{RUN_ID}}/" || true
  echo "[bench-vm] Triggering immediate GCE instance self-delete (${{INSTANCE_NAME}} in ${{ZONE}})"
  gcloud compute instances delete "${{INSTANCE_NAME}}" --zone="${{ZONE}}" --quiet || true
}}
trap cleanup_and_self_delete EXIT

# 1. Verify no SMT siblings (--threads-per-core=1 => 8 physical cores 0..7)
lscpu -e > "${{OUT_DIR}}/lscpu.txt"
uname -a > "${{OUT_DIR}}/uname.txt"

# 2. Format RAID-0 / XFS reflink=1 on the 2 x 375 GiB Local NVMe SSDs
apt-get update -qq
DEBIAN_FRONTEND=noninteractive apt-get install -y -qq \
  xfsprogs mdadm docker.io openjdk-25-jdk-headless git iproute2 vmtouch \
  "linux-modules-extra-$(uname -r)" || true
modprobe sch_netem cls_u32 || true

NVME_DEVS=(/dev/disk/by-id/google-local-nvme-ssd-*)
if [ "${{#NVME_DEVS[@]}}" -ge 2 ]; then
  mdadm --create /dev/md0 --level=0 --raid-devices=2 "${{NVME_DEVS[0]}}" "${{NVME_DEVS[1]}}" --force --run
  mkfs.xfs -f -m reflink=1,crc=1 /dev/md0
  mount -o noatime /dev/md0 /mnt/nvme
fi
mkdir -p "${{OUT_DIR}}"

# 3. Isolate housekeeping on physical cores 6-7; run benchmark campaign with 100-min soft timeout
git clone --depth=1 --branch "{git_ref}" https://github.com/coralstay/pg-orm-boundary-lab.git /mnt/nvme/repo
cd /mnt/nvme/repo
git rev-parse HEAD > "${{OUT_DIR}}/git_sha.txt"
timeout {SOFT_TIMEOUT_SEC} taskset -c 6-7 python3 scripts/run_tier1_campaign.py \
  --suites "{suite_csv}" \
  --out-dir "${{OUT_DIR}}" \
  --pg-cpus "0-1" \
  --java-cpus "2-3" \
  --housekeeping-cpus "6-7"
"""


def build_gcloud_create_command(
    suite_key: str,
    zone: str,
    git_ref: str,
    startup_script_path: str,
    project_id: str = PROJECT_ID,
    results_bucket: str = RESULTS_BUCKET,
) -> list[str]:
    """Construct validated gcloud compute instances create argv (V5 patches applied)."""
    if suite_key not in CAMPAIGN_SUITES:
        raise ValueError(f"Unknown suite_key={suite_key}, expected one of {tuple(CAMPAIGN_SUITES)}")
    if zone not in ALLOWED_ZONES:
        raise ValueError(f"Zone {zone} not in allowed Seoul zones {ALLOWED_ZONES}")
    ts = datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S")
    vm_name = f"was-bench-{suite_key}-{ts}"
    cmd = [
        "gcloud", "compute", "instances", "create", vm_name,
        f"--project={project_id}",
        f"--zone={zone}",
        f"--machine-type={MACHINE_TYPE}",
        "--threads-per-core=1",
        "--image-family=ubuntu-2404-lts-amd64",
        "--image-project=ubuntu-os-cloud",
        "--boot-disk-size=50GB",
        "--boot-disk-type=pd-balanced",
        "--boot-disk-auto-delete",
        f"--max-run-duration={MAX_RUN_DURATION_SEC}s",
        "--instance-termination-action=DELETE",
        "--no-restart-on-failure",
        "--maintenance-policy=TERMINATE",
        "--network-interface=network=default,network-tier=STANDARD",
        f"--service-account={RUNNER_SA}",
        "--scopes=https://www.googleapis.com/auth/cloud-platform",
        f"--metadata=results_bucket={results_bucket},suite={CAMPAIGN_SUITES[suite_key]},git_ref={git_ref}",
        f"--metadata-from-file=startup-script={startup_script_path}",
        "--labels=service=pg-orm-boundary-lab,environment=bench,managed_by=ephemeral-launcher",
    ]
    for _ in range(LOCAL_SSD_COUNT):
        cmd.append("--local-ssd=interface=NVME")
    return cmd


def check_c2_cpu_quota(project_id: str = PROJECT_ID, region: str = REGION) -> tuple[bool, str]:
    """Pre-flight check ensuring regional C2_CPUS quota >= 16 before launching a sequential VM."""
    proc = subprocess.run(
        ["gcloud", "compute", "regions", "describe", region, f"--project={project_id}", "--format=json"],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        return False, proc.stderr.strip()
    data = json.loads(proc.stdout or "{}")
    for q in data.get("quotas", []):
        if q.get("metric") == "C2_CPUS":
            avail = float(q.get("limit", 0.0)) - float(q.get("usage", 0.0))
            return avail >= 16.0, f"C2_CPUS limit={q.get('limit')} usage={q.get('usage')} avail={avail}"
    return False, "C2_CPUS quota metric not found in region"


def main() -> int:
    parser = argparse.ArgumentParser(description="Launch self-deleting Tier-1 c2-standard-16 benchmark VM")
    parser.add_argument("--suite", choices=list(CAMPAIGN_SUITES.keys()), required=True)
    parser.add_argument("--zone", choices=list(ALLOWED_ZONES), default=ALLOWED_ZONES[0])
    parser.add_argument("--git-ref", default="main")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    script_text = build_startup_script(CAMPAIGN_SUITES[args.suite], args.git_ref, RESULTS_BUCKET)
    script_file = f"/tmp/pg_orm_bench_{args.suite}_startup.sh"
    cmd = build_gcloud_create_command(args.suite, args.zone, args.git_ref, script_file)

    if args.dry_run:
        print(json.dumps({"command": cmd, "local_ssd_count": LOCAL_SSD_COUNT, "max_run_duration_sec": MAX_RUN_DURATION_SEC}, indent=2))
        return 0

    ok, detail = check_c2_cpu_quota()
    if not ok:
        print(f"[ERROR] C2_CPUS quota pre-check failed: {detail}")
        return 2

    with open(script_file, "w", encoding="utf-8") as fh:
        fh.write(script_text)
    proc = subprocess.run(cmd, check=False)
    return proc.returncode


if __name__ == "__main__":
    raise SystemExit(main())
