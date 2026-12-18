// ---
// title: schema-first-db/engine/SchemaFirstSqlReconciliationService
// description: 'PostgreSQL 18 파티션·지연 트리거·행 수준 보안·단일 패스 CTE 원시 SQL + EXPLAIN (ANALYZE, BUFFERS) 계측으로 4자 대사를 수행하는 서비스'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] JPA·jOOQ 추상화 없이 PostgreSQL 18 네이티브 스키마 기능과 SQLFluff 검증 원시 SQL만으로
//   4자 정산 대사를 수행했을 때의 처리 시간·SQL 왕복 수·공유 버퍼 히트/읽기·JVM 힙/GC를 공정 계측해야 한다.
// [동작] 1) JDBC batchUpdate로 동일 DeterministicDatasetSpec 적재(지연 대차균형 트리거 자동 검증 + ANALYZE),
//   2) 테넌트별 행 수준 보안 세션(set_config) 설정 후 단일 패스 CTE 총액 집계 + 불일치 집합 차집합 SQL 실행,
//   3) EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)으로 실제 공유 버퍼 히트·읽기 블록 계측,
//   4) public.experiment_benchmark_runs에 계측 스냅샷 기록.
// [확인] SchemaFirstExperimentIntegrationTest 및 양 모듈 1원 동등성 테스트로 검증한다.
// [한계] EXPLAIN 계측 호출 자체는 대사 wall-clock 타이머 밖에서 1회 별도 수행해 본 실행 시간 오염을 방지한다.

package com.settlebook.exp.schemafirst.engine;

