// ---
// title: benchmark-api/BenchmarkComparisonController
// description: 'public.experiment_benchmark_runs에서 jpa-first와 schema-first-db의 1:1 공정 비교 수치와 1원 동등성 판정을 반환하는 REST 컨트롤러'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 두 독립 배치(settlebook-batch-jpa-first, settlebook-batch-schema-first-db)가 같은 experiment_run_id로 기록한
//   소요 시간·SQL 왕복 수·공유 버퍼·JVM 힙/GC·정산 합계 1원 일치 여부를 한 번에 비교 조회해야 한다.
// [동작] /api/v1/experiment/summary, /api/v1/experiment/runs, /api/v1/experiment/compare 엔드포인트를 제공한다.
// [확인] BenchmarkApiControllerTest 및 라이브 Cloud Run Service HTTPS 프로브로 검증한다.
// [한계] 공용 벤치마크 계측 테이블(public.experiment_benchmark_runs)이 아직 생성되기 전이면 빈 목록을 안전 반환한다.

package com.settlebook.exp.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/experiment")
public class BenchmarkComparisonController {

	public record BenchmarkRow(
		UUID id,
		String experimentRunId,
		String experimentMode,
		LocalDate businessDate,
		int ordersPerTenant,
		int totalOrderCount,
		int discrepancyCount,
		long platformTotalKrw,
		long ledgerTotalKrw,
		long voucherTotalKrw,
		long pgTotalKrw,
		long seedDurationMs,
		long reconcileDurationMs,
		long totalDurationMs,
		long sqlStatementCount,
		long dbSharedBufferHits,
		long dbSharedBufferReads,
		long wasHeapUsedMb,
		long wasHeapPeakMb,
		long gcCountDelta,
		long gcPauseMsDelta,
		String notes,
		Instant executedAt
	) {
	}

	private final JdbcClient jdbcClient;

