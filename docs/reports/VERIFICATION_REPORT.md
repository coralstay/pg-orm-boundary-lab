---
title: verification-report
description: 'PostgreSQL 18 · Hibernate 7 6축 영속성 경계 실험(V5) 클라우드 비용 중단 고지 및 9개 에이전트 포렌식 설계·코드·테스트 무결성 검증 리포트'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-19'
updated_date: '2026-12-19'
---

# 실험 중단 및 설계·코드·테스트 무결성 검증 리포트 (`V5`)

> **[공식 실험 중단 및 클라우드 비용 고지 — `STOPPED DUE TO CLOUD COST · ARCHIVED`]**
> 본 저장소의 1계층 전용 리눅스 클라우드 성능 벤치마크(`Google Compute Engine c2-standard-16`, 로컬 고속 저장소 `2 × 375 GiB`, 유료 종량 과금 및 상시 데이터베이스 비용)는 **클라우드 비용 부담으로 중단하고 본 실험을 공식 종료(`$0.00/월` 상시 과금 유지 · 아카이브 공개)**했습니다.
> 따라서 **`EXP-01`~`EXP-06`의 모든 성능·지연·처리량·메모리·선행 쓰기 로그·통계 추론 가설은 100% 미검증 상태**입니다.
> 아울러 과학적 정직성을 위해, **비용 중단만이 유일한 차단 사유가 아님**을 함께 명시합니다. 9개 독립 에이전트 포렌식 코드 감사 결과, 현 시점 코드에는 1계층 실행 오케스트레이터·명령줄 인터페이스 미구현, 임시 가상 머신 기동 버그, 일부 축의 가설 미비 및 구현 교란이 남아 있어 예산을 즉시 투입하더라도 확증 실험을 바로 실행할 수 없는 상태입니다.

- **감사 대상 저장소**: `coralstay/pg-orm-boundary-lab` (`Apache-2.0`, 공개 아카이브)
- **실측 테스트 기준 커밋 (`HEAD`)**: `1443ed2` (`feat(v5): rebuild as 6-axis controlled PostgreSQL 18 & ORM persistence boundary lab (#1)`)
- **실측 테스트 실행 시각**: `2026-12-19T01:41:15+09:00` (`Gradle --rerun-tasks` 클린 재실행 + 파이썬 단위 테스트 + `SQLFluff` + `gcloud` 라이브 점검)
- **감사 방법**: 6개 축별 독립 포렌식 감사 에이전트 + 통계·하네스 감사 에이전트 + 문서·비용 정직성 감사 에이전트 + 최종 종합 심판 에이전트(총 9개 에이전트 교차 대조)
- **종합 무결성 판정**: **`부분 구현 · 0계층 기능 스모크 및 독립 통계 라이브러리 단위 검증만 통과 · 1계층 성능 가설 0% 미검증 · 확증 실험 투입 불가(중단 아카이브)`**

---

## 1. 핵심 1장 요약: 이 실험은 적절한가? (목적 · 가설 · 방법 · 테스트 일치 여부)

