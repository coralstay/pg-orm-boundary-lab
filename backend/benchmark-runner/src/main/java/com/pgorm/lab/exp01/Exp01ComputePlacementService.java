// ---
// title: benchmark-runner/Exp01ComputePlacementService
// description: 'EXP-01 연산 배치 3종 구현: T1 단일 패스 DB 집합 푸시다운, T2 앱 해시 조인, T3 단일 커넥션 8-포털 V3 스트리밍 병합 조인'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 동일한 5개 팩트 테이블·커버링 INCLUDE 인덱스 조건에서 연산 실행 위치(DB 푸시다운 vs 앱 해시 vs 앱 8-포털 스트리밍 병합)만 분리 비교하기 위한 프로토타입이다.
// [동작] T1(NamedParameterJdbcTemplate 단일 패스 CTE, fetchSize 미명시), T2(원시 PreparedStatement fetchSize=2000 + HashMap), T3(단일 autoCommit=false 커넥션 내 8개 V3 포털 + 4-way 최소 힙, 결과 불일치 목록 O(K))을 실행한다.
// [확인] Exp01AndExp02IntegrationTest에서 N=400·T=8 8종 1원·1건 동등성과 delivery_orders 1개 테이블(T3) EXPLAIN 스모크를 검증한다.
// [한계] 비용 중단으로 1계층 미실행; T1 대 T2/T3 접근 비대칭, T2 여분 컬럼·ORDER BY, 4/5 테이블 EXPLAIN·c=4·d=25%·work_mem=1MB·parallel=2·종단 간 영속화 분리는 미구현·미검증.

package com.pgorm.lab.exp01;

