---
title: docs/adr/0001-six-axis-persistence-boundary-design
description: 'V5 아키텍처 결정 기록: JPA-First 대 Schema-First DB 모호 이분법 폐기 및 6개 직교 단일 변인 영속성·데이터베이스 경계 실험(EXP-01~EXP-06) 채택'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-18'
updated_date: '2026-12-19'
---

# ADR-0001: 6개 직교 단일 변인 영속성·데이터베이스 경계 실험 설계 (`V5`)

## 1. 왜 필요한가 (`Why`)
기존 `JPA-First` 대 `Schema-First DB` 이분법은 연산 배치, 데이터 접근 추상화, 물리 파티셔닝, 커버링 인덱스, 복식부기 무결성 강제, 행 수준 보안, 벌크 쓰기 프로토콜, 계측 오버헤드, 고정 실행 순서, 버스트형 공유 `Cloud SQL db-f1-micro` 잡음이라는 10개 이상의 독립 메커니즘을 한 바구니에 섞어 버린 과학적 결함(Confounding Bundle)을 갖고 있었다.

24개 전문 에이전트의 4라운드 적대적 재검증 루프와 독립 과학 심판관 교차 검증을 거쳐 이 거짓 이분법을 영구 폐기하고, 실무 금융 정산 백엔드 의사결정에 직접 대응하는 **6개의 직교 단일 변인·2x2 요인 실험(`EXP-01`~`EXP-06`)**으로 재설계한다.

## 2. 어떻게 동작하는가 (`How`)
- **단일 통합 실행기**: `backend/common-contract` (순수 Java 25 도메인·Zipf 생성기·8종 동등성 계약) + `backend/benchmark-runner` (`plain-jdbc` 경량 프로필 및 `spring-jpa` 프로필, 단일 JAR).
- **6개 직교 축**:
  - `EXP-01`: 4자 정산 대사 연산 배치 (`T1` DB 단일 패스 CTE 푸시다운 vs `T2` 앱 해시 조인 vs `T3` 1커넥션 8-포털 V3 스트리밍 병합 조인)
  - `EXP-02`: 통제된 연산 배치 하 데이터 접근 추상화 (`계층 A`: `A1` 전체 읽기 엔티티 → `A2` 좁은 커버링 엔티티 → `A3` `Spring Data JPQL record` DTO 스트림 → `A4` `Spring JdbcClient`; `계층 B`: `B1` `Hibernate 7` 명시적 `addScalar` 네이티브 DTO vs `B2` 동일 `.sql` `JdbcClient`)
  - `EXP-03`: 대량 정산 원장·주문 적재 쓰기 프로토콜 (`T1` 언래핑 `Session.persist` 1,024청크 · `T2` `inStatelessTransaction(insertMultiple)` · `T3` `JDBC` 배치[+ `reWriteBatchedInserts=false` 절제] · `T4` `UNNEST` · `T5a` `CopyManager CSV` + 8바이트 `BIGINT` 기본 키 절제)
  - `EXP-04`: 24개월 다년 이력 2x2 요인 실험 (`요인 A` 평면 vs 월별 `RANGE` 파티셔닝 `m01..m26` × `요인 B` 기본 B-트리 vs 커버링 `INCLUDE` 인덱스; `W1` 30일 마감·`W2` 비프루닝 조회·`W3` 비단조 `UUIDv4` 적재·`W4` `DETACH CONCURRENTLY + DROP` 만료)
  - `EXP-05`: 복식부기 원장 무결성 강제 경계 (`T1` 행 `CHECK`+앱 검증 · `T2` 행 수준 지연 제약 트리거 · `T3` 6개 단일 이벤트 문장 전이 테이블 트리거 · `T4` 직접 DML 회수 + `SECURITY DEFINER` 원자적 포스팅 함수 + 7종 적대적 우회 공격)
  - `EXP-06`: 다중 테넌트 `FORCE ROW LEVEL SECURITY` 격리 및 비용 (비소유자 `NOBYPASSRLS` `was_batch_app` 하 `T1` `WHERE` 단독 · `T2` 폐쇄 실패 `InitPlan FORCE RLS + WHERE` 심층 방어 · `T3` 정책 단독 · `T4` 개방 실패 `IS NULL OR` 반패턴 + 1-RTT 래퍼 + 6종 유출·풀 오염 `ROLLBACK -> RESET -> COMMIT` 방어)
- **2계층 실행 및 `$0.00/월` 상시 비용**:
  - `0계층 (로컬/CI 스모크, $0)`: `PostgreSQL 18` 컨테이너 대상 전 6축 정확성·8종 동등성·7종 우회·6종 유출·실행 계획(0 Sort / Index-Only / `RI_PartitionRemove_Check`) 검증.
  - `1계층 (권위 있는 과학 벤치마크, 상시 $0.00/월)`: 전용 Linux 호스트 또는 자가 삭제 임시 `Google Compute Engine` `c2-standard-16 --threads-per-core=1` + `2 x 375 GiB Local NVMe SSD` (`max-run-duration=7200s`, `DELETE` 종료 정책, 호스트 `veth` `tc netem`, `/proc/<host_pid>/net/dev`).

## 3. 무엇으로 확인하는가 (`Verify`)
- `analysis/analyze_experiment.py`: 단일 공식 비모수 추론 엔진(윌리엄스 균형 블록 `F=12`, 파일럿 잔차 게이트 `<= 2.5%`, 전수 `2^12 = 4,096` 부호 반전 순열 검정 + 단계적 `Holm-Bonferroni`).
- `backend`: `PostgreSQL 18` `Testcontainers` 전 6축 통합·적대적 결함 주입·실행 계획 검증 스위트 + `SQLFluff` 0위반 + `infra/terraform/check_cost_guardrails.py`.

## 4. 어디까지이고 대가·한계는 무엇인가 (`Limit`)
- 본 실험실은 **배치 대사·대량 적재·물리 저장소·무결성·보안 경계**를 정량화하며, `Hibernate 7` / `Spring Data Jakarta Persistence API`의 본래 채택 강점인 **복잡한 온라인 거래 처리 부분 엔티티 변경 감지, `@Version` 낙관적 잠금, 참조 데이터 2차 캐시, 정적 메타모델 타입 안전성**은 의도적으로 제외한다.
- 결과는 객체-관계 매핑 전면 배제가 아니라, 하이브리드 영속성 아키텍처 전환 경계선의 정량 근거로만 해석한다.