| 평가 항목 | 판정 | 사실 근거 |
| :--- | :---: | :--- |
| **실험 목적의 타당성** | **타당 (`6/6` 축)** | 기존 `Java Persistence API (자바 영속성 응용 프로그래밍 인터페이스) 우선 대 데이터베이스 스키마 우선` 비교에 섞여 있던 10중 교란 변수(연산 배치, 추상화 계층, 물리 파티셔닝, 커버링 인덱스, 무결성 트리거, 행 수준 보안, 대량 쓰기 프로토콜, 계측 오버헤드, 실행 순서 편향, 공유 버스트 잡음)를 6개 단일 독립 변인 축으로 해체한 문제 정의 자체는 과학적·실무적으로 타당함. |
| **가설의 유무 (`H0` / `H1`)** | **불완전 (`3/6` 부분 존재, `3/6` 미비)** | `EXP-02`·`EXP-04`·`EXP-06`에는 요약 수준의 방향성·동등성 기준(`±8%` 양측 단측 동등성 검정, `+15%` 비열등성 등)이 있으나 처리군 쌍별 공식 귀무가설(`H0`)·대립가설(`H1`) 수식이 불완전함. `EXP-01`·`EXP-03`·`EXP-05`(성능 측면)는 개방형 질문만 있으며 정량 귀무·대립가설과 판정 마진이 부재함. |
| **실험 설계·방법의 적절성** | **개념 타당 / 시스템 전체 미충족** | V5 개념 설계의 반-허수아비·대칭 계측 방향은 적절하나, 현 명세+코드 전체를 하나의 확증 실험으로 볼 때는 **적합하지 않음**: ① `EXP-02` 처리군 수(`k=7`, 홀수 윌리엄스 단위 14)가 공통 `F=12` 블록 규칙과 수학적으로 충돌(`ValueError`), ② `EXP-01`·`EXP-02`·`EXP-03`·`EXP-06` 자바 서비스에 측정 교란·스텁 결함 존재, ③ 1계층 실행 오케스트레이터·명령줄 디스패처 미구현. |
| **0계층 로컬 테스트 일치 여부** | **부분 통과 (`5/6` 스모크 통과, `1/6` 미달)** | `PostgreSQL 18` `Testcontainers` 클린 재실행에서 `11/11` 테스트 통과(`53초`), 통계 엔진 합성 단위 테스트 `7/7`, 가드 단위 테스트 `6/6`, `SQLFluff` 0위반, `Gitleaks`/`Trivy` 0건. 단 소규모 스모크(120~400건)이며 `EXP-06`은 4자 대사 대신 단일 테이블 스텁을 실행해 0계층 완전 검증에도 미달함. |
| **1계층 클라우드 성능 가설 검증** | **전면 미검증 (`0/6`, 비용 중단)** | 클라우드 비용 중단(`$0.00/월` 정책)으로 1계층 전용 리눅스 벤치마크가 단 1회도 실행되지 않았으며, 원시 줄 단위 제이슨(`.jsonl`) 성능 데이터·실측 유의확률·동등성 판정 결과는 **0건**임. |

---

## 2. 6개 축별 실험 목적 · 가설 · 방법 · 테스트 일치 · 핵심 간극 총괄표

