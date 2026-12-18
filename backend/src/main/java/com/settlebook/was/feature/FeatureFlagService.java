// ---
// title: settlebook-was-batch/feature/FeatureFlagService
// description: 'CNCF OpenFeature Client로 기능 권한 스냅샷과 WAS 대사 전략 라우터를 제공하는 파사드 서비스'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] WAS 대사 서비스와 REST API가 CNCF OpenFeature 단일 표준을 통해 4자 대사 활성화 여부와
//   대사 연산 전략(hash-memory vs sort-merge)을 일관 평가해야 한다.
// [동작] CapabilitiesView 계산, EvaluationContext 조립, 전략 라우터 생성, 수명 감사(auditLifecycle)를 제공한다.
// [확인] OpenFeatureOopTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 인프로세스 프로바이더 기반이며 실시간 콘솔 토글은 외부 OpenFeature Provider로 확장한다.

package com.settlebook.was.feature;

import dev.openfeature.sdk.Client;
import dev.openfeature.sdk.EvaluationContext;
import dev.openfeature.sdk.MutableContext;
import dev.openfeature.sdk.OpenFeatureAPI;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class FeatureFlagService {

	public record CapabilitiesView(
		String environment,
		String tenantId,
		String featureEngine,
		String providerName,
		Map<String, Boolean> features,
		String activeReconcileStrategy,
		List<String> releaseFlags
	) {
	}

	private final FeatureProperties properties;
	private final ProgrammableOpenFeatureProvider provider;
	private final Client openFeatureClient;
	private final AuditTelemetryHook auditHook;
	private final FlagLifecycleAuditor lifecycleAuditor;

	public FeatureFlagService(FeatureProperties properties) {
		this(properties, new AuditTelemetryHook());
	}

	public FeatureFlagService(FeatureProperties properties, AuditTelemetryHook auditHook) {
		this.properties = properties;
		this.auditHook = auditHook;
		this.provider = new ProgrammableOpenFeatureProvider(properties, auditHook);
		String domain = "was-standalone:" + UUID.randomUUID();
		OpenFeatureAPI api = OpenFeatureAPI.getInstance();
		api.setProviderAndWait(domain, this.provider);
		this.openFeatureClient = api.getClient(domain);
		this.lifecycleAuditor = new FlagLifecycleAuditor();
	}

	@Autowired
	public FeatureFlagService(
		FeatureProperties properties,
		ProgrammableOpenFeatureProvider provider,
		Client openFeatureClient,
		AuditTelemetryHook auditHook
	) {
		this.properties = properties;
		this.provider = provider;
		this.openFeatureClient = openFeatureClient;
		this.auditHook = auditHook;
		this.lifecycleAuditor = new FlagLifecycleAuditor();
	}

	public EvaluationContext buildContext(UUID tenantId) {
		MutableContext ctx = new MutableContext();
		if (tenantId != null) {
			ctx.setTargetingKey(tenantId.toString());
			ctx.add("tenantId", tenantId.toString());
		}
		ctx.add("environment", properties.environment());
		return ctx;
	}

	public boolean isEnabled(FeatureKey key, UUID tenantId) {
		return openFeatureClient.getBooleanValue(key.key(), false, buildContext(tenantId));
	}

	public CapabilitiesView resolveFor(UUID tenantId) {
		EvaluationContext ctx = buildContext(tenantId);
		Map<String, Boolean> features = new LinkedHashMap<>();
		for (FeatureKey item : FeatureKey.values()) {
			features.put(item.key(), openFeatureClient.getBooleanValue(item.key(), false, ctx));
		}
		String strategy = openFeatureClient.getStringValue(
			FeatureFlagDefinition.RECONCILE_STRATEGY_FLAG_KEY,
			"hash-memory",
			ctx
		);
		List<String> releaseFlags = Arrays.stream(FeatureKey.values())
			.filter(f -> f.category().requiresExpiration())
			.map(FeatureKey::key)
			.toList();
		return new CapabilitiesView(
			properties.environment(),
			tenantId == null ? null : tenantId.toString(),
			"openfeature",
			provider.getMetadata().getName(),
			Collections.unmodifiableMap(features),
			strategy,
			releaseFlags
		);
	}

	public <T> FeatureStrategyRouter<T> reconcileStrategyRouter(Map<String, T> strategies, String defaultVariant) {
		return FeatureStrategyRouter.ofString(
			openFeatureClient,
			FeatureFlagDefinition.RECONCILE_STRATEGY_FLAG_KEY,
			strategies,
			defaultVariant
		);
	}

	public List<FlagLifecycleAuditor.FlagAuditViolation> auditLifecycle(LocalDate referenceDate) {
		return lifecycleAuditor.audit(provider.definitions().values(), referenceDate);
	}

	public ProgrammableOpenFeatureProvider provider() {
		return provider;
	}

	public Client openFeatureClient() {
		return openFeatureClient;
	}

	public AuditTelemetryHook auditHook() {
		return auditHook;
	}
}
