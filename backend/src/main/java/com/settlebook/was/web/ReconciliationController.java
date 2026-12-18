// ---
// title: settlebook-was-batch/web/ReconciliationController
// description: 'WAS 연산 오프로딩 4자 대사 결과 조회·수동 마감 실행·OpenFeature 기능 조회·아키텍처 비교 REST API 컨트롤러'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] Cloud Run Service(web 모드)에서 03:00 KST 마감 배치 실행 이력, 주문별 불일치 내역,
//   CNCF OpenFeature 기능 권한, 수동 재실행 트리거를 즉시 확인하고 운영 검증할 수 있어야 한다.
// [동작] /api/v1/architecture/summary, /api/v1/capabilities, /api/v1/reconciliation/runs,
//   /api/v1/reconciliation/runs/{runId}/discrepancies, POST /api/v1/batch/cutoff/run 엔드포인트를 제공한다.
// [확인] DailyCutoffBatchJobIntegrationTest 및 Cloud Run Service HTTPS 프로브로 검증한다.
// [한계] 상용 멀티테넌트 전환 시 인증 토큰(JWT/OIDC) 검증 필터를 앞단에 결합한다.

package com.settlebook.was.web;

import com.settlebook.was.batch.BatchRuntimeProperties;
import com.settlebook.was.batch.DailyCutoffJobTriggerService;
import com.settlebook.was.feature.FeatureFlagService;
import com.settlebook.was.feature.FeatureKey;
import com.settlebook.was.sql.RawSqlSettlementRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class ReconciliationController {

	private final RawSqlSettlementRepository repository;
	private final DailyCutoffJobTriggerService triggerService;
	private final FeatureFlagService featureFlagService;
	private final BatchRuntimeProperties properties;

	public ReconciliationController(
		RawSqlSettlementRepository repository,
		DailyCutoffJobTriggerService triggerService,
		FeatureFlagService featureFlagService,
		BatchRuntimeProperties properties
	) {
		this.repository = repository;
		this.triggerService = triggerService;
		this.featureFlagService = featureFlagService;
		this.properties = properties;
	}

	@GetMapping("/architecture/summary")
	public ResponseEntity<Map<String, Object>> architectureSummary() {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(Map.of(
				"repository", "coralstay/settlebook-was-batch",
				"architectureMode", "WAS_COMPUTE_OFFLOADING",
				"persistenceStack", "Raw SQL (.sql + SQLFluff) + Spring JdbcClient + JDBC batchUpdate (ZERO JPA, ZERO jOOQ)",
				"batchEngine", "Spring Batch 6.1 + Java 25 Virtual Threads Partitioner",
				"cutoffSchedule", String.format("%02d:00 %s", properties.cutoffHourKst(), properties.cutoffTimezone()),
				"featureFlagStandard", "CNCF OpenFeature (dev.openfeature:sdk:1.23.0)",
				"companionDbSsotRepo", "coralstay/settlebook (DDD + Spring Data JPA + jOOQ)"
			));
	}

	@GetMapping("/capabilities")
	public ResponseEntity<FeatureFlagService.CapabilitiesView> capabilities(
		@RequestParam(required = false) UUID tenantId
	) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(featureFlagService.resolveFor(tenantId));
	}

	@GetMapping("/reconciliation/runs")
	public ResponseEntity<List<RawSqlSettlementRepository.ReconciliationRunView>> listRuns(
		@RequestParam(defaultValue = "50") int limit
	) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(repository.findRecentRuns(limit));
	}

	@GetMapping("/reconciliation/runs/{runId}/discrepancies")
	public ResponseEntity<List<RawSqlSettlementRepository.DiscrepancyView>> listDiscrepancies(
		@PathVariable UUID runId
	) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(repository.findDiscrepanciesByRun(runId));
	}

	@PostMapping("/batch/cutoff/run")
	public ResponseEntity<DailyCutoffJobTriggerService.BatchRunSummary> triggerManualCutoff(
		@RequestParam(required = false) String businessDate,
		@RequestParam(required = false) String strategy
	) {
		if (!featureFlagService.isEnabled(FeatureKey.MANUAL_CUTOFF_TRIGGER, null)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "manual_cutoff_trigger feature flag is disabled");
		}
		DailyCutoffJobTriggerService.BatchRunSummary summary = triggerService.triggerCutoff(businessDate, strategy);
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(summary);
	}
}
