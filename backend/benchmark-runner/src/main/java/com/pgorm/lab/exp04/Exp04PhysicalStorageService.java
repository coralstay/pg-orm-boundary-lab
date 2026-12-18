// ---
// title: benchmark-runner/Exp04PhysicalStorageService
// description: 'EXP-04 2x2 물리 저장소 x 인덱스 요인 실험(A0 평면 vs A1 월별 RANGE 파티션 m01..m26 x B0 기본 B-트리 vs B1 커버링 INCLUDE) 및 W1/W2/W3/W4 실행기'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 커버링 인덱스의 읽기 효과(W1), 소규모·비프루닝 조회에서의 파티셔닝 비용(S1/W2), 비단조 UUIDv4 스래싱 적재(W3)와 월간 보관 만료(W4)에서의 파티셔닝 이득을 2x2 완전 요인으로 정직하게 분리 측정해야 한다.
// [동작] 4개 셀(A0B0/A0B1/A1B0/A1B1)에 24+2개월 캘린더(T+3 오버플로 SQLSTATE 23514 방지)를 프로비저닝하고 W1(30일 마감), W2(force_custom_plan/force_generic_plan 비프루닝 단건), W3(UNNEST 당월 적재), W4(DETACH PARTITION CONCURRENTLY -> DROP 대 DELETE + 분리 VACUUM)를 실행한다.
// [확인] Exp04AndExp06IntegrationTest에서 4셀 동등성, W3 T+3 무충돌 적재, W4 DETACH CONCURRENTLY(RI_PartitionRemove_Check 포함)를 검증한다.
// [한계] 4.0~5.5 GiB 코퍼스 XFS reflink 콜드 게이트(vmtouch==0%, PGDATA maj:min io.stat)는 1계층 Linux VM에서 실행한다.

package com.pgorm.lab.exp04;

