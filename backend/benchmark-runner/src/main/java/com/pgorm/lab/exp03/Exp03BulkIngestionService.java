// ---
// title: benchmark-runner/Exp03BulkIngestionService
// description: 'EXP-03 대량 정산 적재 쓰기 프로토콜 6종(T1 언래핑 Session.persist, T2 Hibernate 7 inStatelessTransaction, T3 JDBC 배치/no-rewrite, T4 UNNEST, T5a CopyManager CSV) + 8바이트 BIGINT PK 절제'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 동일 중립 자바 레코드 스트림·1,024행 균질 청크·COMMIT 선행 쓰기 로그 동기화 포함 조건에서 쓰기 프로토콜과 드라이버/기본 키 설정의 순수 차이를 공정 측정해야 한다.
// [동작] T1~T5a 및 T3-NO-REWRITE 적재와 8바이트 BIGINT 기본 키 3종 삽입을 실행하고 5개 테이블 행 수 및 delivery_orders 총액 합계를 반환한다(서비스 내부 타이머 없음).
// [확인] Exp03AndExp05IntegrationTest에서 N=300 6개 쓰기 프로토콜 행 수·주문총액 일치와 BIGINT 2회(총 600건) 무예외 커밋을 0계층 스모크로 검증한다.
// [한계] 비용 중단으로 1계층 미실행; T5a 전체 StringBuilder 힙 버퍼링, T2 .toList() 선물질화, T3-NO-REWRITE 콜드 커넥션, N<1024 다중 청크 미도달, pg_stat_statements 재작성 대칭성·T4-8192·T5b는 미검증.

package com.pgorm.lab.exp03;

