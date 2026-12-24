---
title: pg-orm-boundary-lab 기술 스택 — 02. V5 통계 엔진 · SQLFluff · Terraform $0 비용 가드 · Docker
description: 'Python 3.12+ 윌리엄스 균형 블록·통계 분석기, SQLFluff 원시 SQL 린터, Terraform 무상시자원($0.00/월) 가드레일, Docker 러너 이미지'
authors: [coralstay, ai-antigravity]
license: Apache-2.0
status: draft
created_date: '2026-12-24'
updated_date: '2026-12-24'
---
<!--
[왜] 02. V5 통계 엔진 · SQLFluff · Terraform $0 비용 가드 · Docker 영역의 기술 근거·코드·공식 문서 참조를 고정한다.
[동작] docs/tech-stack/catalog.json에서 영역별 기술 카드를 렌더링한다.
[확인] python3 scripts/generate_tech_stack_docs.py --check 실행으로 1:1 일치를 검증한다.
[한계] 외부 문서 URL 도달 가능성은 오프라인 --check 범위 밖이다.
-->

# 02. V5 통계 엔진 · SQLFluff · Terraform $0 비용 가드 · Docker

> 상위 허브: [pg-orm-boundary-lab 기술 스택 추적 허브](README.md) · 단일 정본: [`catalog.json`](catalog.json)

Python 3.12+ 윌리엄스 균형 블록·통계 분석기, SQLFluff 원시 SQL 린터, Terraform 무상시자원($0.00/월) 가드레일, Docker 러너 이미지

---

## Python 3.12+ Statistical Analysis & Ops Scripts (`Python 3.12+ (표준 라이브러리)`)

- **분류**: 실험 설계 · 통계 분석 · 운영 점검
- **역할**: 윌리엄스 균형 블록 생성, V5 통계 추론 단위 테스트, 서울 리전 상시 자원 0건 라이브 조회 스크립트 실행
- **공식 문서 루트**: [https://docs.python.org/3/library/statistics.html](https://docs.python.org/3/library/statistics.html)
- **오픈소스 · 표준 저장소**: [https://github.com/python/cpython](https://github.com/python/cpython) (`v3.12.8`)

### 1. 우리 코드 적용 지점

| 경로 | 적용 내용 |
| :--- | :--- |
| [`analysis/analyze_experiment.py`](../../analysis/analyze_experiment.py) | 윌리엄스 균형 블록 및 통계 추론 엔진 |
| [`analysis/test_analyze_experiment.py`](../../analysis/test_analyze_experiment.py) | V5 통계 엔진 단위 테스트 |
| [`scripts/check_deploy_status.py`](../../scripts/check_deploy_status.py) | 서울 리전 상시 클라우드 자원 0건 검증 스크립트 |

### 2. 공식 문서 세부 절 · 동작 원리

| 주제 | 공식 문서 | 동작 원리 |
| :--- | :--- | :--- |
| Python Standard Library statistics & unittest | [링크](https://docs.python.org/3/library/statistics.html) | 순서 효과를 통제하는 윌리엄스 설계 및 재현 가능한 통계 검증 |

---

## SQLFluff (Raw SQL Linter) (`sqlfluff 4.3.0 (PostgreSQL dialect)`)

- **분류**: SQL 정적 린터
- **역할**: 벤치마크용 원시 PostgreSQL SQL 쿼리 파일의 구문·스타일 일관성을 CI에서 자동 검사
- **공식 문서 루트**: [https://docs.sqlfluff.com/en/stable/](https://docs.sqlfluff.com/en/stable/)
- **오픈소스 · 표준 저장소**: [https://github.com/sqlfluff/sqlfluff](https://github.com/sqlfluff/sqlfluff) (`3.3.0`)

### 1. 우리 코드 적용 지점

| 경로 | 적용 내용 |
| :--- | :--- |
| [`.sqlfluff`](../../.sqlfluff) | PostgreSQL 방언 및 SQL 린트 규칙 설정 |
| [`Makefile`](../../Makefile) | make sql-lint 타깃 정의 |
| [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) | CI SQLFluff 원시 SQL 검사 스텝 |

### 2. 공식 문서 세부 절 · 동작 원리

| 주제 | 공식 문서 | 동작 원리 |
| :--- | :--- | :--- |
| SQLFluff Rules & Dialects | [링크](https://docs.sqlfluff.com/en/stable/reference/rules.html) | PostgreSQL 원시 SQL 파일의 문법·표기 드리프트 정적 차단 |

### 3. 표준 · 오픈소스 고정 참조

| 항목 | 고정 참조 | 근거 |
| :--- | :--- | :--- |
| sqlfluff/sqlfluff 3.3.0 태그 | [참조](https://github.com/sqlfluff/sqlfluff/releases/tag/3.3.0) | SQLFluff 오픈소스 참조 릴리스 |

---

## Terraform & $0.00/mo Zero-Standing-Cost Guardrail (`Terraform (WIF · GCS Budget) · Python Guard`)

- **분류**: 클라우드 인프라 · 비용 통제
- **역할**: 상시 유료 리소스 생성을 정적으로 차단하고($0.00/월) 임시 벤치마크 VM 안전 경계를 코드로 검증
- **공식 문서 루트**: [https://developer.hashicorp.com/terraform/docs](https://developer.hashicorp.com/terraform/docs)
- **오픈소스 · 표준 저장소**: [https://github.com/hashicorp/terraform](https://github.com/hashicorp/terraform) (`v1.10.3`)

### 1. 우리 코드 적용 지점

| 경로 | 적용 내용 |
| :--- | :--- |
| [`infra/terraform/versions.tf`](../../infra/terraform/versions.tf) | Terraform 버전 및 공급자 제약 선언 |
| [`infra/terraform/storage_and_budget.tf`](../../infra/terraform/storage_and_budget.tf) | 예산 경보 및 스토리지 리소스 정의 |
| [`infra/terraform/check_cost_guardrails.py`](../../infra/terraform/check_cost_guardrails.py) | 상시 비용 $0.00/월 정적 차단 가드레일 |

### 2. 공식 문서 세부 절 · 동작 원리

| 주제 | 공식 문서 | 동작 원리 |
| :--- | :--- | :--- |
| Terraform Configuration Language | [링크](https://developer.hashicorp.com/terraform/language) | 선언적 HCL 구성에 오프라인 정적 비용 가드를 결합해 의도치 않은 과금 차단 |

---

## Docker (Benchmark Runner Container) (`Dockerfile`)

- **분류**: 컨테이너 패키징
- **역할**: Java 25 benchmark-runner 실행 환경을 불변 컨테이너 이미지로 패키징
- **공식 문서 루트**: [https://docs.docker.com/reference/dockerfile/](https://docs.docker.com/reference/dockerfile/)
- **소스 공개 경계**: `standard` (공식 표준·규격 또는 플랫폼 내장 — 공식 문서 참조)

### 1. 우리 코드 적용 지점

| 경로 | 적용 내용 |
| :--- | :--- |
| [`backend/benchmark-runner/Dockerfile`](../../backend/benchmark-runner/Dockerfile) | benchmark-runner 컨테이너 빌드 명세 |

### 2. 공식 문서 세부 절 · 동작 원리

| 주제 | 공식 문서 | 동작 원리 |
| :--- | :--- | :--- |
| Dockerfile Best Practices | [링크](https://docs.docker.com/build/building/best-practices/) | 재현 가능한 최소 런타임 레이어 구성 |
