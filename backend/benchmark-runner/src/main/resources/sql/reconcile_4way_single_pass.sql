-- ---
-- title: sql/reconcile_4way_single_pass
-- description: 'pg-orm-boundary-lab V5 SQLFluff 린트 완료 단일 정본 원시 SQL 쿼리 (reconcile_4way_single_pass.sql)'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-19'
-- ---
-- [왜] EXP-01 T1 및 EXP-02 B1/B2 데이터베이스 푸시다운이 바이트 단위 동일 단일 패스 SQL을 공유해야 한다(T2/T3 포털 쿼리는 자바 서비스 문자열로 분리되어 있음).
-- [동작] SQLFluff 규칙을 준수하는 파라미터화 PostgreSQL 18 쿼리(reconcile_4way_single_pass.sql)를 제공한다.
-- [확인] ~/githubs/bin/sqlfluff lint 및 PostgreSQL 18 통합 테스트로 검증한다.
-- [한계] 동적 스키마 생성 DDL은 SsotSchemaProvisioner에서 관리한다.

WITH ord AS (
    SELECT
        o.order_id,
        o.gross_amount_krw,
        o.expected_fee_krw
    FROM delivery_orders AS o
    WHERE
        o.tenant_id = :tenantId
        AND o.business_date = :businessDate
),

led_entries AS (
    SELECT DISTINCT le.order_id
    FROM ledger_entries AS le
    WHERE
        le.tenant_id = :tenantId
        AND le.business_date = :businessDate
),

led_lines AS (
    SELECT
        ll.order_id,
        SUM(CASE WHEN ll.side = 'DEBIT' THEN ll.amount_krw ELSE 0 END)::BIGINT AS debit_sum_krw,
        SUM(CASE WHEN ll.side = 'CREDIT' THEN ll.amount_krw ELSE 0 END)::BIGINT AS credit_sum_krw
    FROM ledger_lines AS ll
    WHERE
        ll.tenant_id = :tenantId
        AND ll.business_date = :businessDate
    GROUP BY ll.order_id
),

led AS (
    SELECT
        COALESCE(e.order_id, l.order_id) AS order_id,
        COALESCE(l.debit_sum_krw, 0)::BIGINT AS debit_sum_krw,
        COALESCE(l.credit_sum_krw, 0)::BIGINT AS credit_sum_krw
    FROM led_entries AS e
    FULL OUTER JOIN led_lines AS l
        ON e.order_id = l.order_id
),

vou AS (
    SELECT
        v.order_id,
        SUM(v.amount_krw)::BIGINT AS voucher_amount_krw
    FROM erp_vouchers AS v
    WHERE
        v.tenant_id = :tenantId
        AND v.business_date = :businessDate
    GROUP BY v.order_id
),

pg AS (
    SELECT
        p.order_id,
        SUM(p.settled_amount_krw)::BIGINT AS pg_settled_krw
    FROM pg_settlements AS p
    WHERE
        p.tenant_id = :tenantId
        AND p.settlement_date BETWEEN :businessDate AND :settlementDateEnd
        AND p.order_business_date = :businessDate
    GROUP BY p.order_id
),

reconciled AS (
    SELECT
        COALESCE(ord.order_id, led.order_id, vou.order_id, pg.order_id) AS order_id,
        ord.order_id IS NOT NULL AS has_order,
        COALESCE(ord.gross_amount_krw, 0)::BIGINT AS gross_krw,
        COALESCE(ord.expected_fee_krw, 0)::BIGINT AS expected_fee_krw,
        led.order_id IS NOT NULL AS has_ledger,
        COALESCE(led.debit_sum_krw, 0)::BIGINT AS debit_krw,
        COALESCE(led.credit_sum_krw, 0)::BIGINT AS credit_krw,
        vou.order_id IS NOT NULL AS has_voucher,
        COALESCE(vou.voucher_amount_krw, 0)::BIGINT AS voucher_krw,
        pg.order_id IS NOT NULL AS has_pg,
        COALESCE(pg.pg_settled_krw, 0)::BIGINT AS pg_krw
    FROM ord
    FULL OUTER JOIN led
        ON ord.order_id = led.order_id
    FULL OUTER JOIN vou
        ON COALESCE(ord.order_id, led.order_id) = vou.order_id
    FULL OUTER JOIN pg
        ON COALESCE(ord.order_id, led.order_id, vou.order_id) = pg.order_id
)

