---
title: cicd-and-experiment-guide
description: 'coralstay/pg-orm-boundary-lab 지속적 통합·보안 파이프라인, 모델 C SSH 푸시 잠금, 0계층 로컬 검증 절차 및 1계층 재개 시 선결 과제 운영 가이드'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-19'
updated_date: '2026-12-19'
---

# 지속적 통합·보안 파이프라인·푸시 잠금 및 0계층 실험 검증 운영 가이드 (`coralstay/pg-orm-boundary-lab`)

이 문서는 공개 아카이브 저장소 `coralstay/pg-orm-boundary-lab`에 실제로 구성된 `GitHub Actions` 지속적 통합(`Continuous Integration`)·보안 게이트, 로컬 푸시 잠금(`Model C`), `0계층` 로컬 검증 재현 절차, 그리고 향후 비용 예산을 확보해 `1계층` 실험을 재개하려는 경우 반드시 먼저 해결해야 할 선결 과제를 정리합니다.

> **참고 (자동 배포 · 주간 스케줄 비활성화)**: 본 저장소는 클라우드 비용 부담으로 1계층 성능 실험을 공식 중단한 아카이브 공개 저장소이므로, 클라우드 자동 배포 워크플로와 주간 `GitHub Copilot` 자동 리뷰 스케줄은 구성하지 않았습니다.

---

## 1. 브랜치 전략 및 모델 C (`Model C`) 푸시 잠금

이 저장소는 형제 저장소(`coralstay/settlebook`, `coralstay/media-orchestrator`)와 동일한 **확장형 트렁크 기반 개발 (`Scaled Trunk-Based Development`)**과 **모델 C 공개 저장소 푸시 잠금**을 적용합니다.

| 통제 계층 | 적용 메커니즘 | 차단·강제 항목 |
| :--- | :--- | :--- |
| **1계층: 코딩 에이전트 사전 가드** | [`.agents/hooks.json`](../../.agents/hooks.json) · [`scripts/guard_source_header_edit.py`](../../scripts/guard_source_header_edit.py) | 헤더 삭제, `git commit --no-verify`, `git push --no-verify`, `HTTPS` 원격 푸시, `main` 직접 푸시 사전 차단 |
| **2계층: 커밋 직전 로컬 훅** | [`.githooks/pre-commit`](../../.githooks/pre-commit) (`make hooks`로 활성화) | `source-header fix/lint --staged --strict` 및 스테이지된 `.sql` 파일 `SQLFluff` 린트 실패 시 커밋 차단 |
| **3계층: 푸시 직전 로컬 훅 + SSH 승인** | [`.githooks/pre-push`](../../.githooks/pre-push) + `enclave-ssh-queue` | `HTTPS` 푸시 차단(SSH 원격 전용으로 사용자 클릭 승인 강제), `refs/heads/main` 직접 푸시 차단, 금지 확장자(`.bak`, `.pem`, `.key`, `.tfvars`, `.tfstate`, `.pdf` 등) 차단, 발신 커밋 `Gitleaks` 비밀 스캔 |
| **4계층: 원격 병합 및 서명 규칙** | `GitHub` 브랜치 보호 + `Squash and merge` | 단기 브랜치(`feat/*`, `docs/*`) → 풀 리퀘스트 → `ci.yml`·`security.yml` 4개 잡 통과 후 스쿼시 병합, 모든 커밋 SSH 서명 필수 |

---

## 2. 실제 동작 중인 `GitHub Actions` 파이프라인

```text
단기 브랜치 푸시 / 풀 리퀘스트 / main 병합
 ├── .github/workflows/ci.yml
 │    ├── 1) SQLFluff Raw SQL Lint & Pipeline Guards
 │    │      (sqlfluff 4.3.0 · check_cost_guardrails.py · analysis 단위 7건 · scripts 계약 6건)
 │    └── 2) Backend (Java 25, Spring Batch 6.1, Raw SQL EXPLAIN, ArchUnit, JaCoCo)
 │           (./gradlew check bootJar — PostgreSQL 18 Testcontainers 0계층 11건 · JUnit/JaCoCo 업로드)
 └── .github/workflows/security.yml (풀 리퀘스트 · main · 매일 03:00 KST)
      ├── 3) Gitleaks Secret Scan & Trivy IaC Gate
      │      (전체 이력 Gitleaks 비밀 스캔 · infra/terraform Trivy HIGH/CRITICAL 차단)
      └── 4) Container CVE Gate & CycloneDX SBOM
             (benchmark-runner 이미지 빌드 · Trivy HIGH/CRITICAL 차단 · CycloneDX SBOM 업로드)
```

