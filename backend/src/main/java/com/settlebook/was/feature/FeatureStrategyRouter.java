// ---
// title: settlebook-was-batch/feature/FeatureStrategyRouter
// description: 'CNCF OpenFeature Client 기반 제네릭 전략 라우터(Toggle Router + GoF Strategy 패턴)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 배치·대사 서비스에 if/else 분기를 넣지 않고 OpenFeature Client 판정에 따라
//   HashJoinInMemoryStrategy와 SortMergeBoundedMemoryStrategy를 다형성으로 전환한다.
// [동작] 문자열 다변형(ofString)과 불리언 2분기(forBoolean) 팩토리를 제공하며 미등록 변형은 기본 전략으로 안전 폴백한다.
// [확인] OpenFeatureOopTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 사전에 등록된 전략 맵 안에서만 선택한다.

package com.settlebook.was.feature;

import dev.openfeature.sdk.Client;
import dev.openfeature.sdk.EvaluationContext;
import java.util.Map;
import java.util.Objects;

public final class FeatureStrategyRouter<T> {

	public record ResolvedStrategy<T>(String variant, T strategy) {
	}

	private final Client client;
	private final String flagKey;
	private final Map<String, T> strategies;
	private final String defaultVariant;
	private final boolean booleanMode;

	private FeatureStrategyRouter(
		Client client,
		String flagKey,
		Map<String, T> strategies,
		String defaultVariant,
		boolean booleanMode
	) {
		this.client = Objects.requireNonNull(client, "client must not be null");
		this.flagKey = Objects.requireNonNull(flagKey, "flagKey must not be null");
		this.strategies = Map.copyOf(Objects.requireNonNull(strategies, "strategies must not be null"));
		if (!this.strategies.containsKey(defaultVariant)) {
			throw new IllegalArgumentException("defaultVariant missing from strategies: " + defaultVariant);
		}
		this.defaultVariant = defaultVariant;
		this.booleanMode = booleanMode;
	}

	public static <T> FeatureStrategyRouter<T> ofString(
		Client client,
		String flagKey,
		Map<String, T> strategies,
		String defaultVariant
	) {
		return new FeatureStrategyRouter<>(client, flagKey, strategies, defaultVariant, false);
	}

	public static <T> FeatureStrategyRouter<T> forBoolean(
		Client client,
		String flagKey,
		T whenEnabled,
		T whenDisabled,
		boolean defaultEnabled
	) {
		return new FeatureStrategyRouter<>(
			client, flagKey, Map.of("on", whenEnabled, "off", whenDisabled), defaultEnabled ? "on" : "off", true
		);
	}

	public ResolvedStrategy<T> resolveWithVariant(EvaluationContext ctx) {
		String key = booleanMode
			? (client.getBooleanValue(flagKey, "on".equals(defaultVariant), ctx) ? "on" : "off")
			: client.getStringValue(flagKey, defaultVariant, ctx);
		String safeKey = strategies.containsKey(key) ? key : defaultVariant;
		return new ResolvedStrategy<>(safeKey, strategies.get(safeKey));
	}

	public T resolve(EvaluationContext ctx) {
		return resolveWithVariant(ctx).strategy();
	}
}
