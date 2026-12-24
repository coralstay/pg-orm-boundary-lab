---
title: pg-orm-boundary-lab 기술 스택 — 01. Java 25 · Spring Boot · Hibernate 7 · PostgreSQL 18 백엔드 계층
description: 'Java 25, Spring Boot·Spring Data JPA/Hibernate 7, PostgreSQL 18 JDBC(42.7.15), Gradle 9.9.4 Kotlin DSL, Testcontainers·ArchUnit·JaCoCo 계층'
authors: [coralstay, ai-antigravity]
license: Apache-2.0
status: draft
created_date: '2026-12-24'
updated_date: '2026-12-24'
---
<!--
[왜] 01. Java 25 · Spring Boot · Hibernate 7 · PostgreSQL 18 백엔드 계층 영역의 기술 근거·코드·공식 문서 참조를 고정한다.
[동작] docs/tech-stack/catalog.json에서 영역별 기술 카드를 렌더링한다.
[확인] python3 scripts/generate_tech_stack_docs.py --check 실행으로 1:1 일치를 검증한다.
[한계] 외부 문서 URL 도달 가능성은 오프라인 --check 범위 밖이다.
-->

# 01. Java 25 · Spring Boot · Hibernate 7 · PostgreSQL 18 백엔드 계층

> 상위 허브: [pg-orm-boundary-lab 기술 스택 추적 허브](README.md) · 단일 정본: [`catalog.json`](catalog.json)

Java 25, Spring Boot·Spring Data JPA/Hibernate 7, PostgreSQL 18 JDBC(42.7.15), Gradle 9.9.4 Kotlin DSL, Testcontainers·ArchUnit·JaCoCo 계층

---

## Java 25 (Eclipse Temurin) (`JDK 25`)

