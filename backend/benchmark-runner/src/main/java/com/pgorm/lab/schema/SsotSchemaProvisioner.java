// ---
// title: benchmark-runner/SsotSchemaProvisioner
// description: '6축 전체 실험의 단일 정본(SSOT) PostgreSQL 18 DDL·커버링 INCLUDE 인덱스·COPY 외부 적재·VACUUM FREEZE·파티션(m01..m26)·복식부기 트리거·3역할 FORCE RLS 프로비저너'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] EXP-01~EXP-06 모든 실험이 스키마 드리프트·외래 키 모순·파티션 경계 누락(SQLSTATE 23514)·소유자 RLS 우회 없이 정확히 통제된 DB 상태를 구성해야 한다.
// [동작] 평면 5테이블(커버링 INCLUDE + 내부 전용 FK), EXP-04 4셀 RANGE 파티션, EXP-05 4종 복식부기 DDL, EXP-06 3역할·FORCE RLS 스키마를 구축하고 PostgreSQL COPY로 시딩한다.
// [확인] PostgreSQL 18 Testcontainers 0계층 소규모 통합 스모크 테스트 3종에서 DDL 생성·시딩 동작을 검증한다.
// [한계] 비용 중단으로 1계층 대용량(4~5.5 GiB) 미실행; bulkCopyDataset()은 StringBuilder 전량 힙 버퍼링 구조이며 EXP-04 스키마에 평면 대비 CHECK 제약 2건 차이가 존재한다.

package com.pgorm.lab.schema;

import com.pgorm.lab.contract.SettlementFixtures.GeneratedDataset;
import com.pgorm.lab.contract.SettlementFixtures.LedgerEntryRow;
import com.pgorm.lab.contract.SettlementFixtures.LedgerLineRow;
import com.pgorm.lab.contract.SettlementFixtures.OrderRow;
import com.pgorm.lab.contract.SettlementFixtures.PgSettlementRow;
import com.pgorm.lab.contract.SettlementFixtures.VoucherRow;
import java.io.StringReader;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import javax.sql.DataSource;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.springframework.stereotype.Component;

@Component
public class SsotSchemaProvisioner {

	private static final DateTimeFormatter YM_FMT = DateTimeFormatter.ofPattern("yyyy_MM");

	public void provisionFlatCoveringSchema(Connection conn, String schemaName) throws SQLException {
		exec(conn, "DROP SCHEMA IF EXISTS " + schemaName + " CASCADE");
		exec(conn, "CREATE SCHEMA " + schemaName);
		provisionFlatCoveringTablesInExistingSchema(conn, schemaName);
	}

