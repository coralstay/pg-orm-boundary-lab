-- ---
-- title: schema-first-db/sql/insert_benchmark_run
-- description: '공용 비교 계측 테이블(public.experiment_benchmark_runs)에 schema-first-db 실측 결과를 저장하는 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 대조군 A(jpa-first)와 동일한 공용 테이블에 대조군 B(schema-first-db)의 지연 시간·SQL 왕복 수·공유 버퍼 히트/읽기·JVM 힙/GC 수치를 기록한다.
-- [동작] public.experiment_benchmark_runs에 계측 행 1건을 삽입한다.
-- [확인] SQLFluff 린트 및 SchemaFirstExperimentIntegrationTest로 검증한다.
-- [한계] 비교 조회는 benchmark-api 모듈이 담당한다.

INSERT INTO public.experiment_benchmark_runs (
    id,
    experiment_run_id,
    experiment_mode,
    business_date,
    orders_per_tenant,
    total_order_count,
    discrepancy_count,
    platform_total_krw,
    ledger_total_krw,
    voucher_total_krw,
    pg_total_krw,
    seed_duration_ms,
    reconcile_duration_ms,
    total_duration_ms,
    sql_statement_count,
    db_shared_buffer_hits,
    db_shared_buffer_reads,
    was_heap_used_mb,
    was_heap_peak_mb,
    gc_count_delta,
    gc_pause_ms_delta,
    notes,
    executed_at
)
VALUES (
    :id,
    :experimentRunId,
    :experimentMode,
    :businessDate,
    :ordersPerTenant,
    :totalOrderCount,
    :discrepancyCount,
    :platformTotalKrw,
    :ledgerTotalKrw,
    :voucherTotalKrw,
    :pgTotalKrw,
    :seedDurationMs,
    :reconcileDurationMs,
    :totalDurationMs,
    :sqlStatementCount,
    :dbSharedBufferHits,
    :dbSharedBufferReads,
    :wasHeapUsedMb,
    :wasHeapPeakMb,
    :gcCountDelta,
    :gcPauseMsDelta,
    :notes,
    :executedAt
)
