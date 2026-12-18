#!/usr/bin/env python3
# ---
# title: scripts/check_deploy_status
# description: 'settlebook-was-batch 전용 GCP 프로젝트(비교 API, 쌍둥이 Cloud Run Jobs, Cloud Workflows, Cloud Scheduler, Cloud SQL) 라이브 상태 조회 스크립트'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-18'
# ---
# [왜] jpa-first 및 schema-first-db 두 대조 배치와 Cloud Workflows·Scheduler·Cloud SQL 상태를 단일 명령으로 확인해야 한다.
# [동작] gcloud CLI로 settlebook-was-batch-coralstay의 Cloud Run Service/Jobs, Workflows, Scheduler, SQL 상태를 JSON 요약한다.
# [확인] make deploy-status 실행으로 검증한다.
# [한계] 로컬 환경에 gcloud 인증이 설정되어 있어야 라이브 조회가 동작한다.
"""settlebook-was-batch 쌍둥이 대조 실험실 GCP 라이브 상태 요약 스크립트."""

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
    print(f"=== JPA-First vs Schema-First DB Live Status ({PROJECT_ID} / {REGION}) ===")
    services = run_gcloud(["run", "services", "list", f"--region={REGION}"])
    jobs = run_gcloud(["run", "jobs", "list", f"--region={REGION}"])
    workflows = run_gcloud(["workflows", "list", f"--location={REGION}"])
    schedulers = run_gcloud(["scheduler", "jobs", "list", f"--location={REGION}"])
    sql_instances = run_gcloud(["sql", "instances", "list"])

    print(json.dumps({
        "cloud_run_services": [s.get("metadata", {}).get("name") for s in services] if isinstance(services, list) else services,
        "cloud_run_jobs": [j.get("metadata", {}).get("name") for j in jobs] if isinstance(jobs, list) else jobs,
        "cloud_workflows": [w.get("name", "").split("/")[-1] for w in workflows] if isinstance(workflows, list) else workflows,
        "cloud_scheduler_jobs": [c.get("name", "").split("/")[-1] for c in schedulers] if isinstance(schedulers, list) else schedulers,
        "cloud_sql_instances": [
            {"name": i.get("name"), "tier": i.get("settings", {}).get("tier"), "state": i.get("state")}
            for i in sql_instances
        ] if isinstance(sql_instances, list) else sql_instances,
    }, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
