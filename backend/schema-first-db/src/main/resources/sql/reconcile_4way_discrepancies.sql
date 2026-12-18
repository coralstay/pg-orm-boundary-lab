-- ---
-- title: schema-first-db/sql/reconcile_4way_discrepancies
-- description: 'PostgreSQL 18 CTE 집합 차집합으로 4자 대사 불일치 주문만 필터링해 반환하는 원시 SQL(정상 주문 0행 네트워크 전송)'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 정상 주문 수천~수십만 건을 네트워크로 웹 애플리케이션 서버에 전송하지 않고,
--   PostgreSQL 내부 집합 조인으로 불일치가 존재하는 극소수 주문만 추출해 네트워크·JVM 힙 비용을 극소화한다.
-- [동작] 주문별 유효 순결제액과 원장·전송전표·미전송전표·PG 입금 집계를 CTE로 조인해 7종 주문 불일치 행만 UNION ALL로 반환한다.
-- [확인] SQLFluff 린트, EXPLAIN (ANALYZE, BUFFERS) 및 jpa-first 1원·1건 동등성 테스트로 검증한다.
-- [한계] 주문 테이블에 없는 고아 원장/전표 검사는 필요 시 별도 ANTI JOIN 쿼리로 확장한다.

WITH orders_base AS (
    SELECT
        id AS order_id,
        external_order_id,
        CASE
            WHEN order_status = 'CANCELLED' THEN 0::BIGINT
            ELSE net_payment_krw
        END AS expected_krw
    FROM exp_schema_first.delivery_orders
    WHERE
        tenant_id = :tenantId
        AND business_date = :businessDate
),

ledger_by_order AS (
    SELECT
        order_id,
        SUM(net_ledger_krw)::BIGINT AS ledger_krw
    FROM exp_schema_first.ledger_entries
    WHERE
        tenant_id = :tenantId
        AND business_date = :businessDate
    GROUP BY order_id
),

voucher_by_order AS (
    SELECT
        order_id,
        COALESCE(
            SUM(CASE WHEN voucher_status = 'SENT' THEN amount_krw ELSE 0 END),
            0
        )::BIGINT AS sent_voucher_krw,
        BOOL_OR(voucher_status = 'SENT') AS has_sent_voucher,
        BOOL_OR(voucher_status <> 'SENT') AS has_unsent_voucher
    FROM exp_schema_first.erp_vouchers
    WHERE
        tenant_id = :tenantId
        AND business_date = :businessDate
    GROUP BY order_id
),

pg_by_order AS (
    SELECT
        order_id,
        SUM(payout_krw)::BIGINT AS pg_krw
    FROM exp_schema_first.pg_settlements
    WHERE
        tenant_id = :tenantId
        AND business_date = :businessDate
    GROUP BY order_id
),

joined_orders AS (
    SELECT
        o.order_id,
        o.external_order_id,
        o.expected_krw,
        l.ledger_krw,
        v.sent_voucher_krw,
        p.pg_krw,
        COALESCE(v.has_sent_voucher, FALSE) AS has_sent_voucher,
        COALESCE(v.has_unsent_voucher, FALSE) AS has_unsent_voucher
    FROM orders_base AS o
    LEFT JOIN ledger_by_order AS l
        ON o.order_id = l.order_id
    LEFT JOIN voucher_by_order AS v
        ON o.order_id = v.order_id
    LEFT JOIN pg_by_order AS p
        ON o.order_id = p.order_id
)

SELECT
    order_id,
    external_order_id,
    'MISSING_LEDGER'::VARCHAR(64) AS discrepancy_type,
    expected_krw,
    0::BIGINT AS actual_krw,
    (-expected_krw)::BIGINT AS diff_krw,
    '원장 행 누락(PostgreSQL 집합 CTE 대사)'::VARCHAR(500) AS detail
FROM joined_orders
WHERE ledger_krw IS NULL

UNION ALL

SELECT
    order_id,
    external_order_id,
    'LEDGER_AMOUNT_MISMATCH'::VARCHAR(64) AS discrepancy_type,
    expected_krw,
    ledger_krw AS actual_krw,
    (ledger_krw - expected_krw)::BIGINT AS diff_krw,
    '원장 금액 불일치'::VARCHAR(500) AS detail
FROM joined_orders
WHERE
    ledger_krw IS NOT NULL
    AND ledger_krw <> expected_krw

UNION ALL

SELECT
    order_id,
    external_order_id,
    'UNSENT_VOUCHER'::VARCHAR(64) AS discrepancy_type,
    expected_krw,
    COALESCE(sent_voucher_krw, 0::BIGINT) AS actual_krw,
    (COALESCE(sent_voucher_krw, 0::BIGINT) - expected_krw)::BIGINT AS diff_krw,
    '미전송 전표 존재(PostgreSQL 집합 CTE 대사)'::VARCHAR(500) AS detail
FROM joined_orders
WHERE has_unsent_voucher = TRUE

UNION ALL

SELECT
    order_id,
    external_order_id,
    'MISSING_VOUCHER'::VARCHAR(64) AS discrepancy_type,
    expected_krw,
    0::BIGINT AS actual_krw,
    (-expected_krw)::BIGINT AS diff_krw,
    '전표 행 누락'::VARCHAR(500) AS detail
FROM joined_orders
WHERE
    has_unsent_voucher = FALSE
    AND has_sent_voucher = FALSE

UNION ALL

SELECT
    order_id,
    external_order_id,
    'VOUCHER_AMOUNT_MISMATCH'::VARCHAR(64) AS discrepancy_type,
    expected_krw,
    sent_voucher_krw AS actual_krw,
    (sent_voucher_krw - expected_krw)::BIGINT AS diff_krw,
    '전표 금액 불일치'::VARCHAR(500) AS detail
FROM joined_orders
WHERE
    has_unsent_voucher = FALSE
    AND has_sent_voucher = TRUE
    AND sent_voucher_krw <> expected_krw

UNION ALL

SELECT
    order_id,
    external_order_id,
    'MISSING_PG_PAYOUT'::VARCHAR(64) AS discrepancy_type,
    expected_krw,
    0::BIGINT AS actual_krw,
    (-expected_krw)::BIGINT AS diff_krw,
    'PG 입금 행 누락'::VARCHAR(500) AS detail
FROM joined_orders
WHERE pg_krw IS NULL

UNION ALL

SELECT
    order_id,
    external_order_id,
    'PG_AMOUNT_MISMATCH'::VARCHAR(64) AS discrepancy_type,
    expected_krw,
    pg_krw AS actual_krw,
    (pg_krw - expected_krw)::BIGINT AS diff_krw,
    'PG 입금액 불일치(PostgreSQL 집합 CTE 대사)'::VARCHAR(500) AS detail
FROM joined_orders
WHERE
    pg_krw IS NOT NULL
    AND pg_krw <> expected_krw
ORDER BY external_order_id ASC, discrepancy_type ASC