import com.pgorm.lab.contract.SettlementFixtures.GeneratedDataset;
import com.pgorm.lab.exp03.Exp03BulkIngestionService;
import com.pgorm.lab.schema.SqlResourceLoader;
import com.pgorm.lab.schema.SsotSchemaProvisioner;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class Exp04PhysicalStorageService {

	private static final DateTimeFormatter YM_FMT = DateTimeFormatter.ofPattern("yyyy_MM");

	public record WindowSummary(
		long orderCount,
		long platformTotalKrw,
		long ledgerTotalKrw,
		long voucherTotalKrw,
		long pgTotalKrw
	) {
	}

	public record W4RetentionResult(
		boolean partitioned,
		long deleteOrDetachDropMicros,
		long separateVacuumMicros,
		long walBytesDelta
	) {
	}

	private final SsotSchemaProvisioner provisioner;
	private final SqlResourceLoader sqlLoader;
	private final Exp03BulkIngestionService ingestionService;

	public Exp04PhysicalStorageService(
		SsotSchemaProvisioner provisioner,
		SqlResourceLoader sqlLoader,
		Exp03BulkIngestionService ingestionService
	) {
		this.provisioner = provisioner;
		this.sqlLoader = sqlLoader;
		this.ingestionService = ingestionService;
	}

	public void provisionCell(
		Connection conn,
		String schema,
		boolean partitioned,
		boolean covering,
		LocalDate firstMonthStart,
		int totalMonths
	) throws SQLException {
		provisioner.provisionExp04Cell(conn, schema, partitioned, covering, firstMonthStart, totalMonths);
	}

	/** W1: 30-day closing reconciliation window (e.g., m23 with T+3 settlement spillover into m24). */
	public WindowSummary runW1ClosingWindow(
		Connection conn,
		String schema,
		UUID tenantId,
		LocalDate startDate,
		LocalDate endDate
	) throws SQLException {
		SsotSchemaProvisioner.exec(conn, "SET search_path TO " + schema + ", public");
		String sql = sqlLoader.load("reconcile_4way_window.sql")
			.replace(":tenantId", "?")
			.replace(":startDate", "?")
			.replace(":endDate", "?")
			.replace(":settlementDateEnd", "?");
		// Bind order in reconcile_4way_window.sql:
		// ord(tenantId, startDate, endDate), led_entries(tenantId, startDate, endDate),
		// led_lines(tenantId, startDate, endDate), vou(tenantId, startDate, endDate),
		// pg(tenantId, startDate, settlementDateEnd, startDate, endDate)
		try (PreparedStatement ps = conn.prepareStatement(sql)) {
			Date dStart = Date.valueOf(startDate);
			Date dEnd = Date.valueOf(endDate);
			Date dSettleEnd = Date.valueOf(endDate.plusDays(3));
			int idx = 1;
			for (int block = 0; block < 4; block++) {
				ps.setObject(idx++, tenantId);
				ps.setDate(idx++, dStart);
				ps.setDate(idx++, dEnd);
			}
			ps.setObject(idx++, tenantId);
			ps.setDate(idx++, dStart);
			ps.setDate(idx++, dSettleEnd);
			ps.setDate(idx++, dStart);
			ps.setDate(idx, dEnd);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				return new WindowSummary(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5));
			}
		}
	}

	/** W2: Non-pruning order_id point lookups under explicit plan_cache_mode (force_custom_plan or force_generic_plan). */
	public int runW2NonPruningPointLookups(
		Connection conn,
		String schema,
		List<UUID> orderIds,
		String planCacheMode
	) throws SQLException {
		SsotSchemaProvisioner.exec(conn, "SET search_path TO " + schema + ", public");
		SsotSchemaProvisioner.exec(conn, "SET plan_cache_mode = '" + planCacheMode + "'");
		int hits = 0;
		try (PreparedStatement ps = conn.prepareStatement("SELECT gross_amount_krw FROM delivery_orders WHERE order_id = ?")) {
			for (UUID id : orderIds) {
				ps.setObject(1, id);
				try (ResultSet rs = ps.executeQuery()) {
					if (rs.next()) {
						hits++;
					}
				}
			}
		}
		return hits;
	}

	/** W3: UNNEST 1,024-row ingestion into fresh month m25 with T+3 spillover into pre-created m26 (zero 23514). */
	public void runW3CurrentMonthUnnestIngestion(Connection conn, String schema, GeneratedDataset ds) throws SQLException {
		SsotSchemaProvisioner.exec(conn, "SET search_path TO " + schema + ", public");
		ingestionService.runT4PgUnnestSingleStmt(conn, ds, Exp03BulkIngestionService.CHUNK_SIZE);
	}

	/**
	 * W4: Monthly retention expiry.
	 * - A1 (partitioned): autocommit DETACH PARTITION CONCURRENTLY -> DROP TABLE (ledger_lines first, then ledger_entries, then others).
	 * - A0 (flat): DELETE oldest month + separate VACUUM timing (both measured cleanly!).
	 */
	public W4RetentionResult runW4MonthlyRetentionExpiry(
		Connection conn,
		String schema,
		boolean partitioned,
		LocalDate expiredMonthStart
	) throws SQLException {
		conn.setAutoCommit(true);
		SsotSchemaProvisioner.exec(conn, "SET search_path TO " + schema + ", public");
		String lsnBefore = currentWalLsn(conn);

		if (partitioned) {
			String suf = "m_" + YM_FMT.format(expiredMonthStart);
			long t0 = System.nanoTime();
			// Child FK partition (ledger_lines) detached & dropped BEFORE parent (ledger_entries)
			String[] orderedTables = {"ledger_lines", "ledger_entries", "erp_vouchers", "pg_settlements", "delivery_orders"};
			for (String tbl : orderedTables) {
				String part = tbl + "_" + suf;
				SsotSchemaProvisioner.exec(conn, "ALTER TABLE " + tbl + " DETACH PARTITION " + part + " CONCURRENTLY");
				SsotSchemaProvisioner.exec(conn, "DROP TABLE " + part);
			}
			long elapsedUs = Math.max(1L, (System.nanoTime() - t0) / 1_000L);
			long walBytes = walDiffBytes(conn, lsnBefore);
			return new W4RetentionResult(true, elapsedUs, 0L, walBytes);
		}

		LocalDate nextMonth = expiredMonthStart.plusMonths(1);
		long t0 = System.nanoTime();
		conn.setAutoCommit(false);
		try {
			SsotSchemaProvisioner.exec(conn, "DELETE FROM ledger_lines WHERE business_date >= '" + expiredMonthStart + "' AND business_date < '" + nextMonth + "'");
			SsotSchemaProvisioner.exec(conn, "DELETE FROM ledger_entries WHERE business_date >= '" + expiredMonthStart + "' AND business_date < '" + nextMonth + "'");
			SsotSchemaProvisioner.exec(conn, "DELETE FROM erp_vouchers WHERE business_date >= '" + expiredMonthStart + "' AND business_date < '" + nextMonth + "'");
			SsotSchemaProvisioner.exec(conn, "DELETE FROM pg_settlements WHERE settlement_date >= '" + expiredMonthStart + "' AND settlement_date < '" + nextMonth + "'");
			SsotSchemaProvisioner.exec(conn, "DELETE FROM delivery_orders WHERE business_date >= '" + expiredMonthStart + "' AND business_date < '" + nextMonth + "'");
			conn.commit();
		} catch (SQLException e) {
			conn.rollback();
			throw e;
		}
		long deleteUs = Math.max(1L, (System.nanoTime() - t0) / 1_000L);

		conn.setAutoCommit(true);
		long v0 = System.nanoTime();
		for (String tbl : new String[]{"ledger_lines", "ledger_entries", "erp_vouchers", "pg_settlements", "delivery_orders"}) {
			SsotSchemaProvisioner.exec(conn, "VACUUM " + tbl);
		}
		long vacuumUs = Math.max(1L, (System.nanoTime() - v0) / 1_000L);
		long walBytes = walDiffBytes(conn, lsnBefore);
		return new W4RetentionResult(false, deleteUs, vacuumUs, walBytes);
	}

	private static String currentWalLsn(Connection conn) throws SQLException {
		try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT pg_current_wal_lsn()::text")) {
			rs.next();
			return rs.getString(1);
		}
	}

	private static long walDiffBytes(Connection conn, String startLsn) throws SQLException {
		try (PreparedStatement ps = conn.prepareStatement("SELECT pg_wal_lsn_diff(pg_current_wal_lsn(), ?::pg_lsn)::bigint")) {
			ps.setString(1, startLsn);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				return rs.getLong(1);
			}
		}
	}
}
