---
title: docs/adr/0001-was-compute-offloading-and-raw-sql
description: '혼란 변인을 제거하고 순수 JPA 중심(jpa-first)과 순수 스키마 우선 데이터베이스(schema-first-db)를 Google Cloud Workflows 순차 자동화로 공정 비교하는 아키텍처 결정 기록'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-18'
updated_date: '2026-12-18'
---

# ADR-0001: 순수 JPA 중심(`jpa-first`) vs 순수 스키마 우선 데이터베이스(`schema-first-db`) 단일 변인 통제 실험 설계

## 1. 왜 필요한가 (Why · 문제와 배경)

기존 종합 플랫폼(`coralstay/settlebook`)은 도메인 주도 설계 + `JPA` + `jOOQ` 하이브리드와 프론트엔드·인증·메시징 스택이 결합되어 있어, **"순수 JPA를 충분히 활용했을 때"**와 **"순수 스키마 우선 PostgreSQL 기능을 충분히 활용했을 때"**의 실제 차이를 다른 기술 스택의 간섭 없이 계측하기 어렵다.

이를 해결하기 위해 기존 종합 플랫폼은 그대로 유지하고, 본 저장소(`coralstay/settlebook-was-batch`)를 **부수 스택 0%의 단일 변인 통제 실험실**로 구성해 두 구현을 동일한 하드웨어·데이터·배치 프레임워크 위에서 공정 비교한다.

## 2. 어떻게 동작하는가 (How · 통제 변인과 단일 독립 변인)

- **통제 변인 (고정)**:
  - `Java 25` + `Spring Boot 4.2.0` + `Spring Batch 6.1.0` + 단일 스레드 순차 실행
  - `Cloud Run Job` (`1 vCPU / 1 GiB RAM` 동일) + 동일 `Cloud SQL PostgreSQL 18 (db-f1-micro)`
  - `common-contract`의 `DeterministicDatasetSpec`이 생성하는 100% 동일한 4자 정산 데이터셋(정상 주문 + 5% 취소 역분개 + 복식부기 차변/대변 2라인 + 의도 불일치 3종)
- **단일 독립 변인**:
  - `backend/jpa-first` (`exp_jpa_first` 스키마): 평면 테이블 + `Spring Data JPA` + `Hibernate 7` (`@Entity`, `@OneToMany` 영속성 전이, `Persistable`, `batch_size=50`, 자바 애그리거트 대차균형 검증, 객체 그래프 4자 대사, `Hibernate Statistics` SQL 카운트 계측).
  - `backend/schema-first-db` (`exp_schema_first` 스키마): `Flyway` 월별 `RANGE` 파티션 + `CHECK` 제약 + `COMMIT` 지연 복식부기 대차균형 제약 트리거(`DEFERRABLE INITIALLY DEFERRED`) + 행 수준 보안(`RLS`) + 커버링 복합 색인(`INCLUDE`) + `SQLFluff` 0위반 원시 `.sql` 단일 패스 `CTE` 집합 대사 + `EXPLAIN (ANALYZE, BUFFERS)` 공유 버퍼 계측.
- **실행 자동화 (자원 간섭 0%)**:
  - 매일 `03:00 KST` `Cloud Scheduler` 1건이 `Google Cloud Workflows` (`settlebook-daily-comparison-workflow`)를 기동해 `settlebook-batch-jpa-first` 완료 → 15초 냉각 대기 → `settlebook-batch-schema-first-db` 완료 순으로 엄격 순차 실행하고, 동일 `experiment_run_id` 아래 결과를 `public.experiment_benchmark_runs`에 기록한다.

## 3. 무엇으로 확인하는가 (Verify · 판정 기준)

- **1원·1건 정합성 동등성**: `platform_total_krw`, `ledger_total_krw`, `voucher_total_krw`, `pg_total_krw`, `discrepancy_count`가 양 대조군에서 1원 오차 없이 완전 일치.
- **엔진 수준 무결성 대조**: `SchemaFirstExperimentIntegrationTest`가 직접 SQL로 불균형 분개 삽입 시 PostgreSQL 지연 제약 트리거가 `COMMIT`을 거부함을 자동 증명.
- **계측 종속 변인**: `seed_duration_ms`, `reconcile_duration_ms`, `sql_statement_count`, `db_shared_buffer_hits/reads`, `was_heap_peak_mb`, `gc_pause_ms_delta`.
- **아키텍처 경계**: `ArchUnit`으로 `jpa-first`의 `jOOQ`/`JDBC` 0건과 `schema-first-db`의 `JPA`/`Hibernate`/`jOOQ` 0건을 강제하며, 모든 `.sql`은 `SQLFluff` 0위반을 강제한다.

## 4. 어디까지이고 대가·한계는 무엇인가 (Limit & Trade-off)

- **적용 경계**: 일괄 정산 마감(`03:00 KST`)과 4자 대사·복식부기 적재 시나리오에 집중하며 실시간 웹 UI·인증은 의도적으로 제외한다.
- **대가(Trade-off)**:
  - `jpa-first`는 도메인 객체 표현력과 스키마 독립성이 높지만 대량 적재·집계 시 Hibernate 1차 캐시 메모리와 SQL 왕복이 늘어나고 DB 외부 직접 변경을 엔진 수준에서 막지 못한다.
  - `schema-first-db`는 네트워크 전송량(정상 행 0건 전송)·지연 시간·엔진 수준 무결성(트리거·파티션·RLS)이 압도적으로 유리하지만 PostgreSQL 방언 결합도와 피크 시 DB CPU 의존도가 높아진다.
