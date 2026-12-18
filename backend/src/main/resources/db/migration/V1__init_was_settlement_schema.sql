-- ---
-- title: db/migration/V1__init_was_settlement_schema
-- description: 'WAS 연산 오프로딩 정산 4자 대사(주문·원장·전표·PG)용 경량 색인 중심 스키마(DB 트리거·복잡 뷰·집계 함수 배제)'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 데이터베이스 비용을 최소화(db-f1-micro 유지)하기 위해 DB 내 트리거·복잡 조인·JSONB 집계를 배제하고,
--   Java Spring Batch WAS가 키셋 스트리밍으로 읽을 수 있는 단일 테이블 복합 색인(tenant_id, business_date, id)만 정의한다.
-- [동작] tenants, delivery_orders, ledger_entries, erp_vouchers, pg_settlements, reconciliation_runs,
--   reconciliation_discrepancies 7개 테이블과 키셋 스캔 전용 색인을 생성한다.
-- [확인] Testcontainers PostgreSQL 18 Flyway 마이그레이션, SQLFluff 린트, sql_migration_guard.py 및 EXPLAIN 계약 테스트로 검증한다.
-- [한계] 월별 파티셔닝·DB 트리거 대차 검증은 DB 중심 단일 정본 저장소(coralstay/settlebook)의 책임 영역이다.

CREATE TABLE tenants (
    id UUID PRIMARY KEY,
    code VARCHAR(64) NOT NULL UNIQUE,
    tenant_name VARCHAR(200) NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE delivery_orders (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    external_order_id VARCHAR(128) NOT NULL,
    platform_code VARCHAR(32) NOT NULL,
    order_status VARCHAR(32) NOT NULL CHECK (order_status IN ('COMPLETED', 'CANCELLED')),
    net_payment_krw BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (tenant_id, platform_code, external_order_id)
);

CREATE INDEX idx_was_orders_keyset
ON delivery_orders (tenant_id, business_date, id);

CREATE TABLE ledger_entries (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    order_id UUID NOT NULL,
    entry_type VARCHAR(32) NOT NULL CHECK (entry_type IN ('ORIGINAL', 'REVERSAL')),
    net_ledger_krw BIGINT NOT NULL,
    posted_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_was_ledgers_keyset
ON ledger_entries (tenant_id, business_date, id);

CREATE TABLE erp_vouchers (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    order_id UUID NOT NULL,
    voucher_status VARCHAR(32) NOT NULL CHECK (
        voucher_status IN ('PENDING', 'SENT', 'FAILED', 'DEAD_LETTER')
    ),
    amount_krw BIGINT NOT NULL,
    sent_at TIMESTAMPTZ
);

CREATE INDEX idx_was_vouchers_keyset
ON erp_vouchers (tenant_id, business_date, id);

CREATE TABLE pg_settlements (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    order_id UUID NOT NULL,
    pg_provider VARCHAR(64) NOT NULL,
    payout_krw BIGINT NOT NULL,
    settled_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_was_pg_keyset
ON pg_settlements (tenant_id, business_date, id);

CREATE TABLE reconciliation_runs (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    business_date DATE NOT NULL,
    cutoff_version VARCHAR(32) NOT NULL,
    strategy_name VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('MATCHED', 'MISMATCHED')),
    order_count INTEGER NOT NULL,
    platform_total_krw BIGINT NOT NULL,
    ledger_total_krw BIGINT NOT NULL,
    voucher_total_krw BIGINT NOT NULL,
    pg_total_krw BIGINT NOT NULL,
    discrepancy_krw BIGINT NOT NULL,
    discrepancy_count INTEGER NOT NULL,
    db_query_count INTEGER NOT NULL,
    was_compute_ms BIGINT NOT NULL,
    executed_at TIMESTAMPTZ NOT NULL,
    UNIQUE (tenant_id, business_date, cutoff_version)
);

CREATE INDEX idx_was_runs_date_exec
ON reconciliation_runs (business_date DESC, executed_at DESC);

CREATE TABLE reconciliation_discrepancies (
    id UUID PRIMARY KEY,
    run_id UUID NOT NULL REFERENCES reconciliation_runs (id) ON DELETE CASCADE,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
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

CREATE INDEX idx_was_disc_run
ON reconciliation_discrepancies (run_id, id);
