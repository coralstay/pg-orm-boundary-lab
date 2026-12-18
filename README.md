---
title: README
description: 'coralstay/pg-orm-boundary-lab — PostgreSQL 18과 Hibernate 7 / Spring Data Jakarta Persistence API 6대 아키텍처 경계 통제 실험실 (V5)'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-18'
updated_date: '2026-12-19'
---

# pg-orm-boundary-lab

> **`Java 25` + `Spring Boot 4.2` + `Hibernate 7` + `PostgreSQL 18` 환경에서 영속성·데이터베이스 6대 아키텍처 경계를 단일 독립 변인으로 분리·반증하는 통제 실험실 (`V5`)**

기존의 모호한 이분법(`JPA-First` 대 `Schema-First DB`)을 폐기하고, 24개 전문 에이전트 4라운드 적대적 재검증 루프를 거쳐 **허수아비 배제·대칭 계측·단일 공식 순열 통계·`$0.00/월` 상시 비용** 기준으로 재구축한 실험 저장소입니다. (상세 근거: [ADR-0001](docs/adr/0001-six-axis-persistence-boundary-design.md))

---

## 1. 6개 직교 단일 변인 실험 (`EXP-01` ~ `EXP-06`)

| 실험 | 독립 변인 (1축 통제) | 비교 처리군 (양측 허수아비 배제) | 핵심 검증 게이트 |
| --- | --- | --- | --- |
| **`EXP-01`** | **4자 정산 대사 연산 배치** (`Compute Placement`) | `T1` DB 단일 패스 CTE 푸시다운 · `T2` 앱 해시 조인 · `T3` 1커넥션 8-포털 V3 스트리밍 병합 조인 | 8종 불일치 1원/1건 동등성, `T2`/`T3` `Sort` 노드 0개, 5테이블 `Index-Only Scan` |
| **`EXP-02`** | **통제된 연산 배치 하 데이터 접근 추상화** (`Data-Access Abstraction`) | **계층 A (앱 풀링)**: `A1` 읽기 전용 전체 엔티티 → `A2` 좁은 커버링 엔티티 → `A3` `Spring Data JPQL record` DTO → `A4` `JdbcClient`<br>**계층 B (DB 푸시다운)**: `B1` `Hibernate 7` 명시적 `addScalar` 네이티브 DTO vs `B2` 동일 `.sql` `JdbcClient` | `A2~A4` 및 `B1~B2` 동일 `PostgreSQL` 실행 계획, `B1` vs `B2` `±8%` `TOST` 동등성 |
| **`EXP-03`** | **대량 정산 원장·주문 적재 쓰기 프로토콜** (`Bulk Ingestion Write Protocol`) | `T1` 언래핑 `Session.persist` 1,024청크 · `T2` `inStatelessTransaction(insertMultiple)` · `T3` `JDBC` 배치(+ `no-rewrite` 절제) · `T4` `UNNEST` · `T5a` `CopyManager CSV` + 8바이트 `BIGINT` PK 절제 | 5테이블 행 수·금액 체크섬 100% 일치, `TRUNCATE ... CONTINUE IDENTITY` 안전성 |
| **`EXP-04`** | **다년 이력 물리 저장소 x 인덱스 2x2 요인** (`Physical Storage x Indexing`) | 평면(`A0`) 대 월별 `RANGE` 파티셔닝(`A1`, `m01..m26`) × 기본 B-트리(`B0`) 대 커버링 `INCLUDE` 인덱스(`B1`) | `W1` 30일 마감 · `W2` 비프루닝 조회 · `W3` `UUIDv4` 스래싱 · `W4` `DETACH CONCURRENTLY + DROP` |
| **`EXP-05`** | **복식부기 원장 무결성 강제 경계** (`Double-Entry Integrity Enforcement`) | `T1` `CHECK`+앱 검증 · `T2` 행 지연 트리거 · `T3` 6개 단일 이벤트 문장 전이 트리거 · `T4` `SECURITY DEFINER` 원자적 포스팅 함수 | **7종 적대적 우회 공격** (`T1` 0% vs `T2~T4` 100% 차단), 2단계 `FOR UPDATE` 동시 쓰기 스큐 방어 |
| **`EXP-06`** | **다중 테넌트 행 수준 보안 격리 및 비용** (`Multi-Tenant FORCE RLS`) | 비소유자 `NOBYPASSRLS` 하 `T1` `WHERE` 단독 · `T2` 폐쇄 실패 `InitPlan FORCE RLS + WHERE` · `T3` 정책 단독 · `T4` 개방 실패 `IS NULL OR` | **핵심 5종 유출 0건** + **6번째 커넥션 풀 오염** `ROLLBACK -> RESET -> COMMIT` 차단 |

