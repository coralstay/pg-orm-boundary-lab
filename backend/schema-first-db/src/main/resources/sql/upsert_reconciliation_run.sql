-- ---
-- title: schema-first-db/sql/upsert_reconciliation_run
-- description: '대조군 B(스키마 우선 DB) 대사 실행 결과를 ON CONFLICT DO UPDATE로 멱등 저장하고 ID를 반환하는 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 동일 영업일 재실행 시 기존 대사 실행 레코드를 중복 없이 멱등 갱신해야 한다.
-- [동작] INSERT ... ON CONFLICT (tenant_id, business_date) DO UPDATE ... RETURNING id를 실행한다.
-- [확인] SQLFluff 린트 및 SchemaFirstExperimentIntegrationTest로 검증한다.
-- [한계] exp_schema_first 스키마 전용이다.

INSERT INTO exp_schema_first.reconciliation_runs (
    id,
    tenant_id,
    business_date,
    status,
    order_count,
    platform_total_krw,
    ledger_total_krw,
    voucher_total_krw,
    pg_total_krw,
    discrepancy_krw,
    discrepancy_count,
    executed_at
)
VALUES (
    :id,
    :tenantId,
    :businessDate,
    :status,
    :orderCount,
    :platformTotalKrw,
    :ledgerTotalKrw,
    :voucherTotalKrw,
    :pgTotalKrw,
    :discrepancyKrw,
    :discrepancyCount,
    :executedAt
)
ON CONFLICT (tenant_id, business_date) DO UPDATE
    SET
        status = excluded.status,
        order_count = excluded.order_count,
        platform_total_krw = excluded.platform_total_krw,
        ledger_total_krw = excluded.ledger_total_krw,
        voucher_total_krw = excluded.voucher_total_krw,
        pg_total_krw = excluded.pg_total_krw,
        discrepancy_krw = excluded.discrepancy_krw,
        discrepancy_count = excluded.discrepancy_count,
        executed_at = excluded.executed_at
RETURNING id
