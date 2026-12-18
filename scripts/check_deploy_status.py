#!/usr/bin/env python3
# ---
# title: scripts/check_deploy_status
# description: 'settlebook-was-batch 전용 GCP 프로젝트(Cloud Run Service, Cloud Run Job, Cloud Scheduler, Cloud SQL) 배포 상태를 원클릭 조회하는 스크립트'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-18'
# ---
# [왜] Cloud Run Service(web), Cloud Run Job(03:00 KST batch), Cloud Scheduler, Cloud SQL PostgreSQL 18의
#   라이브 배포·과금 상태를 단일 명령으로 빠르게 점검해야 한다.
# [동작] gcloud CLI로 프로젝트 settlebook-was-batch-coralstay의 Cloud Run Service/Job, Scheduler, SQL 상태를 조회하고 표로 요약한다.
# [확인] make deploy-status 실행으로 검증한다.
# [한계] 로컬 환경에 gcloud CLI 인증이 활성화되어 있어야 라이브 조회가 동작한다.
"""settlebook-was-batch GCP 라이브 배포 상태 요약 스크립트."""

from __future__ import annotations

import json
import subprocess
import sys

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
    print(f"=== settlebook-was-batch Live Status ({PROJECT_ID} / {REGION}) ===")
    services = run_gcloud(["run", "services", "list", f"--region={REGION}"])
    jobs = run_gcloud(["run", "jobs", "list", f"--region={REGION}"])
    schedulers = run_gcloud(["scheduler", "jobs", "list", f"--location={REGION}"])
    sql_instances = run_gcloud(["sql", "instances", "list"])

    print(json.dumps({
        "cloud_run_services": len(services) if isinstance(services, list) else services,
        "cloud_run_jobs": len(jobs) if isinstance(jobs, list) else jobs,
        "cloud_scheduler_jobs": len(schedulers) if isinstance(schedulers, list) else schedulers,
        "cloud_sql_instances": [
            {"name": i.get("name"), "tier": i.get("settings", {}).get("tier"), "state": i.get("state")}
            for i in sql_instances
        ] if isinstance(sql_instances, list) else sql_instances,
    }, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
