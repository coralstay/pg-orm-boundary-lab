// ---
// title: settlebook-was-batch/sql/RawSqlSettlementRepository
// description: 'JPA·jOOQ 없이 외부 원시 .sql 파일과 Spring JdbcClient·JDBC batchUpdate로 단일 테이블 키셋 스트리밍과 결과 적재를 수행하는 저장소'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 데이터베이스 비용을 최소화하기 위해 DB에서 JOIN/GROUP BY/SORT를 완전히 제거하고,
//   복합 색인(tenant_id, business_date, id) 키셋 페이징으로 단순 원천 행만 스트리밍 추출해 자바 WAS로 넘겨야 한다.
// [동작] SqlResourceLoader가 적재한 .sql 파일만 실행하며, 4종 스트리밍 추출(키셋 페이징)과
//   대사 실행 결과 업서트 및 불일치 항목 JDBC batchUpdate 일괄 적재를 제공한다.
// [확인] SqlExplainOffloadContractTest, DailyCutoffBatchJobIntegrationTest 및 ArchitectureBoundaryTest로 검증한다.
// [한계] 모든 읽기 SQL은 단일 테이블 키셋 스캔만 허용하며 다중 조인 추가 시 EXPLAIN 계약 테스트가 즉시 차단한다.

package com.settlebook.was.sql;

