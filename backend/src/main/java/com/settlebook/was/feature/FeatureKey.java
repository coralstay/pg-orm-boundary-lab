// ---
// title: settlebook-was-batch/feature/FeatureKey
// description: 'WAS 배치 피처 플래그 단일 정본 열거형(Pete Hodgson 4종 분류 포함)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] WAS 대사 전략·4자 대사·수동 마감 트리거 기능을 CNCF OpenFeature 단일 키 정본으로 통제해야 한다.
// [동작] 각 기능의 키 문자열, 수명 분류(ENTITLEMENT/RELEASE/EXPERIMENT/OPS_KILL_SWITCH), 기본값을 선언한다.
// [확인] OpenFeatureOopTest 및 ArchitectureBoundaryTest로 검증한다.
// [한계] 신규 기능 추가 시 FeatureFlagDefinition 기본 카탈로그와 함께 등록한다.

package com.settlebook.was.feature;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

public enum FeatureKey {
	FOUR_PARTY_PG_RECONCILIATION("four_party_pg_reconciliation", Category.ENTITLEMENT, true, true),
	MANUAL_CUTOFF_TRIGGER("manual_cutoff_trigger", Category.ENTITLEMENT, true, true),
	DEV_EXPLAIN_DIAGNOSTICS("dev_explain_diagnostics", Category.RELEASE, false, true);

	public enum Category {
		ENTITLEMENT,
		RELEASE,
		EXPERIMENT,
		OPS_KILL_SWITCH;

		public boolean requiresExpiration() {
			return this == RELEASE || this == EXPERIMENT;
		}
	}

	private final String key;
	private final Category category;
	private final boolean defaultProd;
	private final boolean defaultDev;

	FeatureKey(String key, Category category, boolean defaultProd, boolean defaultDev) {
		this.key = key;
		this.category = category;
		this.defaultProd = defaultProd;
		this.defaultDev = defaultDev;
	}

	public String key() {
		return key;
	}

	public Category category() {
		return category;
	}

	public boolean defaultProd() {
		return defaultProd;
	}

	public boolean defaultDev() {
		return defaultDev;
	}

	public static Optional<FeatureKey> fromKey(String rawKey) {
		if (rawKey == null || rawKey.isBlank()) {
			return Optional.empty();
		}
		String norm = rawKey.trim().toLowerCase(Locale.ROOT);
		return Arrays.stream(values()).filter(item -> item.key.equals(norm)).findFirst();
	}
}
