---
title: .github/copilot-instructions
description: 'settlebook-was-batch 저장소 전용 GitHub Copilot 코드 리뷰·아키텍처 경계 지침'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-18'
updated_date: '2026-12-18'
---

# settlebook-was-batch Architecture Rules

1. **WAS-Compute Offloading Only**: Never introduce JPA (`jakarta.persistence`, `org.hibernate`, `spring-boot-starter-data-jpa`) or jOOQ (`org.jooq`, `spring-boot-starter-jooq`). This repository intentionally isolates pure Raw SQL (`.sql` + `SQLFluff`) + Spring Batch 6.1 + Java WAS multi-party reconciliation from the companion DB-SSOT repository (`coralstay/settlebook`).
2. **Zero DB Compute on Extract Queries**: Every `backend/src/main/resources/sql/extract/*.sql` file MUST be a single-table keyset scan (`WHERE tenant_id = :tenantId AND business_date = :businessDate AND id > :lastId ORDER BY id ASC LIMIT :pageSize`) with zero `JOIN`, `GROUP BY`, `ORDER BY` non-indexed columns, or subqueries. Verified by `SqlExplainOffloadContractTest`.
3. **Exact KRW Arithmetic**: Never use `float` or `double` in `com.settlebook.was.kernel` or `com.settlebook.was.reconcile`. Always use `MoneyKrw` (`long` + `Math.addExact`/`Math.subtractExact`).
4. **CNCF OpenFeature Standard**: All feature toggles and reconciliation compute strategy switching (`hash-memory` vs `sort-merge`) MUST go through `dev.openfeature:sdk` and `FeatureFlagService`. Temporary `RELEASE`/`EXPERIMENT` flags MUST declare `owner` and `expiresAt`.
5. **SQLFluff Strict Compliance**: All `.sql` files MUST pass `sqlfluff lint --disable-progress-bar` with zero violations.
6. **Model C Governance**: Never push directly to `main`, never bypass `.githooks`, never deploy `prod` without GitHub Environment `production` human approval.
