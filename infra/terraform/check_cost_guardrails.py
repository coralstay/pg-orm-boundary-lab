#!/usr/bin/env python3
# ---
# title: infra/terraform/check_cost_guardrails
# description: 'settlebook-was-batch Terraform 비용·트래픽 보호 가드레일(db-f1-micro 유지·min=0 스케일-투-제로·비공개 Cloud SQL·traffic 보호) 정적 검증기'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-18'
# ---
# [왜] 웹 애플리케이션 서버 오프로딩 아키텍처의 핵심 목표인 최소 DB 사양(db-f1-micro)과
#   Cloud Run 스케일-투-제로(min_instance_count = 0), 비공개 Cloud SQL, 03:00 KST 스케줄 불변식을
#   지속적 통합에서 오프라인 정적으로 강제한다.
# [동작] infra/terraform/*.tf를 읽어 6대 비용·보안·스케줄 규칙을 검증하고 위반 시 0이 아닌 종료 코드로 실패한다.
# [확인] python3 infra/terraform/check_cost_guardrails.py 및 scripts/test_pipeline_and_guards.py로 검증한다.
# [한계] 정적 HCL 텍스트 검증이며 실제 월별 요금 변동은 GCP Billing Budget과 Cloud Monitoring이 보완한다.
"""settlebook-was-batch 오프라인 Terraform 비용·보안·스케줄 가드레일."""
from __future__ import annotations

import pathlib
import re
import sys

TF_DIR = pathlib.Path(__file__).resolve().parent


def evaluate_terraform_dir(tf_dir: pathlib.Path = TF_DIR) -> list[str]:
    errors: list[str] = []
    combined = "\n".join(p.read_text(encoding="utf-8") for p in sorted(tf_dir.glob("*.tf")))
    if "db-f1-micro" not in combined:
        errors.append("Cloud SQL 기본 티어가 최소 사양(db-f1-micro)이 아닙니다.")
    if "ipv4_enabled    = false" not in combined and "ipv4_enabled = false" not in combined:
        errors.append("Cloud SQL 공용 IPv4가 비활성화(ipv4_enabled = false)되어 있지 않습니다.")
    if "min_instance_count = 0" not in combined:
        errors.append("Cloud Run Service의 min_instance_count = 0(스케일-투-제로)가 누락되었습니다.")
    if not re.search(r"ignore_changes\s*=\s*\[[^\n]*traffic", combined):
        errors.append("Cloud Run Service lifecycle.ignore_changes에 traffic 보호가 누락되었습니다.")
    if 'schedule    = "0 3 * * *"' not in combined and 'schedule = "0 3 * * *"' not in combined:
        errors.append("Cloud Scheduler 03:00 KST 크론 표현식(0 3 * * *)이 누락되었습니다.")
    if 'time_zone   = "Asia/Seoul"' not in combined and 'time_zone = "Asia/Seoul"' not in combined:
        errors.append("Cloud Scheduler 타임존(Asia/Seoul)이 누락되었습니다.")
    if "google_container_cluster" in combined:
        errors.append("상시 GKE 클러스터 리소스는 WAS 서버리스 비용 경계에서 금지입니다.")
    return errors


def main() -> int:
    errors = evaluate_terraform_dir()
    if errors:
        for err in errors:
            sys.stderr.write(f"[cost-guard] FAIL: {err}\n")
        return 1
    sys.stdout.write("[cost-guard] PASS: settlebook-was-batch Terraform 7대 비용·보안·스케줄 가드레일 통과\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
