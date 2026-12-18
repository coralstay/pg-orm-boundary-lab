// ---
// title: common-contract/JvmTelemetryCollector
// description: 'V5 대칭 경량 JVM 계측기: 워커 스레드 할당 바이트, 풀별 MemoryPoolMXBean 피크(합산 금지), GC 정지 시간, 마이크로초 벽시계'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 1패스 경량 확정 측정에서 부팅·시딩 잔여 피크를 초기화하고 비동시적 메모리 풀 피크를 잘못 합산하지 않으면서 모든 처리군을 대칭 계측해야 한다.
// [동작] 구간 시작 시 MemoryPoolMXBean.resetPeakUsage()·GC 카운터·ThreadMXBean 할당 바이트를 스냅샷하고, 종료 시 풀별 개별 피크 맵과 델타를 반환한다.
// [확인] CommonContractTest에서 스냅샷 측정 및 음수 방지 불변식을 검증한다.
// [한계] OS cgroups v2 cpu.stat 및 /proc/<pid>/net/dev 수집은 1계층 Linux 오케스트레이터가 담당한다.

package com.pgorm.lab.contract;

import com.sun.management.ThreadMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.util.LinkedHashMap;
import java.util.Map;

public final class JvmTelemetryCollector {

	public record IntervalSnapshot(
		long wallMicros,
		long threadAllocatedBytes,
		long gcCountDelta,
		long gcPauseMsDelta,
		Map<String, Long> perPoolPeakUsedBytes
	) {
	}

	private final long startNanos;
	private final long startAllocatedBytes;
	private final long startGcCount;
	private final long startGcPauseMs;
	private final long[] threadIds;

	private JvmTelemetryCollector(long[] threadIds) {
		this.threadIds = threadIds;
		for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
			if (pool.getType() == MemoryType.HEAP) {
				pool.resetPeakUsage();
			}
		}
		this.startAllocatedBytes = readAllocatedBytes(threadIds);
		this.startGcCount = totalGcCount();
		this.startGcPauseMs = totalGcPauseMs();
		this.startNanos = System.nanoTime();
	}

	public static JvmTelemetryCollector startCurrentThread() {
		return new JvmTelemetryCollector(new long[]{Thread.currentThread().threadId()});
	}

	public static JvmTelemetryCollector startForThreads(long[] workerThreadIds) {
		return new JvmTelemetryCollector(workerThreadIds.clone());
	}

	public IntervalSnapshot stop() {
		long elapsedMicros = Math.max(1L, (System.nanoTime() - startNanos) / 1_000L);
		long allocDelta = Math.max(0L, readAllocatedBytes(threadIds) - startAllocatedBytes);
		long gcCount = Math.max(0L, totalGcCount() - startGcCount);
		long gcPause = Math.max(0L, totalGcPauseMs() - startGcPauseMs);

		// V5 Patch #4: report per-pool peaks individually (NEVER sum non-simultaneous Eden + Survivor + Old Gen!)
		Map<String, Long> perPoolPeaks = new LinkedHashMap<>();
		for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
			if (pool.getType() == MemoryType.HEAP && pool.getPeakUsage() != null) {
				perPoolPeaks.put(pool.getName(), pool.getPeakUsage().getUsed());
			}
		}
		return new IntervalSnapshot(elapsedMicros, allocDelta, gcCount, gcPause, Map.copyOf(perPoolPeaks));
	}

	private static long readAllocatedBytes(long[] ids) {
		java.lang.management.ThreadMXBean raw = ManagementFactory.getThreadMXBean();
		if (raw instanceof ThreadMXBean sunBean && sunBean.isThreadAllocatedMemorySupported()) {
			long sum = 0L;
			for (long bytes : sunBean.getThreadAllocatedBytes(ids)) {
				if (bytes > 0) {
					sum += bytes;
				}
			}
			return sum;
		}
		return 0L;
	}

	private static long totalGcCount() {
		long sum = 0L;
		for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
			long c = gc.getCollectionCount();
			if (c > 0) {
				sum += c;
			}
		}
		return sum;
	}

	private static long totalGcPauseMs() {
		long sum = 0L;
		for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
			long t = gc.getCollectionTime();
			if (t > 0) {
				sum += t;
			}
		}
		return sum;
	}
}