import com.settlebook.exp.common.BenchmarkMetrics;
import com.settlebook.exp.common.DeterministicDatasetSpec;
import com.settlebook.exp.common.ExperimentMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class SchemaFirstSqlReconciliationService {

	private static final Logger log = LoggerFactory.getLogger(SchemaFirstSqlReconciliationService.class);

	private record TotalsRow(
		int orderCount,
		long platformTotalKrw,
		long ledgerTotalKrw,
		long voucherTotalKrw,
		long pgTotalKrw
	) {
	}

	private record DiscrepancyRow(
		UUID orderId,
		String externalOrderId,
		String discrepancyType,
		long expectedKrw,
		long actualKrw,
		long diffKrw,
		String detail
	) {
	}

	private final JdbcClient jdbcClient;
	private final NamedParameterJdbcTemplate namedJdbc;
	private final SqlResourceLoader sqlLoader;
	private final ObjectMapper objectMapper = new ObjectMapper();

	public SchemaFirstSqlReconciliationService(
		JdbcClient jdbcClient,
		NamedParameterJdbcTemplate namedJdbc,
		SqlResourceLoader sqlLoader
	) {
		this.jdbcClient = jdbcClient;
		this.namedJdbc = namedJdbc;
		this.sqlLoader = sqlLoader;
	}

	@Transactional
	public long seedDatasetViaJdbcBatch(DeterministicDatasetSpec.DatasetBundle bundle) {
		long startNs = System.nanoTime();
		LocalDate date = bundle.businessDate();
		Instant now = Instant.now();

		String upsertTenantSql = sqlLoader.load("sql/upsert_tenant.sql");
		for (DeterministicDatasetSpec.TenantFixture t : bundle.tenants()) {
			jdbcClient.sql(upsertTenantSql)
				.param("id", t.id())
				.param("code", t.code())
				.param("tenantName", t.tenantName())
				.param("status", "ACTIVE")
				.param("createdAt", Timestamp.from(now))
				.update();
		}

		Integer existing = jdbcClient.sql("SELECT COUNT(*) FROM exp_schema_first.delivery_orders WHERE business_date = :d")
			.param("d", Date.valueOf(date))
			.query(Integer.class)
			.single();

		if (existing == null || existing != bundle.orders().size()) {
			jdbcClient.sql("DELETE FROM exp_schema_first.pg_settlements WHERE business_date = :d").param("d", Date.valueOf(date)).update();
			jdbcClient.sql("DELETE FROM exp_schema_first.erp_vouchers WHERE business_date = :d").param("d", Date.valueOf(date)).update();
			jdbcClient.sql("DELETE FROM exp_schema_first.ledger_entries WHERE business_date = :d").param("d", Date.valueOf(date)).update();
			jdbcClient.sql("DELETE FROM exp_schema_first.delivery_orders WHERE business_date = :d").param("d", Date.valueOf(date)).update();

			MapSqlParameterSource[] orderParams = bundle.orders().stream()
				.map(o -> new MapSqlParameterSource()
					.addValue("id", o.id())
					.addValue("tenantId", o.tenantId())
					.addValue("businessDate", Date.valueOf(o.businessDate()))
					.addValue("externalOrderId", o.externalOrderId())
					.addValue("platformCode", o.platformCode())
					.addValue("orderStatus", o.orderStatus())
					.addValue("netPaymentKrw", o.netPaymentKrw())
					.addValue("createdAt", Timestamp.from(now)))
				.toArray(MapSqlParameterSource[]::new);
			namedJdbc.batchUpdate(sqlLoader.load("sql/insert_order.sql"), orderParams);

			MapSqlParameterSource[] entryParams = bundle.ledgers().stream()
				.map(l -> new MapSqlParameterSource()
					.addValue("id", l.id())
					.addValue("tenantId", l.tenantId())
					.addValue("businessDate", Date.valueOf(l.businessDate()))
					.addValue("orderId", l.orderId())
					.addValue("entryType", l.entryType())
					.addValue("netLedgerKrw", l.netLedgerKrw())
					.addValue("totalDebitKrw", l.debitKrw())
					.addValue("totalCreditKrw", l.creditKrw())
					.addValue("postedAt", Timestamp.from(now)))
				.toArray(MapSqlParameterSource[]::new);
			namedJdbc.batchUpdate(sqlLoader.load("sql/insert_ledger_entry.sql"), entryParams);

			MapSqlParameterSource[] lineParams = new MapSqlParameterSource[bundle.ledgers().size() * 2];
			int idx = 0;
			for (DeterministicDatasetSpec.LedgerEntryFixture l : bundle.ledgers()) {
				long absAmt = Math.abs(l.debitKrw());
				lineParams[idx++] = new MapSqlParameterSource()
					.addValue("id", DeterministicDatasetSpec.stableUuid("line-d:" + l.id()))
					.addValue("businessDate", Date.valueOf(l.businessDate()))
					.addValue("ledgerEntryId", l.id())
					.addValue("lineNo", (short) 1)
					.addValue("entrySide", "DEBIT")
					.addValue("accountCode", "1080")
					.addValue("amountKrw", absAmt);
				lineParams[idx++] = new MapSqlParameterSource()
					.addValue("id", DeterministicDatasetSpec.stableUuid("line-c:" + l.id()))
					.addValue("businessDate", Date.valueOf(l.businessDate()))
					.addValue("ledgerEntryId", l.id())
					.addValue("lineNo", (short) 2)
					.addValue("entrySide", "CREDIT")
					.addValue("accountCode", "4010")
					.addValue("amountKrw", absAmt);
			}
			namedJdbc.batchUpdate(sqlLoader.load("sql/insert_ledger_line.sql"), lineParams);

			MapSqlParameterSource[] voucherParams = bundle.vouchers().stream()
				.map(v -> new MapSqlParameterSource()
					.addValue("id", v.id())
					.addValue("tenantId", v.tenantId())
					.addValue("businessDate", Date.valueOf(v.businessDate()))
					.addValue("orderId", v.orderId())
					.addValue("voucherStatus", v.voucherStatus())
					.addValue("amountKrw", v.amountKrw())
					.addValue("sentAt", "SENT".equalsIgnoreCase(v.voucherStatus()) ? Timestamp.from(now) : null))
				.toArray(MapSqlParameterSource[]::new);
			namedJdbc.batchUpdate(sqlLoader.load("sql/insert_voucher.sql"), voucherParams);

			MapSqlParameterSource[] pgParams = bundle.pgSettlements().stream()
				.map(p -> new MapSqlParameterSource()
					.addValue("id", p.id())
					.addValue("tenantId", p.tenantId())
					.addValue("businessDate", Date.valueOf(p.businessDate()))
					.addValue("orderId", p.orderId())
					.addValue("pgProvider", p.pgProvider())
					.addValue("payoutKrw", p.payoutKrw())
					.addValue("settledAt", Timestamp.from(now)))
				.toArray(MapSqlParameterSource[]::new);
			namedJdbc.batchUpdate(sqlLoader.load("sql/insert_pg_settlement.sql"), pgParams);
		}

		return (System.nanoTime() - startNs) / 1_000_000L;
	}

	@Transactional
	public BenchmarkMetrics.BenchmarkRunSnapshot executeReconciliationAndRecordMetrics(
		String experimentRunId,
		LocalDate businessDate,
		int ordersPerTenant,
		long seedDurationMs
	) {
		BenchmarkMetrics.JvmResourceSnapshot jvmBefore = BenchmarkMetrics.captureJvmSnapshot();
		AtomicLong sqlCounter = new AtomicLong(0);
		long startNs = System.nanoTime();

		sqlCounter.incrementAndGet();
		List<UUID> tenantIds = jdbcClient.sql(sqlLoader.load("sql/select_active_tenants.sql"))
			.query((rs, rowNum) -> rs.getObject("id", UUID.class))
			.list();

		String totalsSql = sqlLoader.load("sql/reconcile_4way_totals.sql");
		String discSql = sqlLoader.load("sql/reconcile_4way_discrepancies.sql");
		String upsertRunSql = sqlLoader.load("sql/upsert_reconciliation_run.sql");
		String deleteDiscSql = sqlLoader.load("sql/delete_discrepancies_for_run.sql");
		String insertDiscSql = sqlLoader.load("sql/insert_discrepancy.sql");

		int totalOrders = 0;
		int totalDiscrepancies = 0;
		long sumPlatform = 0L;
		long sumLedger = 0L;
		long sumVoucher = 0L;
		long sumPg = 0L;
		Instant executedAt = Instant.now();

		for (UUID tenantId : tenantIds) {
			// Enforce PostgreSQL Row-Level Security tenant context in-transaction
			jdbcClient.sql("SELECT set_config('app.current_tenant_id', :tid, true)")
				.param("tid", tenantId.toString())
				.query(String.class)
				.single();

			sqlCounter.incrementAndGet();
			TotalsRow totals = jdbcClient.sql(totalsSql)
				.param("tenantId", tenantId)
				.param("businessDate", Date.valueOf(businessDate))
				.query((rs, rowNum) -> new TotalsRow(
					rs.getInt("order_count"),
					rs.getLong("platform_total_krw"),
					rs.getLong("ledger_total_krw"),
					rs.getLong("voucher_total_krw"),
					rs.getLong("pg_total_krw")
				))
				.single();

			sqlCounter.incrementAndGet();
			List<DiscrepancyRow> discs = jdbcClient.sql(discSql)
				.param("tenantId", tenantId)
				.param("businessDate", Date.valueOf(businessDate))
				.query((rs, rowNum) -> new DiscrepancyRow(
					rs.getObject("order_id", UUID.class),
					rs.getString("external_order_id"),
					rs.getString("discrepancy_type"),
					rs.getLong("expected_krw"),
					rs.getLong("actual_krw"),
					rs.getLong("diff_krw"),
					rs.getString("detail")
				))
				.list();

			long maxDiff = Math.max(
				Math.abs(totals.platformTotalKrw() - totals.ledgerTotalKrw()),
				Math.max(
					Math.abs(totals.platformTotalKrw() - totals.voucherTotalKrw()),
					Math.abs(totals.platformTotalKrw() - totals.pgTotalKrw())
				)
			);
			String status = discs.isEmpty() && maxDiff == 0L ? "MATCHED" : "MISMATCHED";

			sqlCounter.incrementAndGet();
			UUID runId = jdbcClient.sql(upsertRunSql)
				.param("id", UUID.randomUUID())
				.param("tenantId", tenantId)
				.param("businessDate", Date.valueOf(businessDate))
				.param("status", status)
				.param("orderCount", totals.orderCount())
				.param("platformTotalKrw", totals.platformTotalKrw())
				.param("ledgerTotalKrw", totals.ledgerTotalKrw())
				.param("voucherTotalKrw", totals.voucherTotalKrw())
				.param("pgTotalKrw", totals.pgTotalKrw())
				.param("discrepancyKrw", maxDiff)
				.param("discrepancyCount", discs.size())
				.param("executedAt", Timestamp.from(executedAt))
				.query(UUID.class)
				.single();

			sqlCounter.incrementAndGet();
			jdbcClient.sql(deleteDiscSql).param("runId", runId).update();

			if (!discs.isEmpty()) {
				sqlCounter.incrementAndGet();
				MapSqlParameterSource[] batch = discs.stream()
					.map(d -> new MapSqlParameterSource()
						.addValue("id", UUID.randomUUID())
						.addValue("runId", runId)
						.addValue("tenantId", tenantId)
						.addValue("businessDate", Date.valueOf(businessDate))
						.addValue("orderId", d.orderId())
						.addValue("externalOrderId", d.externalOrderId())
						.addValue("discrepancyType", d.discrepancyType())
						.addValue("expectedKrw", d.expectedKrw())
						.addValue("actualKrw", d.actualKrw())
						.addValue("diffKrw", d.diffKrw())
						.addValue("detail", d.detail())
						.addValue("createdAt", Timestamp.from(executedAt)))
					.toArray(MapSqlParameterSource[]::new);
				namedJdbc.batchUpdate(insertDiscSql, batch);
			}

			totalOrders += totals.orderCount();
			totalDiscrepancies += discs.size();
			sumPlatform = Math.addExact(sumPlatform, totals.platformTotalKrw());
			sumLedger = Math.addExact(sumLedger, totals.ledgerTotalKrw());
			sumVoucher = Math.addExact(sumVoucher, totals.voucherTotalKrw());
			sumPg = Math.addExact(sumPg, totals.pgTotalKrw());
		}

		long reconcileDurationMs = (System.nanoTime() - startNs) / 1_000_000L;
		BenchmarkMetrics.JvmResourceSnapshot jvmAfter = BenchmarkMetrics.captureJvmSnapshot();

		// Capture real EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) shared buffer stats OUTSIDE the timed section
		long[] bufferStats = captureExplainBuffers(tenantIds, businessDate, totalsSql, discSql);

		BenchmarkMetrics.BenchmarkRunSnapshot snapshot = new BenchmarkMetrics.BenchmarkRunSnapshot(
			UUID.randomUUID(),
			experimentRunId,
			ExperimentMode.SCHEMA_FIRST_DB,
			businessDate,
			ordersPerTenant,
			totalOrders,
			totalDiscrepancies,
			sumPlatform,
			sumLedger,
			sumVoucher,
			sumPg,
			seedDurationMs,
			reconcileDurationMs,
			seedDurationMs + reconcileDurationMs,
			sqlCounter.get(),
			bufferStats[0],
			bufferStats[1],
			jvmAfter.heapUsedMb(),
			jvmAfter.heapPeakMb(),
			Math.max(0L, jvmAfter.gcCount() - jvmBefore.gcCount()),
			Math.max(0L, jvmAfter.gcTimeMs() - jvmBefore.gcTimeMs()),
			"PostgreSQL 18 RANGE partition + deferred balance trigger + RLS + single-pass CTE raw SQL (SQLFluff 0 violations)",
			executedAt
		);

		namedJdbc.update(
			sqlLoader.load("sql/insert_benchmark_run.sql"),
			new MapSqlParameterSource()
				.addValue("id", snapshot.id())
				.addValue("experimentRunId", snapshot.experimentRunId())
				.addValue("experimentMode", snapshot.mode().code())
				.addValue("businessDate", Date.valueOf(snapshot.businessDate()))
				.addValue("ordersPerTenant", snapshot.ordersPerTenant())
				.addValue("totalOrderCount", snapshot.totalOrderCount())
				.addValue("discrepancyCount", snapshot.discrepancyCount())
				.addValue("platformTotalKrw", snapshot.platformTotalKrw())
				.addValue("ledgerTotalKrw", snapshot.ledgerTotalKrw())
				.addValue("voucherTotalKrw", snapshot.voucherTotalKrw())
				.addValue("pgTotalKrw", snapshot.pgTotalKrw())
				.addValue("seedDurationMs", snapshot.seedDurationMs())
				.addValue("reconcileDurationMs", snapshot.reconcileDurationMs())
				.addValue("totalDurationMs", snapshot.totalDurationMs())
				.addValue("sqlStatementCount", snapshot.sqlStatementCount())
				.addValue("dbSharedBufferHits", snapshot.dbSharedBufferHits())
				.addValue("dbSharedBufferReads", snapshot.dbSharedBufferReads())
				.addValue("wasHeapUsedMb", snapshot.wasHeapUsedMb())
				.addValue("wasHeapPeakMb", snapshot.wasHeapPeakMb())
				.addValue("gcCountDelta", snapshot.gcCountDelta())
				.addValue("gcPauseMsDelta", snapshot.gcPauseMsDelta())
				.addValue("notes", snapshot.notes())
				.addValue("executedAt", Timestamp.from(snapshot.executedAt()))
		);

		log.info(
			"SCHEMA-FIRST-DB benchmark finished runId={} date={} orders={} discrepancies={} seedMs={} reconcileMs={} sqlStatements={} bufHits={} bufReads={} heapPeakMb={}",
			experimentRunId, businessDate, totalOrders, totalDiscrepancies,
			seedDurationMs, reconcileDurationMs, sqlCounter.get(), bufferStats[0], bufferStats[1], jvmAfter.heapPeakMb()
		);
		return snapshot;
	}

	private long[] captureExplainBuffers(List<UUID> tenantIds, LocalDate businessDate, String totalsSql, String discSql) {
		long hits = 0L;
		long reads = 0L;
		for (UUID tenantId : tenantIds) {
			MapSqlParameterSource params = new MapSqlParameterSource()
				.addValue("tenantId", tenantId)
				.addValue("businessDate", Date.valueOf(businessDate));
			for (String sql : List.of(totalsSql, discSql)) {
				String planJson = namedJdbc.queryForObject(
					"EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) " + sql,
					params,
					String.class
				);
				if (planJson != null) {
					JsonNode plan = objectMapper.readTree(planJson).get(0).get("Plan");
					hits += plan.path("Shared Hit Blocks").asLong(0L);
					reads += plan.path("Shared Read Blocks").asLong(0L);
				}
			}
		}
		return new long[] {hits, reads};
	}
}