SELECT
    'SUMMARY'::TEXT AS row_kind,
    NULL::UUID AS order_id,
    'SUMMARY'::TEXT AS discrepancy_type,
    COUNT(*) FILTER (WHERE r.has_order)::BIGINT AS order_count,
    COALESCE(SUM(r.gross_krw) FILTER (WHERE r.has_order), 0)::BIGINT AS platform_total_krw,
    COALESCE(SUM(r.debit_krw) FILTER (WHERE r.has_ledger), 0)::BIGINT AS ledger_total_krw,
    COALESCE(SUM(r.voucher_krw) FILTER (WHERE r.has_voucher), 0)::BIGINT AS voucher_total_krw,
    COALESCE(SUM(r.pg_krw) FILTER (WHERE r.has_pg), 0)::BIGINT AS pg_total_krw,
    0::BIGINT AS expected_krw,
    0::BIGINT AS actual_krw,
    0::BIGINT AS diff_krw
FROM reconciled AS r

UNION ALL

SELECT
    'DISCREPANCY'::TEXT AS row_kind,
    r.order_id,
    d.discrepancy_type,
    0::BIGINT AS order_count,
    0::BIGINT AS platform_total_krw,
    0::BIGINT AS ledger_total_krw,
    0::BIGINT AS voucher_total_krw,
    0::BIGINT AS pg_total_krw,
    d.expected_krw,
    d.actual_krw,
    d.diff_krw
FROM reconciled AS r
CROSS JOIN
    LATERAL (
        VALUES
        (
            'ORPHAN_RECORD'::TEXT,
            NOT r.has_order,
            0::BIGINT,
            r.voucher_krw + r.pg_krw,
            r.voucher_krw + r.pg_krw
        ),
        (
            'MISSING_LEDGER'::TEXT,
            r.has_order AND NOT r.has_ledger,
            r.gross_krw,
            0::BIGINT,
            -r.gross_krw
        ),
        (
            'LEDGER_UNBALANCED'::TEXT,
            r.has_order AND r.has_ledger AND r.debit_krw <> r.credit_krw,
            r.debit_krw,
            r.credit_krw,
            r.credit_krw - r.debit_krw
        ),
        (
            'LEDGER_AMOUNT_MISMATCH'::TEXT,
            r.has_order AND r.has_ledger AND r.debit_krw <> r.gross_krw,
            r.gross_krw,
            r.debit_krw,
            r.debit_krw - r.gross_krw
        ),
        (
            'MISSING_VOUCHER'::TEXT,
            r.has_order AND NOT r.has_voucher,
            r.gross_krw,
            0::BIGINT,
            -r.gross_krw
        ),
        (
            'VOUCHER_AMOUNT_MISMATCH'::TEXT,
            r.has_order AND r.has_voucher AND r.voucher_krw <> r.gross_krw,
            r.gross_krw,
            r.voucher_krw,
            r.voucher_krw - r.gross_krw
        ),
        (
            'MISSING_PG_SETTLEMENT'::TEXT,
            r.has_order AND NOT r.has_pg,
            r.gross_krw - r.expected_fee_krw,
            0::BIGINT,
            -(r.gross_krw - r.expected_fee_krw)
        ),
        (
            'PG_AMOUNT_MISMATCH'::TEXT,
            r.has_order AND r.has_pg AND r.pg_krw <> (r.gross_krw - r.expected_fee_krw),
            r.gross_krw - r.expected_fee_krw,
            r.pg_krw,
            r.pg_krw - (r.gross_krw - r.expected_fee_krw)
        )
    ) AS d (discrepancy_type, is_hit, expected_krw, actual_krw, diff_krw)
WHERE d.is_hit