| 축 | 실험 목적 | 가설 유무 (`H0` / `H1`) | 설계·방법 적절성 (개념 vs 코드) | 실제 테스트 검증 (`0계층` vs `1계층`) | 확인된 주요 코드-설계 간극 (Gap) |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`EXP-01`**<br>연산 배치 | 4자 정산 대사 연산 위치(`T1` 데이터베이스 단일 패스 vs `T2` 앱 해시 조인 vs `T3` 1커넥션 8포털 스트리밍 병합) 단일 변인 분리 **(타당)** | **미비** — 개방형 질문만 존재, 공식 귀무·대립가설 및 1차 확증 지표·판정 마진 부재 | **코드 교란으로 미충족** — `T1`(`NamedParameterJdbcTemplate`, `fetchSize=0` 미강제) 대 `T2`/`T3`(원시 `PreparedStatement`) 접근 비대칭; `T2` 여분 컬럼 투영 및 불필요 `ORDER BY` 강제 | **`0계층` 스모크 통과** (`N=400`, `T=8` 8종 불일치 1원·1건 일치, `LZ4` 압축 확인)<br>**`1계층` 0% 미검증 (비용 중단)** | `Spring JdbcClient` 미사용; `EXPLAIN`을 5테이블 중 `delivery_orders` 1개(`T3`)만 검사(`pg_settlements` 3매개변수 불가); `c=4`·`d=25%`·`work_mem=1MB`·`parallel=2`·종단 간 결과 영속화 미구현; `N=400 < 2000`이라 다중 청크 포털 미실증; `T3` 전체 힙은 `O(1)` 아닌 `O(K)`. |
| **`EXP-02`**<br>데이터 접근 추상화 | 연산 배치를 계층 A(`A0~A4`)·계층 B(`B1~B2`)로 고정해 `Hibernate 7` 대 `JdbcClient` 순수 추상화 비용 분리 **(타당)** | **요약 수준 존재** — `±8%` 양측 단측 동등성 검정·`+15%` 비열등성 기준 명시, 쌍별 공식 수식 미비 | **코드 교란·블록 충돌로 미충족** — `A1~A3`(`fetchSize=2000` 서버 커서) 대 `A4`(공유 `JdbcClient` 기본 `fetchSize=0` `.list()` 일괄 조회) 와이어 프로토콜 비대칭; `k=7` 대 `F=12` 윌리엄스 블록 `ValueError` 충돌 | **`0계층` 스모크 통과** (`N=400`, `T=8` 7개 처리군 전원 `EXP-01 T1`과 1원·1건 일치)<br>**`1계층` 0% 미검증 (비용 중단)** | `A4` 와이어 비대칭 교란; `EXP-02` 7개 처리군의 `PostgreSQL` 실행 계획(`EXPLAIN`) 동등성 검증 전무; `B1` `QueryInterpretationCache` 100% 적중률 미검증; `A1`/`A2` `FlushMode.MANUAL`·분리 실동작 미검증; `A4` `rs.getDate().toLocalDate()` 행별 임시 객체 할당 비대칭. |
| **`EXP-03`**<br>대량 적재 쓰기 프로토콜 | 중립 입력·동기 커밋 하에서 대량 쓰기 6종(`T1~T5a`, `T3-NO-REWRITE`) 및 8바이트 `BIGINT` 기본 키 절제 비용 분리 **(타당)** | **미비** — 개방형 질문만 존재, 방향성·정량 귀무·대립가설 및 효과 크기 임계치 부재 | **설계 타당 · 구현 교란 존재** — `T5a` 전체 `StringBuilder` 힙 버퍼링, `T2` 전체 `.toList()` 선물질화, `T3-NO-REWRITE` 메서드 내부 콜드 커넥션 생성 교란 | **`0계층` 스모크 통과** (`N=300` 6종 커밋·행 수/주문총액 일치, `BIGINT` 2회 600건 무예외)<br>**`1계층` 0% 미검증 (비용 중단)** | `T5a` 청크 스트리밍 미구현(단일 `StringBuilder` + `ordersToCsv`만 이스케이프); `N=300 < 1,024` 및 600건 `< 1,024`라 다중 청크·시퀀스 2회차 경계 미도달(`application.yaml:46`에 `preferred: pooled-lo` 전역 설정은 있으나 런타임 재할당 미실증); `pg_stat_statements` 128행 재작성 대칭성·`T4-8192`·`T5b`·나머지 4테이블 금액 체크섬·DB 측 `BIGINT` 행 수 미검증. |
| **`EXP-04`**<br>다년 물리 저장소 × 인덱스 (`2×2`) | 평면(`A0`) 대 월별 범위 파티셔닝(`A1`) × 기본 B-트리(`B0`) 대 커버링 `INCLUDE`(`B1`) 교차점 분리 **(타당)** | **방향성 축 존재** — `W1-COLD`(인덱스)·`W3`/`W4`(파티셔닝)·`S1`/`W2`(파티셔닝 비용) 축 및 순열 검정 명시, 공식 수식·마진 미비 | **설계 타당 · 구현 계측 결함** — 6개월·120행 스모크 축소, `W2` 캐시 통제·`plan_cache_mode` 세션 원복·`prepareThreshold=1` 누락, `bulkCopyDataset()` `StringBuilder` 힙 버퍼링 | **`0계층` 스모크 통과** (6개월·120행 4셀 `W1~W4`, `23514` 없는 `DETACH CONCURRENTLY` 통과)<br>**`1계층` 0% 미검증 (비용 중단)** | `24+2개월` `4.0~5.5 GiB` 코퍼스(`S3`)·`512 MiB` 상한·`XFS reflink`·`vmtouch`/`cgroup io.stat` 콜드 게이트 미구현; `N=120`에서는 오히려 파티션 삭제(`~137 KiB`)가 평면 삭제(`~47 KiB`)보다 선행 쓰기 로그 약 2.9배 더 배출(절감 미검증); `EXPLAIN`·`W3 m06` 행 실존·`W4` 나머지 4테이블 만료 미검증. |
| **`EXP-05`**<br>복식부기 무결성 강제 경계 | 3역할 격리 하에 무결성 강제 4종(`T1` 앱·`T2` 행 지연 트리거·`T3` 6개 문장 전이 트리거·`T4` `SECURITY DEFINER` 함수)의 우회 차단율과 비용 분리 **(타당)** | **보안 대비만 존재 · 성능 가설 미비** — 7종 우회 차단율(`0%` vs `100%`) 명시, 커밋 지연·내부 메모리 귀무·대립가설 및 선형 대비 수식 부재 | **설계 타당 · 구현 대조군 누락** — `T0-NO-DB-CHECK`·`T1` 자바 도메인 검증·공격 7번 음성 대조군(결함 트리거)·예열 절차 미구현; `T3` 5초 래치 타임아웃 충돌 | **`0계층` 스모크 통과** (`T1~T4` 정상 적재 및 7종 직접 우회 공격에서 `T1 0/7` vs `T2~T4 7/7` 차단 실측)<br>**`1계층` 0% 미검증 (비용 중단)** | `T0-NO-DB-CHECK`·`T1` 앱 검증·결함 트리거 음성 대조군·`pg_log_backend_memory_contexts`(`10k`/`50k`)·`B=10 auto_explain`·V5 예열 절차 미구현; `expectFailure`가 구체적 `SQLSTATE`(`P0001` vs `42501`) 및 롤백 후 잔여 행 미검증; `T4` 함수 자체 적대적 입력 미검증; 전표당 2라인 `ORIGINAL`만 하드코딩. |
| **`EXP-06`**<br>다중 테넌트 강제 행 수준 보안 | 비소유자 `NOBYPASSRLS` 하에 `WHERE` 단독(`T1`) 대 강제 행 수준 보안(`T2`·`T3`·`T4`)의 유출 차단, `±8%` 지연 동등성, `2.0ms` 지연, 풀 리셋 분리 **(타당)** | **요약 수준 존재** — `T2`/`T3` 대 `T1` `±8%` 양측 단측 동등성 검정·유출 0건·`2.0ms` 민감도 명시, 쌍별 공식 수식·`2.0ms` 통과 임계치 부재 | **설계 타당 · 구현 심각 괴리** — 1회 왕복 래퍼가 4자 대사 아닌 단일 테이블 `delivery_orders COUNT/SUM` 스텁; `reconcile_4way_policy_only.sql` 미실행; `SQLException` 0건 묵살 위험 | **`0계층` 완전 검증 미달** (부분 단일 테이블 스모크·`autoCommit=false` 수동 롤백 리셋만 통과)<br>**`1계층` 0% 미검증 (비용 중단)** | 4자 대사 통합 및 2회 왕복 대조군 부재; `reconcile_4way_policy_only.sql` 미실행(`String.length()`만 반환); 5번째 유출 시나리오·`UPDATE`/`DELETE`·나머지 3테이블 격리 누락; `was_bench_observer`·소유자 강제 적용·`pg_auth_members` 간접 상속 미검증; 실제 `HikariCP`·중단 트랜잭션(`SQLSTATE 25P02`) 복구·`EXPLAIN` 미검증. |

