// ---
// title: jpa-first/domain/BenchmarkRunEntity
// description: '공용 비교 계측 테이블(public.experiment_benchmark_runs)에 jpa-first 실측 수치를 저장하는 JPA 엔티티'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] jpa-first 배치 실행 직후 지연 시간·SQL 왕복 수·힙 피크·GC·정산 합계 계측치를 공용 비교 테이블에 JPA로 기록해야 한다.
// [동작] public.experiment_benchmark_runs에 매핑되며 BenchmarkMetrics.BenchmarkRunSnapshot을 불변 저장한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] 읽기 비교 API는 benchmark-api 모듈이 공용 테이블을 조회한다.

package com.settlebook.exp.jpafirst.domain;

import com.settlebook.exp.common.BenchmarkMetrics;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

@Entity
@Table(schema = "public", name = "experiment_benchmark_runs")
public class BenchmarkRunEntity implements Persistable<UUID> {

	@Id
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Column(name = "experiment_run_id", nullable = false, length = 128, updatable = false)
	private String experimentRunId;

	@Column(name = "experiment_mode", nullable = false, length = 32, updatable = false)
	private String experimentMode;

	@Column(name = "business_date", nullable = false, updatable = false)
	private LocalDate businessDate;

	@Column(name = "orders_per_tenant", nullable = false, updatable = false)
	private int ordersPerTenant;

	@Column(name = "total_order_count", nullable = false, updatable = false)
	private int totalOrderCount;

	@Column(name = "discrepancy_count", nullable = false, updatable = false)
	private int discrepancyCount;

	@Column(name = "platform_total_krw", nullable = false, updatable = false)
	private long platformTotalKrw;

	@Column(name = "ledger_total_krw", nullable = false, updatable = false)
	private long ledgerTotalKrw;

	@Column(name = "voucher_total_krw", nullable = false, updatable = false)
	private long voucherTotalKrw;

	@Column(name = "pg_total_krw", nullable = false, updatable = false)
	private long pgTotalKrw;

	@Column(name = "seed_duration_ms", nullable = false, updatable = false)
	private long seedDurationMs;

	@Column(name = "reconcile_duration_ms", nullable = false, updatable = false)
	private long reconcileDurationMs;

	@Column(name = "total_duration_ms", nullable = false, updatable = false)
	private long totalDurationMs;

	@Column(name = "sql_statement_count", nullable = false, updatable = false)
	private long sqlStatementCount;

	@Column(name = "db_shared_buffer_hits", nullable = false, updatable = false)
	private long dbSharedBufferHits;

	@Column(name = "db_shared_buffer_reads", nullable = false, updatable = false)
	private long dbSharedBufferReads;

	@Column(name = "was_heap_used_mb", nullable = false, updatable = false)
	private long wasHeapUsedMb;

	@Column(name = "was_heap_peak_mb", nullable = false, updatable = false)
	private long wasHeapPeakMb;

	@Column(name = "gc_count_delta", nullable = false, updatable = false)
	private long gcCountDelta;

	@Column(name = "gc_pause_ms_delta", nullable = false, updatable = false)
	private long gcPauseMsDelta;

	@Column(name = "notes", nullable = false, columnDefinition = "text", updatable = false)
	private String notes;

	@Column(name = "executed_at", nullable = false, updatable = false)
	private Instant executedAt;

	@Transient
	private boolean isNew = true;

	protected BenchmarkRunEntity() {
	}

	public static BenchmarkRunEntity from(BenchmarkMetrics.BenchmarkRunSnapshot s) {
		BenchmarkRunEntity e = new BenchmarkRunEntity();
		e.id = s.id();
		e.experimentRunId = s.experimentRunId();
		e.experimentMode = s.mode().code();
		e.businessDate = s.businessDate();
		e.ordersPerTenant = s.ordersPerTenant();
		e.totalOrderCount = s.totalOrderCount();
		e.discrepancyCount = s.discrepancyCount();
		e.platformTotalKrw = s.platformTotalKrw();
		e.ledgerTotalKrw = s.ledgerTotalKrw();
		e.voucherTotalKrw = s.voucherTotalKrw();
		e.pgTotalKrw = s.pgTotalKrw();
		e.seedDurationMs = s.seedDurationMs();
		e.reconcileDurationMs = s.reconcileDurationMs();
		e.totalDurationMs = s.totalDurationMs();
		e.sqlStatementCount = s.sqlStatementCount();
		e.dbSharedBufferHits = s.dbSharedBufferHits();
		e.dbSharedBufferReads = s.dbSharedBufferReads();
		e.wasHeapUsedMb = s.wasHeapUsedMb();
		e.wasHeapPeakMb = s.wasHeapPeakMb();
		e.gcCountDelta = s.gcCountDelta();
		e.gcPauseMsDelta = s.gcPauseMsDelta();
		e.notes = s.notes();
		e.executedAt = s.executedAt();
		e.isNew = true;
		return e;
	}

	@Override
	public UUID getId() {
		return id;
	}

	@Override
	public boolean isNew() {
		return isNew;
	}

	@PostLoad
	@PostPersist
	void markNotNew() {
		this.isNew = false;
	}
}
