// ---
// title: common-contract/BenchmarkMetrics
// description: 'jpa-first와 schema-first-db의 실행 시간·SQL 왕복 수·DB 버퍼 블록·WAS 힙/GC·정산 합계 동등성을 통일 기록하는 계측 모델'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 두 대조군이 동일한 기준의 종속 변인(지연 시간, 시딩 시간, SQL 왕복 수, DB 버퍼 읽기, WAS 힙 피크, GC 정지 시간, 정합성 수치)을
//   공통 테이블(public.experiment_benchmark_runs)에 기록해야 1:1 공정 비교 리포트를 기계 생성할 수 있다.
// [동작] BenchmarkRunSnapshot 레코드와 JVM MemoryMXBean/GarbageCollectorMXBean 계측 스냅샷 도우미를 제공한다.
// [확인] CommonContractTest 및 양 모듈 통합 테스트로 검증한다.
// [한계] JVM 힙 피크는 현재 프로세스 수명 내 GC 풀 피크 기준이며 컨테이너별 독립 Cloud Run Job 실행에서 가장 정확하다.

package com.settlebook.exp.common;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class BenchmarkMetrics {

	public record JvmResourceSnapshot(long heapUsedMb, long heapPeakMb, long gcCount, long gcTimeMs) {
	}

	public record BenchmarkRunSnapshot(
		UUID id,
		String experimentRunId,
		ExperimentMode mode,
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

	private BenchmarkMetrics() {
	}

	public static JvmResourceSnapshot captureJvmSnapshot() {
		MemoryMXBean mem = ManagementFactory.getMemoryMXBean();
		long usedBytes = mem.getHeapMemoryUsage().getUsed();
		long peakBytes = 0L;
		for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
			if (pool.getType() == MemoryType.HEAP && pool.getPeakUsage() != null) {
				peakBytes += pool.getPeakUsage().getUsed();
			}
		}
		long gcCount = 0L;
		long gcTimeMs = 0L;
		for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
			if (gc.getCollectionCount() > 0) {
				gcCount += gc.getCollectionCount();
			}
			if (gc.getCollectionTime() > 0) {
				gcTimeMs += gc.getCollectionTime();
			}
		}
		return new JvmResourceSnapshot(
			usedBytes / (1024L * 1024L),
			Math.max(usedBytes, peakBytes) / (1024L * 1024L),
			gcCount,
			gcTimeMs
		);
	}
}
