---
title: .github/copilot-instructions
description: 'coralstay/pg-orm-boundary-lab 전용 GitHub Copilot 코드 리뷰 및 6축 직교 단일 변인 실험 아키텍처 경계 지침'
authors: [coralstay]
license: Apache-2.0
status: draft
created_date: '2026-12-18'
updated_date: '2026-12-19'
---

# pg-orm-boundary-lab Architecture & Experimental Rigor Rules (V5)

1. **No Vague Umbrella Dichotomies**: Never re-introduce vague labels like "JPA-First" or "Schema-First DB". Every experiment MUST map cleanly to one of the 6 orthogonal single-variable/factorial axes (`EXP-01`..`EXP-06`).
2. **Zero Bidirectional Strawman Implementations**:
   - Hibernate 7 / Spring Data JPA arms MUST represent idiomatic production tuning (unwrapped `Session` outside hot loops, `@Immutable`, `HINT_READ_ONLY`, narrow covering `@Entity`, Spring Data JPQL `record` DTO streams, explicit `.addScalar(...)` + `static final` singleton `TupleTransformer`, `inStatelessTransaction(insertMultiple)`, `reWriteBatchedInserts=true`, `TRUNCATE ... CONTINUE IDENTITY`).
   - PostgreSQL 18 / SQL arms MUST represent idiomatic database engineering (covering `INCLUDE` indexes, single-pass CTEs, 1-connection 8-portal V3 Extended Query Protocol streaming merge join with `Long.compareUnsigned`, `UNNEST` typed arrays, `CopyManager` CSV streaming, 6 single-event transition-table triggers, `SECURITY DEFINER` posting API, non-owner `NOBYPASSRLS` + `FORCE ROW LEVEL SECURITY` + `InitPlan`).
3. **Strict Financial Parity & Security Gates**:
   - Never use `float` or `double` for monetary arithmetic (`MoneyKrw` `long` + `Math.addExact`/`Math.subtractExact`).
   - All reconciliation arms MUST pass 8-type 1-KRW / 1-count exact parity (including `ORPHAN_RECORD` and `T+1..T+3` settlement lag).
   - `EXP-05` DB-enforced arms MUST block 7/7 adversarial bypass-write attacks; `EXP-06` fail-closed `FORCE RLS` arms MUST pass 5/5 leak attacks + 6th pool contamination reset (`ROLLBACK -> RESET -> COMMIT`).
4. **V5 Single Official Statistical Engine**: All confirmatory falsification gates MUST use `analysis/analyze_experiment.py` (exact `2^12 = 4,096` paired sign-flip permutation + exact step-down Holm-Bonferroni). Never mix competing parametric/non-parametric decision rules.
5. **Zero Standing Cloud Cost ($0.00/mo)**: Never add standing Cloud SQL, Cloud Run, GKE, or self-deleting GCE VMs to `infra/terraform/*.tf`. Never call `shutdown -P` in ephemeral VM scripts.
6. **SQLFluff & Model C Governance**: All `.sql` files under `backend/benchmark-runner/src/main/resources/sql/` MUST pass `sqlfluff lint --disable-progress-bar` with 0 violations. Never push directly to `main` or bypass `.githooks`.
