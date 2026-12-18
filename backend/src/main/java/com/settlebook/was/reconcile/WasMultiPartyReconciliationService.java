// ---
// title: settlebook-was-batch/reconcile/WasMultiPartyReconciliationService
// description: '원시 SQL 키셋 스트리밍 추출 -> OpenFeature 라우팅 WAS 4자 대사 -> JDBC batchUpdate 적재를 조율하는 핵심 서비스'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 데이터베이스 CPU 비용을 아끼기 위해 DB에서는 단일 테이블 키셋 스캔만 수행하고,
//   실제 4자 조인·집계·불일치 판정 연산을 전부 자바 WAS에서 실행한 뒤 결과만 멱등 일괄 적재해야 한다.
// [동작] 4개 테이블을 pageSize 키셋 청크로 스트리밍 추출 -> OpenFeature FeatureStrategyRouter로
//   HashJoin/SortMerge 전략 선택 실행 -> reconciliation_runs 업서트 + reconciliation_discrepancies batchUpdate 저장.
// [확인] DailyCutoffBatchJobIntegrationTest 및 SqlExplainOffloadContractTest로 검증한다.
// [한계] 실시간 변경 스트림과 겹치지 않도록 03:00 KST 마감 완료된 영업일(D-1)을 대상으로 실행한다.

package com.settlebook.was.reconcile;

import com.settlebook.was.feature.FeatureFlagService;
import com.settlebook.was.feature.FeatureKey;
import com.settlebook.was.feature.FeatureStrategyRouter;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class WasMultiPartyReconciliationService {

	private static final Logger log = LoggerFactory.getLogger(WasMultiPartyReconciliationService.class);

	public record TenantReconciliationOutcome(
		UUID runId,
		UUID tenantId,
		LocalDate businessDate,
		String cutoffVersion,
		MultiPartyReconciliationResult result,
		int dbQueryCount,
		long wasComputeMs
	) {
	}

	private final SettlementDataPort repository;
	private final FeatureFlagService featureFlagService;
	private final Clock clock;
	private final Map<String, ReconciliationComputeStrategy> strategies;

	public WasMultiPartyReconciliationService(
		SettlementDataPort repository,
		FeatureFlagService featureFlagService,
		Clock clock
	) {
		this.repository = repository;
		this.featureFlagService = featureFlagService;
		this.clock = clock;
		this.strategies = Map.of(
			HashJoinInMemoryStrategy.NAME, new HashJoinInMemoryStrategy(),
			SortMergeBoundedMemoryStrategy.NAME, new SortMergeBoundedMemoryStrategy()
		);
	}

	public TenantReconciliationOutcome reconcileTenant(
		UUID tenantId,
		LocalDate businessDate,
		String cutoffVersion,
		int keysetPageSize,
		String overrideStrategy
	) {
		int safePageSize = Math.max(50, Math.min(keysetPageSize, 5000));
		boolean includePg = featureFlagService.isEnabled(FeatureKey.FOUR_PARTY_PG_RECONCILIATION, tenantId);
		ReconciliationComputeStrategy strategy = resolveStrategy(tenantId, overrideStrategy);

		// 1) Pure single-table keyset streaming extraction (0 DB JOIN / 0 DB GROUP BY / 0 DB SORT)
		AtomicInteger dbQueries = new AtomicInteger(0);
		List<OrderRow> orders = repository.streamAllOrdersKeyset(tenantId, businessDate, safePageSize, dbQueries);
		List<LedgerRow> ledgers = repository.streamAllLedgersKeyset(tenantId, businessDate, safePageSize, dbQueries);
		List<VoucherRow> vouchers = repository.streamAllVouchersKeyset(tenantId, businessDate, safePageSize, dbQueries);
		List<PgSettlementRow> pgSettlements = includePg
			? repository.streamAllPgSettlementsKeyset(tenantId, businessDate, safePageSize, dbQueries)
			: List.of();

		// 2) Pure Java WAS multi-party reconciliation computation
		long computeStartNs = System.nanoTime();
		MultiPartyReconciliationResult result = strategy.reconcile(
			orders, ledgers, vouchers, pgSettlements, includePg
		);
		long wasComputeMs = Math.max(0L, (System.nanoTime() - computeStartNs) / 1_000_000L);

		// 3) Idempotent upsert + JDBC batchUpdate write back
		Instant executedAt = clock.instant();
		UUID runId = repository.saveReconciliationOutcome(
			tenantId, businessDate, cutoffVersion, result, dbQueries.get(), wasComputeMs, executedAt
		);
		log.info(
			"WAS reconciliation done tenant={} date={} strategy={} status={} orders={} discrepancies={} dbQueries={} computeMs={}",
			tenantId, businessDate, result.strategyName(), result.status(),
			result.orderCount(), result.discrepancies().size(), dbQueries.get(), wasComputeMs
		);
		return new TenantReconciliationOutcome(
			runId, tenantId, businessDate, cutoffVersion, result, dbQueries.get(), wasComputeMs
		);
	}

	private ReconciliationComputeStrategy resolveStrategy(UUID tenantId, String overrideStrategy) {
		if (overrideStrategy != null && strategies.containsKey(overrideStrategy.trim())) {
			return strategies.get(overrideStrategy.trim());
		}
		FeatureStrategyRouter<ReconciliationComputeStrategy> router = featureFlagService.reconcileStrategyRouter(
			strategies,
			HashJoinInMemoryStrategy.NAME
		);
		return router.resolve(featureFlagService.buildContext(tenantId));
	}
}
