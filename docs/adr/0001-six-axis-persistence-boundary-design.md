---
title: docs/adr/0001-six-axis-persistence-boundary-design
description: 'V5 아키텍처 결정 기록: JPA-First 대 Schema-First DB 모호 이분법 폐기 및 6개 직교 단일 변인 영속성·데이터베이스 경계 설계 채택 (클라우드 비용으로 1계층 실측 중단 · 아카이브 상태)'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-18'
updated_date: '2026-12-19'
---

# ADR-0001: 6개 직교 단일 변인 영속성·데이터베이스 경계 실험 설계 (`V5`)

> **[상태 고지 — 설계 채택 · `1계층` 클라우드 성능 실측은 비용 부담으로 중단 · 아카이브]**
> 본 문서는 6개 직교 축의 **개념 설계 결정**을 기록합니다. 실제 `1계층` 전용 리눅스 클라우드 벤치마크(`Google Compute Engine c2-standard-16` 유료 종량 과금)는 **클라우드 비용 부담(`$0.00/월` 상시 무과금 유지)으로 중단·미실행**되었으므로, 아래 6개 축의 모든 성능·동등성·비용 가설은 **100% 미검증 상태**입니다. 현 코드의 실제 검증 범위와 구현 간극은 [`docs/reports/VERIFICATION_REPORT.md`](../reports/VERIFICATION_REPORT.md)를 정본으로 삼습니다.

## 1. 왜 필요한가 (`Why`)
기존 `Java Persistence API (자바 영속성 응용 프로그래밍 인터페이스) 우선` 대 `데이터베이스 스키마 우선` 이분법은 연산 배치, 데이터 접근 추상화, 물리 파티셔닝, 커버링 인덱스, 복식부기 무결성 강제, 행 수준 보안, 대량 쓰기 프로토콜, 계측 오버헤드, 고정 실행 순서, 버스트형 공유 `Cloud SQL db-f1-micro` 잡음이라는 10개 이상의 독립 메커니즘을 한 바구니에 섞어 버린 과학적 결함(교란 묶음)을 갖고 있었다.

24개 전문 에이전트의 4라운드 적대적 재검증 루프를 거쳐 이 거짓 이분법을 영구 폐기하고, 실무 금융 정산 백엔드 의사결정에 직접 대응하는 **6개의 직교 단일 변인·`2×2` 요인 실험 설계(`EXP-01`~`EXP-06`)**로 문제를 재정의한다.

## 2. 어떻게 동작하는가 (`How` — 목표 설계 대 현재 구현 경계)
- **목표 실행기 구조**: `backend/common-contract` (순수 Java 25 도메인·Zipf 생성기·8종 동등성 계약) + `backend/benchmark-runner` (목표 설계상 `plain-jdbc` 경량 프로필 및 `spring-jpa` 프로필 단일 실행 아카이브). *주의: 현재 구현에는 `spring-jpa` 기반 0계층 통합 테스트만 존재하며, `BenchmarkRunnerApplication` 명령줄 디스패처·`.jsonl` 출력·`plain-jdbc` 프로필 및 `scripts/run_tier1_campaign.py` 오케스트레이터 루프는 미구현 상태다.*
- **6개 직교 축 (개념 설계)**:
  - `EXP-01`: 4자 정산 대사 연산 배치 (`T1` DB 단일 패스 공통 테이블 식 푸시다운 vs `T2` 앱 해시 조인 vs `T3` 1커넥션 8-포털 V3 스트리밍 병합 조인)
  - `EXP-02`: 통제된 연산 배치 하 데이터 접근 추상화 (`계층 A`: `A1` 전체 읽기 엔티티 → `A2` 좁은 커버링 엔티티 → `A3` `Spring Data JPQL record` DTO 스트림 → `A4` `Spring JdbcClient`; `계층 B`: `B1` `Hibernate 7` 명시적 `addScalar` 네이티브 DTO vs `B2` 동일 `.sql` `JdbcClient`)
  - `EXP-03`: 대량 정산 원장·주문 적재 쓰기 프로토콜 (`T1` 언래핑 `Session.persist` 1,024청크 · `T2` `inStatelessTransaction(insertMultiple)` · `T3` `JDBC` 배치[+ `reWriteBatchedInserts=false` 절제] · `T4` `UNNEST` · `T5a` `CopyManager CSV` + 8바이트 `BIGINT` 기본 키 절제)
  - `EXP-04`: 24개월 다년 이력 `2×2` 요인 실험 (`요인 A` 평면 vs 월별 `RANGE` 파티셔닝 `m01..m26` × `요인 B` 기본 B-트리 vs 커버링 `INCLUDE` 인덱스; `W1` 30일 마감·`W2` 비프루닝 조회·`W3` 비단조 `UUIDv4` 적재·`W4` `DETACH CONCURRENTLY + DROP` 만료)
  - `EXP-05`: 복식부기 원장 무결성 강제 경계 (`T1` 행 `CHECK`+앱 검증 · `T2` 행 수준 지연 제약 트리거 · `T3` 6개 단일 이벤트 문장 전이 테이블 트리거 · `T4` 직접 데이터 조작 회수 + `SECURITY DEFINER` 원자적 포스팅 함수 + 7종 적대적 우회 공격)
  - `EXP-06`: 다중 테넌트 `FORCE ROW LEVEL SECURITY (강제 행 수준 보안)` 격리 및 비용 (비소유자 `NOBYPASSRLS` `was_batch_app` 하 `T1` `WHERE` 단독 · `T2` 폐쇄 실패 `InitPlan` 강제 행 수준 보안 + `WHERE` 심층 방어 · `T3` 정책 단독 · `T4` 개방 실패 `IS NULL OR` 반패턴 + 1회 왕복 래퍼 + 풀 오염 `ROLLBACK -> RESET -> COMMIT` 방어)
