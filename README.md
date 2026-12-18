---
title: README
description: '자바 웹 애플리케이션 서버 연산 오프로딩 + 원시 SQL(SQLFluff) + 스프링 배치 6.1(매일 03:00 KST 마감) + CNCF OpenFeature 4자 정산 대사 플랫폼'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-18'
updated_date: '2026-12-18'
---

# settlebook-was-batch

데이터베이스 비용을 최소화하기 위해 **다자 정산 대사(주문 × 원장 × 외부 회계 전표 × 결제 대행사 입금)의 모든 조인·집계·정렬 연산을 자바 웹 애플리케이션 서버(WAS)로 오프로딩**한 정산 마감 배치 플랫폼입니다.

이 저장소는 동반 저장소 [`coralstay/settlebook`](https://github.com/coralstay/settlebook) (데이터베이스 단일 정본: 도메인 주도 설계 + JPA + jOOQ)와 의도적으로 아키텍처·인프라·비용 모델을 물리 분리해 비교·운영할 수 있도록 설계되었습니다.

## 1. 두 저장소 아키텍처 · FinOps 비교

| 구분 | `coralstay/settlebook` (DB 단일 정본) | `coralstay/settlebook-was-batch` (WAS 연산 오프로딩) |
| :--- | :--- | :--- |
| **핵심 전제** | 데이터베이스가 트랜잭션·집합 대사의 단일 정본 | 데이터베이스 CPU 비용이 비싸므로 연산을 자바 WAS로 이관 |
| **영속성 스택** | 도메인 주도 설계 + Spring Data JPA + jOOQ | **원시 `.sql` 파일 + SQLFluff 린트 + Spring JdbcClient + JDBC `batchUpdate`** (JPA 0건 · jOOQ 0건) |
| **대사 연산 위치** | PostgreSQL 내부 다중 조인·집합 쿼리(jOOQ) | DB는 단일 테이블 키셋 인덱스 스캔만 수행 -> **자바 WAS에서 HashJoin / SortMerge 4자 대사** |
| **일괄 마감 배치** | Spring Batch 6.1 (`03:00 KST`, DB 집합 쿼리 호출) | Spring Batch 6.1 + Java 25 가상 스레드 파티션 (`03:00 KST`, WAS 메모리 연산) |
| **피처 플래그** | CNCF OpenFeature (`dev.openfeature:sdk:1.23.0`) | CNCF OpenFeature (`dev.openfeature:sdk:1.23.0`, 대사 전략 동적 라우팅) |
| **GCP 프로젝트** | `settlebook-coralstay` (`asia-northeast3`) | `settlebook-was-batch-coralstay` (`asia-northeast3`) |
| **스케줄 실행** | Cloud Scheduler (`0 3 * * *`, `Asia/Seoul`) -> Cloud Run Job | Cloud Scheduler (`0 3 * * *`, `Asia/Seoul`) -> Cloud Run Job |

## 2. 핵심 설계 (Why · How · Verify · Limit)

- **원시 SQL + SQLFluff + 실행 계획 계약**:
  - 모든 SQL은 `backend/src/main/resources/sql/` 및 `db/migration/` 아래 외부 `.sql` 파일로 관리합니다.
  - `SQLFluff` (`PostgreSQL` 방언) 린트 0건 위반을 로컬 pre-commit 훅과 지속적 통합 파이프라인에서 강제합니다.
  - `SqlExplainOffloadContractTest`가 실제 PostgreSQL 18에서 `EXPLAIN (FORMAT JSON)`을 실행해 4개 추출 SQL에 `Hash Join` · `Merge Join` · `Nested Loop` · `HashAggregate` · `GroupAggregate` · `Sort` 노드가 **0건**임을 자동 증명합니다.
- **이중 모드 단일 불변 컨테이너 (`web` / `batch`)**:
  - `SETTLEBOOK_WAS_MODE=web`: Cloud Run Service(`min=0`, `max=2`)로 동작하며 대사 결과·불일치 내역·OpenFeature 기능 상태·수동 마감 재실행 API를 제공합니다.
  - `SETTLEBOOK_WAS_MODE=batch`: Cloud Run Job으로 기동해 `03:00 KST` 기준 영업일(`D-1`)을 계산하고 Java 25 가상 스레드 파티션으로 테넌트별 4자 대사를 완결한 뒤 종료 코드 `0`으로 즉시 종료합니다.
- **모델 C 공개 저장소 거버넌스**:
  - `.githooks/pre-commit` (`source-header` + `SQLFluff`), `.githooks/pre-push` (SSH 전용 푸시 · `main` 직접 푸시 차단 · 금지 파일 차단 · `Gitleaks` 스캔), `.agents/hooks.json` (도구 호출 사전 차단), GitHub Environment `production` 사람 승인 경계가 모두 적용되어 있습니다.

## 3. 빠른 실행 및 검증 명령

```bash
# 1. 로컬 Git 훅 등록
make hooks

# 2. 원시 SQL SQLFluff 린트 + Terraform 비용 가드레일 + 가드 테스트 + Gradle 전체 검증(Testcontainers PostgreSQL 18 + ArchUnit + JaCoCo)
make check

# 3. 라이브 GCP 배포 상태 조회
make deploy-status
```

## 4. 라이브 Google Cloud Platform 운영 주소 (`settlebook-was-batch-coralstay`)

- **Cloud Run Service (`web` 제어판 · API)**: `https://settlebook-was-service-f23mwawega-du.a.run.app`
- **Cloud Run Job (`03:00 KST` 배치)**: `settlebook-was-cutoff-batch` (`asia-northeast3`)
- **Cloud Scheduler**: `settlebook-was-daily-cutoff-0300-kst` (`0 3 * * *`, `Asia/Seoul`)
- **Cloud SQL PostgreSQL 18**: `was-batch-pg-6cb17d` (`db-f1-micro`, 비공개 IP 전용)

## 5. 주요 REST API 엔드포인트 (`web` 모드)

- `GET /actuator/health` — 서비스 상태 및 프로브
- `GET /api/v1/architecture/summary` — WAS 연산 오프로딩 스택 및 `03:00 Asia/Seoul` 마감 스케줄 요약
- `GET /api/v1/capabilities?tenantId=<UUID>` — CNCF OpenFeature 기반 테넌트 기능 권한 및 활성 대사 전략(`hash-memory` / `sort-merge`) 조회
- `GET /api/v1/reconciliation/runs` — 최근 03:00 KST 마감 대사 실행 결과 및 DB 쿼리 수·WAS 연산 시간(ms) 조회
- `GET /api/v1/reconciliation/runs/{runId}/discrepancies` — 주문별 4자 대사 불일치 원인 8종 상세 조회
- `POST /api/v1/batch/cutoff/run?businessDate=YYYY-MM-DD&strategy=hash-memory|sort-merge` — 수동 마감 배치 실행

## 6. 아키텍처 결정 기록

- [ADR-0001: 웹 애플리케이션 서버 연산 오프로딩 및 원시 SQL · 스프링 배치 03:00 KST 분리](docs/adr/0001-was-compute-offloading-and-raw-sql.md)
