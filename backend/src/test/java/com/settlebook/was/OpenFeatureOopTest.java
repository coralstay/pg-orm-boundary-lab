// ---
// title: settlebook-was-batch/test/OpenFeatureOopTest
// description: 'CNCF OpenFeature 객체지향 활성화 규칙, SHA-256 단조 버킷, 감사 훅, 전략 라우터, 수명 감사를 검증하는 단위 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] WAS 대사 전략(hash-memory vs sort-merge)과 4자 대사 기능 권한이 CNCF OpenFeature 공식 표준과
//   만료 수명 감사 계약을 준수함을 빌드 시점에 보장해야 한다.
// [동작] ActivationRule 합성, 테넌트 권한·전역 오버라이드 우선순위, AuditTelemetryHook·Micrometer 지표,
//   FeatureStrategyRouter 전략 라우팅, FlagLifecycleAuditor 만료 탐지를 검증한다.
// [확인] ./gradlew test 실행 시 JUnit 6으로 자동 검증된다.
// [한계] 실제 Spring Boot HTTP 계층 노출은 DailyCutoffBatchJobIntegrationTest에서 검증한다.

package com.settlebook.was;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.settlebook.was.feature.ActivationRule;
import com.settlebook.was.feature.AuditTelemetryHook;
import com.settlebook.was.feature.FeatureFlagDefinition;
import com.settlebook.was.feature.FeatureFlagService;
import com.settlebook.was.feature.FeatureKey;
import com.settlebook.was.feature.FeatureProperties;
import com.settlebook.was.feature.FeatureStrategyRouter;
import com.settlebook.was.feature.FlagLifecycleAuditor;
import com.settlebook.was.feature.ProgrammableOpenFeatureProvider;
import dev.openfeature.sdk.MutableContext;
import dev.openfeature.sdk.Reason;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OpenFeatureOopTest {

	@Test
	void activationRuleCompositionAndMonotonicSha256RolloutBucketing() {
		UUID tenantA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
		MutableContext prodCtx = new MutableContext(tenantA.toString());
		prodCtx.add("environment", "prod");
		prodCtx.add("tenantId", tenantA.toString());

		MutableContext devCtx = new MutableContext(tenantA.toString());
		devCtx.add("environment", "dev");

		ActivationRule rule = ActivationRule.productionEnvironment()
			.and(ActivationRule.TenantAllowlistRule.of(List.of(tenantA.toString())))
			.or(ActivationRule.never());
		assertThat(rule.evaluate("test_flag", prodCtx).matched()).isTrue();
		assertThat(rule.evaluate("test_flag", devCtx).matched()).isFalse();
		assertThat(ActivationRule.nonProductionEnvironment().evaluate("test_flag", devCtx).matched()).isTrue();
		assertThat(ActivationRule.always().negate().evaluate("test_flag", prodCtx).matched()).isFalse();

		int bucket = ActivationRule.computeRolloutBucket("reconcile_compute_strategy", tenantA.toString());
		assertThat(bucket).isBetween(0, 99);
		assertThat(new ActivationRule.PercentageRolloutRule(0).evaluate("reconcile_compute_strategy", prodCtx).matched()).isFalse();
		assertThat(new ActivationRule.PercentageRolloutRule(100).evaluate("reconcile_compute_strategy", prodCtx).matched()).isTrue();
		assertThat(new ActivationRule.PercentageRolloutRule(bucket + 1).evaluate("reconcile_compute_strategy", prodCtx).matched()).isTrue();
		assertThat(new ActivationRule.PercentageRolloutRule(bucket).evaluate("reconcile_compute_strategy", prodCtx).reason())
			.isEqualTo(Reason.SPLIT);

		assertThatThrownBy(() -> new ActivationRule.PercentageRolloutRule(101))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void openFeatureServiceRoutesWasStrategyAppliesTenantEntitlementsAndRecordsAuditHook() {
		UUID specialTenant = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
		UUID regularTenant = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");

		SimpleMeterRegistry registry = new SimpleMeterRegistry();
		AuditTelemetryHook hook = new AuditTelemetryHook(registry);
		FeatureProperties props = new FeatureProperties(
			"prod",
			Map.of(),
			Map.of(
				specialTenant.toString(),
				Map.of(
					FeatureKey.FOUR_PARTY_PG_RECONCILIATION.key(), false,
					FeatureFlagDefinition.RECONCILE_STRATEGY_FLAG_KEY, true
				)
			)
		);
		FeatureFlagService service = new FeatureFlagService(props, hook);

		FeatureFlagService.CapabilitiesView regularCap = service.resolveFor(regularTenant);
		assertThat(regularCap.featureEngine()).isEqualTo("openfeature");
		assertThat(regularCap.providerName()).isEqualTo(ProgrammableOpenFeatureProvider.PROVIDER_NAME);
		assertThat(regularCap.features().get(FeatureKey.FOUR_PARTY_PG_RECONCILIATION.key())).isTrue();
		assertThat(regularCap.features().get(FeatureKey.DEV_EXPLAIN_DIAGNOSTICS.key())).isFalse();
		assertThat(regularCap.activeReconcileStrategy()).isEqualTo("hash-memory");

		FeatureFlagService.CapabilitiesView specialCap = service.resolveFor(specialTenant);
		assertThat(specialCap.features().get(FeatureKey.FOUR_PARTY_PG_RECONCILIATION.key())).isFalse();
		assertThat(specialCap.activeReconcileStrategy()).isEqualTo("sort-merge");

		FeatureStrategyRouter<String> router = service.reconcileStrategyRouter(
			Map.of("hash-memory", "HASH_IMPL", "sort-merge", "SORT_IMPL"),
			"hash-memory"
		);
		assertThat(router.resolve(service.buildContext(regularTenant))).isEqualTo("HASH_IMPL");
		assertThat(router.resolve(service.buildContext(specialTenant))).isEqualTo("SORT_IMPL");

		// Unregistered flag goes through error + finallyAfter hook path
		boolean unknown = service.openFeatureClient().getBooleanValue("non_existent_flag", false, service.buildContext(regularTenant));
		assertThat(unknown).isFalse();
		assertThat(hook.afterCount()).isGreaterThanOrEqualTo(10L);
		assertThat(hook.errorCount()).isEqualTo(1L);
		assertThat(hook.finallyCount()).isEqualTo(hook.afterCount() + hook.errorCount());
		assertThat(hook.recentRecords()).isNotEmpty();
		assertThat(registry.find("settlebook_was_feature_flag_evaluations_total").counters()).isNotEmpty();
	}

	@Test
	void lifecycleAuditorPassesDefaultCatalogAndCatchesExpiredOrUnownedTempFlags() {
		FeatureFlagService service = new FeatureFlagService(new FeatureProperties("prod", Map.of(), Map.of()));
		assertThat(service.auditLifecycle(LocalDate.of(2026, 12, 18))).isEmpty();
		assertThat(FeatureKey.fromKey("four_party_pg_reconciliation")).contains(FeatureKey.FOUR_PARTY_PG_RECONCILIATION);
		assertThat(FeatureKey.fromKey("unknown")).isEmpty();

		FlagLifecycleAuditor auditor = new FlagLifecycleAuditor();
		FeatureFlagDefinition badExpired = new FeatureFlagDefinition(
			"zombie_experiment",
			FeatureKey.Category.EXPERIMENT,
			"",
			LocalDate.of(2026, 1, 1),
			ActivationRule.never(),
			"on", "off", Map.of(), "off"
		);
		FeatureFlagDefinition badNoExpiry = new FeatureFlagDefinition(
			"unbounded_release",
			FeatureKey.Category.RELEASE,
			"platform",
			null,
			ActivationRule.never(),
			"on", "off", Map.of(), "off"
		);

		List<FlagLifecycleAuditor.FlagAuditViolation> violations = auditor.audit(
			List.of(badExpired, badNoExpiry),
			LocalDate.of(2026, 12, 18)
		);
		assertThat(violations)
			.extracting(FlagLifecycleAuditor.FlagAuditViolation::code)
			.containsExactlyInAnyOrder("FLAG_MISSING_OWNER", "TEMP_FLAG_EXPIRED", "TEMP_FLAG_MISSING_EXPIRATION");
	}
}