import com.pgorm.lab.contract.SettlementFixtures.GeneratedDataset;
import com.pgorm.lab.contract.SettlementFixtures.LedgerEntryRow;
import com.pgorm.lab.contract.SettlementFixtures.LedgerLineRow;
import com.pgorm.lab.contract.SettlementFixtures.OrderRow;
import com.pgorm.lab.contract.SettlementFixtures.PgSettlementRow;
import com.pgorm.lab.contract.SettlementFixtures.VoucherRow;
import com.pgorm.lab.exp02.FullLedgerEntryEntity;
import com.pgorm.lab.exp02.FullLedgerLineEntity;
import com.pgorm.lab.exp02.FullOrderEntity;
import com.pgorm.lab.exp02.FullPgSettlementEntity;
import com.pgorm.lab.exp02.FullVoucherEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.io.StringReader;
import java.sql.Array;
import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.hibernate.CacheMode;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Exp03BulkIngestionService {

	public static final int CHUNK_SIZE = 1024;

	public record IngestionChecksum(
		long orderRows,
		long entryRows,
		long lineRows,
		long voucherRows,
		long pgRows,
		long totalOrderGrossKrw
	) {
	}

	private final EntityManager entityManager;
	private final SessionFactory sessionFactory;
	private final DataSource dataSource;

	public Exp03BulkIngestionService(
		EntityManager entityManager,
		EntityManagerFactory emf,
		DataSource dataSource
	) {
		this.entityManager = entityManager;
		this.sessionFactory = emf.unwrap(SessionFactory.class);
		this.dataSource = dataSource;
	}

	/** T1-JPA-SESSION-PERSIST-CHUNKED: unwrapped Session outside hot loop + 1,024 homogeneous chunk flush/clear. */
	@Transactional
	public void runT1JpaSessionPersistChunked(GeneratedDataset ds) {
		Session session = entityManager.unwrap(Session.class);
		session.setJdbcBatchSize(CHUNK_SIZE);
		int count = 0;
		for (OrderRow r : ds.orders()) {
			session.persist(new FullOrderEntity(
				r.orderId(), r.tenantId(), r.businessDate(), r.grossAmountKrw(),
				r.expectedFeeKrw(), r.orderStatus(), r.externalTxUuid(), r.payloadJson()
			));
			if (++count % CHUNK_SIZE == 0) {
				session.flush();
				session.clear();
			}
		}
		session.flush();
		session.clear();

		count = 0;
		for (LedgerEntryRow r : ds.ledgerEntries()) {
			session.persist(new FullLedgerEntryEntity(
				r.ledgerEntryId(), r.tenantId(), r.businessDate(), r.orderId(),
				r.entryType(), r.totalDebitKrw(), r.totalCreditKrw(), r.memo()
			));
			if (++count % CHUNK_SIZE == 0) {
				session.flush();
				session.clear();
			}
		}
		session.flush();
		session.clear();

		count = 0;
		for (LedgerLineRow r : ds.ledgerLines()) {
			session.persist(new FullLedgerLineEntity(
				r.ledgerEntryId(), r.lineNo(), r.tenantId(), r.businessDate(),
				r.orderId(), r.accountCode(), r.side(), r.amountKrw()
			));
			if (++count % CHUNK_SIZE == 0) {
				session.flush();
				session.clear();
			}
		}
		session.flush();
		session.clear();

		count = 0;
		for (VoucherRow r : ds.vouchers()) {
			session.persist(new FullVoucherEntity(
				r.voucherId(), r.tenantId(), r.businessDate(), r.orderId(),
				r.voucherStatus(), r.amountKrw(), r.externalTxUuid(), r.erpRefCode()
			));
			if (++count % CHUNK_SIZE == 0) {
				session.flush();
				session.clear();
			}
		}
		session.flush();
		session.clear();

		count = 0;
		for (PgSettlementRow r : ds.pgSettlements()) {
			session.persist(new FullPgSettlementEntity(
				r.payoutId(), r.tenantId(), r.settlementDate(), r.orderBusinessDate(),
				r.orderId(), r.settledAmountKrw(), r.feeKrw(), r.vatKrw(), r.externalTxUuid(), r.pgProvider()
			));
			if (++count % CHUNK_SIZE == 0) {
				session.flush();
				session.clear();
			}
		}
		session.flush();
		session.clear();
	}

	/** T2-HIBERNATE7-STATELESS-BATCH: idiomatic Hibernate 7 sessionFactory.inStatelessTransaction + insertMultiple(chunk). */
	public void runT2Hibernate7StatelessBatch(GeneratedDataset ds) {
		sessionFactory.inStatelessTransaction(stateless -> {
			stateless.setCacheMode(CacheMode.IGNORE);
			stateless.setJdbcBatchSize(CHUNK_SIZE);

			insertChunks(stateless, ds.orders().stream().map(r -> new FullOrderEntity(
				r.orderId(), r.tenantId(), r.businessDate(), r.grossAmountKrw(),
				r.expectedFeeKrw(), r.orderStatus(), r.externalTxUuid(), r.payloadJson()
			)).toList());
			insertChunks(stateless, ds.ledgerEntries().stream().map(r -> new FullLedgerEntryEntity(
				r.ledgerEntryId(), r.tenantId(), r.businessDate(), r.orderId(),
				r.entryType(), r.totalDebitKrw(), r.totalCreditKrw(), r.memo()
			)).toList());
			insertChunks(stateless, ds.ledgerLines().stream().map(r -> new FullLedgerLineEntity(
				r.ledgerEntryId(), r.lineNo(), r.tenantId(), r.businessDate(),
				r.orderId(), r.accountCode(), r.side(), r.amountKrw()
			)).toList());
			insertChunks(stateless, ds.vouchers().stream().map(r -> new FullVoucherEntity(
				r.voucherId(), r.tenantId(), r.businessDate(), r.orderId(),
				r.voucherStatus(), r.amountKrw(), r.externalTxUuid(), r.erpRefCode()
			)).toList());
			insertChunks(stateless, ds.pgSettlements().stream().map(r -> new FullPgSettlementEntity(
				r.payoutId(), r.tenantId(), r.settlementDate(), r.orderBusinessDate(),
				r.orderId(), r.settledAmountKrw(), r.feeKrw(), r.vatKrw(), r.externalTxUuid(), r.pgProvider()
			)).toList());
		});
	}

	/** T3-JDBC-PREPARED-BATCH (and T3-ABLATION-NO-REWRITE when passed a connection with reWriteBatchedInserts=false). */
	public void runT3JdbcPreparedBatch(Connection conn, GeneratedDataset ds) throws SQLException {
		conn.setAutoCommit(false);
		try {
			try (PreparedStatement ps = conn.prepareStatement("""
				INSERT INTO delivery_orders (order_id, tenant_id, business_date, gross_amount_krw, expected_fee_krw, order_status, external_tx_uuid, payload_json)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")) {
				int n = 0;
				for (OrderRow r : ds.orders()) {
					ps.setObject(1, r.orderId());
					ps.setObject(2, r.tenantId());
					ps.setDate(3, Date.valueOf(r.businessDate()));
					ps.setLong(4, r.grossAmountKrw());
					ps.setLong(5, r.expectedFeeKrw());
					ps.setString(6, r.orderStatus());
					ps.setObject(7, r.externalTxUuid());
					ps.setString(8, r.payloadJson());
					ps.addBatch();
					if (++n % CHUNK_SIZE == 0) {
						ps.executeBatch();
					}
				}
				if (n % CHUNK_SIZE != 0) {
					ps.executeBatch();
				}
			}

			try (PreparedStatement ps = conn.prepareStatement("""
				INSERT INTO ledger_entries (ledger_entry_id, tenant_id, business_date, order_id, entry_type, total_debit_krw, total_credit_krw, memo)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")) {
				int n = 0;
				for (LedgerEntryRow r : ds.ledgerEntries()) {
					ps.setObject(1, r.ledgerEntryId());
					ps.setObject(2, r.tenantId());
					ps.setDate(3, Date.valueOf(r.businessDate()));
					ps.setObject(4, r.orderId());
					ps.setString(5, r.entryType());
					ps.setLong(6, r.totalDebitKrw());
					ps.setLong(7, r.totalCreditKrw());
					ps.setString(8, r.memo());
					ps.addBatch();
					if (++n % CHUNK_SIZE == 0) {
						ps.executeBatch();
					}
				}
				if (n % CHUNK_SIZE != 0) {
					ps.executeBatch();
				}
			}

			try (PreparedStatement ps = conn.prepareStatement("""
				INSERT INTO ledger_lines (ledger_entry_id, line_no, tenant_id, business_date, order_id, account_code, side, amount_krw)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")) {
				int n = 0;
				for (LedgerLineRow r : ds.ledgerLines()) {
					ps.setObject(1, r.ledgerEntryId());
					ps.setInt(2, r.lineNo());
					ps.setObject(3, r.tenantId());
					ps.setDate(4, Date.valueOf(r.businessDate()));
					ps.setObject(5, r.orderId());
					ps.setString(6, r.accountCode());
					ps.setString(7, r.side());
					ps.setLong(8, r.amountKrw());
					ps.addBatch();
					if (++n % CHUNK_SIZE == 0) {
						ps.executeBatch();
					}
				}
				if (n % CHUNK_SIZE != 0) {
					ps.executeBatch();
				}
			}

			try (PreparedStatement ps = conn.prepareStatement("""
				INSERT INTO erp_vouchers (voucher_id, tenant_id, business_date, order_id, voucher_status, amount_krw, external_tx_uuid, erp_ref_code)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")) {
				int n = 0;
				for (VoucherRow r : ds.vouchers()) {
					ps.setObject(1, r.voucherId());
					ps.setObject(2, r.tenantId());
					ps.setDate(3, Date.valueOf(r.businessDate()));
					ps.setObject(4, r.orderId());
					ps.setString(5, r.voucherStatus());
					ps.setLong(6, r.amountKrw());
					ps.setObject(7, r.externalTxUuid());
					ps.setString(8, r.erpRefCode());
					ps.addBatch();
					if (++n % CHUNK_SIZE == 0) {
						ps.executeBatch();
					}
				}
				if (n % CHUNK_SIZE != 0) {
					ps.executeBatch();
				}
			}

			try (PreparedStatement ps = conn.prepareStatement("""
				INSERT INTO pg_settlements (payout_id, tenant_id, settlement_date, order_business_date, order_id, settled_amount_krw, fee_krw, vat_krw, external_tx_uuid, pg_provider)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
				int n = 0;
				for (PgSettlementRow r : ds.pgSettlements()) {
					ps.setObject(1, r.payoutId());
					ps.setObject(2, r.tenantId());
					ps.setDate(3, Date.valueOf(r.settlementDate()));
					ps.setDate(4, Date.valueOf(r.orderBusinessDate()));
					ps.setObject(5, r.orderId());
					ps.setLong(6, r.settledAmountKrw());
					ps.setLong(7, r.feeKrw());
					ps.setLong(8, r.vatKrw());
					ps.setObject(9, r.externalTxUuid());
					ps.setString(10, r.pgProvider());
					ps.addBatch();
					if (++n % CHUNK_SIZE == 0) {
						ps.executeBatch();
					}
				}
				if (n % CHUNK_SIZE != 0) {
					ps.executeBatch();
				}
			}
			conn.commit();
		} catch (SQLException e) {
			conn.rollback();
			throw e;
		}
	}

	/** T4-PG-UNNEST-SINGLE-STMT: strongly typed PostgreSQL UNNEST array single-statement multi-row chunks. */
	public void runT4PgUnnestSingleStmt(Connection conn, GeneratedDataset ds, int chunkSize) throws SQLException {
		conn.setAutoCommit(false);
		try {
			unnestOrders(conn, ds.orders(), chunkSize);
			unnestEntries(conn, ds.ledgerEntries(), chunkSize);
			unnestLines(conn, ds.ledgerLines(), chunkSize);
			unnestVouchers(conn, ds.vouchers(), chunkSize);
			unnestPg(conn, ds.pgSettlements(), chunkSize);
			conn.commit();
		} catch (SQLException e) {
			conn.rollback();
			throw e;
		}
	}

	/** T5a-PG-COPY-CSV-FROM-JAVA: in-timer UTF-8 CSV serialization streamed into 1 single CopyIn per table. */
	public void runT5aPgCopyCsvFromJava(Connection conn, GeneratedDataset ds) throws SQLException {
		conn.setAutoCommit(false);
		try {
			CopyManager copy = conn.unwrap(PGConnection.class).getCopyAPI();
			copyCsv(copy,
				"COPY delivery_orders (order_id, tenant_id, business_date, gross_amount_krw, expected_fee_krw, order_status, external_tx_uuid, payload_json) FROM STDIN (FORMAT CSV)",
				ordersToCsv(ds.orders()));
			copyCsv(copy,
				"COPY ledger_entries (ledger_entry_id, tenant_id, business_date, order_id, entry_type, total_debit_krw, total_credit_krw, memo) FROM STDIN (FORMAT CSV)",
				entriesToCsv(ds.ledgerEntries()));
			copyCsv(copy,
				"COPY ledger_lines (ledger_entry_id, line_no, tenant_id, business_date, order_id, account_code, side, amount_krw) FROM STDIN (FORMAT CSV)",
				linesToCsv(ds.ledgerLines()));
			copyCsv(copy,
				"COPY erp_vouchers (voucher_id, tenant_id, business_date, order_id, voucher_status, amount_krw, external_tx_uuid, erp_ref_code) FROM STDIN (FORMAT CSV)",
				vouchersToCsv(ds.vouchers()));
			copyCsv(copy,
				"COPY pg_settlements (payout_id, tenant_id, settlement_date, order_business_date, order_id, settled_amount_krw, fee_krw, vat_krw, external_tx_uuid, pg_provider) FROM STDIN (FORMAT CSV)",
				pgToCsv(ds.pgSettlements()));
			conn.commit();
		} catch (Exception e) {
			conn.rollback();
			throw (e instanceof SQLException se) ? se : new SQLException("T5a COPY failed", e);
		}
	}

	/** Opens a dedicated JDBC connection with reWriteBatchedInserts=false for T3-ABLATION-NO-REWRITE. */
	public void runT3AblationNoRewrite(String jdbcUrl, String user, String pass, GeneratedDataset ds) throws SQLException {
		String noRewriteUrl = jdbcUrl.contains("reWriteBatchedInserts=true")
			? jdbcUrl.replace("reWriteBatchedInserts=true", "reWriteBatchedInserts=false")
			: jdbcUrl + (jdbcUrl.contains("?") ? "&" : "?") + "reWriteBatchedInserts=false";
		try (Connection conn = DriverManager.getConnection(noRewriteUrl, user, pass)) {
			runT3JdbcPreparedBatch(conn, ds);
		}
	}

	/** Provision single-table 8-byte BIGINT PK ablation tables + sequence (INCREMENT BY 1024). */
	public void provisionBigintPkTables(Connection conn) throws SQLException {
		try (Statement st = conn.createStatement()) {
			st.execute("DROP TABLE IF EXISTS delivery_orders_bigint_prealloc, delivery_orders_bigint_seq, delivery_orders_bigint_identity CASCADE");
			st.execute("DROP SEQUENCE IF EXISTS seq_orders_bigint_pooled");
			st.execute("CREATE SEQUENCE seq_orders_bigint_pooled START WITH 1 INCREMENT BY 1024");
			st.execute("""
				CREATE TABLE delivery_orders_bigint_prealloc (
				    id BIGINT PRIMARY KEY,
				    tenant_id UUID NOT NULL,
				    business_date DATE NOT NULL,
				    gross_amount_krw BIGINT NOT NULL
				)""");
			st.execute("""
				CREATE TABLE delivery_orders_bigint_seq (
				    id BIGINT PRIMARY KEY,
				    tenant_id UUID NOT NULL,
				    business_date DATE NOT NULL,
				    gross_amount_krw BIGINT NOT NULL
				)""");
			st.execute("""
				CREATE TABLE delivery_orders_bigint_identity (
				    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
				    tenant_id UUID NOT NULL,
				    business_date DATE NOT NULL,
				    gross_amount_krw BIGINT NOT NULL
				)""");
		}
	}

	/** V5 anti-strawman: MUST use TRUNCATE ... CONTINUE IDENTITY (never RESTART IDENTITY with PooledLoOptimizer!). */
	public void truncateBigintPkTablesContinueIdentity(Connection conn) throws SQLException {
		try (Statement st = conn.createStatement()) {
			st.execute("TRUNCATE TABLE delivery_orders_bigint_prealloc, delivery_orders_bigint_seq, delivery_orders_bigint_identity CONTINUE IDENTITY");
		}
	}

	@Transactional
	public long runBigintPkPreAllocated(List<OrderRow> orders) {
		Session session = entityManager.unwrap(Session.class);
		session.setJdbcBatchSize(CHUNK_SIZE);
		long seq = 1L;
		int n = 0;
		for (OrderRow r : orders) {
			session.persist(new BigintOrderPreAllocatedEntity(seq++, r.tenantId(), r.businessDate(), r.grossAmountKrw()));
			if (++n % CHUNK_SIZE == 0) {
				session.flush();
				session.clear();
			}
		}
		session.flush();
		session.clear();
		return n;
	}

	@Transactional
	public long runBigintPkSequencePooledLo(List<OrderRow> orders) {
		Session session = entityManager.unwrap(Session.class);
		session.setJdbcBatchSize(CHUNK_SIZE);
		int n = 0;
		for (OrderRow r : orders) {
			session.persist(new BigintOrderSequenceEntity(r.tenantId(), r.businessDate(), r.grossAmountKrw()));
			if (++n % CHUNK_SIZE == 0) {
				session.flush();
				session.clear();
			}
		}
		session.flush();
		session.clear();
		return n;
	}

	@Transactional
	public long runBigintPkIdentity(List<OrderRow> orders) {
		Session session = entityManager.unwrap(Session.class);
		int n = 0;
		for (OrderRow r : orders) {
			session.persist(new BigintOrderIdentityEntity(r.tenantId(), r.businessDate(), r.grossAmountKrw()));
			if (++n % CHUNK_SIZE == 0) {
				session.flush();
				session.clear();
			}
		}
		session.flush();
		session.clear();
		return n;
	}

	public IngestionChecksum readChecksums() throws SQLException {
		try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
			try (ResultSet rs = st.executeQuery("""
				SELECT
				    (SELECT COUNT(*) FROM delivery_orders),
				    (SELECT COUNT(*) FROM ledger_entries),
				    (SELECT COUNT(*) FROM ledger_lines),
				    (SELECT COUNT(*) FROM erp_vouchers),
				    (SELECT COUNT(*) FROM pg_settlements),
				    (SELECT COALESCE(SUM(gross_amount_krw), 0) FROM delivery_orders)
				""")) {
				rs.next();
				return new IngestionChecksum(
					rs.getLong(1), rs.getLong(2), rs.getLong(3),
					rs.getLong(4), rs.getLong(5), rs.getLong(6)
				);
			}
		}
	}

	private static <T> void insertChunks(org.hibernate.StatelessSession stateless, List<T> items) {
		for (int i = 0; i < items.size(); i += CHUNK_SIZE) {
			List<T> slice = items.subList(i, Math.min(items.size(), i + CHUNK_SIZE));
			stateless.insertMultiple(slice);
		}
	}

	private static void unnestOrders(Connection conn, List<OrderRow> rows, int chunkSize) throws SQLException {
		String sql = """
			INSERT INTO delivery_orders (order_id, tenant_id, business_date, gross_amount_krw, expected_fee_krw, order_status, external_tx_uuid, payload_json)
			SELECT * FROM UNNEST(?::uuid[], ?::uuid[], ?::date[], ?::bigint[], ?::bigint[], ?::varchar[], ?::uuid[], ?::text[])""";
		try (PreparedStatement ps = conn.prepareStatement(sql)) {
			for (int i = 0; i < rows.size(); i += chunkSize) {
				List<OrderRow> slice = rows.subList(i, Math.min(rows.size(), i + chunkSize));
				int m = slice.size();
				UUID[] c1 = new UUID[m], c2 = new UUID[m], c7 = new UUID[m];
				Date[] c3 = new Date[m];
				Long[] c4 = new Long[m], c5 = new Long[m];
				String[] c6 = new String[m], c8 = new String[m];
				for (int j = 0; j < m; j++) {
					OrderRow r = slice.get(j);
					c1[j] = r.orderId(); c2[j] = r.tenantId(); c3[j] = Date.valueOf(r.businessDate());
					c4[j] = r.grossAmountKrw(); c5[j] = r.expectedFeeKrw(); c6[j] = r.orderStatus();
					c7[j] = r.externalTxUuid(); c8[j] = r.payloadJson();
				}
				bindAndExec(conn, ps,
					conn.createArrayOf("uuid", c1), conn.createArrayOf("uuid", c2),
					conn.createArrayOf("date", c3), conn.createArrayOf("bigint", c4),
					conn.createArrayOf("bigint", c5), conn.createArrayOf("varchar", c6),
					conn.createArrayOf("uuid", c7), conn.createArrayOf("text", c8));
			}
		}
	}

	private static void unnestEntries(Connection conn, List<LedgerEntryRow> rows, int chunkSize) throws SQLException {
		String sql = """
			INSERT INTO ledger_entries (ledger_entry_id, tenant_id, business_date, order_id, entry_type, total_debit_krw, total_credit_krw, memo)
			SELECT * FROM UNNEST(?::uuid[], ?::uuid[], ?::date[], ?::uuid[], ?::varchar[], ?::bigint[], ?::bigint[], ?::text[])""";
		try (PreparedStatement ps = conn.prepareStatement(sql)) {
			for (int i = 0; i < rows.size(); i += chunkSize) {
				List<LedgerEntryRow> slice = rows.subList(i, Math.min(rows.size(), i + chunkSize));
				int m = slice.size();
				UUID[] c1 = new UUID[m], c2 = new UUID[m], c4 = new UUID[m];
				Date[] c3 = new Date[m];
				String[] c5 = new String[m], c8 = new String[m];
				Long[] c6 = new Long[m], c7 = new Long[m];
				for (int j = 0; j < m; j++) {
					LedgerEntryRow r = slice.get(j);
					c1[j] = r.ledgerEntryId(); c2[j] = r.tenantId(); c3[j] = Date.valueOf(r.businessDate());
					c4[j] = r.orderId(); c5[j] = r.entryType(); c6[j] = r.totalDebitKrw();
					c7[j] = r.totalCreditKrw(); c8[j] = r.memo();
				}
				bindAndExec(conn, ps,
					conn.createArrayOf("uuid", c1), conn.createArrayOf("uuid", c2),
					conn.createArrayOf("date", c3), conn.createArrayOf("uuid", c4),
					conn.createArrayOf("varchar", c5), conn.createArrayOf("bigint", c6),
					conn.createArrayOf("bigint", c7), conn.createArrayOf("text", c8));
			}
		}
	}

	private static void unnestLines(Connection conn, List<LedgerLineRow> rows, int chunkSize) throws SQLException {
		String sql = """
			INSERT INTO ledger_lines (ledger_entry_id, line_no, tenant_id, business_date, order_id, account_code, side, amount_krw)
			SELECT * FROM UNNEST(?::uuid[], ?::int4[], ?::uuid[], ?::date[], ?::uuid[], ?::varchar[], ?::varchar[], ?::bigint[])""";
		try (PreparedStatement ps = conn.prepareStatement(sql)) {
			for (int i = 0; i < rows.size(); i += chunkSize) {
				List<LedgerLineRow> slice = rows.subList(i, Math.min(rows.size(), i + chunkSize));
				int m = slice.size();
				UUID[] c1 = new UUID[m], c3 = new UUID[m], c5 = new UUID[m];
				Integer[] c2 = new Integer[m];
				Date[] c4 = new Date[m];
				String[] c6 = new String[m], c7 = new String[m];
				Long[] c8 = new Long[m];
				for (int j = 0; j < m; j++) {
					LedgerLineRow r = slice.get(j);
					c1[j] = r.ledgerEntryId(); c2[j] = r.lineNo(); c3[j] = r.tenantId();
					c4[j] = Date.valueOf(r.businessDate()); c5[j] = r.orderId();
					c6[j] = r.accountCode(); c7[j] = r.side(); c8[j] = r.amountKrw();
				}
				bindAndExec(conn, ps,
					conn.createArrayOf("uuid", c1), conn.createArrayOf("int4", c2),
					conn.createArrayOf("uuid", c3), conn.createArrayOf("date", c4),
					conn.createArrayOf("uuid", c5), conn.createArrayOf("varchar", c6),
					conn.createArrayOf("varchar", c7), conn.createArrayOf("bigint", c8));
			}
		}
	}

	private static void unnestVouchers(Connection conn, List<VoucherRow> rows, int chunkSize) throws SQLException {
		String sql = """
			INSERT INTO erp_vouchers (voucher_id, tenant_id, business_date, order_id, voucher_status, amount_krw, external_tx_uuid, erp_ref_code)
			SELECT * FROM UNNEST(?::uuid[], ?::uuid[], ?::date[], ?::uuid[], ?::varchar[], ?::bigint[], ?::uuid[], ?::varchar[])""";
		try (PreparedStatement ps = conn.prepareStatement(sql)) {
			for (int i = 0; i < rows.size(); i += chunkSize) {
				List<VoucherRow> slice = rows.subList(i, Math.min(rows.size(), i + chunkSize));
				int m = slice.size();
				UUID[] c1 = new UUID[m], c2 = new UUID[m], c4 = new UUID[m], c7 = new UUID[m];
				Date[] c3 = new Date[m];
				String[] c5 = new String[m], c8 = new String[m];
				Long[] c6 = new Long[m];
				for (int j = 0; j < m; j++) {
					VoucherRow r = slice.get(j);
					c1[j] = r.voucherId(); c2[j] = r.tenantId(); c3[j] = Date.valueOf(r.businessDate());
					c4[j] = r.orderId(); c5[j] = r.voucherStatus(); c6[j] = r.amountKrw();
					c7[j] = r.externalTxUuid(); c8[j] = r.erpRefCode();
				}
				bindAndExec(conn, ps,
					conn.createArrayOf("uuid", c1), conn.createArrayOf("uuid", c2),
					conn.createArrayOf("date", c3), conn.createArrayOf("uuid", c4),
					conn.createArrayOf("varchar", c5), conn.createArrayOf("bigint", c6),
					conn.createArrayOf("uuid", c7), conn.createArrayOf("varchar", c8));
			}
		}
	}

	private static void unnestPg(Connection conn, List<PgSettlementRow> rows, int chunkSize) throws SQLException {
		String sql = """
			INSERT INTO pg_settlements (payout_id, tenant_id, settlement_date, order_business_date, order_id, settled_amount_krw, fee_krw, vat_krw, external_tx_uuid, pg_provider)
			SELECT * FROM UNNEST(?::uuid[], ?::uuid[], ?::date[], ?::date[], ?::uuid[], ?::bigint[], ?::bigint[], ?::bigint[], ?::uuid[], ?::varchar[])""";
		try (PreparedStatement ps = conn.prepareStatement(sql)) {
			for (int i = 0; i < rows.size(); i += chunkSize) {
				List<PgSettlementRow> slice = rows.subList(i, Math.min(rows.size(), i + chunkSize));
				int m = slice.size();
				UUID[] c1 = new UUID[m], c2 = new UUID[m], c5 = new UUID[m], c9 = new UUID[m];
				Date[] c3 = new Date[m], c4 = new Date[m];
				Long[] c6 = new Long[m], c7 = new Long[m], c8 = new Long[m];
				String[] c10 = new String[m];
				for (int j = 0; j < m; j++) {
					PgSettlementRow r = slice.get(j);
					c1[j] = r.payoutId(); c2[j] = r.tenantId(); c3[j] = Date.valueOf(r.settlementDate());
					c4[j] = Date.valueOf(r.orderBusinessDate()); c5[j] = r.orderId();
					c6[j] = r.settledAmountKrw(); c7[j] = r.feeKrw(); c8[j] = r.vatKrw();
					c9[j] = r.externalTxUuid(); c10[j] = r.pgProvider();
				}
				bindAndExec(conn, ps,
					conn.createArrayOf("uuid", c1), conn.createArrayOf("uuid", c2),
					conn.createArrayOf("date", c3), conn.createArrayOf("date", c4),
					conn.createArrayOf("uuid", c5), conn.createArrayOf("bigint", c6),
					conn.createArrayOf("bigint", c7), conn.createArrayOf("bigint", c8),
					conn.createArrayOf("uuid", c9), conn.createArrayOf("varchar", c10));
			}
		}
	}

	private static void bindAndExec(Connection conn, PreparedStatement ps, Array... arrays) throws SQLException {
		try {
			for (int i = 0; i < arrays.length; i++) {
				ps.setArray(i + 1, arrays[i]);
			}
			ps.executeUpdate();
		} finally {
			for (Array a : arrays) {
				if (a != null) {
					a.free();
				}
			}
		}
	}

	private static void copyCsv(CopyManager copy, String sql, String csv) throws Exception {
		if (!csv.isEmpty()) {
			copy.copyIn(sql, new StringReader(csv));
		}
	}

	private static String ordersToCsv(List<OrderRow> rows) {
		StringBuilder sb = new StringBuilder(rows.size() * 128);
		for (OrderRow r : rows) {
			sb.append(r.orderId()).append(',').append(r.tenantId()).append(',').append(r.businessDate()).append(',')
				.append(r.grossAmountKrw()).append(',').append(r.expectedFeeKrw()).append(',').append(r.orderStatus())
				.append(',').append(r.externalTxUuid()).append(",\"")
				.append(r.payloadJson().replace("\"", "\"\"")).append("\"\n");
		}
		return sb.toString();
	}

	private static String entriesToCsv(List<LedgerEntryRow> rows) {
		StringBuilder sb = new StringBuilder(rows.size() * 120);
		for (LedgerEntryRow r : rows) {
			sb.append(r.ledgerEntryId()).append(',').append(r.tenantId()).append(',').append(r.businessDate()).append(',')
				.append(r.orderId()).append(',').append(r.entryType()).append(',').append(r.totalDebitKrw())
				.append(',').append(r.totalCreditKrw()).append(',').append(r.memo()).append('\n');
		}
		return sb.toString();
	}

	private static String linesToCsv(List<LedgerLineRow> rows) {
		StringBuilder sb = new StringBuilder(rows.size() * 110);
		for (LedgerLineRow r : rows) {
			sb.append(r.ledgerEntryId()).append(',').append(r.lineNo()).append(',').append(r.tenantId()).append(',')
				.append(r.businessDate()).append(',').append(r.orderId()).append(',').append(r.accountCode())
				.append(',').append(r.side()).append(',').append(r.amountKrw()).append('\n');
		}
		return sb.toString();
	}

	private static String vouchersToCsv(List<VoucherRow> rows) {
		StringBuilder sb = new StringBuilder(rows.size() * 120);
		for (VoucherRow r : rows) {
			sb.append(r.voucherId()).append(',').append(r.tenantId()).append(',').append(r.businessDate()).append(',')
				.append(r.orderId()).append(',').append(r.voucherStatus()).append(',').append(r.amountKrw())
				.append(',').append(r.externalTxUuid()).append(',').append(r.erpRefCode()).append('\n');
		}
		return sb.toString();
	}

	private static String pgToCsv(List<PgSettlementRow> rows) {
		StringBuilder sb = new StringBuilder(rows.size() * 130);
		for (PgSettlementRow r : rows) {
			sb.append(r.payoutId()).append(',').append(r.tenantId()).append(',').append(r.settlementDate()).append(',')
				.append(r.orderBusinessDate()).append(',').append(r.orderId()).append(',').append(r.settledAmountKrw())
				.append(',').append(r.feeKrw()).append(',').append(r.vatKrw()).append(',').append(r.externalTxUuid())
				.append(',').append(r.pgProvider()).append('\n');
		}
		return sb.toString();
	}
}