---

## 3. 실제 실행으로 검증된 원시 테스트 증거 (`2026-12-19`, 커밋 `1443ed2`)

아래 항목만 **실제 실행·통과가 확인된 사실**입니다. (모든 항목은 소규모 0계층 기능·계약·보안·정적 검증이며, 1계층 성능 수치가 아닙니다.)

| 검증 항목 | 판정 | 실행 도구 · 범위 | 실측 결과 | 성격 (명시적 경계) |
| :--- | :---: | :--- | :--- | :--- |
| **공통 계약 단위 테스트** | `PASS` | `Gradle :common-contract:test` (`CommonContractTest`) | `4/4` 통과 (`0.207s`) — 부호 없는 `UUIDv7` 바이트 정렬 비교기, `MoneyKrw` 오버플로 차단, `Zipf` 생성기, 풀별 자바 가상 머신 메모리 피크 | 0계층 순수 단위 검증 |
| **아키텍처 경계 강제** | `PASS` | `ArchUnit 1.5.1` (`ArchitectureBoundaryTest`) | `1/1` 통과 (`2.060s`) — `common-contract`의 `Spring`/`Hibernate`/`Jakarta` 프레임워크 무의존성 | 정적 바이트코드 경계 검증 |
| **`EXP-01` · `EXP-02` 통합 스모크** | `PASS` | `Testcontainers` `PostgreSQL 18` (`Exp01AndExp02IntegrationTest`) | `2/2` 통과 (`19.180s`, 개별 `1.007s` · `1.222s`) — `LZ4` 선행 쓰기 로그 압축, `N=400`/`T=8` 8종 불일치 동등성, 7개 처리군 동등성 | 0계층 소규모 기능 스모크 |
| **`EXP-03` · `EXP-05` 통합 스모크** | `PASS` | `Testcontainers` `PostgreSQL 18` (`Exp03AndExp05IntegrationTest`) | `2/2` 통과 (`8.329s`, 개별 `2.197s` · `6.121s`) — 6종 대량 쓰기·`BIGINT` 2회 커밋, 7종 직접 우회 공격 `T1 0/7` vs `T2~T4 7/7` 차단 | 0계층 소규모 기능·우회 스모크 |
| **`EXP-04` · `EXP-06` 통합 스모크** | `PASS` | `Testcontainers` `PostgreSQL 18` (`Exp04AndExp06IntegrationTest`) | `2/2` 통과 (`6.289s`, 개별 `4.396s` · `1.811s`) — 6개월 120행 4셀 `W1~W4` 및 `DETACH CONCURRENTLY`, 단일 테이블 강제 행 수준 보안 및 수동 롤백 풀 리셋 | 0계층 소규모 기능 스모크 (`EXP-06`은 부분 스모크) |
| **통계 추론 엔진 알고리즘 검증** | `PASS` | `python3 -m unittest` (`analysis/test_analyze_experiment.py`) | `7/7` 통과 (`0.028s`) — `k in {2,3,4,6}` 윌리엄스 방격, 이원 분산 분석 파일럿 게이트, 전수 `2^12=4,096` 순열·양측 단측 동등성 검정, 홀름-본페로니·벤자미니-호흐베르그, `2×2` 로그 대비, 합성 `.jsonl` 쌍별 분석 | **인공 합성 데이터 대상 알고리즘 단위 검증 한정 (실측 데이터 0건)** |
| **파이프라인 · 가드 계약 테스트** | `PASS` | `python3 -m unittest` (`scripts/test_pipeline_and_guards.py`) | `6/6` 통과 (`0.002s`) — 비용 가드, 임시 가상 머신 명령 구성, 가상 이더넷 명령·파서 헬퍼, 모델 C 푸시 잠금, 워크플로 계약 | 정적·모의 문자열/파서 계약 검증 (실제 클라우드·리눅스 실행 아님) |
| **원시 SQL 린트 · 정적 비용 가드** | `PASS` | `sqlfluff 4.3.0`, `infra/terraform/check_cost_guardrails.py` | 8개 `.sql` 파일 위반 `0건`, 정적 비용 가드레일 통과 | 정적 검사 (`terraform validate`/`plan` 미실행) |
| **원격 지속적 통합 · 보안 게이트** | `PASS` | `GitHub Actions` (`ci.yml`, `security.yml`, 풀 리퀘스트 `#1`~`#8`, 최신 `8dedd42`) | `4/4` 잡 연속 통과 — `Gitleaks` 비밀 유출 `0건`, `Trivy` 테라폼 설정 오류 `0건`, `Trivy` 컨테이너 `HIGH`/`CRITICAL` 취약점 `0건` (`org.postgresql:postgresql:42.7.15` · `junit 6.1.3` · `assertj 3.27.7` · `hashicorp/google 8.12.0` · `Ubuntu 24.04` 패치), `CycloneDX` 소프트웨어 자재 명세서 생성 | 원격 CI/공급망 보안 검증 |