	public void provisionFlatCoveringTablesInExistingSchema(Connection conn, String schemaName) throws SQLException {
		exec(conn, "SET search_path TO " + schemaName + ", public");

		// SSOT 5 fact tables: internal FK ONLY (ledger_lines -> ledger_entries); external feeds unlinked for ORPHAN_RECORD
		exec(conn, """
			CREATE TABLE delivery_orders (
			    order_id UUID PRIMARY KEY,
			    tenant_id UUID NOT NULL,
			    business_date DATE NOT NULL,
			    gross_amount_krw BIGINT NOT NULL CHECK (gross_amount_krw > 0),
			    expected_fee_krw BIGINT NOT NULL CHECK (expected_fee_krw >= 0),
			    order_status VARCHAR(24) NOT NULL,
			    external_tx_uuid UUID NOT NULL,
			    payload_json TEXT NOT NULL
			)""");
		exec(conn, """
			CREATE UNIQUE INDEX idx_orders_cov
			    ON delivery_orders (tenant_id, business_date, order_id)
			    INCLUDE (gross_amount_krw, expected_fee_krw, order_status)""");

		exec(conn, """
			CREATE TABLE ledger_entries (
			    ledger_entry_id UUID PRIMARY KEY,
			    tenant_id UUID NOT NULL,
			    business_date DATE NOT NULL,
			    order_id UUID NOT NULL,
			    entry_type VARCHAR(16) NOT NULL CHECK (entry_type IN ('ORIGINAL', 'REVERSAL')),
			    total_debit_krw BIGINT NOT NULL CHECK (total_debit_krw > 0),
			    total_credit_krw BIGINT NOT NULL CHECK (total_credit_krw > 0),
			    memo TEXT NOT NULL
			)""");
		exec(conn, """
			CREATE INDEX idx_ledger_entries_cov
			    ON ledger_entries (tenant_id, business_date, order_id, ledger_entry_id)
			    INCLUDE (entry_type, total_debit_krw, total_credit_krw)""");

		exec(conn, """
			CREATE TABLE ledger_lines (
			    ledger_entry_id UUID NOT NULL REFERENCES ledger_entries (ledger_entry_id) ON DELETE CASCADE,
			    line_no INT NOT NULL CHECK (line_no > 0),
			    tenant_id UUID NOT NULL,
			    business_date DATE NOT NULL,
			    order_id UUID NOT NULL,
			    account_code VARCHAR(32) NOT NULL,
			    side VARCHAR(8) NOT NULL CHECK (side IN ('DEBIT', 'CREDIT')),
			    amount_krw BIGINT NOT NULL CHECK (amount_krw > 0),
			    PRIMARY KEY (ledger_entry_id, line_no)
			)""");
		exec(conn, """
			CREATE INDEX idx_ledger_lines_cov
			    ON ledger_lines (tenant_id, business_date, order_id, ledger_entry_id, line_no)
			    INCLUDE (account_code, side, amount_krw)""");
		exec(conn, "CREATE INDEX idx_ledger_lines_entry_fk ON ledger_lines (ledger_entry_id)");

		exec(conn, """
			CREATE TABLE erp_vouchers (
			    voucher_id UUID PRIMARY KEY,
			    tenant_id UUID NOT NULL,
			    business_date DATE NOT NULL,
			    order_id UUID NOT NULL,
			    voucher_status VARCHAR(24) NOT NULL,
			    amount_krw BIGINT NOT NULL CHECK (amount_krw > 0),
			    external_tx_uuid UUID NOT NULL,
			    erp_ref_code VARCHAR(64) NOT NULL
			)""");
		exec(conn, """
			CREATE INDEX idx_vouchers_cov
			    ON erp_vouchers (tenant_id, business_date, order_id, voucher_id)
			    INCLUDE (voucher_status, amount_krw)""");

		exec(conn, """
			CREATE TABLE pg_settlements (
			    payout_id UUID PRIMARY KEY,
			    tenant_id UUID NOT NULL,
			    settlement_date DATE NOT NULL,
			    order_business_date DATE NOT NULL,
			    order_id UUID NOT NULL,
			    settled_amount_krw BIGINT NOT NULL CHECK (settled_amount_krw > 0),
			    fee_krw BIGINT NOT NULL CHECK (fee_krw >= 0),
			    vat_krw BIGINT NOT NULL CHECK (vat_krw >= 0),
			    external_tx_uuid UUID NOT NULL,
			    pg_provider VARCHAR(32) NOT NULL
			)""");
		exec(conn, """
			CREATE INDEX idx_pg_settlements_cov
			    ON pg_settlements (tenant_id, settlement_date, order_id, payout_id)
			    INCLUDE (order_business_date, settled_amount_krw, fee_krw, vat_krw)""");
	}

