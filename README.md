---
title: README
description: 'coralstay/pg-orm-boundary-lab — PostgreSQL 18과 Hibernate 7 6대 영속성·데이터베이스 경계 실험(V5) 클라우드 비용 중단·아카이브 공개 저장소'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-18'
updated_date: '2026-12-19'
---

# pg-orm-boundary-lab

`Java 25` + `Spring Boot 4.2` + `Hibernate 7` + `PostgreSQL 18` 환경에서 **데이터베이스와 객체-관계 매핑(Object-Relational Mapping)의 역할 경계를 6개 단일 독립 변인(`EXP-01~EXP-06`)으로 분리 비교하기 위해 설계·구현한 실험 아카이브 저장소**입니다.

[![문서일치](docs/badges/docsync.svg)](docs/docsync/VERIFICATION.md)

<!-- docsync:start id="docsync.summary" -->
> **표준 문서일치 요약 (`docsync v1` · 아카이브 모드)**: 종합 판정 **`PASS`** · 런타임 `Java 25` · 원시 링크·`Makefile` 타깃·포맷 자동 검증 통과 — [표준 실측 메타 리포트](docs/docsync/VERIFICATION.md) · [구 리포트 아카이브(`.legacy`)](docs/.legacy/README.md)
<!-- docsync:end id="docsync.summary" -->

> **[실험 중단 및 아카이브 공개 — `STOPPED DUE TO CLOUD COST`]**
> 본 저장소는 `Java 25` + `Spring Boot 4.2` + `Hibernate 7` + `PostgreSQL 18` 환경에서 영속성·데이터베이스 6대 아키텍처 경계를 단일 독립 변인으로 분리하기 위해 설계·구현한 실험 저장소(`V5`)입니다.
> **1계층 전용 리눅스 클라우드 성능 실측(`Google Compute Engine c2-standard-16` 유료 종량 과금 및 상시 데이터베이스 비용)은 클라우드 비용 부담으로 중단하고 본 실험을 공식 종료(`$0.00/월` 상시 과금 유지)했습니다.**
>
> - **실제 검증된 것**: `0계층` 로컬 `PostgreSQL 18` 소규모 기능·동등성·직접 우회 차단 통합 스모크(`11/11` 통과, 단 `EXP-06`은 단일 테이블 부분 스모크), 인공 합성 입력 기반 파이썬 통계 엔진 단위 검증(`7/7`), 파이프라인·가드 계약 단위 검증(`6/6`), `SQLFluff`·`Gitleaks`·`Trivy` `0건`, 서울 리전 6종 상시 클라우드 자원 `0건`.
> - **미검증·미완성인 것**: **`EXP-01`~`EXP-06`의 모든 성능·지연·처리량·메모리·선행 쓰기 로그·통계 추론 가설은 100% 미검증 상태**입니다. 아울러 9개 에이전트 포렌식 감사 결과 1계층 실행 오케스트레이터(`scripts/run_tier1_campaign.py`)·명령줄 디스패처(`BenchmarkRunnerApplication.java`) 미구현, 임시 가상 머신 기동 버그, 일부 축의 가설 미비 및 구현 교란도 남아 있어 현 코드로는 예산을 투입해도 1계층 확증 실행이 불가합니다.
> - **전체 무결성 감사 상세**: [`docs/reports/VERIFICATION_REPORT.md`](docs/reports/VERIFICATION_REPORT.md)

---

## 1. 실험 요약 및 9개 에이전트 무결성 판정 (`EXP-01` ~ `EXP-06`)

기존의 모호한 이분법(`Java Persistence API 우선 대 데이터베이스 스키마 우선`)에 섞여 있던 10중 교란 변수를 6개 직교 축으로 분리한 문제 정의(`ADR-0001`)의 **목적 자체는 타당(`6/6`)**하지만, **명세+코드 전체를 하나의 확증 실험으로 평가하면 미충족(1계층 성능 0% 미검증 · 비용 중단 아카이브)**입니다.