---

## 2. 저장소 구조

```text
pg-orm-boundary-lab/
├── backend/
│   ├── common-contract/        # 순수 Java 25 계약 (MoneyKrw, UUIDv7, Zipf, 8종 불일치, 파리티 검증기)
│   └── benchmark-runner/       # 통합 실행기 (plain-jdbc / spring-jpa 프로필, EXP-01~06 전체 구현·테스트)
├── analysis/
│   ├── analyze_experiment.py   # V5 단일 공식 통계 추론 엔진 (윌리엄스·파일럿 게이트·전수 2^12 순열·Holm-Bonferroni)
│   └── test_analyze_experiment.py
├── infra/
│   ├── terraform/              # $0.00/월 영구 제어면만 선언 (90일 만료 GCS, 조건부 자가 삭제 IAM, OIDC WIF, 예산)
│   └── scripts/
│       └── launch_ephemeral_bench_vm.py  # 임시 c2-standard-16 (2x375 GiB Local NVMe SSD, 7200s DELETE) 실행기
├── scripts/
│   ├── run_tier1_campaign.py   # 1계층 Linux 캠페인 오케스트레이터 (호스트 veth tc netem, /proc/net/dev, 콜드 게이트)
│   ├── check_deploy_status.py  # GCP 상시 과금 0원 점검
│   └── test_pipeline_and_guards.py
└── docs/adr/0001-six-axis-persistence-boundary-design.md
```

---

## 3. 빠른 실행 및 검증 (`0계층` 로컬 스모크 · `$0`)

```bash
# 1) SQLFluff + 통계 엔진 + 가드레일 + PostgreSQL 18 6축 전체 스모크 검증
make check

# 2) V5 통계 엔진으로 윌리엄스 균형 블록(F=12) 생성
python3 analysis/analyze_experiment.py williams --treatments T1,T2,T3 --blocks 12

# 3) GCP 상시 과금 자원 0건($0.00/월) 확인
make deploy-status

# 4) 1계층 임시 c2-standard-16 가상 머신 명령 드라이런 (실행 전 사전 확인)
python3 infra/scripts/launch_ephemeral_bench_vm.py --suite vm1 --dry-run
```

---

## 4. 명시적 적용 경계 (`Limit`)

- 본 실험실은 **배치 대사·대량 추가 전용 적재·물리 저장소·무결성·보안 경계**를 측정하며, 온라인 거래 처리(Online Transaction Processing) 영역에서 `Hibernate 7 / Spring Data Jakarta Persistence API`가 갖는 자동 변경 감지(dirty-checking), `@Version` 낙관적 잠금, 참조 데이터 2차 캐시, 컴파일 시점 메타모델 타입 안전성 이점은 평가 범위 밖입니다.
- 로컬 `macOS` 환경(`0계층`)은 정확성·동등성·보안·실행 계획 스모크 검증 전용(`DEV_SMOKE_ONLY`)이며, 권위 있는 지연·처리량 수치는 전용 Linux 호스트(`1계층`)에서만 산출합니다.