	/**
	 * EXP-04 2x2 Factorial Cell Provisioner:
	 * - partitioned=false (A0 flat) vs partitioned=true (A1 monthly RANGE partitions for months..months+overflow, NO DEFAULT)
	 * - covering=false (B0 plain composite B-tree) vs covering=true (B1 covering INCLUDE B-tree)
	 * Includes identical (order_id), (business_date, ledger_entry_id) FK index, and (external_tx_uuid) UUIDv4 index.
	 */
	public void provisionExp04Cell(
		Connection conn,
		String schemaName,
		boolean partitioned,
		boolean covering,
		LocalDate firstMonthStart,
		int totalMonths
	) throws SQLException {
		exec(conn, "DROP SCHEMA IF EXISTS " + schemaName + " CASCADE");
		exec(conn, "CREATE SCHEMA " + schemaName);
		exec(conn, "SET search_path TO " + schemaName + ", public");

		String partByBiz = partitioned ? " PARTITION BY RANGE (business_date)" : "";
		String partBySettle = partitioned ? " PARTITION BY RANGE (settlement_date)" : "";

		exec(conn, """
			CREATE TABLE delivery_orders (
			    business_date DATE NOT NULL,
			    order_id UUID NOT NULL,
			    tenant_id UUID NOT NULL,
			    gross_amount_krw BIGINT NOT NULL CHECK (gross_amount_krw > 0),
			    expected_fee_krw BIGINT NOT NULL CHECK (expected_fee_krw >= 0),
			    order_status VARCHAR(24) NOT NULL,
			    external_tx_uuid UUID NOT NULL,
			    payload_json TEXT NOT NULL,
			    PRIMARY KEY (business_date, order_id)
			)""" + partByBiz);

		exec(conn, """
			CREATE TABLE ledger_entries (
			    business_date DATE NOT NULL,
			    ledger_entry_id UUID NOT NULL,
			    tenant_id UUID NOT NULL,
			    order_id UUID NOT NULL,
			    entry_type VARCHAR(16) NOT NULL,
			    total_debit_krw BIGINT NOT NULL CHECK (total_debit_krw > 0),
			    total_credit_krw BIGINT NOT NULL CHECK (total_credit_krw > 0),
			    memo TEXT NOT NULL,
			    PRIMARY KEY (business_date, ledger_entry_id)
			)""" + partByBiz);

		exec(conn, """
			CREATE TABLE ledger_lines (
			    business_date DATE NOT NULL,
			    ledger_entry_id UUID NOT NULL,
			    line_no INT NOT NULL,
			    tenant_id UUID NOT NULL,
			    order_id UUID NOT NULL,
			    account_code VARCHAR(32) NOT NULL,
			    side VARCHAR(8) NOT NULL CHECK (side IN ('DEBIT', 'CREDIT')),
			    amount_krw BIGINT NOT NULL CHECK (amount_krw > 0),
			    PRIMARY KEY (business_date, ledger_entry_id, line_no),
			    FOREIGN KEY (business_date, ledger_entry_id)
			        REFERENCES ledger_entries (business_date, ledger_entry_id) ON DELETE CASCADE
			)""" + partByBiz);

		exec(conn, """
			CREATE TABLE erp_vouchers (
			    business_date DATE NOT NULL,
			    voucher_id UUID NOT NULL,
			    tenant_id UUID NOT NULL,
			    order_id UUID NOT NULL,
			    voucher_status VARCHAR(24) NOT NULL,
			    amount_krw BIGINT NOT NULL CHECK (amount_krw > 0),
			    external_tx_uuid UUID NOT NULL,
			    erp_ref_code VARCHAR(64) NOT NULL,
			    PRIMARY KEY (business_date, voucher_id)
			)""" + partByBiz);

		exec(conn, """
			CREATE TABLE pg_settlements (
			    settlement_date DATE NOT NULL,
			    payout_id UUID NOT NULL,
			    tenant_id UUID NOT NULL,
			    order_business_date DATE NOT NULL,
			    order_id UUID NOT NULL,
			    settled_amount_krw BIGINT NOT NULL CHECK (settled_amount_krw > 0),
			    fee_krw BIGINT NOT NULL CHECK (fee_krw >= 0),
			    vat_krw BIGINT NOT NULL CHECK (vat_krw >= 0),
			    external_tx_uuid UUID NOT NULL,
			    pg_provider VARCHAR(32) NOT NULL,
			    PRIMARY KEY (settlement_date, payout_id)
			)""" + partBySettle);

		if (partitioned) {
			for (int m = 0; m < totalMonths; m++) {
				LocalDate from = firstMonthStart.plusMonths(m);
				LocalDate to = from.plusMonths(1);
				String suf = "m_" + YM_FMT.format(from);
				for (String tbl : new String[]{"delivery_orders", "ledger_entries", "ledger_lines", "erp_vouchers", "pg_settlements"}) {
					exec(conn, "CREATE TABLE " + tbl + "_" + suf + " PARTITION OF " + tbl
						+ " FOR VALUES FROM ('" + from + "') TO ('" + to + "')");
				}
			}
		}

		// Factor B: plain composite B-tree (B0) vs covering INCLUDE B-tree (B1)
		if (covering) {
			exec(conn, "CREATE INDEX idx_exp04_orders ON delivery_orders (tenant_id, business_date, order_id) INCLUDE (gross_amount_krw, expected_fee_krw, order_status)");
			exec(conn, "CREATE INDEX idx_exp04_entries ON ledger_entries (tenant_id, business_date, order_id, ledger_entry_id) INCLUDE (entry_type, total_debit_krw, total_credit_krw)");
			exec(conn, "CREATE INDEX idx_exp04_lines ON ledger_lines (tenant_id, business_date, order_id, ledger_entry_id, line_no) INCLUDE (account_code, side, amount_krw)");
			exec(conn, "CREATE INDEX idx_exp04_vouchers ON erp_vouchers (tenant_id, business_date, order_id, voucher_id) INCLUDE (voucher_status, amount_krw)");
			exec(conn, "CREATE INDEX idx_exp04_pg ON pg_settlements (tenant_id, settlement_date, order_id, payout_id) INCLUDE (order_business_date, settled_amount_krw, fee_krw, vat_krw)");
		} else {
			exec(conn, "CREATE INDEX idx_exp04_orders ON delivery_orders (tenant_id, business_date, order_id)");
			exec(conn, "CREATE INDEX idx_exp04_entries ON ledger_entries (tenant_id, business_date, order_id, ledger_entry_id)");
			exec(conn, "CREATE INDEX idx_exp04_lines ON ledger_lines (tenant_id, business_date, order_id, ledger_entry_id, line_no)");
			exec(conn, "CREATE INDEX idx_exp04_vouchers ON erp_vouchers (tenant_id, business_date, order_id, voucher_id)");
			exec(conn, "CREATE INDEX idx_exp04_pg ON pg_settlements (tenant_id, settlement_date, order_id, payout_id)");
		}

		// Identical auxiliary / FK / W2 non-pruning / W3 UUIDv4 secondary indexes across all 4 cells
		exec(conn, "CREATE INDEX idx_exp04_orders_oid ON delivery_orders (order_id)");
		exec(conn, "CREATE INDEX idx_exp04_orders_ext_uuid ON delivery_orders (external_tx_uuid)");
		exec(conn, "CREATE INDEX idx_exp04_lines_fk ON ledger_lines (business_date, ledger_entry_id)");
		exec(conn, "CREATE INDEX idx_exp04_vouchers_ext_uuid ON erp_vouchers (external_tx_uuid)");
		exec(conn, "CREATE INDEX idx_exp04_pg_ext_uuid ON pg_settlements (external_tx_uuid)");
	}

