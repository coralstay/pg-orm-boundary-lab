// ---
// title: settlebook-was-batch/feature/OpenFeatureConfig
// description: 'Spring Boot 컨텍스트에 도메인 격리 CNCF OpenFeature Provider · Hook · Client 빈을 조립하는 설정 클래스'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] OpenFeatureAPI 전역 싱글턴에 settlebook-was-batch 전용 도메인 프로바이더와 Micrometer 훅을 1곳에서 안전 조립한다.
// [동작] AuditTelemetryHook, ProgrammableOpenFeatureProvider, 도메인("settlebook-was-batch") Client를 Spring Bean으로 등록한다.
// [확인] OpenFeatureOopTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 독립 단위 테스트용 FeatureFlagService는 자체 UUID 격리 도메인을 생성해 전역 충돌을 방지한다.

package com.settlebook.was.feature;

import dev.openfeature.sdk.Client;
import dev.openfeature.sdk.OpenFeatureAPI;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenFeatureConfig {

	public static final String WAS_DOMAIN = "settlebook-was-batch";

	@Bean
	public AuditTelemetryHook auditTelemetryHook(ObjectProvider<MeterRegistry> meterRegistryProvider) {
		return new AuditTelemetryHook(meterRegistryProvider.getIfAvailable());
	}

	@Bean
	public ProgrammableOpenFeatureProvider programmableOpenFeatureProvider(
		FeatureProperties properties,
		AuditTelemetryHook auditTelemetryHook
	) {
		return new ProgrammableOpenFeatureProvider(properties, auditTelemetryHook);
	}

	@Bean
	public Client openFeatureClient(ProgrammableOpenFeatureProvider provider) {
		OpenFeatureAPI api = OpenFeatureAPI.getInstance();
		api.setProviderAndWait(WAS_DOMAIN, provider);
		return api.getClient(WAS_DOMAIN);
	}
}
