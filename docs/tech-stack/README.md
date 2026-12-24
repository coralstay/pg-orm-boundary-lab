---
title: pg-orm-boundary-lab 기술 스택 · 공식 문서 · 표준·오픈소스 추적 허브
description: 'pg-orm-boundary-lab의 Java 25·Spring Boot·Hibernate 7·PostgreSQL 18 6축 영속성 경계 벤치마크 하네스, SQLFluff·V5 통계 엔진·$0 비용 가드·CI/보안 전 기술 스택 추적 지도'
authors: [coralstay, ai-antigravity]
license: Apache-2.0
status: draft
created_date: '2026-12-24'
updated_date: '2026-12-24'
---
<!--
[왜] pg-orm-boundary-lab 기술 스택을 코드·공식 문서·표준/오픈소스로 1:1 추적한다.
[동작] catalog.json에서 영역별 문서와 전체 기술 표를 결정론적으로 렌더링한다.
[확인] python3 scripts/generate_tech_stack_docs.py --check 및 python3 -m unittest scripts/test_tech_stack_docs.py -v 실행으로 검증한다.
[한계] 오프라인 정합성만 검증하며 외부 URL 응답 코드는 별도 점검 대상이다.
-->

# pg-orm-boundary-lab 기술 스택 · 공식 문서 · 표준·오픈소스 추적 허브

이 디렉터리는 `pg-orm-boundary-lab` 저장소에 적용된 전체 기술 스택을 **우리 코드 → 공식 문서 루트 → 공식 문서 세부 절 → 표준·오픈소스 고정 참조** 4단계로 추적하는 단일 정본 허브입니다.

- **단일 정본 데이터**: [`catalog.json`](catalog.json) (총 **11종 기술** · 공식 문서 세부 절 **12건** · 표준/오픈소스 고정 참조 **6건**)
- **자동 무결성 검증**: `python3 scripts/generate_tech_stack_docs.py --check` (로컬 경로 실존 · 움직이는 브랜치 금지 · 워크플로 커버리지 · 마크다운 일치)
- **연계 문서**: [ADR-0001 6축 영속성 경계 설계](../adr/0001-six-axis-persistence-boundary-design.md)
- **연계 문서**: [6축 시나리오 · 무결성 검증 리포트](../reports/VERIFICATION_REPORT.md)
- **연계 문서**: [운영 · 비용 중단 감사 (OPS_REPORT.md)](../ops-reports/OPS_REPORT.md)
- **연계 문서**: [지속적 통합 · 실험 운영 가이드](../operations/CICD_AND_EXPERIMENT_GUIDE.md)

---

## 1. 영역별 상세 추적 문서

| 영역 문서 | 포함 기술 수 | 다루는 범위 |
| :--- | ---: | :--- |
| [01. Java 25 · Spring Boot · Hibernate 7 · PostgreSQL 18 백엔드 계층](01-java-persistence-and-postgres.md) | 5 | Java 25, Spring Boot·Spring Data JPA/Hibernate 7, PostgreSQL 18 JDBC(42.7.15), Gradle 9.9.4 Kotlin DSL, Testcontainers·ArchUnit·JaCoCo 계층 |
| [02. V5 통계 엔진 · SQLFluff · Terraform $0 비용 가드 · Docker](02-stats-sql-and-infra.md) | 4 | Python 3.12+ 윌리엄스 균형 블록·통계 분석기, SQLFluff 원시 SQL 린터, Terraform 무상시자원($0.00/월) 가드레일, Docker 러너 이미지 |
| [03. 지속적 통합(CI) · 보안 스캔 · 문서 일관성](03-ci-security-and-docsync.md) | 2 | GitHub Actions Java/Gradle/Python 이중 잡 CI, Gitleaks·Trivy 보안 스캔, docsync v2.1·source-header 정합성 계층 |

---

## 2. 전체 기술 스택 한눈에 보기

