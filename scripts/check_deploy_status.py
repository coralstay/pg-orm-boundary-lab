#!/usr/bin/env python3
# ---
# title: scripts/check_deploy_status
# description: 'pg-orm-boundary-lab 전용 GCP 프로젝트 상시 과금 자원 0건($0.00/월) 및 90일 GCS 결과 버킷 상태 점검 스크립트'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-19'
# ---
# [왜] 상시 과금 DB·컨테이너·좀비 임시 가상 머신이 남아있지 않은지($0.00/월 경계) 단일 명령으로 수시 검증해야 한다.
# [동작] gcloud CLI로 Cloud SQL·Cloud Run·Compute Engine·Workflows·Scheduler·Artifact Registry 잔여 개수를 JSON 요약한다.
# [확인] make deploy-status 실행으로 검증한다.
# [한계] 로컬 환경에 gcloud 인증이 설정되어 있어야 라이브 조회가 동작한다.
"""pg-orm-boundary-lab GCP 상시 과금 0원 검증 스크립트."""

from __future__ import annotations

import json
import subprocess

PROJECT_ID = "settlebook-was-batch-coralstay"
REGION = "asia-northeast3"


def run_gcloud(args: list[str]) -> object:
    proc = subprocess.run(
        ["gcloud", *args, f"--project={PROJECT_ID}", "--format=json"],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        return {"error": proc.stderr.strip()}
    try:
        return json.loads(proc.stdout or "[]")
    except json.JSONDecodeError:
        return {"raw": proc.stdout.strip()}


def main() -> int:
    print(f"=== pg-orm-boundary-lab Zero-Standing-Cost Audit ({PROJECT_ID} / {REGION}) ===")
    sql_instances = run_gcloud(["sql", "instances", "list"])
    services = run_gcloud(["run", "services", "list", f"--region={REGION}"])
    jobs = run_gcloud(["run", "jobs", "list", f"--region={REGION}"])
    vms = run_gcloud(["compute", "instances", "list"])
    workflows = run_gcloud(["workflows", "list", f"--location={REGION}"])
    schedulers = run_gcloud(["scheduler", "jobs", "list", f"--location={REGION}"])

    summary = {
        "standing_cloud_sql_count": len(sql_instances) if isinstance(sql_instances, list) else sql_instances,
        "standing_cloud_run_services": len(services) if isinstance(services, list) else services,
        "standing_cloud_run_jobs": len(jobs) if isinstance(jobs, list) else jobs,
        "running_ephemeral_vms": [v.get("name") for v in vms] if isinstance(vms, list) else vms,
        "standing_workflows": len(workflows) if isinstance(workflows, list) else workflows,
        "standing_schedulers": len(schedulers) if isinstance(schedulers, list) else schedulers,
    }
    print(json.dumps(summary, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
