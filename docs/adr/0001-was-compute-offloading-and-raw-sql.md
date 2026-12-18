---
title: docs/adr/0001-was-compute-offloading-and-raw-sql
description: '데이터베이스 비용 절감을 위해 다자 대사 연산을 자바 웹 애플리케이션 서버로 오프로딩하고 원시 SQL·SQLFluff·스프링 배치 03:00 KST 마감으로 분리한 아키텍처 결정 기록'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-18'
updated_date: '2026-12-18'
---

# ADR-0001: 웹 애플리케이션 서버 연산 오프로딩 및 원시 구조화 질의 언어(Raw SQL) · 스프링 배치(03:00 KST) 분리 결정

## 1. 왜 필요한가 (Why · 문제와 배경)

배달 플랫폼 정산 다자 대사(주문 × 내부 원장 × 외부 회계 전표 × 결제 대행사 입금)는 영업일 마감 시각(매일 새벽 `03:00 KST`)에 대량 집합 연산을 한꺼번에 수행한다.

- 클라우드 관리형 관계형 데이터베이스(Cloud SQL PostgreSQL)는 수직 확장에 따른 시간당 중앙처리장치·메모리 단가가 높고, 새벽 배치 피크 5분 때문에 상시 대용량 사양을 유지하면 월 고정비가 급증한다.
- 반면 서버리스 웹 애플리케이션 서버 배치 실행기(Cloud Run Jobs)는 실행되는 수십 초~수 분 동안만 초 단위로 과금되고 종료 시 즉시 0원으로 돌아간다.
- 기존 저장소(`coralstay/settlebook`)는 **데이터베이스 단일 정본(DB-Centric SSOT: 도메인 주도 설계 + JPA + jOOQ)** 패턴을 증명하고 있으므로, **웹 애플리케이션 서버 연산 오프로딩(WAS-Compute Offloading: 원시 SQL + SQLFluff + 스프링 배치)** 패턴을 같은 저장소에 뒤섞지 않고 별도 공개 저장소와 별도 Google Cloud Platform 프로젝트(`settlebook-was-batch-coralstay`)로 물리 분리해 아키텍처·비용·성능을 공정 비교할 필요가 있었다.

## 2. 어떻게 동작하는가 (How · 원리와 입출력)

```text
[Cloud Scheduler: 매일 03:00 KST (0 3 * * *, Asia/Seoul)]
   │ OIDC POST
   ▼
[Cloud Run Job: settlebook-was-cutoff-batch (SETTLEBOOK_WAS_MODE=batch)]
   │ Spring Batch 6.1 + Java 25 가상 스레드 테넌트 파티셔닝 (concurrency=4)
   │
   ├─ 1단계 추출 (DB 부하 최소화: 0 JOIN / 0 GROUP BY / 0 SORT)
   │   4개 원시 SQL (sql/extract/stream_*_keyset.sql)
   │   복합 색인 (tenant_id, business_date, id) 키셋 페이징 스트리밍
   │
   ├─ 2단계 연산 (자바 WAS 메모리 오프로딩 + CNCF OpenFeature 라우팅)
   │   - HashJoinInMemoryStrategy (O(N), 기본 프로덕션 전략)
   │   - SortMergeBoundedMemoryStrategy (O(N log N), 대량 메모리 상한 전략)
   │   - 4자 대사 + 8종 불일치(누락·금액차·미전송·고아 레코드) 정밀 판정
   │
   └─ 3단계 적재 (멱등 업서트 + JDBC batchUpdate)
       reconciliation_runs (ON CONFLICT DO UPDATE) + reconciliation_discrepancies
```

- **JPA·jOOQ 0건 강제**: `backend/build.gradle.kts`에서 의존성을 완전히 배제하고 `ArchitectureBoundaryTest`가 패키지 스캔으로 재유입을 차단한다.
- **원시 구조화 질의 언어 정적 + 실행 계획 이중 검증**:
  1. 모든 `.sql` 파일은 `SQLFluff` (`PostgreSQL` 방언) 린트 0건 위반을 강제한다.
  2. `SqlExplainOffloadContractTest`는 PostgreSQL 18 `EXPLAIN (FORMAT JSON)`으로 4개 추출 질의에 `Hash Join`·`Merge Join`·`Nested Loop`·`HashAggregate`·`GroupAggregate`·`Sort` 노드가 0건이고 인덱스 스캔만 사용함을 자동 증명한다.
- **표준 기능 플래그**: Cloud Native Computing Foundation(CNCF) 공식 `OpenFeature` Java SDK(`1.23.0`)를 사용해 4자 대사 활성화 여부와 연산 전략(`hash-memory` vs `sort-merge`)을 동적 라우팅한다.

## 3. 무엇으로 확인하는가 (Verify · 판정 기준)

| 검증 계층 | 도구 · 테스트 | 판정 기준 |
| :--- | :--- | :--- |
| 정적 SQL 품질 | `sqlfluff lint` (`v4.3.0`) | 17개 `.sql` 파일 위반 0건 |
| DB 연산 오프로딩 계약 | `SqlExplainOffloadContractTest` | PostgreSQL 18 `EXPLAIN (FORMAT JSON)` 금지 연산 노드 0건 + 인덱스 스캔 필수 |
| 아키텍처 경계 | `ArchitectureBoundaryTest` (ArchUnit) | JPA·Hibernate·jOOQ 0건, 부동소수점 0건, 순환 의존성 0건 |
| 전략 1원 동등성 | `WasMultiPartyReconciliationEngineTest` | `HashJoin` vs `SortMerge` 전 8종 불일치 및 합계 1원 오차 0건 |
| 03:00 KST 배치 종단 | `DailyCutoffBatchJobIntegrationTest` | Testcontainers PostgreSQL 18 파티션 실행·멱등 재실행·REST API 통과 |
| 코드 커버리지 | `JaCoCo` | 전체 라인 80% 이상, `kernel`·`reconcile` 85% 이상 |
| 인프라 비용 가드레일 | `infra/terraform/check_cost_guardrails.py` | Cloud SQL `db-f1-micro`, Cloud Run `min=0`, `03:00 KST` 스케줄러 확인 |

## 4. 어디까지이고 대가·한계는 무엇인가 (Limit & Trade-off)

- **적용 경계**: 이 저장소는 일괄 정산 마감(매일 `03:00 KST` 기준 `D-1` 영업일)과 오프라인 4자 대사 오프로딩에 최적화되어 있으며, 실시간 단건 주문 생성·분산 잠금 실험은 동반 저장소 `coralstay/settlebook`이 담당한다.
- **대가(Trade-off)**:
  - 데이터베이스 조인을 피하는 대신 4개 원천 테이블 행을 네트워크를 통해 웹 애플리케이션 서버 메모리로 스트리밍하므로, Cloud SQL과 Cloud Run을 같은 리전(`asia-northeast3`) 사설/고속 경로에 배치해야 한다.
  - 단일 테넌트의 일별 주문이 수천만 행을 초과할 경우 `ReconciliationComputeStrategy` 인터페이스를 구현한 외부 디스크 스필 정렬-병합 전략(`ExternalSpillMergeStrategy`)으로 확장해야 한다.
  - 최소 사양 Cloud SQL(`db-f1-micro`, 약 `$9~11/월`) 상시 기동 비용은 발생하며, 완전 0원 유휴가 필요하면 Cloud SQL 인스턴스 스케줄 시작/중지 자동화를 추가한다.
