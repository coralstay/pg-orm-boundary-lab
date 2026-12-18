// ---
// title: settlebook-was-batch/feature/FeatureProperties
// description: 'settlebook.features.* 환경·전역 오버라이드·테넌트별 기능 권한 바인딩 레코드'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 단일 불변 컨테이너 이미지에서 코드 수정 없이 환경 변수만으로 전략 변형·기능 노출을 제어해야 한다.
// [동작] @ConfigurationProperties(prefix = "settlebook.features")로 환경·오버라이드·테넌트 권한을 불변 맵으로 바인딩한다.
// [확인] OpenFeatureOopTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 실행 중 실시간 변경은 외부 OpenFeature Provider(flagd 등) 교체 시 확장한다.

package com.settlebook.was.feature;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "settlebook.features")
public record FeatureProperties(
	String environment,
	Map<String, Boolean> overrides,
	Map<String, Map<String, Boolean>> tenantEntitlements
) {
	public FeatureProperties {
		environment = (environment == null || environment.isBlank()) ? "prod" : environment.trim();
		overrides = overrides == null ? Map.of() : Map.copyOf(overrides);
		tenantEntitlements = tenantEntitlements == null ? Map.of() : Map.copyOf(tenantEntitlements);
	}
}
