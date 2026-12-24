---
title: pg-orm-boundary-lab 기술 스택 — 03. 지속적 통합(CI) · 보안 스캔 · 문서 일관성
description: 'GitHub Actions Java/Gradle/Python 이중 잡 CI, Gitleaks·Trivy 보안 스캔, docsync v2.1·source-header 정합성 계층'
authors: [coralstay, ai-antigravity]
license: Apache-2.0
status: draft
created_date: '2026-12-24'
updated_date: '2026-12-24'
---
<!--
[왜] 03. 지속적 통합(CI) · 보안 스캔 · 문서 일관성 영역의 기술 근거·코드·공식 문서 참조를 고정한다.
[동작] docs/tech-stack/catalog.json에서 영역별 기술 카드를 렌더링한다.
[확인] python3 scripts/generate_tech_stack_docs.py --check 실행으로 1:1 일치를 검증한다.
[한계] 외부 문서 URL 도달 가능성은 오프라인 --check 범위 밖이다.
-->

# 03. 지속적 통합(CI) · 보안 스캔 · 문서 일관성

> 상위 허브: [pg-orm-boundary-lab 기술 스택 추적 허브](README.md) · 단일 정본: [`catalog.json`](catalog.json)

GitHub Actions Java/Gradle/Python 이중 잡 CI, Gitleaks·Trivy 보안 스캔, docsync v2.1·source-header 정합성 계층

---

## GitHub Actions (SQL/Python & Java/Gradle CI) (`ubuntu-24.04 · SHA-pinned Actions`)

- **분류**: 지속적 통합 파이프라인
- **역할**: SQLFluff·통계/비용 가드 잡과 Java 25/Gradle/Testcontainers 0계층 통합 잡을 병렬 실행
- **공식 문서 루트**: [https://docs.github.com/en/actions](https://docs.github.com/en/actions)
- **오픈소스 · 표준 저장소**: [https://github.com/actions/setup-java](https://github.com/actions/setup-java) (`d1374f8ac74474200d16ef8ecee22c7ae7a51880`)

### 1. 우리 코드 적용 지점

| 경로 | 적용 내용 |
| :--- | :--- |
| [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) | sql-and-guards 및 backend-java25-batch 2잡 통합 CI |
| [`.github/workflows/security.yml`](../../.github/workflows/security.yml) | 보안 스캔 워크플로 |

### 2. 공식 문서 세부 절 · 동작 원리

| 주제 | 공식 문서 | 동작 원리 |
| :--- | :--- | :--- |
| GitHub Actions Workflow Syntax | [링크](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax) | 병렬 잡 분리와 JUnit/JaCoCo 아티팩트 보존 |

### 3. 표준 · 오픈소스 고정 참조

| 항목 | 고정 참조 | 근거 |
| :--- | :--- | :--- |
| gradle/actions 고정 커밋 e8fca55a592a | [참조](https://github.com/gradle/actions/tree/e8fca55a592a1b6a1217db26eec54c8faaf5aceb) | CI 고정 setup-gradle 커밋 |

---

## Gitleaks · Trivy · docsync v2.1 · source-header (`gitleaks v3.0.0 · Trivy · docsync v2.1.0`)

- **분류**: 보안 감사 · 문서 일관성
- **역할**: 비밀 유출(Gitleaks), IaC/컨테이너 취약점(Trivy), 아카이브 모드 문서일치(docsync) 및 4절 주석(source-header) 검증
- **공식 문서 루트**: [https://trivy.dev/latest/docs/](https://trivy.dev/latest/docs/)
- **오픈소스 · 표준 저장소**: [https://github.com/aquasecurity/trivy](https://github.com/aquasecurity/trivy) (`v0.58.1`)

### 1. 우리 코드 적용 지점

| 경로 | 적용 내용 |
| :--- | :--- |
| [`.github/workflows/security.yml`](../../.github/workflows/security.yml) | Gitleaks 및 Trivy 보안 스캔 스텝 |
| [`.docsync.json`](../../.docsync.json) | verification_lab 아카이브 모드 문서 매트릭스 설정 |
| [`.source-header.json`](../../.source-header.json) | 4절 주석 정적 검사 설정 |

### 2. 공식 문서 세부 절 · 동작 원리

| 주제 | 공식 문서 | 동작 원리 |
| :--- | :--- | :--- |
| Trivy Misconfiguration & Vulnerability Scan | [링크](https://trivy.dev/latest/docs/) | Terraform·Dockerfile 설정 오구성과 취약점 사전 차단 |

### 3. 표준 · 오픈소스 고정 참조

| 항목 | 고정 참조 | 근거 |
| :--- | :--- | :--- |
| coralstay/docsync 고정 커밋 72af3e402252 | [참조](https://github.com/coralstay/docsync/tree/72af3e40225236dafcda09ea668db8650ca8585f) | 오프라인 문서일치 액션 고정 커밋 |
