-- ---
-- title: jpa-first/db/migration/V1__jpa_first_plain_schema
-- description: '대조군 A(JPA 중심) 단순 평면 테이블 스키마(파티션·지연 트리거·행 수준 보안·DB 집계 뷰 배제) 및 공용 벤치마크 계측 테이블'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] JPA 중심 대조군에서는 데이터베이스를 단순 영속 저장소로만 사용하고
--   모든 대차 균형·도메인 규칙·4자 대사 조인을 Hibernate 엔티티 객체 그래프와 자바 애플리케이션 계층에서 수행한다.
-- [동작] exp_jpa_first 스키마에 평면 테이블 8종과 공용 계측 테이블 public.experiment_benchmark_runs를 생성한다.
-- [확인] JpaFirstExperimentIntegrationTest(Hibernate ddl-auto=validate + Testcontainers PostgreSQL 18) 및 SQLFluff로 검증한다.
-- [한계] 월별 파티셔닝·지연 제약 트리거·행 수준 보안은 대조군 B(schema-first-db)의 독립 변인 영역이다.

CREATE TABLE tenants (
    id UUID PRIMARY KEY,
    code VARCHAR(64) NOT NULL UNIQUE,
    tenant_name VARCHAR(200) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE delivery_orders (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    external_order_id VARCHAR(128) NOT NULL,
    platform_code VARCHAR(32) NOT NULL,
    order_status VARCHAR(32) NOT NULL,
    net_payment_krw BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (tenant_id, business_date, external_order_id)
);

CREATE INDEX idx_jpa_orders_tenant_date
ON delivery_orders (tenant_id, business_date);

CREATE TABLE ledger_entries (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    order_id UUID NOT NULL,
    entry_type VARCHAR(32) NOT NULL,
    net_ledger_krw BIGINT NOT NULL,
    total_debit_krw BIGINT NOT NULL,
    total_credit_krw BIGINT NOT NULL,
    posted_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_jpa_ledger_tenant_date
ON ledger_entries (tenant_id, business_date);

CREATE TABLE ledger_lines (
    id UUID PRIMARY KEY,
    ledger_entry_id UUID NOT NULL REFERENCES ledger_entries (id) ON DELETE CASCADE,
    line_no SMALLINT NOT NULL,
    entry_side VARCHAR(10) NOT NULL,
    account_code VARCHAR(32) NOT NULL,
    amount_krw BIGINT NOT NULL
);

CREATE INDEX idx_jpa_ledger_lines_entry
ON ledger_lines (ledger_entry_id);

CREATE TABLE erp_vouchers (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    order_id UUID NOT NULL,
    voucher_status VARCHAR(32) NOT NULL,
    amount_krw BIGINT NOT NULL,
    sent_at TIMESTAMPTZ
);

CREATE INDEX idx_jpa_vouchers_tenant_date
ON erp_vouchers (tenant_id, business_date);

CREATE TABLE pg_settlements (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    order_id UUID NOT NULL,
    pg_provider VARCHAR(64) NOT NULL,
    payout_krw BIGINT NOT NULL,
    settled_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_jpa_pg_tenant_date
ON pg_settlements (tenant_id, business_date);

CREATE TABLE reconciliation_runs (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    status VARCHAR(32) NOT NULL,
    order_count INTEGER NOT NULL,
    platform_total_krw BIGINT NOT NULL,
    ledger_total_krw BIGINT NOT NULL,
    voucher_total_krw BIGINT NOT NULL,
    pg_total_krw BIGINT NOT NULL,
    discrepancy_krw BIGINT NOT NULL,
    discrepancy_count INTEGER NOT NULL,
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

CREATE INDEX idx_jpa_discrepancies_run
ON reconciliation_discrepancies (run_id);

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