import com.pgorm.lab.contract.DiscrepancyType;
import com.pgorm.lab.contract.MoneyKrw;
import com.pgorm.lab.contract.ReconciliationCore;
import com.pgorm.lab.contract.SettlementFixtures.DiscrepancyRecord;
import com.pgorm.lab.contract.SettlementFixtures.LedgerEntryRow;
import com.pgorm.lab.contract.SettlementFixtures.LedgerLineRow;
import com.pgorm.lab.contract.SettlementFixtures.OrderRow;
import com.pgorm.lab.contract.SettlementFixtures.PgSettlementRow;
import com.pgorm.lab.contract.SettlementFixtures.ReconciliationResult;
import com.pgorm.lab.contract.SettlementFixtures.VoucherRow;
import com.pgorm.lab.contract.UuidV7Generator;
import com.pgorm.lab.schema.SqlResourceLoader;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class Exp01ComputePlacementService {

	public static final int STREAM_FETCH_SIZE = 2000;

	private final DataSource dataSource;
	private final SqlResourceLoader sqlLoader;

	public Exp01ComputePlacementService(DataSource dataSource, SqlResourceLoader sqlLoader) {
		this.dataSource = dataSource;
		this.sqlLoader = sqlLoader;
	}

	/** T1-DB-PUSHDOWN: fetchSize=0 (non-portal FETCH_ALL) single-pass CTE returning 1 SUMMARY + 0..K DISCREPANCY rows. */
	public ReconciliationResult runT1DbPushdown(UUID tenantId, LocalDate businessDate) {
		String sql = sqlLoader.load("reconcile_4way_single_pass.sql");
		NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(dataSource);
		MapSqlParameterSource params = new MapSqlParameterSource()
			.addValue("tenantId", tenantId)
			.addValue("businessDate", businessDate)
			.addValue("settlementDateEnd", businessDate.plusDays(3));

		long[] summary = new long[5]; // orderCount, platform, ledger, voucher, pg
		List<DiscrepancyRecord> discrepancies = new ArrayList<>();

		jdbc.query(sql, params, rs -> {
			String kind = rs.getString("row_kind");
			if ("SUMMARY".equals(kind)) {
				summary[0] = rs.getLong("order_count");
				summary[1] = rs.getLong("platform_total_krw");
				summary[2] = rs.getLong("ledger_total_krw");
				summary[3] = rs.getLong("voucher_total_krw");
				summary[4] = rs.getLong("pg_total_krw");
			} else {
				discrepancies.add(new DiscrepancyRecord(
					tenantId,
					rs.getObject("order_id", UUID.class),
					DiscrepancyType.valueOf(rs.getString("discrepancy_type")),
					rs.getLong("expected_krw"),
					rs.getLong("actual_krw"),
					rs.getLong("diff_krw")
				));
			}
		});
		Collections.sort(discrepancies);
		return new ReconciliationResult(
			tenantId,
			businessDate,
			(int) summary[0],
			summary[1],
			summary[2],
			summary[3],
			summary[4],
			List.copyOf(discrepancies)
		);
	}

	/** T2-APP-HASHJOIN: single read-only autoCommit=false connection with fetchSize=2000 streaming cursors + HashMap join. */
	public ReconciliationResult runT2AppHashJoin(UUID tenantId, LocalDate businessDate) throws SQLException {
		List<OrderRow> orders = new ArrayList<>();
		List<LedgerEntryRow> entries = new ArrayList<>();
		List<LedgerLineRow> lines = new ArrayList<>();
		List<VoucherRow> vouchers = new ArrayList<>();
		List<PgSettlementRow> pgRows = new ArrayList<>();

		try (Connection conn = dataSource.getConnection()) {
			conn.setAutoCommit(false);
			conn.setReadOnly(true);
			try {
				try (PreparedStatement ps = preparePortal(conn,
					"SELECT tenant_id, business_date, order_id, gross_amount_krw, expected_fee_krw, order_status "
						+ "FROM delivery_orders WHERE tenant_id = ? AND business_date = ? ORDER BY order_id ASC")) {
					ps.setObject(1, tenantId);
					ps.setDate(2, Date.valueOf(businessDate));
					try (ResultSet rs = ps.executeQuery()) {
						while (rs.next()) {
							orders.add(new OrderRow(
								rs.getObject(1, UUID.class),
								rs.getDate(2).toLocalDate(),
								rs.getObject(3, UUID.class),
								rs.getLong(4),
								rs.getLong(5),
								rs.getString(6)
							));
						}
					}
				}
				try (PreparedStatement ps = preparePortal(conn,
					"SELECT tenant_id, business_date, order_id, ledger_entry_id, entry_type, total_debit_krw, total_credit_krw "
						+ "FROM ledger_entries WHERE tenant_id = ? AND business_date = ? ORDER BY order_id ASC, ledger_entry_id ASC")) {
					ps.setObject(1, tenantId);
					ps.setDate(2, Date.valueOf(businessDate));
					try (ResultSet rs = ps.executeQuery()) {
						while (rs.next()) {
							entries.add(new LedgerEntryRow(
								rs.getObject(1, UUID.class),
								rs.getDate(2).toLocalDate(),
								rs.getObject(3, UUID.class),
								rs.getObject(4, UUID.class),
								rs.getString(5),
								rs.getLong(6),
								rs.getLong(7)
							));
						}
					}
				}
				try (PreparedStatement ps = preparePortal(conn,
					"SELECT tenant_id, business_date, order_id, ledger_entry_id, line_no, account_code, side, amount_krw "
						+ "FROM ledger_lines WHERE tenant_id = ? AND business_date = ? ORDER BY order_id ASC, ledger_entry_id ASC, line_no ASC")) {
					ps.setObject(1, tenantId);
					ps.setDate(2, Date.valueOf(businessDate));
					try (ResultSet rs = ps.executeQuery()) {
						while (rs.next()) {
							lines.add(new LedgerLineRow(
								rs.getObject(1, UUID.class),
								rs.getDate(2).toLocalDate(),
								rs.getObject(3, UUID.class),
								rs.getObject(4, UUID.class),
								rs.getInt(5),
								rs.getString(6),
								rs.getString(7),
								rs.getLong(8)
							));
						}
					}
				}
				try (PreparedStatement ps = preparePortal(conn,
					"SELECT tenant_id, business_date, order_id, voucher_id, voucher_status, amount_krw "
						+ "FROM erp_vouchers WHERE tenant_id = ? AND business_date = ? ORDER BY order_id ASC, voucher_id ASC")) {
					ps.setObject(1, tenantId);
					ps.setDate(2, Date.valueOf(businessDate));
					try (ResultSet rs = ps.executeQuery()) {
						while (rs.next()) {
							vouchers.add(new VoucherRow(
								rs.getObject(1, UUID.class),
								rs.getDate(2).toLocalDate(),
								rs.getObject(3, UUID.class),
								rs.getObject(4, UUID.class),
								rs.getString(5),
								rs.getLong(6)
							));
						}
					}
				}
				for (int lag = 0; lag <= 3; lag++) {
					LocalDate settleDay = businessDate.plusDays(lag);
					try (PreparedStatement ps = preparePortal(conn,
						"SELECT tenant_id, settlement_date, order_business_date, order_id, payout_id, settled_amount_krw, fee_krw, vat_krw "
							+ "FROM pg_settlements WHERE tenant_id = ? AND settlement_date = ? AND order_business_date = ? "
							+ "ORDER BY order_id ASC, payout_id ASC")) {
						ps.setObject(1, tenantId);
						ps.setDate(2, Date.valueOf(settleDay));
						ps.setDate(3, Date.valueOf(businessDate));
						try (ResultSet rs = ps.executeQuery()) {
							while (rs.next()) {
								pgRows.add(new PgSettlementRow(
									rs.getObject(1, UUID.class),
									rs.getDate(2).toLocalDate(),
									rs.getDate(3).toLocalDate(),
									rs.getObject(4, UUID.class),
									rs.getObject(5, UUID.class),
									rs.getLong(6),
									rs.getLong(7),
									rs.getLong(8)
								));
							}
						}
					}
				}
			} finally {
				conn.commit();
			}
		}
		return ReconciliationCore.reconcileHashJoin(tenantId, businessDate, orders, entries, lines, vouchers, pgRows);
	}

	/**
	 * T3-APP-MERGEJOIN: Single autoCommit=false read-only connection holding 8 concurrent V3 Extended Query Protocol
	 * named portals (4 main tables + 4 pg_settlements lag dates D..D+3 merged via 4-way UuidV7Generator.compareUnsigned min-heap).
	 * Join state is O(1); output discrepancy list accumulates O(K).
	 */
	public ReconciliationResult runT3AppStreamingMergeJoin(UUID tenantId, LocalDate businessDate) throws SQLException {
		List<DiscrepancyRecord> discrepancies = new ArrayList<>();
		int orderCount = 0;
		long platformTotal = 0L;
		long ledgerTotal = 0L;
		long voucherTotal = 0L;
		long pgTotal = 0L;

		try (Connection conn = dataSource.getConnection()) {
			conn.setAutoCommit(false);
			conn.setReadOnly(true);
			try (
				PreparedStatement psOrders = preparePortal(conn,
					"SELECT order_id, gross_amount_krw, expected_fee_krw FROM delivery_orders "
						+ "WHERE tenant_id = ? AND business_date = ? ORDER BY order_id ASC");
				PreparedStatement psEntries = preparePortal(conn,
					"SELECT order_id FROM ledger_entries "
						+ "WHERE tenant_id = ? AND business_date = ? ORDER BY order_id ASC, ledger_entry_id ASC");
				PreparedStatement psLines = preparePortal(conn,
					"SELECT order_id, side, amount_krw FROM ledger_lines "
						+ "WHERE tenant_id = ? AND business_date = ? ORDER BY order_id ASC, ledger_entry_id ASC, line_no ASC");
				PreparedStatement psVouchers = preparePortal(conn,
					"SELECT order_id, amount_krw FROM erp_vouchers "
						+ "WHERE tenant_id = ? AND business_date = ? ORDER BY order_id ASC, voucher_id ASC");
				PreparedStatement psPg0 = preparePgDatePortal(conn, tenantId, businessDate, 0);
				PreparedStatement psPg1 = preparePgDatePortal(conn, tenantId, businessDate, 1);
				PreparedStatement psPg2 = preparePgDatePortal(conn, tenantId, businessDate, 2);
				PreparedStatement psPg3 = preparePgDatePortal(conn, tenantId, businessDate, 3)
			) {
				psOrders.setObject(1, tenantId);
				psOrders.setDate(2, Date.valueOf(businessDate));
				psEntries.setObject(1, tenantId);
				psEntries.setDate(2, Date.valueOf(businessDate));
				psLines.setObject(1, tenantId);
				psLines.setDate(2, Date.valueOf(businessDate));
				psVouchers.setObject(1, tenantId);
				psVouchers.setDate(2, Date.valueOf(businessDate));

				try (
					ResultSet rsOrders = psOrders.executeQuery();
					ResultSet rsEntries = psEntries.executeQuery();
					ResultSet rsLines = psLines.executeQuery();
					ResultSet rsVouchers = psVouchers.executeQuery();
					ResultSet rsPg0 = psPg0.executeQuery();
					ResultSet rsPg1 = psPg1.executeQuery();
					ResultSet rsPg2 = psPg2.executeQuery();
					ResultSet rsPg3 = psPg3.executeQuery()
				) {
					PortalCursor<OrderHead> curOrder = new PortalCursor<>(rsOrders,
						rs -> new OrderHead(rs.getObject(1, UUID.class), rs.getLong(2), rs.getLong(3)));
					PortalCursor<UUID> curEntry = new PortalCursor<>(rsEntries,
						rs -> rs.getObject(1, UUID.class));
					PortalCursor<LineHead> curLine = new PortalCursor<>(rsLines,
						rs -> new LineHead(rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3)));
					PortalCursor<AmountHead> curVoucher = new PortalCursor<>(rsVouchers,
						rs -> new AmountHead(rs.getObject(1, UUID.class), rs.getLong(2)));
					FourWayPgMergeCursor curPg = new FourWayPgMergeCursor(rsPg0, rsPg1, rsPg2, rsPg3);

					while (true) {
						UUID nextId = minUuid(
							curOrder.peek() != null ? curOrder.peek().orderId : null,
							curEntry.peek(),
							curLine.peek() != null ? curLine.peek().orderId : null,
							curVoucher.peek() != null ? curVoucher.peek().orderId : null,
							curPg.peekOrderId()
						);
						if (nextId == null) {
							break;
						}

						boolean hasOrder = false;
						long gross = 0L;
						long expectedFee = 0L;
						while (curOrder.peek() != null && curOrder.peek().orderId.equals(nextId)) {
							OrderHead o = curOrder.poll();
							hasOrder = true;
							gross = MoneyKrw.add(gross, o.grossKrw);
							expectedFee = MoneyKrw.add(expectedFee, o.expectedFeeKrw);
							orderCount++;
							platformTotal = MoneyKrw.add(platformTotal, o.grossKrw);
						}

						boolean hasLedger = false;
						while (curEntry.peek() != null && curEntry.peek().equals(nextId)) {
							curEntry.poll();
							hasLedger = true;
						}
						long debitSum = 0L;
						long creditSum = 0L;
						while (curLine.peek() != null && curLine.peek().orderId.equals(nextId)) {
							LineHead l = curLine.poll();
							hasLedger = true;
							if ("DEBIT".equals(l.side)) {
								debitSum = MoneyKrw.add(debitSum, l.amountKrw);
							} else {
								creditSum = MoneyKrw.add(creditSum, l.amountKrw);
							}
						}
						if (hasLedger) {
							ledgerTotal = MoneyKrw.add(ledgerTotal, debitSum);
						}

						boolean hasVoucher = false;
						long voucherAmt = 0L;
						while (curVoucher.peek() != null && curVoucher.peek().orderId.equals(nextId)) {
							AmountHead v = curVoucher.poll();
							hasVoucher = true;
							voucherAmt = MoneyKrw.add(voucherAmt, v.amountKrw);
						}
						if (hasVoucher) {
							voucherTotal = MoneyKrw.add(voucherTotal, voucherAmt);
						}

						boolean hasPg = false;
						long pgAmt = 0L;
						while (curPg.peekOrderId() != null && curPg.peekOrderId().equals(nextId)) {
							hasPg = true;
							pgAmt = MoneyKrw.add(pgAmt, curPg.pollAmountKrw());
						}
						if (hasPg) {
							pgTotal = MoneyKrw.add(pgTotal, pgAmt);
						}

						ReconciliationCore.evaluateOrder(
							tenantId,
							nextId,
							hasOrder,
							gross,
							expectedFee,
							hasLedger,
							debitSum,
							creditSum,
							hasVoucher,
							voucherAmt,
							hasPg,
							pgAmt,
							discrepancies
						);
					}
				}
			} finally {
				conn.commit();
			}
		}
		Collections.sort(discrepancies);
		return new ReconciliationResult(
			tenantId,
			businessDate,
			orderCount,
			platformTotal,
			ledgerTotal,
			voucherTotal,
			pgTotal,
			List.copyOf(discrepancies)
		);
	}

	/** Diagnostic EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) helper for verifying 0 Sort nodes and Index-Only Scans. */
	public String explainStreamPortalPlan(String tableQuery, UUID tenantId, LocalDate businessDate) throws SQLException {
		try (Connection conn = dataSource.getConnection()) {
			conn.setAutoCommit(false);
			try (PreparedStatement ps = conn.prepareStatement("EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) " + tableQuery)) {
				ps.setObject(1, tenantId);
				ps.setDate(2, Date.valueOf(businessDate));
				try (ResultSet rs = ps.executeQuery()) {
					rs.next();
					return rs.getString(1);
				}
			} finally {
				conn.rollback();
			}
		}
	}

	private static PreparedStatement preparePortal(Connection conn, String sql) throws SQLException {
		PreparedStatement ps = conn.prepareStatement(sql, ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
		ps.setFetchSize(STREAM_FETCH_SIZE);
		return ps;
	}

	private static PreparedStatement preparePgDatePortal(Connection conn, UUID tenantId, LocalDate businessDate, int lagDays)
		throws SQLException {
		PreparedStatement ps = preparePortal(conn,
			"SELECT order_id, settled_amount_krw FROM pg_settlements "
				+ "WHERE tenant_id = ? AND settlement_date = ? AND order_business_date = ? "
				+ "ORDER BY order_id ASC, payout_id ASC");
		ps.setObject(1, tenantId);
		ps.setDate(2, Date.valueOf(businessDate.plusDays(lagDays)));
		ps.setDate(3, Date.valueOf(businessDate));
		return ps;
	}

	private static UUID minUuid(UUID... candidates) {
		UUID best = null;
		for (UUID c : candidates) {
			if (c != null && (best == null || UuidV7Generator.compareUnsigned(c, best) < 0)) {
				best = c;
			}
		}
		return best;
	}

	private record OrderHead(UUID orderId, long grossKrw, long expectedFeeKrw) {
	}

	private record LineHead(UUID orderId, String side, long amountKrw) {
	}

	private record AmountHead(UUID orderId, long amountKrw) {
	}

	@FunctionalInterface
	private interface RowReader<T> {
		T read(ResultSet rs) throws SQLException;
	}

	private static final class PortalCursor<T> {
		private final ResultSet rs;
		private final RowReader<T> reader;
		private T head;

		PortalCursor(ResultSet rs, RowReader<T> reader) throws SQLException {
			this.rs = rs;
			this.reader = reader;
			advance();
		}

		T peek() {
			return head;
		}

		T poll() throws SQLException {
			T cur = head;
			advance();
			return cur;
		}

		private void advance() throws SQLException {
			head = rs.next() ? reader.read(rs) : null;
		}
	}

	/** 4-way min-heap merging pg_settlements portals (D..D+3) strictly in PostgreSQL unsigned UUID byte order. */
	private static final class FourWayPgMergeCursor {
		private record HeapNode(int portalIdx, UUID orderId, long settledAmountKrw) {
		}

		private final ResultSet[] portals;
		private final PriorityQueue<HeapNode> heap = new PriorityQueue<>(
			4, (a, b) -> UuidV7Generator.compareUnsigned(a.orderId, b.orderId)
		);

		FourWayPgMergeCursor(ResultSet... portals) throws SQLException {
			this.portals = portals;
			for (int i = 0; i < portals.length; i++) {
				pushNext(i);
			}
		}

		UUID peekOrderId() {
			HeapNode top = heap.peek();
			return top != null ? top.orderId : null;
		}

		long pollAmountKrw() throws SQLException {
			HeapNode top = heap.poll();
			if (top == null) {
				throw new IllegalStateException("PG merge heap exhausted");
			}
			pushNext(top.portalIdx);
			return top.settledAmountKrw;
		}

		private void pushNext(int idx) throws SQLException {
			if (portals[idx].next()) {
				heap.add(new HeapNode(idx, portals[idx].getObject(1, UUID.class), portals[idx].getLong(2)));
			}
		}
	}
}
