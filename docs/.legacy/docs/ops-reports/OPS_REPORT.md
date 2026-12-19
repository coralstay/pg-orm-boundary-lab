---
title: ops-report
description: 'coralstay/pg-orm-boundary-lab 클라우드 비용 중단 결정, 상시 과금 자원 철거($0.00/월), 공급망 보안 및 감사 범위 한계 운영 리포트'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-19'
updated_date: '2026-12-19'
---

# 클라우드 비용 중단·상시 과금 `$0.00/월` 정리 및 운영 감사 리포트 (`coralstay/pg-orm-boundary-lab`)

> **[운영 상태: 클라우드 비용 중단 · 상시 과금 자원 0건 · 공개 아카이브 모드]**
> 본 문서는 1계층 클라우드 성능 실험을 **클라우드 비용 부담으로 공식 중단**함에 따라, 기존 구글 클라우드 플랫폼(`Google Cloud Platform`) 상시 과금 자원의 철거 현황, 라이브 점검 출력, 공급망 보안 상태, 그리고 점검 도구·테라폼 코드의 감사 범위 한계를 숨김없이 기록합니다.

- **점검·생성 도구 (Provenance)**:
  - 라이브 클라우드 자원 점검: [`scripts/check_deploy_status.py`](../../scripts/check_deploy_status.py) (`gcloud` 명령줄 인터페이스 읽기 전용 JSON 조회)
  - 정적 테라폼·임시 가상 머신 안전 가드레일: [`infra/terraform/check_cost_guardrails.py`](../../infra/terraform/check_cost_guardrails.py)
  - 원시 SQL · 비밀 · 취약점 스캔: `sqlfluff 4.3.0`, `gitleaks-action v3.0.0`, `aquasecurity/trivy-action v0.36.0`
- **기준 커밋 (`HEAD`)**: `1443ed2` (`2026-12-19T01:41:15+09:00`)
- **대상 구글 클라우드 플랫폼 프로젝트 / 리전**: `settlebook-was-batch-coralstay` / `asia-northeast3` (서울)
- **운영 판정**: **실험 중단 및 상시 과금 자원 0건 확인 (`asia-northeast3` 6종 기준, 최종 청구서 정본은 Google Cloud Billing 콘솔)**

---

## 1. 클라우드 비용 중단 결정 사유 및 철거 내역 (`Why · How`)

1. **중단 사유 (`Why`)**:
   - 과거 상시 `Cloud SQL`·`Cloud Run`·`Cloud Workflows`·`Cloud Scheduler` 구성은 상시 월 과금이 발생하고 공유 버스트 코어 잡음으로 정밀 벤치마크에 부적합했습니다.
   - 이를 대체할 1계층 전용 리눅스 임시 가상 머신(`Google Compute Engine c2-standard-16`, `2 × 375 GiB` 로컬 고속 저장소, 추정 시간당 `~$0.95` · 전체 캠페인 `~$2.50` 이상) 역시 유료 종량 과금이 발생하므로, **추가 클라우드 비용을 지출하지 않고 본 실험을 공식 중단·아카이브 공개**하기로 결정했습니다.
   - 아울러 [`docs/reports/VERIFICATION_REPORT.md`](../reports/VERIFICATION_REPORT.md)에 기록된 대로 1계층 실행 오케스트레이터와 일부 축 코드의 결함도 남아 있어, 비용 중단과 함께 실험 재실행 없이 현재 상태를 투명하게 공개합니다.
2. **철거 완료 자원 (`How`)**:
   - 기존 상시 자원 전부 삭제 완료: `Cloud SQL`(`was-batch-pg-6cb17d`), `Cloud Run` 서비스(`settlebook-was-service`), `Cloud Run` 잡 2종(`settlebook-batch-jpa-first`, `settlebook-batch-schema-first-db`), `Cloud Workflows`(`settlebook-daily-comparison-workflow`), `Cloud Scheduler`(`settlebook-was-daily-cutoff-0300-kst`), `Artifact Registry`(`settlebook-was-batch`), `Secret Manager` 비밀 3종, 및 로컬 `infra/terraform/terraform.tfstate*` 파일.
   - 1계층 임시 가상 머신(`launch_ephemeral_bench_vm.py`): **단 1회도 실기동하지 않음 (`running_ephemeral_vms: []`)**.

---

## 2. 라이브 자원 · 정적 가드 · 공급망 보안 점검 요약 (`Verify`)