	/**
	 * External PostgreSQL COPY loader decoupling data loading from read benchmarks, followed by VACUUM (FREEZE, ANALYZE).
	 */
	public void bulkCopyDataset(Connection conn, String schemaName, GeneratedDataset ds) throws SQLException {
		exec(conn, "SET search_path TO " + schemaName + ", public");
		CopyManager copy = conn.unwrap(PGConnection.class).getCopyAPI();

		copyRows(copy,
			"COPY delivery_orders (order_id, tenant_id, business_date, gross_amount_krw, expected_fee_krw, order_status, external_tx_uuid, payload_json) FROM STDIN (FORMAT CSV)",
			buildOrdersCsv(ds));
		copyRows(copy,
			"COPY ledger_entries (ledger_entry_id, tenant_id, business_date, order_id, entry_type, total_debit_krw, total_credit_krw, memo) FROM STDIN (FORMAT CSV)",
			buildEntriesCsv(ds));
		copyRows(copy,
			"COPY ledger_lines (ledger_entry_id, line_no, tenant_id, business_date, order_id, account_code, side, amount_krw) FROM STDIN (FORMAT CSV)",
			buildLinesCsv(ds));
		copyRows(copy,
			"COPY erp_vouchers (voucher_id, tenant_id, business_date, order_id, voucher_status, amount_krw, external_tx_uuid, erp_ref_code) FROM STDIN (FORMAT CSV)",
			buildVouchersCsv(ds));
		copyRows(copy,
			"COPY pg_settlements (payout_id, tenant_id, settlement_date, order_business_date, order_id, settled_amount_krw, fee_krw, vat_krw, external_tx_uuid, pg_provider) FROM STDIN (FORMAT CSV)",
			buildPgCsv(ds));
	}