import com.settlebook.was.reconcile.DiscrepancyItem;
import com.settlebook.was.reconcile.LedgerRow;
import com.settlebook.was.reconcile.MultiPartyReconciliationResult;
import com.settlebook.was.reconcile.OrderRow;
import com.settlebook.was.reconcile.PgSettlementRow;
import com.settlebook.was.reconcile.SettlementDataPort;
import com.settlebook.was.reconcile.VoucherRow;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class RawSqlSettlementRepository implements SettlementDataPort {

	public static final UUID ZERO_UUID = new UUID(0L, 0L);

	public static final String SQL_SELECT_ACTIVE_TENANTS = "sql/extract/select_active_tenants.sql";
	public static final String SQL_STREAM_ORDERS = "sql/extract/stream_orders_keyset.sql";
	public static final String SQL_STREAM_LEDGERS = "sql/extract/stream_ledgers_keyset.sql";
	public static final String SQL_STREAM_VOUCHERS = "sql/extract/stream_vouchers_keyset.sql";
	public static final String SQL_STREAM_PG = "sql/extract/stream_pg_settlements_keyset.sql";
	public static final String SQL_UPSERT_RUN = "sql/write/upsert_reconciliation_run.sql";
	public static final String SQL_DELETE_DISCREPANCIES = "sql/write/delete_discrepancies_for_run.sql";
	public static final String SQL_INSERT_DISCREPANCY = "sql/write/insert_discrepancy.sql";
	public static final String SQL_SELECT_RUNS = "sql/query/select_reconciliation_runs.sql";
	public static final String SQL_SELECT_DISCREPANCIES = "sql/query/select_discrepancies_by_run.sql";

	public record TenantSummary(UUID id, String code, String tenantName) {
	}

	public record ReconciliationRunView(
		UUID id,
		UUID tenantId,
		LocalDate businessDate,
		String cutoffVersion,
		String strategyName,
		String status,
		int orderCount,
		long platformTotalKrw,
		long ledgerTotalKrw,
		long voucherTotalKrw,
		long pgTotalKrw,
		long discrepancyKrw,
		int discrepancyCount,
		int dbQueryCount,
		long wasComputeMs,
		Instant executedAt
	) {
	}

	public record DiscrepancyView(
		UUID id,
		UUID runId,
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		String externalOrderId,
		String discrepancyType,
		long expectedKrw,
		long actualKrw,
		long diffKrw,
		String detail,
		Instant createdAt
	) {
	}

	private final JdbcClient jdbcClient;
	private final NamedParameterJdbcTemplate namedJdbc;
	private final SqlResourceLoader sqlLoader;

	public RawSqlSettlementRepository(
		JdbcClient jdbcClient,
		NamedParameterJdbcTemplate namedJdbc,
		SqlResourceLoader sqlLoader
	) {
		this.jdbcClient = jdbcClient;
		this.namedJdbc = namedJdbc;
		this.sqlLoader = sqlLoader;
	}

	public List<TenantSummary> findActiveTenants() {
		return jdbcClient.sql(sqlLoader.load(SQL_SELECT_ACTIVE_TENANTS))
			.query((rs, rowNum) -> new TenantSummary(
				rs.getObject("id", UUID.class),
				rs.getString("code"),
				rs.getString("tenant_name")
			))
			.list();
	}

	public List<OrderRow> streamAllOrdersKeyset(UUID tenantId, LocalDate businessDate, int pageSize, AtomicInteger queryCounter) {
		String sql = sqlLoader.load(SQL_STREAM_ORDERS);
		List<OrderRow> all = new ArrayList<>();
		UUID cursor = ZERO_UUID;
		while (true) {
			queryCounter.incrementAndGet();
			List<OrderRow> page = jdbcClient.sql(sql)
				.param("tenantId", tenantId)
				.param("businessDate", Date.valueOf(businessDate))
				.param("lastId", cursor)
				.param("pageSize", pageSize)
				.query((rs, rowNum) -> new OrderRow(
					rs.getObject("id", UUID.class),
					rs.getObject("tenant_id", UUID.class),
					rs.getDate("business_date").toLocalDate(),
					rs.getString("external_order_id"),
					rs.getString("platform_code"),
					rs.getString("order_status"),
					rs.getLong("net_payment_krw")
				))
				.list();
			if (page.isEmpty()) {
				break;
			}
			all.addAll(page);
			if (page.size() < pageSize) {
				break;
			}
			cursor = page.getLast().id();
		}
		return all;
	}

	public List<LedgerRow> streamAllLedgersKeyset(UUID tenantId, LocalDate businessDate, int pageSize, AtomicInteger queryCounter) {
		String sql = sqlLoader.load(SQL_STREAM_LEDGERS);
		List<LedgerRow> all = new ArrayList<>();
		UUID cursor = ZERO_UUID;
		while (true) {
			queryCounter.incrementAndGet();
			List<LedgerRow> page = jdbcClient.sql(sql)
				.param("tenantId", tenantId)
				.param("businessDate", Date.valueOf(businessDate))
				.param("lastId", cursor)
				.param("pageSize", pageSize)
				.query((rs, rowNum) -> new LedgerRow(
					rs.getObject("id", UUID.class),
					rs.getObject("tenant_id", UUID.class),
					rs.getDate("business_date").toLocalDate(),
					rs.getObject("order_id", UUID.class),
					rs.getString("entry_type"),
					rs.getLong("net_ledger_krw")
				))
				.list();
			if (page.isEmpty()) {
				break;
			}
			all.addAll(page);
			if (page.size() < pageSize) {
				break;
			}
			cursor = page.getLast().id();
		}
		return all;
	}

	public List<VoucherRow> streamAllVouchersKeyset(UUID tenantId, LocalDate businessDate, int pageSize, AtomicInteger queryCounter) {
		String sql = sqlLoader.load(SQL_STREAM_VOUCHERS);
		List<VoucherRow> all = new ArrayList<>();
		UUID cursor = ZERO_UUID;
		while (true) {
			queryCounter.incrementAndGet();
			List<VoucherRow> page = jdbcClient.sql(sql)
				.param("tenantId", tenantId)
				.param("businessDate", Date.valueOf(businessDate))
				.param("lastId", cursor)
				.param("pageSize", pageSize)
				.query((rs, rowNum) -> new VoucherRow(
					rs.getObject("id", UUID.class),
					rs.getObject("tenant_id", UUID.class),
					rs.getDate("business_date").toLocalDate(),
					rs.getObject("order_id", UUID.class),
					rs.getString("voucher_status"),
					rs.getLong("amount_krw")
				))
				.list();
			if (page.isEmpty()) {
				break;
			}
			all.addAll(page);
			if (page.size() < pageSize) {
				break;
			}
			cursor = page.getLast().id();
		}
		return all;
	}

	public List<PgSettlementRow> streamAllPgSettlementsKeyset(
		UUID tenantId,
		LocalDate businessDate,
		int pageSize,
		AtomicInteger queryCounter
	) {
		String sql = sqlLoader.load(SQL_STREAM_PG);
		List<PgSettlementRow> all = new ArrayList<>();
		UUID cursor = ZERO_UUID;
		while (true) {
			queryCounter.incrementAndGet();
			List<PgSettlementRow> page = jdbcClient.sql(sql)
				.param("tenantId", tenantId)
				.param("businessDate", Date.valueOf(businessDate))
				.param("lastId", cursor)
				.param("pageSize", pageSize)
				.query((rs, rowNum) -> new PgSettlementRow(
					rs.getObject("id", UUID.class),
					rs.getObject("tenant_id", UUID.class),
					rs.getDate("business_date").toLocalDate(),
					rs.getObject("order_id", UUID.class),
					rs.getString("pg_provider"),
					rs.getLong("payout_krw")
				))
				.list();
			if (page.isEmpty()) {
				break;
			}
			all.addAll(page);
			if (page.size() < pageSize) {
				break;
			}
			cursor = page.getLast().id();
		}
		return all;
	}

	@Transactional
	public UUID saveReconciliationOutcome(
		UUID tenantId,
		LocalDate businessDate,
		String cutoffVersion,
		MultiPartyReconciliationResult result,
		int dbQueryCount,
		long wasComputeMs,
		Instant executedAt
	) {
		UUID candidateRunId = UUID.randomUUID();
		UUID persistedRunId = jdbcClient.sql(sqlLoader.load(SQL_UPSERT_RUN))
			.param("id", candidateRunId)
			.param("tenantId", tenantId)
			.param("businessDate", Date.valueOf(businessDate))
			.param("cutoffVersion", cutoffVersion)
			.param("strategyName", result.strategyName())
			.param("status", result.status().name())
			.param("orderCount", result.orderCount())
			.param("platformTotalKrw", result.platformTotal().amountKrw())
			.param("ledgerTotalKrw", result.ledgerTotal().amountKrw())
			.param("voucherTotalKrw", result.voucherTotal().amountKrw())
			.param("pgTotalKrw", result.pgTotal().amountKrw())
			.param("discrepancyKrw", result.discrepancy().amountKrw())
			.param("discrepancyCount", result.discrepancies().size())
			.param("dbQueryCount", dbQueryCount)
			.param("wasComputeMs", wasComputeMs)
			.param("executedAt", Timestamp.from(executedAt))
			.query(UUID.class)
			.single();

		jdbcClient.sql(sqlLoader.load(SQL_DELETE_DISCREPANCIES))
			.param("runId", persistedRunId)
			.update();

		if (!result.discrepancies().isEmpty()) {
			String insertDiscSql = sqlLoader.load(SQL_INSERT_DISCREPANCY);
			MapSqlParameterSource[] batchParams = result.discrepancies().stream()
				.map(item -> toDiscrepancyParams(persistedRunId, tenantId, businessDate, item, executedAt))
				.toArray(MapSqlParameterSource[]::new);
			namedJdbc.batchUpdate(insertDiscSql, batchParams);
		}
		return persistedRunId;
	}

	public List<ReconciliationRunView> findRecentRuns(int limit) {
		return jdbcClient.sql(sqlLoader.load(SQL_SELECT_RUNS))
			.param("limitCount", Math.max(1, Math.min(limit, 200)))
			.query((rs, rowNum) -> new ReconciliationRunView(
				rs.getObject("id", UUID.class),
				rs.getObject("tenant_id", UUID.class),
				rs.getDate("business_date").toLocalDate(),
				rs.getString("cutoff_version"),
				rs.getString("strategy_name"),
				rs.getString("status"),
				rs.getInt("order_count"),
				rs.getLong("platform_total_krw"),
				rs.getLong("ledger_total_krw"),
				rs.getLong("voucher_total_krw"),
				rs.getLong("pg_total_krw"),
				rs.getLong("discrepancy_krw"),
				rs.getInt("discrepancy_count"),
				rs.getInt("db_query_count"),
				rs.getLong("was_compute_ms"),
				rs.getTimestamp("executed_at").toInstant()
			))
			.list();
	}

	public List<DiscrepancyView> findDiscrepanciesByRun(UUID runId) {
		return jdbcClient.sql(sqlLoader.load(SQL_SELECT_DISCREPANCIES))
			.param("runId", runId)
			.query((rs, rowNum) -> new DiscrepancyView(
				rs.getObject("id", UUID.class),
				rs.getObject("run_id", UUID.class),
				rs.getObject("tenant_id", UUID.class),
				rs.getDate("business_date").toLocalDate(),
				rs.getObject("order_id", UUID.class),
				rs.getString("external_order_id"),
				rs.getString("discrepancy_type"),
				rs.getLong("expected_krw"),
				rs.getLong("actual_krw"),
				rs.getLong("diff_krw"),
				rs.getString("detail"),
				rs.getTimestamp("created_at").toInstant()
			))
			.list();
	}

	private static MapSqlParameterSource toDiscrepancyParams(
		UUID runId,
		UUID tenantId,
		LocalDate businessDate,
		DiscrepancyItem item,
		Instant createdAt
	) {
		return new MapSqlParameterSource()
			.addValue("id", UUID.randomUUID())
			.addValue("runId", runId)
			.addValue("tenantId", tenantId)
			.addValue("businessDate", Date.valueOf(businessDate))
			.addValue("orderId", item.orderId())
			.addValue("externalOrderId", item.externalOrderId())
			.addValue("discrepancyType", item.discrepancyType().name())
			.addValue("expectedKrw", item.expectedKrw())
			.addValue("actualKrw", item.actualKrw())
			.addValue("diffKrw", item.diffKrw())
			.addValue("detail", item.detail())
			.addValue("createdAt", Timestamp.from(createdAt));
	}
}