---

## 4. 공통 하네스 · 인프라 · 통계 · 비용 코드-설계 결함 전체 목록 (숨김 없음)

1. **`BenchmarkRunnerApplication.java` 명령줄 디스패처 및 `.jsonl` 출력기 미구현 (치명)**:
   - `BenchmarkRunnerApplication.java:20-25`는 빈 `@SpringBootApplication` 껍데기이며, `scripts/run_tier1_campaign.py`가 넘기도록 설계한 `--bench.experiment`, `--bench.treatment`, `--bench.block`, `--bench.phase`, `--bench.out-jsonl` 인자를 해석해 실험을 실행·출력하는 `CommandLineRunner`/`ApplicationRunner`와 `plain-jdbc` 경량 프로필 실행 경로가 전혀 구현되어 있지 않음.
2. **`scripts/run_tier1_campaign.py` 오케스트레이터 핵심 루프 미구현 (치명 — 스텁)**:
   - `main()`은 `campaign_manifest.json` 1개를 쓰고 `./gradlew :benchmark-runner:bootJar --no-daemon`만 호출한 뒤 종료함. `analyze_experiment` 미임포트, 12블록 윌리엄스 루프, 도커·`PostgreSQL 18` 물리 코어 격리, 2패스 대칭 계측, `cgroups v2` `cpu.stat`, `XFS reflink` 스냅샷, `.jsonl` 출력이 모두 미구현이며 내부 핵심 헬퍼 5개는 미호출 불용 코드임. `build_host_veth_netem_commands`도 단방향 필터만 생성함.
