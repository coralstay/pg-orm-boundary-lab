// ---
// title: benchmark-runner/Exp02DataAccessAbstractionService
// description: 'EXP-02 통제된 연산 배치 하 데이터 접근 추상화 계층(계층 A: A0/A1/A2/A3/A4, 계층 B: B1 Hibernate 7 addScalar 네이티브 DTO 대 B2 Spring JdbcClient)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 물리 스키마·커버링 인덱스·연산 위치·트랜잭션 매니저를 고정한 상태에서 Hibernate 7 관용 패턴 단계별 순수 비용과 JdbcClient 대비 실질 동등성을 정량화해야 한다.
// [동작] 계층 A(A0 안티패턴, A1 전체 엔티티+언래핑 Session+detach, A2 좁은 커버링 엔티티+detach, A3 Spring Data JPQL record DTO 스트림, A4 JdbcClient .list())와 계층 B(B1 명시적 addScalar+싱글턴 TupleTransformer+fetchSize=0+FlushMode.MANUAL 대 B2 동일 .sql JdbcClient)를 실행한다.
// [확인] Exp01AndExp02IntegrationTest에서 N=400·T=8 7개 처리군(A0~A4, B1~B2)의 8종 1원·1건 출력 동등성을 0계층 스모크로 검증한다.
// [한계] 비용 중단으로 1계층 미실행; A4는 공유 JdbcClient 기본 fetchSize=0 .list()로 A1~A3(fetchSize=2000)와 와이어 비대칭이 존재하며, 7개 처리군 EXPLAIN 동등성 및 B1 QueryInterpretationCache 적중률은 미검증.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.DiscrepancyType;
import com.pgorm.lab.contract.ReconciliationCore;
import com.pgorm.lab.contract.SettlementFixtures.DiscrepancyRecord;
import com.pgorm.lab.contract.SettlementFixtures.LedgerEntryRow;
import com.pgorm.lab.contract.SettlementFixtures.LedgerLineRow;
import com.pgorm.lab.contract.SettlementFixtures.OrderRow;
import com.pgorm.lab.contract.SettlementFixtures.PgSettlementRow;
import com.pgorm.lab.contract.SettlementFixtures.ReconciliationResult;
import com.pgorm.lab.contract.SettlementFixtures.VoucherRow;
import com.pgorm.lab.schema.SqlResourceLoader;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.hibernate.FlushMode;
import org.hibernate.Session;
import org.hibernate.jpa.HibernateHints;
import org.hibernate.query.NativeQuery;
import org.hibernate.query.TupleTransformer;
import org.hibernate.type.StandardBasicTypes;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Exp02DataAccessAbstractionService {

	private static final int FETCH_SIZE = 2000;

	private record SinglePassRow(
		String rowKind,
		UUID orderId,
		String discrepancyType,
		long orderCount,
		long platformTotalKrw,
		long ledgerTotalKrw,
		long voucherTotalKrw,
		long pgTotalKrw,
		long expectedKrw,
		long actualKrw,
		long diffKrw
	) {
	}

	/** V5 anti-strawman: static final singleton TupleTransformer (avoids per-call lambda allocation; QueryInterpretationCache hit rate unverified in Tier-0). */
	private static final TupleTransformer<SinglePassRow> SINGLE_PASS_TRANSFORMER =
		(tuple, aliases) -> new SinglePassRow(
			(String) tuple[0],
			(UUID) tuple[1],
			(String) tuple[2],
			((Number) tuple[3]).longValue(),
			((Number) tuple[4]).longValue(),
			((Number) tuple[5]).longValue(),
			((Number) tuple[6]).longValue(),
			((Number) tuple[7]).longValue(),
			((Number) tuple[8]).longValue(),
			((Number) tuple[9]).longValue(),
			((Number) tuple[10]).longValue()
		);

	private final EntityManager entityManager;
	private final JdbcClient jdbcClient;
	private final SqlResourceLoader sqlLoader;
	private final Exp02OrderRepository orderRepo;
	private final Exp02LedgerEntryRepository entryRepo;
	private final Exp02LedgerLineRepository lineRepo;
	private final Exp02VoucherRepository voucherRepo;
	private final Exp02PgSettlementRepository pgRepo;

	public Exp02DataAccessAbstractionService(
		EntityManager entityManager,
		JdbcClient jdbcClient,
		SqlResourceLoader sqlLoader,
		Exp02OrderRepository orderRepo,
		Exp02LedgerEntryRepository entryRepo,
		Exp02LedgerLineRepository lineRepo,
		Exp02VoucherRepository voucherRepo,
		Exp02PgSettlementRepository pgRepo
	) {
		this.entityManager = entityManager;
		this.jdbcClient = jdbcClient;
		this.sqlLoader = sqlLoader;
		this.orderRepo = orderRepo;
		this.entryRepo = entryRepo;
		this.lineRepo = lineRepo;
		this.voucherRepo = voucherRepo;
		this.pgRepo = pgRepo;
	}

	/** [A0 Paired Antipattern Reference]: read-write @Transactional + Full @Entity + NO detach/clear. */
	@Transactional
	public ReconciliationResult runA0NaiveAntipattern(UUID tenantId, LocalDate businessDate) {
		List<FullOrderEntity> orders = entityManager.createQuery(
				"SELECT o FROM FullOrderEntity o WHERE o.tenantId = :t AND o.businessDate = :d ORDER BY o.orderId ASC",
				FullOrderEntity.class)
			.setParameter("t", tenantId).setParameter("d", businessDate).getResultList();
		List<FullLedgerEntryEntity> entries = entityManager.createQuery(
				"SELECT e FROM FullLedgerEntryEntity e WHERE e.tenantId = :t AND e.businessDate = :d ORDER BY e.orderId ASC, e.ledgerEntryId ASC",
				FullLedgerEntryEntity.class)
			.setParameter("t", tenantId).setParameter("d", businessDate).getResultList();
		List<FullLedgerLineEntity> lines = entityManager.createQuery(
				"SELECT l FROM FullLedgerLineEntity l WHERE l.tenantId = :t AND l.businessDate = :d ORDER BY l.orderId ASC, l.ledgerEntryId ASC, l.lineNo ASC",
				FullLedgerLineEntity.class)
			.setParameter("t", tenantId).setParameter("d", businessDate).getResultList();
		List<FullVoucherEntity> vouchers = entityManager.createQuery(
				"SELECT v FROM FullVoucherEntity v WHERE v.tenantId = :t AND v.businessDate = :d ORDER BY v.orderId ASC, v.voucherId ASC",
				FullVoucherEntity.class)
			.setParameter("t", tenantId).setParameter("d", businessDate).getResultList();
		List<FullPgSettlementEntity> pgRows = entityManager.createQuery(
				"SELECT p FROM FullPgSettlementEntity p WHERE p.tenantId = :t AND p.settlementDate BETWEEN :d1 AND :d2 AND p.orderBusinessDate = :d1 ORDER BY p.orderId ASC, p.payoutId ASC",
				FullPgSettlementEntity.class)
			.setParameter("t", tenantId).setParameter("d1", businessDate).setParameter("d2", businessDate.plusDays(3)).getResultList();
		return ReconciliationCore.reconcileHashJoin(tenantId, businessDate, orders, entries, lines, vouchers, pgRows);
	}

	/** [Stratum A — A1]: @Transactional(readOnly=true) + unwrapped Session outside hot loop + Full @Entity + stream + detach. */
	@Transactional(readOnly = true)
	public ReconciliationResult runA1ReadOnlyFullEntity(UUID tenantId, LocalDate businessDate) {
		Session session = entityManager.unwrap(Session.class);
		List<FullOrderEntity> orders = streamAndDetach(session,
			"SELECT o FROM FullOrderEntity o WHERE o.tenantId = :t AND o.businessDate = :d ORDER BY o.orderId ASC",
			FullOrderEntity.class, tenantId, businessDate, null);
		List<FullLedgerEntryEntity> entries = streamAndDetach(session,
			"SELECT e FROM FullLedgerEntryEntity e WHERE e.tenantId = :t AND e.businessDate = :d ORDER BY e.orderId ASC, e.ledgerEntryId ASC",
			FullLedgerEntryEntity.class, tenantId, businessDate, null);
		List<FullLedgerLineEntity> lines = streamAndDetach(session,
			"SELECT l FROM FullLedgerLineEntity l WHERE l.tenantId = :t AND l.businessDate = :d ORDER BY l.orderId ASC, l.ledgerEntryId ASC, l.lineNo ASC",
			FullLedgerLineEntity.class, tenantId, businessDate, null);
		List<FullVoucherEntity> vouchers = streamAndDetach(session,
			"SELECT v FROM FullVoucherEntity v WHERE v.tenantId = :t AND v.businessDate = :d ORDER BY v.orderId ASC, v.voucherId ASC",
			FullVoucherEntity.class, tenantId, businessDate, null);
		List<FullPgSettlementEntity> pgRows = streamAndDetach(session,
			"SELECT p FROM FullPgSettlementEntity p WHERE p.tenantId = :t AND p.settlementDate BETWEEN :d AND :dEnd AND p.orderBusinessDate = :d ORDER BY p.orderId ASC, p.payoutId ASC",
			FullPgSettlementEntity.class, tenantId, businessDate, businessDate.plusDays(3));
		return ReconciliationCore.reconcileHashJoin(tenantId, businessDate, orders, entries, lines, vouchers, pgRows);
	}

	/** [Stratum A — A2]: @Transactional(readOnly=true) + unwrapped Session + @Immutable Narrow Covering @Entity + detach. */
	@Transactional(readOnly = true)
	public ReconciliationResult runA2ReadOnlyNarrowEntity(UUID tenantId, LocalDate businessDate) {
		Session session = entityManager.unwrap(Session.class);
		List<NarrowOrderEntity> orders = streamAndDetach(session,
			"SELECT o FROM NarrowOrderEntity o WHERE o.tenantId = :t AND o.businessDate = :d ORDER BY o.orderId ASC",
			NarrowOrderEntity.class, tenantId, businessDate, null);
		List<NarrowLedgerEntryEntity> entries = streamAndDetach(session,
			"SELECT e FROM NarrowLedgerEntryEntity e WHERE e.tenantId = :t AND e.businessDate = :d ORDER BY e.orderId ASC, e.ledgerEntryId ASC",
			NarrowLedgerEntryEntity.class, tenantId, businessDate, null);
		List<NarrowLedgerLineEntity> lines = streamAndDetach(session,
			"SELECT l FROM NarrowLedgerLineEntity l WHERE l.tenantId = :t AND l.businessDate = :d ORDER BY l.orderId ASC, l.ledgerEntryId ASC, l.lineNo ASC",
			NarrowLedgerLineEntity.class, tenantId, businessDate, null);
		List<NarrowVoucherEntity> vouchers = streamAndDetach(session,
			"SELECT v FROM NarrowVoucherEntity v WHERE v.tenantId = :t AND v.businessDate = :d ORDER BY v.orderId ASC, v.voucherId ASC",
			NarrowVoucherEntity.class, tenantId, businessDate, null);
		List<NarrowPgSettlementEntity> pgRows = streamAndDetach(session,
			"SELECT p FROM NarrowPgSettlementEntity p WHERE p.tenantId = :t AND p.settlementDate BETWEEN :d AND :dEnd AND p.orderBusinessDate = :d ORDER BY p.orderId ASC, p.payoutId ASC",
			NarrowPgSettlementEntity.class, tenantId, businessDate, businessDate.plusDays(3));
		return ReconciliationCore.reconcileHashJoin(tenantId, businessDate, orders, entries, lines, vouchers, pgRows);
	}

	/** [Stratum A — A3]: Spring Data JpaRepository JPQL SELECT new Record(...) stream (zero persistence context attachment). */
	@Transactional(readOnly = true)
	public ReconciliationResult runA3SpringDataRecordDtoStream(UUID tenantId, LocalDate businessDate) {
		List<OrderRow> orders;
		List<LedgerEntryRow> entries;
		List<LedgerLineRow> lines;
		List<VoucherRow> vouchers;
		List<PgSettlementRow> pgRows;
		try (Stream<OrderRow> s = orderRepo.streamCoveringDtos(tenantId, businessDate)) {
			orders = s.toList();
		}
		try (Stream<LedgerEntryRow> s = entryRepo.streamCoveringDtos(tenantId, businessDate)) {
			entries = s.toList();
		}
		try (Stream<LedgerLineRow> s = lineRepo.streamCoveringDtos(tenantId, businessDate)) {
			lines = s.toList();
		}
		try (Stream<VoucherRow> s = voucherRepo.streamCoveringDtos(tenantId, businessDate)) {
			vouchers = s.toList();
		}
		try (Stream<PgSettlementRow> s = pgRepo.streamCoveringDtos(tenantId, businessDate, businessDate.plusDays(3), businessDate)) {
			pgRows = s.toList();
		}
		return ReconciliationCore.reconcileHashJoin(tenantId, businessDate, orders, entries, lines, vouchers, pgRows);
	}

	/** [Stratum A — A4]: Spring JdbcClient under identical @Transactional(readOnly=true) + JpaTransactionManager, same record DTOs. */
	@Transactional(readOnly = true)
	public ReconciliationResult runA4JdbcClientStream(UUID tenantId, LocalDate businessDate) {
		List<OrderRow> orders = jdbcClient.sql(sqlLoader.load("stream_orders.sql"))
			.param("tenantId", tenantId).param("businessDate", businessDate)
			.query((rs, n) -> new OrderRow(
				rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate(), rs.getObject(3, UUID.class),
				rs.getLong(4), rs.getLong(5), rs.getString(6)))
			.list();
		List<LedgerEntryRow> entries = jdbcClient.sql(sqlLoader.load("stream_ledger_entries.sql"))
			.param("tenantId", tenantId).param("businessDate", businessDate)
			.query((rs, n) -> new LedgerEntryRow(
				rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate(), rs.getObject(3, UUID.class),
				rs.getObject(4, UUID.class), rs.getString(5), rs.getLong(6), rs.getLong(7)))
			.list();
		List<LedgerLineRow> lines = jdbcClient.sql(sqlLoader.load("stream_ledger_lines.sql"))
			.param("tenantId", tenantId).param("businessDate", businessDate)
			.query((rs, n) -> new LedgerLineRow(
				rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate(), rs.getObject(3, UUID.class),
				rs.getObject(4, UUID.class), rs.getInt(5), rs.getString(6), rs.getString(7), rs.getLong(8)))
			.list();
		List<VoucherRow> vouchers = jdbcClient.sql(sqlLoader.load("stream_vouchers.sql"))
			.param("tenantId", tenantId).param("businessDate", businessDate)
			.query((rs, n) -> new VoucherRow(
				rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate(), rs.getObject(3, UUID.class),
				rs.getObject(4, UUID.class), rs.getString(5), rs.getLong(6)))
			.list();
		List<PgSettlementRow> pgRows = jdbcClient.sql("""
				SELECT tenant_id, settlement_date, order_business_date, order_id, payout_id,
				       settled_amount_krw, fee_krw, vat_krw
				FROM pg_settlements
				WHERE tenant_id = :tenantId
				  AND settlement_date BETWEEN :startDate AND :endDate
				  AND order_business_date = :businessDate
				ORDER BY order_id ASC, payout_id ASC
				""")
			.param("tenantId", tenantId)
			.param("startDate", businessDate)
			.param("endDate", businessDate.plusDays(3))
			.param("businessDate", businessDate)
			.query((rs, n) -> new PgSettlementRow(
				rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate(), rs.getDate(3).toLocalDate(),
				rs.getObject(4, UUID.class), rs.getObject(5, UUID.class), rs.getLong(6), rs.getLong(7), rs.getLong(8)))
			.list();
		return ReconciliationCore.reconcileHashJoin(tenantId, businessDate, orders, entries, lines, vouchers, pgRows);
	}

	/**
	 * [Stratum B — B1]: Hibernate 7 unwrapped Session.createNativeQuery + explicit .addScalar(...) for every column
	 * + static final singleton TupleTransformer + HINT_FETCH_SIZE=0 + FlushMode.MANUAL + @Transactional(readOnly=true).
	 */
	@Transactional(readOnly = true)
	public ReconciliationResult runB1HibernateNativeAddScalarDto(UUID tenantId, LocalDate businessDate) {
		Session session = entityManager.unwrap(Session.class);
		String sql = sqlLoader.load("reconcile_4way_single_pass.sql");
		@SuppressWarnings("unchecked")
		NativeQuery<SinglePassRow> query = (NativeQuery<SinglePassRow>) (NativeQuery<?>) session
			.createNativeQuery(sql, Object[].class)
			.addScalar("row_kind", StandardBasicTypes.STRING)
			.addScalar("order_id", StandardBasicTypes.UUID)
			.addScalar("discrepancy_type", StandardBasicTypes.STRING)
			.addScalar("order_count", StandardBasicTypes.LONG)
			.addScalar("platform_total_krw", StandardBasicTypes.LONG)
			.addScalar("ledger_total_krw", StandardBasicTypes.LONG)
			.addScalar("voucher_total_krw", StandardBasicTypes.LONG)
			.addScalar("pg_total_krw", StandardBasicTypes.LONG)
			.addScalar("expected_krw", StandardBasicTypes.LONG)
			.addScalar("actual_krw", StandardBasicTypes.LONG)
			.addScalar("diff_krw", StandardBasicTypes.LONG)
			.setTupleTransformer(SINGLE_PASS_TRANSFORMER);

		query.setParameter("tenantId", tenantId);
		query.setParameter("businessDate", businessDate);
		query.setParameter("settlementDateEnd", businessDate.plusDays(3));
		query.setHint(HibernateHints.HINT_FLUSH_MODE, FlushMode.MANUAL);
		query.setHint(HibernateHints.HINT_FETCH_SIZE, 0);
		query.setHint(HibernateHints.HINT_READ_ONLY, true);

		return assembleSinglePassResult(tenantId, businessDate, query.getResultList());
	}

	/**
	 * [Stratum B — B2]: Spring JdbcClient executing the byte-identical .sql under identical
	 * @Transactional(readOnly=true) + JpaTransactionManager + fetchSize=0.
	 */
	@Transactional(readOnly = true)
	public ReconciliationResult runB2JdbcClientSql(UUID tenantId, LocalDate businessDate) {
		String sql = sqlLoader.load("reconcile_4way_single_pass.sql");
		List<SinglePassRow> rows = jdbcClient.sql(sql)
			.param("tenantId", tenantId)
			.param("businessDate", businessDate)
			.param("settlementDateEnd", businessDate.plusDays(3))
			.query((rs, n) -> new SinglePassRow(
				rs.getString(1),
				rs.getObject(2, UUID.class),
				rs.getString(3),
				rs.getLong(4),
				rs.getLong(5),
				rs.getLong(6),
				rs.getLong(7),
				rs.getLong(8),
				rs.getLong(9),
				rs.getLong(10),
				rs.getLong(11)
			))
			.list();
		return assembleSinglePassResult(tenantId, businessDate, rows);
	}

	private static ReconciliationResult assembleSinglePassResult(
		UUID tenantId,
		LocalDate businessDate,
		List<SinglePassRow> rows
	) {
		int orderCount = 0;
		long platformTotal = 0L;
		long ledgerTotal = 0L;
		long voucherTotal = 0L;
		long pgTotal = 0L;
		List<DiscrepancyRecord> discrepancies = new ArrayList<>();
		for (SinglePassRow r : rows) {
			if ("SUMMARY".equals(r.rowKind())) {
				orderCount = (int) r.orderCount();
				platformTotal = r.platformTotalKrw();
				ledgerTotal = r.ledgerTotalKrw();
				voucherTotal = r.voucherTotalKrw();
				pgTotal = r.pgTotalKrw();
			} else {
				discrepancies.add(new DiscrepancyRecord(
					tenantId,
					r.orderId(),
					DiscrepancyType.valueOf(r.discrepancyType()),
					r.expectedKrw(),
					r.actualKrw(),
					r.diffKrw()
				));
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

	private static <T> List<T> streamAndDetach(
		Session session,
		String jpql,
		Class<T> type,
		UUID tenantId,
		LocalDate d,
		LocalDate dEnd
	) {
		var q = session.createSelectionQuery(jpql, type)
			.setParameter("t", tenantId)
			.setParameter("d", d)
			.setReadOnly(true)
			.setFetchSize(FETCH_SIZE);
		if (dEnd != null) {
			q.setParameter("dEnd", dEnd);
		}
		List<T> out = new ArrayList<>();
		try (Stream<T> stream = q.getResultStream()) {
			stream.forEach(entity -> {
				out.add(entity);
				session.detach(entity);
			});
		}
		return out;
	}
}