	public BenchmarkComparisonController(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@GetMapping("/summary")
	public ResponseEntity<Map<String, Object>> summary() {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("repository", "coralstay/settlebook-was-batch");
		body.put("experimentDesign", "Controlled Single-Variable Benchmark: JPA-First vs Schema-First DB");
		body.put("controlledVariables", List.of(
			"Java 25 + Spring Boot 4.2.0 + Spring Batch 6.1.0",
			"Identical Cloud Run Job Spec (1 vCPU / 1 GiB RAM, single-threaded)",
			"Shared Cloud SQL PostgreSQL 18 (db-f1-micro) with isolated schemas (exp_jpa_first vs exp_schema_first)",
			"Deterministic 4-Party Dataset (Orders x Double-Entry Ledger x ERP Vouchers x PG Payouts)",
			"Zero side stacks (no frontend, no auth, no messaging)",
			"Strict Sequential Execution via Google Cloud Workflows (03:00 KST daily, 15s cooldown)"
		));
		body.put("independentVariable", Map.of(
			"controlA", "jpa-first: Spring Data JPA + Hibernate 7 + @Entity associations + dirty checking + plain tables (0 partitions/triggers/raw SQL)",
			"controlB", "schema-first-db: Flyway PostgreSQL 18 RANGE partitions + deferred balance trigger + RLS + covering indexes + SQLFluff raw .sql + JdbcClient (0 JPA/jOOQ)"
		));
		body.put("orchestration", "Cloud Scheduler (0 3 * * * Asia/Seoul) -> Google Cloud Workflows -> batch-jpa-first -> 15s cooldown -> batch-schema-first-db");
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
	}

	@GetMapping("/runs")
	public ResponseEntity<List<BenchmarkRow>> recentRuns(@RequestParam(defaultValue = "20") int limit) {
		int safeLimit = Math.max(1, Math.min(limit, 100));
		List<BenchmarkRow> rows;
		try {
			rows = jdbcClient.sql("""
				SELECT id, experiment_run_id, experiment_mode, business_date, orders_per_tenant,
				       total_order_count, discrepancy_count, platform_total_krw, ledger_total_krw,
				       voucher_total_krw, pg_total_krw, seed_duration_ms, reconcile_duration_ms,
				       total_duration_ms, sql_statement_count, db_shared_buffer_hits, db_shared_buffer_reads,
				       was_heap_used_mb, was_heap_peak_mb, gc_count_delta, gc_pause_ms_delta, notes, executed_at
				FROM public.experiment_benchmark_runs
				ORDER BY executed_at DESC
				LIMIT :limitCount
				""")
				.param("limitCount", safeLimit)
				.query((rs, rowNum) -> new BenchmarkRow(
					rs.getObject("id", UUID.class),
					rs.getString("experiment_run_id"),
					rs.getString("experiment_mode"),
					rs.getDate("business_date").toLocalDate(),
					rs.getInt("orders_per_tenant"),
					rs.getInt("total_order_count"),
					rs.getInt("discrepancy_count"),
					rs.getLong("platform_total_krw"),
					rs.getLong("ledger_total_krw"),
					rs.getLong("voucher_total_krw"),
					rs.getLong("pg_total_krw"),
					rs.getLong("seed_duration_ms"),
					rs.getLong("reconcile_duration_ms"),
					rs.getLong("total_duration_ms"),
					rs.getLong("sql_statement_count"),
					rs.getLong("db_shared_buffer_hits"),
					rs.getLong("db_shared_buffer_reads"),
					rs.getLong("was_heap_used_mb"),
					rs.getLong("was_heap_peak_mb"),
					rs.getLong("gc_count_delta"),
					rs.getLong("gc_pause_ms_delta"),
					rs.getString("notes"),
					rs.getTimestamp("executed_at").toInstant()
				))
				.list();
		} catch (BadSqlGrammarException missingTable) {
			rows = List.of();
		}
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(rows);
	}

	@GetMapping("/compare")
	public ResponseEntity<Map<String, Object>> compareLatest(@RequestParam(required = false) String runId) {
		List<BenchmarkRow> all = recentRuns(40).getBody();
		if (all == null || all.isEmpty()) {
			return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("status", "NO_RUNS_YET"));
		}
		String targetRunId = (runId != null && !runId.isBlank()) ? runId.trim() : all.getFirst().experimentRunId();
		BenchmarkRow jpa = all.stream()
			.filter(r -> r.experimentRunId().equals(targetRunId) && "jpa-first".equals(r.experimentMode()))
			.findFirst().orElse(null);
		BenchmarkRow schema = all.stream()
			.filter(r -> r.experimentRunId().equals(targetRunId) && "schema-first-db".equals(r.experimentMode()))
			.findFirst().orElse(null);

		Map<String, Object> out = new LinkedHashMap<>();
		out.put("experimentRunId", targetRunId);
		out.put("jpaFirst", jpa);
		out.put("schemaFirstDb", schema);
		if (jpa != null && schema != null) {
			boolean exactFinancialParity = jpa.totalOrderCount() == schema.totalOrderCount()
				&& jpa.discrepancyCount() == schema.discrepancyCount()
				&& jpa.platformTotalKrw() == schema.platformTotalKrw()
				&& jpa.ledgerTotalKrw() == schema.ledgerTotalKrw()
				&& jpa.voucherTotalKrw() == schema.voucherTotalKrw()
				&& jpa.pgTotalKrw() == schema.pgTotalKrw();
			out.put("exactFinancialParity1Krw", exactFinancialParity);
			out.put("reconcileSpeedupFactor",
				schema.reconcileDurationMs() > 0
					? Math.round(((double) jpa.reconcileDurationMs() / schema.reconcileDurationMs()) * 100.0) / 100.0
					: null);
			out.put("sqlStatementRatio",
				schema.sqlStatementCount() > 0
					? Math.round(((double) jpa.sqlStatementCount() / schema.sqlStatementCount()) * 100.0) / 100.0
					: null);
			out.put("heapPeakDeltaMb", jpa.wasHeapPeakMb() - schema.wasHeapPeakMb());
		}
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(out);
	}
}