3. **`infra/scripts/launch_ephemeral_bench_vm.py` 기동 스크립트 런타임 버그 2건 (치명)**:
   - **마운트 덮어쓰기 데이터 유실**: `/mnt/nvme/results/${RUN_ID}`에 `lscpu.txt`·`uname.txt`를 기록한 뒤 `mount -o noatime /dev/md0 /mnt/nvme`를 실행해 기존 진단 파일을 덮어씀.
   - **패키지 설치 조용한 실패**: `ubuntu-2404-lts-amd64` 기본 저장소에 없는 `openjdk-25-jdk-headless`를 단일 `apt-get install ... || true`에 묶어 `Docker`·`mdadm`·`xfsprogs`·`vmtouch`·자바 런타임 전체 설치가 조용히 실패함. 또한 `main()`은 순차 연쇄 실행 없이 단일 가상 머신 1대만 기동함.
4. **`analysis/analyze_experiment.py` 명령줄 연동 미비 및 `k=7` 충돌 (높음)**:
   - 명령줄 인터페이스 `main()`은 `williams`·`paired` 2종만 연결되어 있고 파일럿 게이트·양측 단측 동등성 검정·홀름-본페로니·벤자미니-호흐베르그·`2×2` 대비·선형 대비 자동 보고서 파이프라인은 미배선임.
   - `EXP-02` 7개 처리군(`k=7`, 홀수 윌리엄스 단위 14)은 기본 `target_blocks=12`와 나누어떨어지지 않아 `ValueError`가 발생함. `analyze_jsonl_paired()`는 동일 `(block, treatment)` 중복 행을 오류 없이 덮어씀.
5. **테라폼 비용 가드·버킷 리전·예산 조건부 생략 결함 (높음)**:
   - `infra/terraform/storage_and_budget.tf`는 서울 리전(`asia-northeast3`) 버킷에 미국 리전 전용 `5 GiB` 상시 무료 등급을 표기하는 모순이 있으며, 버전 관리 활성화 상태에서 비최신 버전 정리 규칙이 누락되었고 `billing_account_id` 공백 시 예산 리소스가 0건 생성됨.
   - `infra/terraform/check_cost_guardrails.py` 금지 목록에 `google_workflows_workflow`, `google_cloud_scheduler_job`, 단독 영구 디스크, 정적 외부 인터넷 프로토콜 주소가 누락됨. (상세 운영 감사: [`docs/ops-reports/OPS_REPORT.md`](../ops-reports/OPS_REPORT.md))

---

## 5. 결론 및 아카이브 지위

- **종료 선언**: 본 실험은 **클라우드 비용 부담(`$0.00/월` 상시 무과금 유지)**으로 1계층 실측을 중단하고 종료합니다.
- **저장소의 정직한 공개 지위**: *"6대 영속성 경계 문제 정의(`ADR-0001`), 0계층 `PostgreSQL 18` 기능·동등성·우회 차단 프로토타입(`EXP-01~05` 스모크 통과, `EXP-06` 부분 스모크), 그리고 독립형 파이썬 비모수 통계 라이브러리(`7/7` 합성 단위 테스트 통과)를 담은 **중단·아카이브 공개 저장소(1계층 성능 결론 0건)**"*로만 해석해야 합니다.
- **연계 문서**:
  - 비용 중단·`$0.00/월` 자원 철거 감사: [`docs/ops-reports/OPS_REPORT.md`](../ops-reports/OPS_REPORT.md)
  - 지속적 통합·보안·푸시 잠금 및 0계층 재현·재개 선결 과제: [`docs/operations/CICD_AND_EXPERIMENT_GUIDE.md`](../operations/CICD_AND_EXPERIMENT_GUIDE.md)
  - 아키텍처 설계 결정 기록: [`docs/adr/0001-six-axis-persistence-boundary-design.md`](../adr/0001-six-axis-persistence-boundary-design.md)