| 워크플로 파일 | 트리거 | 주요 검증 내용 | 보안 고정 방식 |
| :--- | :--- | :--- | :--- |
| [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) | `pull_request (main)`, `push (main)`, `workflow_dispatch` | ① 8개 `.sql` 파일 `SQLFluff 4.3.0` 린트, 정적 `$0.00/월` 비용 가드, 파이썬 통계 엔진(`7/7`)·가드(`6/6`) 단위 테스트<br>② `Java 25` + `PostgreSQL 18 Testcontainers` 0계층 통합 테스트 `11/11`, `ArchUnit`, `JaCoCo`, `:benchmark-runner:bootJar` 빌드 | `actions/checkout`, `setup-java`, `setup-gradle`, `upload-artifact` 40자리 불변 커밋 `SHA` 고정 *(단, `actions/setup-python@v7`은 태그 참조)* |
| [`.github/workflows/security.yml`](../../.github/workflows/security.yml) | `pull_request (main)`, `push (main)`, 매일 `03:00 KST` (`0 18 * * *`), `workflow_dispatch` | ① 전체 커밋 이력 `Gitleaks` + `infra/terraform` `Trivy config` (`HIGH`/`CRITICAL` 실패)<br>② `benchmark-runner` 도커 이미지 빌드 + `Trivy image` (`HIGH`/`CRITICAL` 실패) + `CycloneDX` 소프트웨어 자재 명세서 아티팩트 30일 보관 | 모든 외부 액션 40자리 불변 커밋 `SHA` 고정 (`gitleaks v3.0.0`, `trivy-action v0.36.0` 등) |
| [`.github/dependabot.yml`](../../.github/dependabot.yml) | 매주 월요일 `09:00 KST` | `gradle` (`/backend`), `github-actions` (`/`), `docker` (`/`), `terraform` (`/infra/terraform`) 4개 생태계 보안·버전 업데이트 풀 리퀘스트 | 자동 병합 없음 (사람 검토 후 병합) |

---

## 3. `0계층` 로컬 검증 재현 절차 (`$0`, Docker 필요)

```bash
# 0) 최초 1회: 로컬 pre-commit / pre-push 훅 활성화
make hooks

# 1) SQLFluff + 통계 엔진 단위 테스트(7건) + 파이프라인 가드 테스트(6건) + 정적 비용 가드 + Java 25/PostgreSQL 18 0계층 통합 테스트(11건)
make check

# 2) 독립형 파이썬 통계 엔진(V5) 윌리엄스 균형 블록 생성 예시 (합성/계획용)
python3 analysis/analyze_experiment.py williams --treatments T1,T2,T3 --blocks 12

# 3) 구글 클라우드 플랫폼 서울 리전 6종 상시 자원 0건 확인 (gcloud 인증 필요)
make deploy-status
```

### `0계층` 검증이 보장하는 것과 보장하지 않는 것 (`Verify · Limit`)

- **보장하는 것**: `Java 25` 컴파일·`ArchUnit` 무의존성, `EXP-01~05` 소규모(`120~400`건) 기능·동등성·직접 우회 차단 스모크, `EXP-06` 단일 테이블 행 수준 보안 및 수동 롤백 리셋 부분 스모크, 통계 알고리즘 단위 수학 정확성(인공 합성 입력), `SQLFluff`·`Gitleaks`·`Trivy` 정적·공급망 보안 통과.
- **보장하지 않는 것**: `EXP-01~06`의 지연·처리량·메모리·선행 쓰기 로그·네트워크 성능 결론, `EXP-06` 4자 대사 통합 행 수준 보안, `1계층` 리눅스 캠페인 오케스트레이션 실행 가능성, 구글 컴퓨트 엔진 임시 가상 머신 실제 기동 성공 여부.

---

## 4. 향후 `1계층` 클라우드 벤치마크를 재개할 때의 10대 선결 과제

본 저장소는 현재 클라우드 비용 부담으로 중단·아카이브되었으며, 9개 에이전트 포렌식 감사에서 확인된 아래 **10가지 선결 과제**를 해결하기 전에는 유료 클라우드 예산을 투입해도 확증 실험을 실행해서는 안 됩니다.