- **2계층 실행 모델 및 비용 경계**:
  - `0계층 (로컬/CI 스모크, $0)`: `PostgreSQL 18` 컨테이너 대상 소규모 기능·동등성·우회 차단 스모크 검증(실제 실행 완료, 단 `EXP-06`은 단일 테이블 부분 스모크).
  - `1계층 (권위 있는 성능 벤치마크 — 유료 종량 과금으로 중단됨)`: 영구 제어면은 상시 컴퓨트·데이터베이스 없이 유지하고 필요 시 임시 `Google Compute Engine c2-standard-16` (`2 × 375 GiB` 로컬 고속 저장소, 추정 시간당 `~$0.95` · 캠페인당 `~$2.50` 종량 과금)을 기동하는 설계였으나, **클라우드 비용 부담으로 1계층 실행을 공식 중단하여 단 1회도 기동하지 않았다.**

## 3. 무엇으로 확인하는가 (`Verify` — 실측 완료 대 미검증 분리)
- **실제 확인 완료 (`0계층` 및 합성 단위 테스트)**:
  - `backend`: `PostgreSQL 18` `Testcontainers` 소규모 통합 스모크 및 `ArchUnit` `11/11` 통과(`2026-12-19`, 커밋 `1443ed2`) + `SQLFluff` 0위반 + `Gitleaks`/`Trivy` 0건 + 정적 `check_cost_guardrails.py` 통과.
  - `analysis/analyze_experiment.py`: 비모수 추론 라이브러리(윌리엄스 방격, 이원 분산 분석 파일럿 게이트, 전수 `2^12 = 4,096` 부호 반전 순열, 양측 단측 동등성 검정, 단계적 홀름-본페로니)의 **인공 합성 입력 대상 단위 테스트 `7/7` 통과**.
- **미검증 (`1계층` 실측 중단 및 구현 간극)**:
  - 실제 벤치마크 원시 데이터(`.jsonl`)에 대한 윌리엄스 `F=12` 실행, 파일럿 잔차 게이트, 순열 유의확률, 양측 단측 동등성 검정, 다중 비교 보정은 **단 1회도 수행되지 않았다(전면 미검증)**.
  - 축별 구현 교란·누락 및 하네스 미구현 목록은 [`docs/reports/VERIFICATION_REPORT.md`](../reports/VERIFICATION_REPORT.md)에 전량 공개한다.

## 4. 어디까지이고 대가·한계는 무엇인가 (`Limit`)
- **경험적 정량 결과 부재**: 본 저장소는 비용 중단으로 `1계층` 성능 데이터를 산출하지 않았으므로, 향후 `1계층` 재개 및 선결 과제 해결 전까지는 어떠한 정량 성능 결론도 주장하지 않는다.
- **온라인 거래 처리 범위 제외**: `Hibernate 7` / `Spring Data Java Persistence API`의 본래 채택 강점인 복잡한 온라인 거래 처리 부분 엔티티 변경 감지, `@Version` 낙관적 잠금, 참조 데이터 2차 캐시, 정적 메타모델 타입 안전성은 의도적으로 설계 범위에서 제외한다.
- **향후 재개 조건**: 1계층 실험을 재개하더라도 결과는 객체-관계 매핑 전면 배제가 아니라 하이브리드 영속성 아키텍처 전환 경계선 참고 근거로만 해석해야 하며, [`docs/operations/CICD_AND_EXPERIMENT_GUIDE.md`](../operations/CICD_AND_EXPERIMENT_GUIDE.md) 4절의 10대 선결 과제를 먼저 해결해야 한다.