- **분류**: 백엔드 언어 런타임
- **역할**: 6개 영속성 경계 비교 축(EXP-01~EXP-06) 벤치마크 러너 및 0계층 통합 스모크 실행 런타임
- **공식 문서 루트**: [https://docs.oracle.com/en/java/javase/25/](https://docs.oracle.com/en/java/javase/25/)
- **오픈소스 · 표준 저장소**: [https://github.com/openjdk/jdk25u](https://github.com/openjdk/jdk25u) (`jdk-25+36`)

### 1. 우리 코드 적용 지점

| 경로 | 적용 내용 |
| :--- | :--- |
| [`backend/build.gradle.kts`](../../backend/build.gradle.kts) | Java 25 툴체인 고정 설정 |
| [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) | Temurin JDK 25 기반 backend-java25-batch 잡 실행 |

### 2. 공식 문서 세부 절 · 동작 원리

| 주제 | 공식 문서 | 동작 원리 |
| :--- | :--- | :--- |
| Java SE 25 Documentation | [링크](https://docs.oracle.com/en/java/javase/25/) | JVM 25 툴체인 고정으로 로컬·CI 바이트코드 일관성 유지 |

---

## Spring Boot · Spring Data JPA · Hibernate ORM (`Spring Boot Starter JDBC & Data JPA`)

- **분류**: 영속성 비교 대상 (ORM vs Raw JDBC)
- **역할**: EXP-01~EXP-06에서 JPA/Hibernate 경로와 원시 JDBC/SQL 경로의 실행 계획·영속성 경계를 단일 변인으로 대조
- **공식 문서 루트**: [https://docs.spring.io/spring-data/jpa/reference/](https://docs.spring.io/spring-data/jpa/reference/)
- **오픈소스 · 표준 저장소**: [https://github.com/spring-projects/spring-boot](https://github.com/spring-projects/spring-boot) (`v3.4.1`)

### 1. 우리 코드 적용 지점

| 경로 | 적용 내용 |
| :--- | :--- |
| [`backend/benchmark-runner/build.gradle.kts`](../../backend/benchmark-runner/build.gradle.kts) | spring-boot-starter-jdbc 및 spring-boot-starter-data-jpa 의존성 |
| [`docs/adr/0001-six-axis-persistence-boundary-design.md`](../../docs/adr/0001-six-axis-persistence-boundary-design.md) | JPA-First 대 Schema-First DB 6축 설계 결정 기록 |

### 2. 공식 문서 세부 절 · 동작 원리

| 주제 | 공식 문서 | 동작 원리 |
| :--- | :--- | :--- |
| Spring Data JPA Reference | [링크](https://docs.spring.io/spring-data/jpa/reference/) | 엔티티 영속성 컨텍스트와 원시 JDBC 쿼리 경계 비교 |

### 3. 표준 · 오픈소스 고정 참조

| 항목 | 고정 참조 | 근거 |
| :--- | :--- | :--- |
| spring-projects/spring-boot v3.4.1 태그 | [참조](https://github.com/spring-projects/spring-boot/releases/tag/v3.4.1) | Spring Boot 기준 참조 릴리스 |

---

## PostgreSQL 18 & PostgreSQL JDBC Driver (`PostgreSQL 18 · org.postgresql:postgresql:42.7.15`)

- **분류**: 관계형 데이터베이스 · 드라이버
- **역할**: 실제 PostgreSQL 18 엔진에서 원시 SQL EXPLAIN·배치 처리·트랜잭션 경계를 0계층 기능 스모크로 검증
- **공식 문서 루트**: [https://www.postgresql.org/docs/18/](https://www.postgresql.org/docs/18/)
- **오픈소스 · 표준 저장소**: [https://github.com/pgjdbc/pgjdbc](https://github.com/pgjdbc/pgjdbc) (`REL42.7.5`)

### 1. 우리 코드 적용 지점

| 경로 | 적용 내용 |
| :--- | :--- |
| [`backend/benchmark-runner/build.gradle.kts`](../../backend/benchmark-runner/build.gradle.kts) | PostgreSQL JDBC 드라이버 42.7.15 고정 선언 |

### 2. 공식 문서 세부 절 · 동작 원리

| 주제 | 공식 문서 | 동작 원리 |
| :--- | :--- | :--- |
| PostgreSQL 18 EXPLAIN & Query Planning | [링크](https://www.postgresql.org/docs/18/using-explain.html) | 실제 실행 계획과 버퍼 통계를 기반으로 ORM 대 원시 SQL 차이 관측 |

### 3. 표준 · 오픈소스 고정 참조

| 항목 | 고정 참조 | 근거 |
| :--- | :--- | :--- |
| pgjdbc/pgjdbc REL42.7.5 태그 | [참조](https://github.com/pgjdbc/pgjdbc/releases/tag/REL42.7.5) | PostgreSQL JDBC 드라이버 공식 릴리스 |

---

## Gradle (Kotlin DSL) (`Gradle 9.9.4 Wrapper`)

- **분류**: 멀티 모듈 빌드 자동화
- **역할**: common-contract·benchmark-runner 멀티 모듈 빌드, check 및 bootJar 실행 자동화
- **공식 문서 루트**: [https://docs.gradle.org/current/userguide/kotlin_dsl.html](https://docs.gradle.org/current/userguide/kotlin_dsl.html)
- **오픈소스 · 표준 저장소**: [https://github.com/gradle/gradle](https://github.com/gradle/gradle) (`v8.12.0`)

### 1. 우리 코드 적용 지점

| 경로 | 적용 내용 |
| :--- | :--- |
| [`backend/build.gradle.kts`](../../backend/build.gradle.kts) | 루트 멀티 모듈 빌드 및 품질 게이트 정의 |
| [`backend/settings.gradle.kts`](../../backend/settings.gradle.kts) | common-contract·benchmark-runner 모듈 구성 |
| [`backend/gradlew`](../../backend/gradlew) | 고정 Gradle 래퍼 실행기 |

### 2. 공식 문서 세부 절 · 동작 원리

| 주제 | 공식 문서 | 동작 원리 |
| :--- | :--- | :--- |
| Gradle Kotlin DSL Primer | [링크](https://docs.gradle.org/current/userguide/kotlin_dsl.html) | 타입 안전한 Kotlin DSL로 멀티 모듈 의존성과 검증 태스크 선언 |

---

## Testcontainers · ArchUnit · JaCoCo (`Testcontainers 1.21.4 · ArchUnit 1.5.1 · JaCoCo`)

- **분류**: 통합 테스트 · 아키텍처 · 커버리지
- **역할**: 실물 PostgreSQL 18 컨테이너 통합 검증, ArchUnit 계층 불변식 차단, JaCoCo 커버리지 리포트 생성
- **공식 문서 루트**: [https://java.testcontainers.org/](https://java.testcontainers.org/)
- **오픈소스 · 표준 저장소**: [https://github.com/testcontainers/testcontainers-java](https://github.com/testcontainers/testcontainers-java) (`1.20.4`)

### 1. 우리 코드 적용 지점

| 경로 | 적용 내용 |
| :--- | :--- |
| [`backend/benchmark-runner/build.gradle.kts`](../../backend/benchmark-runner/build.gradle.kts) | testcontainers postgresql 1.21.4 및 archunit-junit5 1.5.1 선언 |
| [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) | JUnit 및 JaCoCo 리포트 아티팩트 업로드 |

### 2. 공식 문서 세부 절 · 동작 원리

| 주제 | 공식 문서 | 동작 원리 |
| :--- | :--- | :--- |
| Testcontainers PostgreSQL Module | [링크](https://java.testcontainers.org/modules/databases/postgres/) | 모의 DB 없이 실제 PostgreSQL 컨테이너에서 0계층 기능 스모크 실행 |
| ArchUnit User Guide | [링크](https://www.archunit.org/userguide/html/000_Index.html) | 벤치마크 모듈 간 계층 역전과 의존 누수를 테스트 단계에서 차단 |

### 3. 표준 · 오픈소스 고정 참조

| 항목 | 고정 참조 | 근거 |
| :--- | :--- | :--- |
| testcontainers/testcontainers-java 1.20.4 태그 | [참조](https://github.com/testcontainers/testcontainers-java/releases/tag/1.20.4) | Testcontainers Java 참조 태그 |
