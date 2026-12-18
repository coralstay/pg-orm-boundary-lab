-- ---
-- title: schema-first-db/db/migration/V1__schema_first_postgresql_native
-- description: '대조군 B(스키마 우선 DB 중심) PostgreSQL 18 네이티브 월별 RANGE 파티션·지연 대차균형 제약 트리거·행 수준 보안·CHECK·커버링 색인 스키마'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 데이터베이스 스키마를 단일 정본(SSOT)으로 최대 활용했을 때의 정합성·실행 속도·네트워크 절감 효과를
--   대조군 A(jpa-first 평면 테이블 + 객체 그래프)와 동일 조건에서 공정 비교해야 한다.
-- [동작] 월별 RANGE 파티션(delivery_orders, ledger_entries, ledger_lines), CHECK 제약,
--   COMMIT 시점 지연 복식부기 대차균형 제약 트리거(DEFERRABLE INITIALLY DEFERRED), 행 수준 보안(RLS),
--   커버링 복합 색인(INCLUDE), 공용 계측 테이블(public.experiment_benchmark_runs)을 생성한다.
-- [확인] SchemaFirstExperimentIntegrationTest(Testcontainers PostgreSQL 18 트리거 위반 차단 + EXPLAIN ANALYZE BUFFERS) 및 SQLFluff로 검증한다.
-- [한계] 파티션 범위 외 영업일은 DEFAULT 파티션이 수용하며 운영 장기화 시 월별 사전 파티션 생성 잡을 추가한다.

