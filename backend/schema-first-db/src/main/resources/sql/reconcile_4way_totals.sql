-- ---
-- title: schema-first-db/sql/reconcile_4way_totals
-- description: 'PostgreSQL 18 파티션 프루닝과 커버링 색인을 활용해 단일 CTE 패스로 4자 정산 총액을 집계하는 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 대조군 A(JPA)가 수천 개 엔티티를 자바 힙으로 끌어와 합산하는 것과 대조해,
--   대조군 B(스키마 우선 DB)는 PostgreSQL 내부 집합 연산만으로 1회 왕복에 4자 총액을 완결한다.
-- [동작] delivery_orders·ledger_entries·erp_vouchers·pg_settlements 각각을 파티션 키(business_date)로 프루닝 집계해 단일 행을 반환한다.
-- [확인] SQLFluff 린트 및 SchemaFirstExperimentIntegrationTest(EXPLAIN ANALYZE BUFFERS 포함)로 검증한다.
-- [한계] 개별 불일치 주문 추적은 reconcile_4way_discrepancies.sql이 분리 수행한다.

WITH order_agg AS (
    SELECT
        COUNT(*)::INTEGER AS order_count,
        COALESCE(
            SUM(
                CASE
                    WHEN order_status = 'CANCELLED' THEN 0
                    ELSE net_payment_krw
                END
            ),
            0
        )::BIGINT AS platform_total_krw
    FROM exp_schema_first.delivery_orders
    WHERE
        tenant_id = :tenantId
        AND business_date = :businessDate
),

ledger_agg AS (
    SELECT COALESCE(SUM(net_ledger_krw), 0)::BIGINT AS ledger_total_krw
    FROM exp_schema_first.ledger_entries
    WHERE
        tenant_id = :tenantId
        AND business_date = :businessDate
),

voucher_agg AS (
    SELECT COALESCE(SUM(amount_krw), 0)::BIGINT AS voucher_total_krw
    FROM exp_schema_first.erp_vouchers
    WHERE
        tenant_id = :tenantId
        AND business_date = :businessDate
        AND voucher_status = 'SENT'
),

pg_agg AS (
    SELECT COALESCE(SUM(payout_krw), 0)::BIGINT AS pg_total_krw
    FROM exp_schema_first.pg_settlements
    WHERE
        tenant_id = :tenantId
        AND business_date = :businessDate
)

SELECT
    o.order_count,
    o.platform_total_krw,
    l.ledger_total_krw,
    v.voucher_total_krw,
    p.pg_total_krw
FROM order_agg AS o
CROSS JOIN ledger_agg AS l
CROSS JOIN voucher_agg AS v
CROSS JOIN pg_agg AS p
