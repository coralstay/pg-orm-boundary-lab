// ---
// title: settlebook-was-batch/feature/ProgrammableOpenFeatureProvider
// description: 'CNCF OpenFeature FeatureProvider를 구현하는 $0/월 인프로세스 객체지향 규칙 평가 프로바이더'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 유료 SaaS 없이 OpenFeature 표준 프로바이더 계약을 준수하며 WAS 대사 전략과 기능 권한을 평가한다.
// [동작] 정의 기본 규칙 -> 전역 오버라이드 -> 테넌트 권한 순으로 boolean/string 평가를 수행하고 ImmutableMetadata를 반환한다.
// [확인] OpenFeatureOopTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 다중 인스턴스 실시간 콘솔 토글이 필요해지면 flagd/Unleash 프로바이더 Bean 1개만 교체한다.

package com.settlebook.was.feature;

import dev.openfeature.sdk.ErrorCode;
import dev.openfeature.sdk.EvaluationContext;
import dev.openfeature.sdk.FeatureProvider;
import dev.openfeature.sdk.Hook;
import dev.openfeature.sdk.ImmutableMetadata;
import dev.openfeature.sdk.Metadata;
import dev.openfeature.sdk.ProviderEvaluation;
import dev.openfeature.sdk.Reason;
import dev.openfeature.sdk.Value;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public class ProgrammableOpenFeatureProvider implements FeatureProvider {

	public static final String PROVIDER_NAME = "settlebook-was-batch-programmable-provider";

	private final Map<String, FeatureFlagDefinition> definitions = new ConcurrentHashMap<>();
	private final Map<String, Boolean> globalOverrides;
	private final Map<String, Map<String, Boolean>> tenantEntitlements;
	private final List<Hook> hooks;

	public ProgrammableOpenFeatureProvider(FeatureProperties properties, AuditTelemetryHook auditHook) {
		Objects.requireNonNull(properties, "properties must not be null");
		this.definitions.putAll(FeatureFlagDefinition.defaultCatalog());
		this.globalOverrides = normalizeMap(properties.overrides());
		this.tenantEntitlements = normalizeNested(properties.tenantEntitlements());
		this.hooks = auditHook == null ? List.of() : List.of(auditHook);
	}

	@Override
	public Metadata getMetadata() {
		return () -> PROVIDER_NAME;
	}

	@Override
	public List<Hook> getProviderHooks() {
		return hooks;
	}

	public Map<String, FeatureFlagDefinition> definitions() {
		return Collections.unmodifiableMap(definitions);
	}

	public void registerDefinition(FeatureFlagDefinition definition) {
		definitions.put(definition.key(), definition);
	}

	@Override
	public ProviderEvaluation<Boolean> getBooleanEvaluation(String key, Boolean defaultValue, EvaluationContext ctx) {
		FeatureFlagDefinition def = definitions.get(norm(key));
		if (def == null) {
			return ProviderEvaluation.<Boolean>builder()
				.value(Boolean.TRUE.equals(defaultValue))
				.reason(Reason.ERROR.name())
				.errorCode(ErrorCode.FLAG_NOT_FOUND)
				.errorMessage("Unregistered flag: " + key)
				.build();
		}
		Resolution r = resolve(def, ctx);
		return ProviderEvaluation.<Boolean>builder()
			.value(r.enabled())
			.variant(r.enabled() ? def.enabledVariant() : def.disabledVariant())
			.reason(r.reason().name())
			.flagMetadata(metadata(def, r.ruleName()))
			.build();
	}

	@Override
	public ProviderEvaluation<String> getStringEvaluation(String key, String defaultValue, EvaluationContext ctx) {
		FeatureFlagDefinition def = definitions.get(norm(key));
		if (def == null) {
			return ProviderEvaluation.<String>builder()
				.value(defaultValue)
				.reason(Reason.ERROR.name())
				.errorCode(ErrorCode.FLAG_NOT_FOUND)
				.errorMessage("Unregistered string flag: " + key)
				.build();
		}
		Resolution r = resolve(def, ctx);
		String variantKey = r.enabled() ? def.enabledVariant() : def.disabledVariant();
		return ProviderEvaluation.<String>builder()
			.value(def.variants().getOrDefault(variantKey, variantKey))
			.variant(variantKey)
			.reason(r.reason().name())
			.flagMetadata(metadata(def, r.ruleName()))
			.build();
	}

	@Override
	public ProviderEvaluation<Integer> getIntegerEvaluation(String key, Integer defaultValue, EvaluationContext ctx) {
		return ProviderEvaluation.<Integer>builder().value(defaultValue).reason(Reason.DEFAULT.name()).build();
	}

	@Override
	public ProviderEvaluation<Double> getDoubleEvaluation(String key, Double defaultValue, EvaluationContext ctx) {
		return ProviderEvaluation.<Double>builder().value(defaultValue).reason(Reason.DEFAULT.name()).build();
	}

	@Override
	public ProviderEvaluation<Value> getObjectEvaluation(String key, Value defaultValue, EvaluationContext ctx) {
		return ProviderEvaluation.<Value>builder().value(defaultValue).reason(Reason.DEFAULT.name()).build();
	}

	private record Resolution(boolean enabled, Reason reason, String ruleName) {
	}

	private Resolution resolve(FeatureFlagDefinition def, EvaluationContext ctx) {
		ActivationRule.RuleDecision decision = def.defaultRule().evaluate(def.key(), ctx);
		boolean enabled = decision.matched();
		Reason reason = decision.reason();
		String ruleName = decision.ruleName();

		Boolean ov = globalOverrides.get(def.key());
		if (ov != null) {
			enabled = ov;
			reason = Reason.STATIC;
			ruleName = "global_override";
		}

		String tenantKey = ctx == null || ctx.getTargetingKey() == null ? "" : ctx.getTargetingKey().trim();
		if (!tenantKey.isEmpty()) {
			Map<String, Boolean> scoped = tenantEntitlements.get(tenantKey);
			if (scoped != null && scoped.containsKey(def.key())) {
				enabled = scoped.get(def.key());
				reason = Reason.TARGETING_MATCH;
				ruleName = "tenant_entitlement:" + tenantKey;
			}
		}
		return new Resolution(enabled, reason, ruleName);
	}

	private static ImmutableMetadata metadata(FeatureFlagDefinition def, String matchedRule) {
		ImmutableMetadata.ImmutableMetadataBuilder b = ImmutableMetadata.builder()
			.addString("owner", def.owner())
			.addString("category", def.category().name())
			.addString("matched_rule", matchedRule);
		if (def.expiresAt() != null) {
			b.addString("expires_at", def.expiresAt().toString());
		}
		return b.build();
	}

	private static String norm(String k) {
		return k == null ? "" : k.trim().toLowerCase(Locale.ROOT);
	}

	private static Map<String, Boolean> normalizeMap(Map<String, Boolean> src) {
		if (src == null || src.isEmpty()) {
			return Map.of();
		}
		Map<String, Boolean> out = new ConcurrentHashMap<>();
		src.forEach((k, v) -> {
			if (k != null && v != null) {
				out.put(norm(k), v);
			}
		});
		return Collections.unmodifiableMap(out);
	}

	private static Map<String, Map<String, Boolean>> normalizeNested(Map<String, Map<String, Boolean>> src) {
		if (src == null || src.isEmpty()) {
			return Map.of();
		}
		Map<String, Map<String, Boolean>> out = new ConcurrentHashMap<>();
		src.forEach((k, v) -> {
			if (k != null && v != null) {
				out.put(k.trim(), normalizeMap(v));
			}
		});
		return Collections.unmodifiableMap(out);
	}
}
