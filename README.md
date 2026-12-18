---
title: README
description: '동일 통제 변인 위에서 순수 JPA 중심(jpa-first) 대 순수 스키마 우선 데이터베이스(schema-first-db)를 공정 비교하는 매일 03:00 KST Cloud Workflows 정산 배치 실험실'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-18'
updated_date: '2026-12-18'
---

# settlebook-was-batch (JPA-First vs Schema-First DB 통제 변인 대조 실험실)

이 저장소는 **나머지 기술 스택·하드웨어·데이터셋·배치 프레임워크를 100% 동일하게 고정(통제 변인)** 하고, 오직 **단일 독립 변인(`Spring Data JPA + Hibernate 7 중심` vs `PostgreSQL 18 스키마 우선 DDL + 원시 SQL(SQLFluff) 중심`)** 만을 정면 비교·계측하기 위한 대조 실험 플랫폼입니다.

동반 종합 서비스 저장소인 [`coralstay/settlebook`](https://github.com/coralstay/settlebook) (도메인 주도 설계 + JPA + jOOQ 하이브리드 플랫폼)과 물리 분리되어 있으며, 프론트엔드·인증·메시징 같은 혼란 변인을 `0%`로 제거했습니다.

## 1. 통제 변인 vs 단일 독립 변인

| 구분 | 대조군 A: `backend/jpa-first` | 대조군 B: `backend/schema-first-db` |
| :--- | :--- | :--- |
| **통제 변인 (100% 동일)** | `Java 25`, `Spring Boot 4.2.0`, `Spring Batch 6.1.0`, `Cloud Run Job (1 vCPU / 1 GiB)`, 동일 `Cloud SQL PostgreSQL 18 (db-f1-micro)`, 동일 결정론적 4자 정산 데이터셋 (`DeterministicDatasetSpec`), 단일 스레드 순차 실행 | 왼쪽과 100% 동일 |
| **유일한 독립 변인** | **순수 `Spring Data JPA + Hibernate 7`** (`@Entity` 연관관계 · 영속성 컨텍스트 · 더티 체킹 · `Persistable` 배치 `batch_size=50` · 자바 객체 그래프 4자 대사, 평면 테이블, 파티션·트리거·행 수준 보안·원시 SQL·jOOQ **0건**) | **순수 `PostgreSQL 18` 스키마 우선 + 원시 `.sql`(`SQLFluff`) + `Spring JdbcClient`** (월별 `RANGE` 파티션 · `CHECK` 제약 · `COMMIT` 지연 복식부기 대차균형 제약 트리거 · 행 수준 보안 · 커버링 복합 색인 · 단일 패스 `CTE` 집합 대사, JPA·Hibernate·jOOQ **0건**) |
| **격리 스키마** | `exp_jpa_first` | `exp_schema_first` |
| **ArchUnit 강제** | `org.jooq..`, `org.springframework.jdbc..` 의존 **0건** | `jakarta.persistence..`, `org.hibernate..`, `org.springframework.data.jpa..`, `org.jooq..` 의존 **0건** |

## 2. 서버리스 자동화 아키텍처 (Google Cloud Workflows + 서버리스 GitOps-Lite)

```text
[Cloud Scheduler: 매일 03:00 KST (0 3 * * *, Asia/Seoul, $0/월)]
   │ OAuth POST
   ▼
[Google Cloud Workflows: settlebook-daily-comparison-workflow ($0/월)]
   ├─ 1단계: settlebook-batch-jpa-first (1 vCPU / 1 GiB) 실행 및 완료 대기
   ├─ 2단계: 15초 냉각 대기 (DB 중앙처리장치·버퍼 간섭 0% 격리)
   └─ 3단계: settlebook-batch-schema-first-db (1 vCPU / 1 GiB) 실행 및 완료 대기
             │
             ▼ (공통 계측 테이블 public.experiment_benchmark_runs에 동일 experiment_run_id로 기록)
[Cloud Run Service: settlebook-was-service (benchmark-api, min=0)]
   └─ GET /api/v1/experiment/compare  (1원 동등성 · 지연 배율 · SQL 왕복 배율 · 힙 피크 차이 반환)
```

- **배포 자동화 (서버리스 GitOps-Lite)**: `Terraform`이 2개 `Cloud Run Job` · 1개 비교 서비스 · `Cloud Workflows` · `Cloud Scheduler`를 코드 선언하며, `.github/workflows/deploy-cloudrun.yml`이 `production` 사람 승인 경계를 거쳐 3개 불변 컨테이너 이미지(`@sha256`)와 워크플로 정의를 동시 동기화합니다.

## 3. 라이브 Google Cloud Platform 운영 주소 (`settlebook-was-batch-coralstay`)

- **비교 API (`benchmark-api`)**: `https://settlebook-was-service-f23mwawega-du.a.run.app`
  - `GET /api/v1/experiment/summary` — 통제 변인 · 독립 변인 명세
  - `GET /api/v1/experiment/compare` — 최신 `experiment_run_id` 기준 `jpa-first` vs `schema-first-db` 1:1 실측 비교표 및 1원 동등성 판정
  - `GET /api/v1/experiment/runs` — 전체 일별 실측 이력
- **대조군 A Cloud Run Job**: `settlebook-batch-jpa-first` (`1 vCPU / 1 GiB`)
- **대조군 B Cloud Run Job**: `settlebook-batch-schema-first-db` (`1 vCPU / 1 GiB`)
- **순차 오케스트레이터**: `settlebook-daily-comparison-workflow` (`asia-northeast3`)
- **매일 `03:00 KST` 스케줄러**: `settlebook-was-daily-cutoff-0300-kst` (`0 3 * * *`, `Asia/Seoul`)
- **Cloud SQL PostgreSQL 18**: `was-batch-pg-6cb17d` (`db-f1-micro`, 비공개 IP 전용)

## 4. 로컬 검증 명령

```bash
make hooks          # pre-commit(source-header + SQLFluff) & pre-push(SSH/Gitleaks) 등록
make check          # SQLFluff + Terraform 비용 가드 + 가드 테스트 + 4모듈 Gradle 전체 검증
make deploy-status  # 라이브 Cloud Run Service/Jobs · Cloud Workflows · Scheduler · Cloud SQL 조회
```

## 5. 아키텍처 결정 기록

- [ADR-0001: JPA 중심 vs 스키마 우선 데이터베이스 단일 변인 통제 실험 설계](docs/adr/0001-was-compute-offloading-and-raw-sql.md)
