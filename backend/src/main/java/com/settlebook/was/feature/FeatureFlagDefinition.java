// ---
// title: settlebook-was-batch/feature/FeatureFlagDefinition
// description: '소유자·수명 분류·만료일·활성화 규칙·WAS 대사 전략 변형을 품은 1급 도메인 레코드'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] WAS 대사 전략(hash-memory vs sort-merge)과 임시 출시 플래그의 소유권·만료일을 1급 객체로 강제한다.
// [동작] 기본 카탈로그(3개 Capabilities 플래그 + reconcile_compute_strategy 전략 선택자)를 선언한다.
// [확인] OpenFeatureOopTest 및 FlagLifecycleAuditor로 검증한다.
// [한계] 신규 임시 플래그는 반드시 expiresAt을 선언해야 지속적 통합 수명 감사를 통과한다.

package com.settlebook.was.feature;

import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public record FeatureFlagDefinition(
	String key,
	FeatureKey.Category category,
	String owner,
	LocalDate expiresAt,
	ActivationRule defaultRule,
	String enabledVariant,
	String disabledVariant,
	Map<String, String> variants,
	String defaultVariant
) {
	public static final String RECONCILE_STRATEGY_FLAG_KEY = "reconcile_compute_strategy";

	public FeatureFlagDefinition {
		Objects.requireNonNull(key, "key must not be null");
		Objects.requireNonNull(category, "category must not be null");
		Objects.requireNonNull(defaultRule, "defaultRule must not be null");
		owner = owner == null ? "" : owner.trim();
		enabledVariant = (enabledVariant == null || enabledVariant.isBlank()) ? "on" : enabledVariant;
		disabledVariant = (disabledVariant == null || disabledVariant.isBlank()) ? "off" : disabledVariant;
		variants = variants == null ? Map.of() : Map.copyOf(variants);
		defaultVariant = (defaultVariant == null || defaultVariant.isBlank()) ? "hash-memory" : defaultVariant;
	}

	public static Map<String, FeatureFlagDefinition> defaultCatalog() {
		Map<String, FeatureFlagDefinition> catalog = new LinkedHashMap<>();
		for (FeatureKey item : FeatureKey.values()) {
			ActivationRule rule = item.defaultProd()
				? ActivationRule.always()
				: ActivationRule.nonProductionEnvironment();
			LocalDate expiresAt = item.category().requiresExpiration() ? LocalDate.of(2027, 3, 31) : null;
			catalog.put(item.key(), new FeatureFlagDefinition(
				item.key(), item.category(), "was-batch-platform", expiresAt, rule, "on", "off", Map.of(), "off"
			));
		}
		catalog.put(RECONCILE_STRATEGY_FLAG_KEY, new FeatureFlagDefinition(
			RECONCILE_STRATEGY_FLAG_KEY,
			FeatureKey.Category.EXPERIMENT,
			"was-batch-platform",
			LocalDate.of(2027, 3, 31),
			ActivationRule.nonProductionEnvironment(),
			"sort-merge",
			"hash-memory",
			Map.of("hash-memory", "hash-memory", "sort-merge", "sort-merge"),
			"hash-memory"
		));
		return Collections.unmodifiableMap(catalog);
	}
}