| 점검 영역 | 판정 | 수집·점검 프로그램 | 실측 결과 (`2026-12-19T01:41:15+09:00`, `1443ed2`) | 비고 · 경계 |
| :--- | :---: | :--- | :--- | :--- |
| **구글 클라우드 상시 자원 6종** | `PASS` | [`scripts/check_deploy_status.py`](../../scripts/check_deploy_status.py) (`gcloud --format=json`) | `standing_cloud_sql_count: 0` · `standing_cloud_run_services: 0` · `standing_cloud_run_jobs: 0` · `running_ephemeral_vms: []` · `standing_workflows: 0` · `standing_schedulers: 0` | 서울 리전(`asia-northeast3`) 6종 한정 조회 |
| **영구 테라폼 상시 과금 차단** | `PASS` | [`infra/terraform/check_cost_guardrails.py`](../../infra/terraform/check_cost_guardrails.py) | 영구 루트(`.tf`) 내 `Cloud SQL`·`Cloud Run`·`VM`·`GKE`·`Artifact Registry`·`Cloud NAT` 선언 `0건` 확인 | 정적 정규식 검사 (`terraform validate`/`plan` 미실행) |
| **비밀 유출 및 인프라 설정 보안** | `PASS` | `Gitleaks v3.0.0` · `Trivy config v0.36.0` (`.github/workflows/security.yml`) | 전체 커밋 이력 비밀 유출 `0건` · 테라폼 `HIGH`/`CRITICAL` 설정 오류 `0건` | 풀 리퀘스트 `#1`~`#8` (`8dedd42`) 원격 게이트 통과 |
| **컨테이너 취약점 및 자재 명세서** | `PASS` | `Trivy image v0.36.0` (`.github/workflows/security.yml`) | `Ubuntu 24.04` 시스템 취약점 `0건` · 자바 라이브러리 취약점 `0건` (`org.postgresql:postgresql:42.7.15` 적용) · `CycloneDX` 소프트웨어 자재 명세서 생성 | `backend/benchmark-runner/Dockerfile` 기준 (`8dedd42` 재검증) |
| **의존성 자동 보안 패치 구성** | `ACTIVE` | [`.github/dependabot.yml`](../../.github/dependabot.yml) | 매주 월요일 09:00 한국 표준시 4개 생태계(`gradle`, `github-actions`, `docker`, `terraform`) 점검 | 자동 배포 워크플로 없음 |

### 라이브 `check_deploy_status.py` 원시 출력 스냅샷 (`1443ed2`)

```json
{
  "standing_cloud_sql_count": 0,
  "standing_cloud_run_services": 0,
  "standing_cloud_run_jobs": 0,
  "running_ephemeral_vms": [],
  "standing_workflows": 0,
  "standing_schedulers": 0
}
```

---

## 3. 감사 범위 한계 및 테라폼·비용 가드 잔여 결함 고지 (`Limit`)

과학적·운영적 정직성을 위해 아래 **감사 범위 한계와 코드 결함**을 명시합니다.

1. **`check_deploy_status.py` 조회 범위 한계**:
   - 본 스크립트는 `settlebook-was-batch-coralstay` 프로젝트의 서울 리전(`asia-northeast3`) 6종 항목만 조회합니다.
   - 중지 상태 가상 머신(`TERMINATED`), 미연결 고아 영구 디스크(`Persistent Disk`), 정적 외부 인터넷 프로토콜 주소, 타 리전 자원, 클라우드 스토리지 저장·송신 과금, 그리고 **실제 Google Cloud Billing 청구 원장 `$0.00` 여부**는 이 스크립트로 자동 증명되지 않습니다. 최종 과금 0원 확인의 정본은 항상 Google Cloud Billing 콘솔입니다.
2. **테라폼 및 정적 비용 가드레일의 확인된 결함 (미수정 아카이브 상태)**:
   - **스토리지 무료 등급 리전 불일치 (`infra/terraform/storage_and_budget.tf:1, 4`)**: `google_storage_bucket.bench_results`가 서울 리전(`location = var.region`)을 사용하므로 미국 리전 전용 `5 GiB` 상시 무료 등급 적용 대상이 아닙니다(실제 버킷을 적용해 데이터를 적재하면 소액 과금 발생 가능; 현재 실험 중단으로 버킷 미적재 상태 유지).
   - **버전 관리 비최신 버전 수명 주기 미비 (`storage_and_budget.tf:11-22`)**: `versioning { enabled = true }` 상태에서 `age = 90`만 설정되어 있으며 비최신 버전 전용 정리 조건(`days_since_noncurrent_time` 등)이 빠져 있습니다.
   - **결제 예산 리소스 조건부 생략 (`storage_and_budget.tf:27-53`)**: `var.billing_account_id`가 비어 있으면 `count = 0`으로 예산이 생성되지 않으며, 알림 채널이나 자동 과금 차단 장치가 연결되어 있지 않습니다.
   - **금지 리소스 목록 누락 (`infra/terraform/check_cost_guardrails.py:23-31`)**: `google_workflows_workflow`, `google_cloud_scheduler_job`, 단독 영구 디스크(`google_compute_disk`), 정적 외부 인터넷 프로토콜 주소(`google_compute_address`)가 정적 차단 목록에 빠져 있습니다.
   - **자가 삭제 권한 조건 범위 (`infra/terraform/iam_wif.tf:31-47`)**: 공용 서비스 계정 `pg-orm-bench-vm`에 부여된 `startsWith('was-bench-')` 조건은 개별 인스턴스 1대가 아닌 동일 접두사 전체에 적용됩니다.
   - **테라폼 검증 명령 미기록**: 로컬·원격 실행 증거에 `terraform validate` 및 `terraform plan` 실행 로그는 포함되어 있지 않습니다.

---

## 4. 재실행 점검 명령

```bash
# 서울 리전 6종 상시 클라우드 자원 실시간 조회 (gcloud 인증 필요)
make deploy-status

# 오프라인 정적 테라폼·임시 가상 머신 안전 가드레일 확인
make cost-guard
```

- 설계·코드·테스트 무결성 감사 상세: [`docs/reports/VERIFICATION_REPORT.md`](../reports/VERIFICATION_REPORT.md)
- 지속적 통합·보안 파이프라인 및 푸시 잠금 안내: [`docs/operations/CICD_AND_EXPERIMENT_GUIDE.md`](../operations/CICD_AND_EXPERIMENT_GUIDE.md)