	public void vacuumFreezeAnalyze(DataSource adminDataSource, String schemaName) throws SQLException {
		try (Connection conn = adminDataSource.getConnection()) {
			conn.setAutoCommit(true);
			exec(conn, "SET search_path TO " + schemaName + ", public");
			for (String tbl : new String[]{"delivery_orders", "ledger_entries", "ledger_lines", "erp_vouchers", "pg_settlements"}) {
				exec(conn, "VACUUM (FREEZE, ANALYZE) " + tbl);
			}
		}
	}

	private static void copyRows(CopyManager copy, String sql, String csv) throws SQLException {
		if (csv.isEmpty()) {
			return;
		}
		try {
			copy.copyIn(sql, new StringReader(csv));
		} catch (Exception e) {
			throw new SQLException("COPY failed for: " + sql, e);
		}
	}

	private static String buildOrdersCsv(GeneratedDataset ds) {
		StringBuilder sb = new StringBuilder(ds.orders().size() * 128);
		for (OrderRow r : ds.orders()) {
			sb.append(r.orderId()).append(',')
				.append(r.tenantId()).append(',')
				.append(r.businessDate()).append(',')
				.append(r.grossAmountKrw()).append(',')
				.append(r.expectedFeeKrw()).append(',')
				.append(r.orderStatus()).append(',')
				.append(r.externalTxUuid()).append(',')
				.append('"').append(r.payloadJson().replace("\"", "\"\"")).append('"')
				.append('\n');
		}
		return sb.toString();
	}

	private static String buildEntriesCsv(GeneratedDataset ds) {
		StringBuilder sb = new StringBuilder(ds.ledgerEntries().size() * 120);
		for (LedgerEntryRow r : ds.ledgerEntries()) {
			sb.append(r.ledgerEntryId()).append(',')
				.append(r.tenantId()).append(',')
				.append(r.businessDate()).append(',')
				.append(r.orderId()).append(',')
				.append(r.entryType()).append(',')
				.append(r.totalDebitKrw()).append(',')
				.append(r.totalCreditKrw()).append(',')
				.append(r.memo())
				.append('\n');
		}
		return sb.toString();
	}

	private static String buildLinesCsv(GeneratedDataset ds) {
		StringBuilder sb = new StringBuilder(ds.ledgerLines().size() * 110);
		for (LedgerLineRow r : ds.ledgerLines()) {
			sb.append(r.ledgerEntryId()).append(',')
				.append(r.lineNo()).append(',')
				.append(r.tenantId()).append(',')
				.append(r.businessDate()).append(',')
				.append(r.orderId()).append(',')
				.append(r.accountCode()).append(',')
				.append(r.side()).append(',')
				.append(r.amountKrw())
				.append('\n');
		}
		return sb.toString();
	}

	private static String buildVouchersCsv(GeneratedDataset ds) {
		StringBuilder sb = new StringBuilder(ds.vouchers().size() * 120);
		for (VoucherRow r : ds.vouchers()) {
			sb.append(r.voucherId()).append(',')
				.append(r.tenantId()).append(',')
				.append(r.businessDate()).append(',')
				.append(r.orderId()).append(',')
				.append(r.voucherStatus()).append(',')
				.append(r.amountKrw()).append(',')
				.append(r.externalTxUuid()).append(',')
				.append(r.erpRefCode())
				.append('\n');
		}
		return sb.toString();
	}

	private static String buildPgCsv(GeneratedDataset ds) {
		StringBuilder sb = new StringBuilder(ds.pgSettlements().size() * 130);
		for (PgSettlementRow r : ds.pgSettlements()) {
			sb.append(r.payoutId()).append(',')
				.append(r.tenantId()).append(',')
				.append(r.settlementDate()).append(',')
				.append(r.orderBusinessDate()).append(',')
				.append(r.orderId()).append(',')
				.append(r.settledAmountKrw()).append(',')
				.append(r.feeKrw()).append(',')
				.append(r.vatKrw()).append(',')
				.append(r.externalTxUuid()).append(',')
				.append(r.pgProvider())
				.append('\n');
		}
		return sb.toString();
	}

	public static void exec(Connection conn, String sql) throws SQLException {
		try (Statement st = conn.createStatement()) {
			st.execute(sql);
		}
	}
}