1. **공식 통계 가설 및 블록 설계 완결**: `EXP-01`·`EXP-03`·`EXP-05`의 공식 귀무가설(`H0`)·대립가설(`H1`)·1차 확증 지표·판정 마진 명문화, 및 `EXP-02` `k=7` 대 `F=12` 윌리엄스 블록 충돌(`ValueError`, 예: 계층 A/B 분리 블록 또는 `F=14`) 해결.
2. **통합 실행기 명령줄 디스패처 구현**: `BenchmarkRunnerApplication.java`에 `--bench.experiment`/`--bench.treatment`/`--bench.block`/`--bench.phase`/`--bench.out-jsonl` 디스패처, `.jsonl` 출력기, `plain-jdbc` 경량 프로필 구현.
3. **1계층 오케스트레이터 구현**: `scripts/run_tier1_campaign.py` 스텁에 `F=12` 윌리엄스 루프, 도커·`PostgreSQL 18` 물리 코어 격리, 2패스 대칭 계측, 양방향 `tc netem`·호스트 `veth` 자동 탐색, `cgroups v2`, `XFS reflink`, `analyze_experiment.py` 자동 호출 배선.
4. **임시 가상 머신 기동 스크립트 버그 2건 수정**: `infra/scripts/launch_ephemeral_bench_vm.py`의 `mount /dev/md0 /mnt/nvme` 덮어쓰기 순서 수정, `Ubuntu 24.04` 환경에서 `Adoptium/Temurin JDK 25` 별도 설치 및 `|| true` 제거(fail-fast).
5. **`EXP-01` 측정 교란 및 미구현 슬라이스 해소**: `T1`/`T2`/`T3` 동일 접근 계층·`fetchSize` 명시, `T2` 여분 컬럼·불필요 `ORDER BY` 제거, 5테이블 전수 `EXPLAIN (ANALYZE, BUFFERS)` 검증, `c=4`·`d=25%`·`work_mem=1MB`·`parallel=2`·종단 간 결과 영속화 분리 구현.
6. **`EXP-02` 와이어 비대칭 교란 해소**: `A4`가 `A1~A3`와 동일하게 `fetchSize=2000` 서버 커서 스트리밍을 쓰도록 `B2`(`fetchSize=0`)와 분리하고, 7개 처리군 실행 계획 동등성 및 `B1` `QueryInterpretationCache` 100% 적중률 검증 추가.
7. **`EXP-03` 스트리밍 `COPY` 및 절제 대칭성 보강**: `T5a`를 `CopyIn.writeToCopy` 청크 스트리밍으로 전환, `T2` 전체 `.toList()` 선물질화 및 `T3-NO-REWRITE` 콜드 커넥션 제거, `N > 1,024` 다중 청크·`pg_stat_statements` 재작성 대칭성·`pooled-lo`·5테이블 체크섬 검증 추가.
8. **`EXP-04` 대규모 `S3` 코퍼스 및 콜드 게이트 구현**: 24+2개월 `4.0~5.5 GiB` 생성기, `512 MiB` 상한, `XFS reflink`, `vmtouch`/`cgroup io.stat` 콜드 게이트, `W2` `plan_cache_mode` 세션 원복, `prepareThreshold=1`, 5테이블 `W4` 만료 검증 구현.
9. **`EXP-05` 대조군·내부 메모리 계측 보강**: `T0-NO-DB-CHECK`, `T1` 자바 도메인 검증, 공격 7번 음성 대조군(결함 트리거), `T3` 5초 래치 타임아웃 해소, `pg_log_backend_memory_contexts`(`10k`/`50k`) 및 `B=10 auto_explain` 구현.
10. **`EXP-06` 4자 대사 통합 및 테라폼 보강**: 단일 테이블 스텁을 실제 4자 대사 1회/2회 네트워크 왕복 경로로 교체, `reconcile_4way_policy_only.sql` 실실행, 5번째 유출 시나리오·실제 `HikariCP`·`SQLSTATE 25P02` 복구 검증 추가, `storage_and_budget.tf` 리전·비최신 버전·예산 가드 보완.

---

## 5. 연계 문서

- 실험 중단 및 설계·코드·테스트 무결성 검증 리포트: [`docs/reports/VERIFICATION_REPORT.md`](../reports/VERIFICATION_REPORT.md)
- 클라우드 비용 중단·상시 과금 `$0.00/월` 정리 및 운영 감사 리포트: [`docs/ops-reports/OPS_REPORT.md`](../ops-reports/OPS_REPORT.md)
- 아키텍처 결정 기록 (`ADR-0001`): [`docs/adr/0001-six-axis-persistence-boundary-design.md`](../adr/0001-six-axis-persistence-boundary-design.md)
