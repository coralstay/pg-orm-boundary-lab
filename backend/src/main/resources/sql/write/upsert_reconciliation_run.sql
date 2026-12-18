-- ---
-- title: sql/write/upsert_reconciliation_run
-- description: '테넌트·영업일·마감버전 기준 대사 실행 결과 멱등 업서트 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 동일 영업일에 대해 배치를 재실행해도 중복 행이 생기지 않고 기존 실행 레코드를 멱등 갱신해야 한다.
-- [동작] ON CONFLICT (tenant_id, business_date, cutoff_version) DO UPDATE 후 확정된 id를 RETURNING한다.
-- [확인] SQLFluff 린트 및 DailyCutoffBatchJobIntegrationTest 멱등 재실행 테스트로 검증한다.
-- [한계] 과거 재실행 이력 감사는 Spring Batch BATCH_JOB_EXECUTION 메타데이터 테이블이 보존한다.

INSERT INTO reconciliation_runs (
    id,
    tenant_id,
    business_date,
    cutoff_version,
    strategy_name,
    status,
    order_count,
    platform_total_krw,
    ledger_total_krw,
    voucher_total_krw,
    pg_total_krw,
    discrepancy_krw,
    discrepancy_count,
    db_query_count,
    was_compute_ms,
    executed_at
) VALUES (
    :id,
    :tenantId,
    :businessDate,
    :cutoffVersion,
    :strategyName,
    :status,
    :orderCount,
    :platformTotalKrw,
    :ledgerTotalKrw,
    :voucherTotalKrw,
    :pgTotalKrw,
    :discrepancyKrw,
    :discrepancyCount,
    :dbQueryCount,
    :wasComputeMs,
    :executedAt
)
ON CONFLICT (tenant_id, business_date, cutoff_version)
DO UPDATE
    SET
        strategy_name = excluded.strategy_name,
        status = excluded.status,
        order_count = excluded.order_count,
        platform_total_krw = excluded.platform_total_krw,
        ledger_total_krw = excluded.ledger_total_krw,
        voucher_total_krw = excluded.voucher_total_krw,
        pg_total_krw = excluded.pg_total_krw,
        discrepancy_krw = excluded.discrepancy_krw,
        discrepancy_count = excluded.discrepancy_count,
        db_query_count = excluded.db_query_count,
        was_compute_ms = excluded.was_compute_ms,
        executed_at = excluded.executed_at
RETURNING id;