| 영역 | 기술 | 버전 / 고정 기준 | 역할 요약 | 공식 문서 | 상세 추적 카드 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 01. Java 25 · Spring Boot · Hibernate 7 · PostgreSQL 18 백엔드 계층 | **Java 25 (Eclipse Temurin)** | `JDK 25` | 6개 영속성 경계 비교 축(EXP-01~EXP-06) 벤치마크 러너 및 0계층 통합 스모크 실행 런타임 | [공식 문서](https://docs.oracle.com/en/java/javase/25/) | [상세 추적](01-java-persistence-and-postgres.md#java-25-eclipse-temurin-jdk-25) |
| 01. Java 25 · Spring Boot · Hibernate 7 · PostgreSQL 18 백엔드 계층 | **Spring Boot · Spring Data JPA · Hibernate ORM** | `Spring Boot Starter JDBC & Data JPA` | EXP-01~EXP-06에서 JPA/Hibernate 경로와 원시 JDBC/SQL 경로의 실행 계획·영속성 경계를 단일 변인으로 대조 | [공식 문서](https://docs.spring.io/spring-data/jpa/reference/) | [상세 추적](01-java-persistence-and-postgres.md#spring-boot--spring-data-jpa--hibernate-orm-spring-boot-starter-jdbc--data-jpa) |
| 01. Java 25 · Spring Boot · Hibernate 7 · PostgreSQL 18 백엔드 계층 | **PostgreSQL 18 & PostgreSQL JDBC Driver** | `PostgreSQL 18 · org.postgresql:postgresql:42.7.15` | 실제 PostgreSQL 18 엔진에서 원시 SQL EXPLAIN·배치 처리·트랜잭션 경계를 0계층 기능 스모크로 검증 | [공식 문서](https://www.postgresql.org/docs/18/) | [상세 추적](01-java-persistence-and-postgres.md#postgresql-18--postgresql-jdbc-driver-postgresql-18--orgpostgresqlpostgresql42715) |
| 01. Java 25 · Spring Boot · Hibernate 7 · PostgreSQL 18 백엔드 계층 | **Gradle (Kotlin DSL)** | `Gradle 9.9.4 Wrapper` | common-contract·benchmark-runner 멀티 모듈 빌드, check 및 bootJar 실행 자동화 | [공식 문서](https://docs.gradle.org/current/userguide/kotlin_dsl.html) | [상세 추적](01-java-persistence-and-postgres.md#gradle-kotlin-dsl-gradle-994-wrapper) |
| 01. Java 25 · Spring Boot · Hibernate 7 · PostgreSQL 18 백엔드 계층 | **Testcontainers · ArchUnit · JaCoCo** | `Testcontainers 1.21.4 · ArchUnit 1.5.1 · JaCoCo` | 실물 PostgreSQL 18 컨테이너 통합 검증, ArchUnit 계층 불변식 차단, JaCoCo 커버리지 리포트 생성 | [공식 문서](https://java.testcontainers.org/) | [상세 추적](01-java-persistence-and-postgres.md#testcontainers--archunit--jacoco-testcontainers-1214--archunit-151--jacoco) |
| 02. V5 통계 엔진 · SQLFluff · Terraform $0 비용 가드 · Docker | **Python 3.12+ Statistical Analysis & Ops Scripts** | `Python 3.12+ (표준 라이브러리)` | 윌리엄스 균형 블록 생성, V5 통계 추론 단위 테스트, 서울 리전 상시 자원 0건 라이브 조회 스크립트 실행 | [공식 문서](https://docs.python.org/3/library/statistics.html) | [상세 추적](02-stats-sql-and-infra.md#python-312-statistical-analysis--ops-scripts-python-312-표준-라이브러리) |
| 02. V5 통계 엔진 · SQLFluff · Terraform $0 비용 가드 · Docker | **SQLFluff (Raw SQL Linter)** | `sqlfluff 4.3.0 (PostgreSQL dialect)` | 벤치마크용 원시 PostgreSQL SQL 쿼리 파일의 구문·스타일 일관성을 CI에서 자동 검사 | [공식 문서](https://docs.sqlfluff.com/en/stable/) | [상세 추적](02-stats-sql-and-infra.md#sqlfluff-raw-sql-linter-sqlfluff-430-postgresql-dialect) |
| 02. V5 통계 엔진 · SQLFluff · Terraform $0 비용 가드 · Docker | **Terraform & $0.00/mo Zero-Standing-Cost Guardrail** | `Terraform (WIF · GCS Budget) · Python Guard` | 상시 유료 리소스 생성을 정적으로 차단하고($0.00/월) 임시 벤치마크 VM 안전 경계를 코드로 검증 | [공식 문서](https://developer.hashicorp.com/terraform/docs) | [상세 추적](02-stats-sql-and-infra.md#terraform--000mo-zero-standing-cost-guardrail-terraform-wif--gcs-budget--python-guard) |
| 02. V5 통계 엔진 · SQLFluff · Terraform $0 비용 가드 · Docker | **Docker (Benchmark Runner Container)** | `Dockerfile` | Java 25 benchmark-runner 실행 환경을 불변 컨테이너 이미지로 패키징 | [공식 문서](https://docs.docker.com/reference/dockerfile/) | [상세 추적](02-stats-sql-and-infra.md#docker-benchmark-runner-container-dockerfile) |
| 03. 지속적 통합(CI) · 보안 스캔 · 문서 일관성 | **GitHub Actions (SQL/Python & Java/Gradle CI)** | `ubuntu-24.04 · SHA-pinned Actions` | SQLFluff·통계/비용 가드 잡과 Java 25/Gradle/Testcontainers 0계층 통합 잡을 병렬 실행 | [공식 문서](https://docs.github.com/en/actions) | [상세 추적](03-ci-security-and-docsync.md#github-actions-sqlpython--javagradle-ci-ubuntu-2404--sha-pinned-actions) |
| 03. 지속적 통합(CI) · 보안 스캔 · 문서 일관성 | **Gitleaks · Trivy · docsync v2.1 · source-header** | `gitleaks v3.0.0 · Trivy · docsync v2.1.0` | 비밀 유출(Gitleaks), IaC/컨테이너 취약점(Trivy), 아카이브 모드 문서일치(docsync) 및 4절 주석(source-header) 검증 | [공식 문서](https://trivy.dev/latest/docs/) | [상세 추적](03-ci-security-and-docsync.md#gitleaks--trivy--docsync-v21--source-header-gitleaks-v300--trivy--docsync-v210) |
