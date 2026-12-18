#!/usr/bin/env python3
# ---
# title: infra/terraform/check_cost_guardrails
# description: 'V5 $0.00/월 상시 비용 경계 및 좀비 디스크 방지(상시 Cloud SQL/Cloud Run/VM 금지, GCS 90일 자동 만료, c2-standard-16 2xLocal SSD, shutdown -P 금지) 정적 가드레일'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-19'
# ---
# [왜] 영구 Terraform 루트에 상시 과금 DB·컨테이너·임시 VM이 섞이거나 shutdown -P로 좀비 디스크가 생기는 사고를 정적 CI 게이트로 원천 차단해야 한다.
# [동작] infra/terraform/*.tf와 infra/scripts/launch_ephemeral_bench_vm.py를 스캔해 상시 과금 리소스 부재, 90일 GCS 자동 삭제, 조건부 자가 삭제 IAM, 2x375 GiB Local SSD·DELETE 종료 정책을 검증한다.
# [확인] python3 infra/terraform/check_cost_guardrails.py 및 scripts/test_pipeline_and_guards.py로 검증한다.
# [한계] 실제 GCP 프로젝트 잔여 자원은 scripts/check_deploy_status.py 라이브 조회로 별도 확인한다.
"""pg-orm-boundary-lab V5 FinOps 및 임시 VM 안전 가드레일 검사기."""

from __future__ import annotations

import re
import sys
from pathlib import Path

FORBIDDEN_PERMANENT_RESOURCES = (
    "google_sql_database_instance",
    "google_cloud_run_v2_service",
    "google_cloud_run_v2_job",
    "google_compute_instance",
    "google_container_cluster",
    "google_artifact_registry_repository",
    "google_compute_router_nat",
)


def evaluate_terraform_dir(tf_dir: Path) -> list[str]:
    violations: list[str] = []
    tf_files = sorted(tf_dir.glob("*.tf"))
    if not tf_files:
        return [f"No .tf files found in {tf_dir}"]

    combined = "\n".join(f.read_text(encoding="utf-8") for f in tf_files)

    # 1. Zero standing billed resources or self-deleting VMs inside permanent root Terraform
    for forbidden in FORBIDDEN_PERMANENT_RESOURCES:
        if re.search(rf'resource\s+"{forbidden}"', combined):
            violations.append(
                f"Permanent Terraform root must NOT declare standing/billed resource '{forbidden}' ($0.00/mo policy)"
            )

    # 2. 90-day auto-expiring GCS bucket with uniform access and public access prevention
    if "uniform_bucket_level_access = true" not in combined:
        violations.append("GCS results bucket must enforce uniform_bucket_level_access = true")
    if 'public_access_prevention    = "enforced"' not in combined and 'public_access_prevention = "enforced"' not in combined:
        violations.append("GCS results bucket must enforce public_access_prevention = 'enforced'")
    if not re.search(r"age\s*=\s*90", combined):
        violations.append("GCS results bucket must define a 90-day lifecycle Delete rule")

    # 3. Least-privilege conditional self-delete IAM restricted to was-bench-*
    if "startsWith('was-bench-')" not in combined:
        violations.append("VM self-delete IAM binding must enforce IAM condition startsWith('was-bench-')")

    # 4. OIDC WIF bound strictly to coralstay/pg-orm-boundary-lab and refs/heads/main
    if "assertion.repository_owner ==" not in combined or "refs/heads/main" not in combined:
        violations.append("WIF OIDC provider must constrain repository_owner, repository, and refs/heads/main")

    # 5. Ephemeral VM launcher script V5 safety checks
    launcher = tf_dir.parent / "scripts" / "launch_ephemeral_bench_vm.py"
    if not launcher.exists():
        violations.append(f"Missing ephemeral VM launcher script: {launcher}")
    else:
        src = launcher.read_text(encoding="utf-8")
        if "LOCAL_SSD_COUNT = 2" not in src:
            violations.append("c2-standard-16 launcher must set LOCAL_SSD_COUNT = 2 (GCE minimum valid non-zero count)")
        if "--instance-termination-action=DELETE" not in src:
            violations.append("Ephemeral VM launcher must enforce --instance-termination-action=DELETE")
        if "--boot-disk-auto-delete" not in src:
            violations.append("Ephemeral VM launcher must enforce --boot-disk-auto-delete")
        if "MAX_RUN_DURATION_SEC = 7200" not in src:
            violations.append("Ephemeral VM launcher must cap MAX_RUN_DURATION_SEC = 7200")
        if re.search(r"(^|\s)shutdown\s+-P", src):
            violations.append("Ephemeral VM startup script must NEVER invoke 'shutdown -P' (creates zombie disks)")

    return violations


def main() -> int:
    tf_dir = Path(__file__).resolve().parent
    violations = evaluate_terraform_dir(tf_dir)
    if violations:
        for item in violations:
            print(f"[cost-guard] FAIL: {item}", file=sys.stderr)
        return 1
    print("[cost-guard] PASS: pg-orm-boundary-lab V5 $0.00/월 상시 비용·임시 VM 안전 가드레일 통과")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