| 실험 | 독립 변인 (1축 통제) | 가설 유무 (`H0` / `H1`) | `0계층` 로컬 테스트 (`1443ed2`) | `1계층` 성능 실측 | 핵심 코드-설계 간극 (숨김 없이 공개) |
| :--- | :--- | :--- | :--- | :---: | :--- |
| **`EXP-01`** | **4자 정산 대사 연산 배치** (`T1` DB 단일 패스 · `T2` 앱 해시 조인 · `T3` 1커넥션 8포털 스트리밍) | **미비** (개방형 질문만 존재) | 통과 (`N=400`, `T=8` 8종 불일치 1원·1건 일치) | **미검증**<br>(비용 중단) | `Spring JdbcClient` 미사용, `T1`/`T2` 접근·컬럼 비대칭, `EXPLAIN` 1/5 테이블만 확인, `c=4`·`d=25%`·`work_mem=1MB`·`parallel=2`·영속화 분리 미구현 |
| **`EXP-02`** | **통제된 연산 배치 하 데이터 접근 추상화** (`A0~A4` 앱 풀링 · `B1~B2` DB 푸시다운) | **요약 존재** (`±8%` 동등성·`+15%` 비열등성) | 통과 (`N=400`, `T=8` 7개 처리군 출력 일치) | **미검증**<br>(비용 중단) | `A4` `fetchSize=0` `.list()` 와이어 비대칭 교란, `k=7` 대 `F=12` 윌리엄스 블록 충돌(`ValueError`), `EXPLAIN`·`B1` 캐시 적중률 미검증 |
| **`EXP-03`** | **대량 정산 원장·주문 적재 쓰기 프로토콜** (`T1~T5a`, `T3-NO-REWRITE`, `BIGINT` PK 절제) | **미비** (개방형 질문만 존재) | 통과 (`N=300` 6종 커밋·행 수/주문총액 일치) | **미검증**<br>(비용 중단) | `T5a` 단일 `StringBuilder` 힙 버퍼링, `T2` `.toList()` 선물질화, `T3-NO-REWRITE` 콜드 커넥션, `N=300 < 1,024` 다중 청크·재작성 대칭성 미검증 |
| **`EXP-04`** | **다년 이력 물리 저장소 × 인덱스 (`2×2`)** (평면 `A0`/파티션 `A1` × 기본 `B0`/커버링 `B1`) | **방향성 축 존재** (공식 수식·마진 미비) | 통과 (6개월·120행 4셀 `W1~W4`, `DETACH CONCURRENTLY`) | **미검증**<br>(비용 중단) | `24+2개월` `4.0~5.5 GiB` 코퍼스·`XFS reflink`·`vmtouch` 콜드 게이트 미구현, `N=120`에서는 파티션 삭제 WAL이 평면보다 2.9배 커 절감 미실증 |
| **`EXP-05`** | **복식부기 원장 무결성 강제 경계** (`T1` 앱 · `T2` 행 지연 트리거 · `T3` 문장 트리거 · `T4` 함수) | **보안 대비만 존재** (성능 가설 미비) | 통과 (7종 직접 우회 공격 `T1 0/7` vs `T2~T4 7/7` 차단) | **미검증**<br>(비용 중단) | `T0-NO-DB-CHECK`·`T1` 자바 검증·결함 트리거 음성 대조군·`pg_log_backend_memory_contexts`·`B=10 auto_explain` 미구현, `T3` 5초 래치 타임아웃 |
| **`EXP-06`** | **다중 테넌트 강제 행 수준 보안 (`FORCE RLS`)** (`T1~T4`, 1회 왕복 래퍼, 풀 리셋) | **요약 존재** (`±8%` 동등성·`2.0ms` 민감도) | **부분 스모크만 통과** (`0계층` 완전 검증 미달) | **미검증**<br>(비용 중단) | 1회 왕복 래퍼가 4자 대사 아닌 단일 테이블 `delivery_orders COUNT/SUM` 스텁, `reconcile_4way_policy_only.sql` 미실행, `HikariCP`·`25P02`·2회 왕복 미검증 |

---

## 2. 표준 검증 · 운영 · 파이프라인 문서 지도 (`coralstay` 3대 표준 문서)

형제 저장소(`coralstay/settlebook`, `coralstay/media-orchestrator`)와 동일한 3대 표준 문서 체계를 따릅니다.

| 구분 | 문서 | 내용 |
| :--- | :--- | :--- |
| **1. 검증·무결성 리포트** | **[실험 중단 및 설계·코드·테스트 무결성 검증 리포트 (`VERIFICATION_REPORT.md`)](docs/reports/VERIFICATION_REPORT.md)** | 클라우드 비용 중단 고지, 9개 에이전트 포렌식 감사 종합 판정, 6축 목적·가설·방법·테스트 일치 1장 요약, `1443ed2` 실측 원시 결과 및 전체 코드-설계 간극 목록 |
| **2. 운영·비용 감사 리포트** | **[클라우드 비용 중단·상시 과금 `$0.00/월` 정리 및 운영 감사 리포트 (`OPS_REPORT.md`)](docs/ops-reports/OPS_REPORT.md)** | 기존 상시 자원 철거 내역, `check_deploy_status.py` 서울 리전 6종 `0건` 라이브 스냅샷, 공급망 보안(`Trivy`/`Gitleaks` `0건`), 점검 범위 한계 및 테라폼 잔여 결함 고지 |
| **3. 파이프라인·운영 가이드** | **[지속적 통합·보안 파이프라인·푸시 잠금 및 0계층 실험 검증 운영 가이드 (`CICD_AND_EXPERIMENT_GUIDE.md`)](docs/operations/CICD_AND_EXPERIMENT_GUIDE.md)** | `ci.yml`·`security.yml` 4개 게이트, 모델 C SSH 푸시 잠금(`.githooks`/`.agents`), `0계층` 로컬 재현 절차, 향후 1계층 재개 전 반드시 해결해야 할 10대 선결 과제 |
| **참고 설계 결정** | **[아키텍처 결정 기록 `ADR-0001`](docs/adr/0001-six-axis-persistence-boundary-design.md)** | `JPA-First 대 Schema-First DB` 이분법 폐기 배경, 6축 설계 결정(`Why · How · Verify · Limit`) 및 비용 중단 아카이브 지위 고지 |

