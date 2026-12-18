---
title: .github/copilot-instructions
description: 'settlebook-was-batch 저장소 전용 GitHub Copilot 코드 리뷰·아키텍처 경계 지침'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-18'
updated_date: '2026-12-18'
---

# settlebook-was-batch Architecture Rules (Controlled Single-Variable Twin Experiment)

1. **Strict Single-Variable Isolation (`jpa-first` vs `schema-first-db`)**:
   - `backend/jpa-first`: Pure `Spring Data JPA + Hibernate 7` (`@Entity`, `@OneToMany`, `JpaRepository`, Java aggregate validation, object-graph 4-way reconciliation, plain tables with 0 partitions/triggers/RLS). NEVER introduce `org.jooq`, `JdbcClient`, `JdbcTemplate`, or raw native SQL queries. Enforced by ArchUnit.
   - `backend/schema-first-db`: Pure Schema-First PostgreSQL 18 (`Flyway` monthly `RANGE` partitions, `CHECK` constraints, `COMMIT`-time `DEFERRABLE INITIALLY DEFERRED` balance trigger, Row-Level Security, covering `INCLUDE` indexes) + external raw `.sql` files + `Spring JdbcClient` + single-pass CTE reconciliation. NEVER introduce `jakarta.persistence`, `org.hibernate`, `spring-boot-starter-data-jpa`, or `org.jooq`. Enforced by ArchUnit.
   - `backend/common-contract`: Pure Java 25 shared contract (`ExperimentMode`, `MoneyKrw`, `CutoffDateResolver`, `DeterministicDatasetSpec`, `BenchmarkMetrics`) with ZERO Spring/JPA/JDBC dependencies.
   - `backend/benchmark-api`: Read-only comparison HTTP service (`/api/v1/experiment/summary`, `/runs`, `/compare`) with ZERO frontend/auth/broker bloat.
2. **Exact KRW Arithmetic**: Never use `float` or `double` for monetary calculations in `com.settlebook.experiment.*`. Always use `MoneyKrw` (`long` + `Math.addExact`/`Math.subtractExact`).
3. **Strict Sequential Execution (Zero Resource Contention)**: Both batch jobs (`settlebook-batch-jpa-first`, `settlebook-batch-schema-first-db`) MUST run sequentially via `Google Cloud Workflows` (`workflows/daily-comparison-workflow.yaml`) with identical `1 vCPU / 1 GiB` Cloud Run Job containers and a 15-second Cloud SQL cooldown between runs under one shared `experimentRunId`.
4. **SQLFluff Strict Compliance**: All `.sql` files in `backend/schema-first-db/src/main/resources/sql/**` MUST pass `sqlfluff lint --disable-progress-bar` with zero violations.
5. **Model C Governance**: Never push directly to `main`, never bypass `.githooks`, never deploy `prod` without GitHub Environment `production` human approval.