CREATE TABLE tenants (
    id UUID PRIMARY KEY,
    code VARCHAR(64) NOT NULL UNIQUE,
    tenant_name VARCHAR(200) NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE delivery_orders (
    id UUID NOT NULL,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    external_order_id VARCHAR(128) NOT NULL,
    platform_code VARCHAR(32) NOT NULL CHECK (platform_code IN ('BAEMIN', 'COUPANG_EATS', 'YOGIYO')),
    order_status VARCHAR(32) NOT NULL CHECK (order_status IN ('COMPLETED', 'CANCELLED')),
    net_payment_krw BIGINT NOT NULL CHECK (net_payment_krw >= 0),
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (id, business_date),
    UNIQUE (tenant_id, business_date, external_order_id)
) PARTITION BY RANGE (business_date);

CREATE TABLE delivery_orders_2026_12 PARTITION OF delivery_orders
FOR VALUES FROM ('2026-12-01') TO ('2027-01-01');

CREATE TABLE delivery_orders_2027_01 PARTITION OF delivery_orders
FOR VALUES FROM ('2027-01-01') TO ('2027-02-01');

CREATE TABLE delivery_orders_default PARTITION OF delivery_orders DEFAULT;

CREATE INDEX idx_sf_orders_cover
ON delivery_orders (tenant_id, business_date, id)
INCLUDE (external_order_id, order_status, net_payment_krw);

CREATE TABLE ledger_entries (
    id UUID NOT NULL,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    order_id UUID NOT NULL,
    entry_type VARCHAR(32) NOT NULL CHECK (entry_type IN ('ORIGINAL', 'REVERSAL', 'ADJUSTMENT')),
    net_ledger_krw BIGINT NOT NULL,
    total_debit_krw BIGINT NOT NULL CHECK (total_debit_krw >= 0),
    total_credit_krw BIGINT NOT NULL CHECK (total_credit_krw >= 0),
    posted_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (id, business_date),
    CONSTRAINT chk_sf_ledger_header_balanced CHECK (total_debit_krw = total_credit_krw)
) PARTITION BY RANGE (business_date);

CREATE TABLE ledger_entries_2026_12 PARTITION OF ledger_entries
FOR VALUES FROM ('2026-12-01') TO ('2027-01-01');

CREATE TABLE ledger_entries_2027_01 PARTITION OF ledger_entries
FOR VALUES FROM ('2027-01-01') TO ('2027-02-01');

CREATE TABLE ledger_entries_default PARTITION OF ledger_entries DEFAULT;

CREATE INDEX idx_sf_ledger_cover
ON ledger_entries (tenant_id, business_date, order_id)
INCLUDE (net_ledger_krw);

CREATE TABLE ledger_lines (
    id UUID NOT NULL,
    business_date DATE NOT NULL,
    ledger_entry_id UUID NOT NULL,
    line_no SMALLINT NOT NULL CHECK (line_no >= 1),
    entry_side VARCHAR(10) NOT NULL CHECK (entry_side IN ('DEBIT', 'CREDIT')),
    account_code VARCHAR(32) NOT NULL,
    amount_krw BIGINT NOT NULL CHECK (amount_krw >= 0),
    PRIMARY KEY (id, business_date),
    FOREIGN KEY (ledger_entry_id, business_date)
    REFERENCES ledger_entries (id, business_date) ON DELETE CASCADE
) PARTITION BY RANGE (business_date);

CREATE TABLE ledger_lines_2026_12 PARTITION OF ledger_lines
FOR VALUES FROM ('2026-12-01') TO ('2027-01-01');

CREATE TABLE ledger_lines_2027_01 PARTITION OF ledger_lines
FOR VALUES FROM ('2027-01-01') TO ('2027-02-01');

CREATE TABLE ledger_lines_default PARTITION OF ledger_lines DEFAULT;

CREATE INDEX idx_sf_ledger_lines_entry
ON ledger_lines (ledger_entry_id, business_date);

CREATE OR REPLACE FUNCTION exp_schema_first.verify_double_entry_balance()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    v_debit BIGINT;
    v_credit BIGINT;
    v_expected BIGINT;
BEGIN
    SELECT total_debit_krw
      INTO v_expected
      FROM exp_schema_first.ledger_entries
     WHERE id = NEW.ledger_entry_id
       AND business_date = NEW.business_date;

    IF v_expected IS NULL THEN
        RETURN NULL;
    END IF;

    SELECT
        COALESCE(SUM(CASE WHEN entry_side = 'DEBIT' THEN amount_krw ELSE 0 END), 0),
        COALESCE(SUM(CASE WHEN entry_side = 'CREDIT' THEN amount_krw ELSE 0 END), 0)
      INTO v_debit, v_credit
      FROM exp_schema_first.ledger_lines
     WHERE ledger_entry_id = NEW.ledger_entry_id
       AND business_date = NEW.business_date;

    IF v_debit <> v_credit OR v_debit <> v_expected THEN
        RAISE EXCEPTION 'Unbalanced double-entry ledger %: debit=%, credit=%, header=%',
            NEW.ledger_entry_id, v_debit, v_credit, v_expected;
    END IF;

    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_verify_double_entry_2026_12
AFTER INSERT OR UPDATE ON ledger_lines_2026_12
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION exp_schema_first.verify_double_entry_balance();

CREATE CONSTRAINT TRIGGER trg_verify_double_entry_2027_01
AFTER INSERT OR UPDATE ON ledger_lines_2027_01
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION exp_schema_first.verify_double_entry_balance();

CREATE CONSTRAINT TRIGGER trg_verify_double_entry_default
AFTER INSERT OR UPDATE ON ledger_lines_default
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION exp_schema_first.verify_double_entry_balance();

CREATE TABLE erp_vouchers (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    order_id UUID NOT NULL,
    voucher_status VARCHAR(32) NOT NULL CHECK (voucher_status IN ('PENDING', 'SENT', 'FAILED', 'DEAD_LETTER')),
    amount_krw BIGINT NOT NULL,
    sent_at TIMESTAMPTZ
);

CREATE INDEX idx_sf_vouchers_cover
ON erp_vouchers (tenant_id, business_date, order_id)
INCLUDE (voucher_status, amount_krw);

CREATE TABLE pg_settlements (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    order_id UUID NOT NULL,
    pg_provider VARCHAR(64) NOT NULL,
    payout_krw BIGINT NOT NULL,
    settled_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_sf_pg_cover
ON pg_settlements (tenant_id, business_date, order_id)
INCLUDE (payout_krw);

CREATE TABLE reconciliation_runs (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('MATCHED', 'MISMATCHED')),
    order_count INTEGER NOT NULL CHECK (order_count >= 0),
    platform_total_krw BIGINT NOT NULL,
    ledger_total_krw BIGINT NOT NULL,
    voucher_total_krw BIGINT NOT NULL,
    pg_total_krw BIGINT NOT NULL,
    discrepancy_krw BIGINT NOT NULL,
    discrepancy_count INTEGER NOT NULL CHECK (discrepancy_count >= 0),
    executed_at TIMESTAMPTZ NOT NULL,
    UNIQUE (tenant_id, business_date)
);

CREATE TABLE reconciliation_discrepancies (
    id UUID PRIMARY KEY,
    run_id UUID NOT NULL REFERENCES reconciliation_runs (id) ON DELETE CASCADE,
    tenant_id UUID NOT NULL,
    business_date DATE NOT NULL,
    order_id UUID NOT NULL,
    external_order_id VARCHAR(128) NOT NULL,
    discrepancy_type VARCHAR(64) NOT NULL,
    expected_krw BIGINT NOT NULL,
    actual_krw BIGINT NOT NULL,
    diff_krw BIGINT NOT NULL,
    detail VARCHAR(500) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_sf_discrepancies_run
ON reconciliation_discrepancies (run_id);

-- Row-Level Security policies enforcing tenant isolation directly in PostgreSQL engine
ALTER TABLE delivery_orders ENABLE ROW LEVEL SECURITY;
ALTER TABLE ledger_entries ENABLE ROW LEVEL SECURITY;
ALTER TABLE erp_vouchers ENABLE ROW LEVEL SECURITY;
ALTER TABLE pg_settlements ENABLE ROW LEVEL SECURITY;
ALTER TABLE reconciliation_runs ENABLE ROW LEVEL SECURITY;
ALTER TABLE reconciliation_discrepancies ENABLE ROW LEVEL SECURITY;

CREATE POLICY rls_orders_tenant ON delivery_orders
USING (
    NULLIF(CURRENT_SETTING('app.current_tenant_id', TRUE), '') IS NULL
    OR tenant_id = CURRENT_SETTING('app.current_tenant_id', TRUE)::UUID
);

CREATE POLICY rls_ledger_tenant ON ledger_entries
USING (
    NULLIF(CURRENT_SETTING('app.current_tenant_id', TRUE), '') IS NULL
    OR tenant_id = CURRENT_SETTING('app.current_tenant_id', TRUE)::UUID
);

CREATE POLICY rls_vouchers_tenant ON erp_vouchers
USING (
    NULLIF(CURRENT_SETTING('app.current_tenant_id', TRUE), '') IS NULL
    OR tenant_id = CURRENT_SETTING('app.current_tenant_id', TRUE)::UUID
);

CREATE POLICY rls_pg_tenant ON pg_settlements
USING (
    NULLIF(CURRENT_SETTING('app.current_tenant_id', TRUE), '') IS NULL
    OR tenant_id = CURRENT_SETTING('app.current_tenant_id', TRUE)::UUID
);

CREATE POLICY rls_runs_tenant ON reconciliation_runs
USING (
    NULLIF(CURRENT_SETTING('app.current_tenant_id', TRUE), '') IS NULL
    OR tenant_id = CURRENT_SETTING('app.current_tenant_id', TRUE)::UUID
);

CREATE POLICY rls_discrepancies_tenant ON reconciliation_discrepancies
USING (
    NULLIF(CURRENT_SETTING('app.current_tenant_id', TRUE), '') IS NULL
    OR tenant_id = CURRENT_SETTING('app.current_tenant_id', TRUE)::UUID
);

CREATE TABLE IF NOT EXISTS public.experiment_benchmark_runs (
    id UUID PRIMARY KEY,
    experiment_run_id VARCHAR(128) NOT NULL,
    experiment_mode VARCHAR(32) NOT NULL,
    business_date DATE NOT NULL,
    orders_per_tenant INTEGER NOT NULL,
    total_order_count INTEGER NOT NULL,
    discrepancy_count INTEGER NOT NULL,
    platform_total_krw BIGINT NOT NULL,
    ledger_total_krw BIGINT NOT NULL,
    voucher_total_krw BIGINT NOT NULL,
    pg_total_krw BIGINT NOT NULL,
    seed_duration_ms BIGINT NOT NULL,
    reconcile_duration_ms BIGINT NOT NULL,
    total_duration_ms BIGINT NOT NULL,
    sql_statement_count BIGINT NOT NULL,
    db_shared_buffer_hits BIGINT NOT NULL,
    db_shared_buffer_reads BIGINT NOT NULL,
    was_heap_used_mb BIGINT NOT NULL,
    was_heap_peak_mb BIGINT NOT NULL,
    gc_count_delta BIGINT NOT NULL,
    gc_pause_ms_delta BIGINT NOT NULL,
    notes TEXT NOT NULL,
    executed_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_benchmark_runs_date_mode
ON public.experiment_benchmark_runs (business_date DESC, executed_at DESC, experiment_mode);