---

## 3. 저장소 구조 (현재 구현 지위 명시)

```text
pg-orm-boundary-lab/
├── backend/
│   ├── common-contract/        # 순수 Java 25 계약 (MoneyKrw, 부호 없는 UUIDv7, Zipf, 8종 불일치, 풀별 메모리 수집기)
│   └── benchmark-runner/       # 0계층 EXP-01~06 서비스·테스트 구현 (주의: BenchmarkRunnerApplication CLI 디스패처·.jsonl 출력·plain-jdbc 프로필은 미구현)
├── analysis/
│   ├── analyze_experiment.py   # V5 비모수 통계 라이브러리 (합성 단위 테스트 7/7 통과; CLI는 williams·paired 2종만 배선, k=7 vs F=12 미해결)
│   └── test_analyze_experiment.py
├── infra/
│   ├── terraform/              # 상시 컴퓨트·DB 없는 정적 제어면 선언 (주의: 서울 버킷 무료 등급 오기·조건부 예산 생략 등 잔여 결함은 OPS_REPORT 참조)
│   └── scripts/
│       └── launch_ephemeral_bench_vm.py  # 비용 중단으로 미실행 유료 임시 VM 실행기 (주의: 마운트 덮어쓰기·Ubuntu 24.04 OpenJDK 25 설치 버그 잔존)
├── scripts/
│   ├── run_tier1_campaign.py   # 1계층 캠페인 스텁 (주의: manifest+bootJar만 실행, F=12 루프·격리·계측 미구현; 내부 파서 헬퍼 5개 단위 검증만 완료)
│   ├── check_deploy_status.py  # GCP 서울 리전 6종 상시 자원 라이브 조회 스크립트
│   └── test_pipeline_and_guards.py
└── docs/
    ├── reports/VERIFICATION_REPORT.md             # [표준 문서 1] 실험 중단 및 설계·코드·테스트 무결성 검증 리포트
    ├── ops-reports/OPS_REPORT.md                  # [표준 문서 2] 클라우드 비용 중단·상시 과금 $0.00/월 운영 감사 리포트
    ├── operations/CICD_AND_EXPERIMENT_GUIDE.md    # [표준 문서 3] CI·보안·푸시 잠금 및 0계층 검증 운영 가이드
    └── adr/0001-six-axis-persistence-boundary-design.md
```

---

## 4. `0계층` 로컬 스모크 실행 (`$0`, 성능 측정 용도 아님)

```bash
# 1) SQLFluff + 통계 엔진 단위 테스트(7건) + 파이프라인 가드 테스트(6건) + 정적 비용 가드 + PostgreSQL 18 0계층 스모크(11건)
make check

# 2) V5 통계 라이브러리 윌리엄스 균형 블록 생성 예시 (계획·단위 검증용)
python3 analysis/analyze_experiment.py williams --treatments T1,T2,T3 --blocks 12

# 3) 구글 클라우드 플랫폼 서울 리전 6종 상시 자원 0건 라이브 조회 (gcloud 인증 필요)
make deploy-status
```

> **유료 클라우드 실행 주의**: `infra/scripts/launch_ephemeral_bench_vm.py`는 실제 실행 시 구글 컴퓨트 엔진 `c2-standard-16` 종량 과금(추정 시간당 `~$0.95`)이 발생하며, 현재 실험이 **비용 부담으로 중단**되었고 기동 스크립트·오케스트레이터 결함도 미해결 상태이므로 실행하지 마십시오.

---

## 5. 명시적 적용 경계 (`Limit`)

- **경험적 성능 결론 0건**: 본 저장소는 `0계층` 로컬 스모크(`DEV_SMOKE_ONLY`)와 독립형 통계 알고리즘 단위 검증까지만 실행되었으며, **클라우드 비용 중단 및 1계층 하네스 미완성으로 인해 어떤 지연·처리량·메모리·비용 우열 결론도 산출하지 않았습니다.**
- **온라인 거래 처리(`Online Transaction Processing`) 범위 제외**: `Hibernate 7` / `Spring Data Java Persistence API`의 핵심 강점인 자동 변경 감지, `@Version` 낙관적 잠금, 참조 데이터 2차 캐시, 정적 메타모델 타입 안전성은 본 설계 범위 밖입니다.
