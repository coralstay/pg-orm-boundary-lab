// ---
// title: jpa-first/JpaExperimentProperties
// description: '대조군 A(JPA 중심) 실험 규모(ordersPerTenant)·영업일·실행 ID·03:00 KST 마감 설정 바인딩 레코드'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] Cloud Workflows가 두 대조군(jpa-first, schema-first-db)에 동일한 환경 변수(EXPERIMENT_ORDERS_PER_TENANT, EXPERIMENT_RUN_ID, EXPERIMENT_BUSINESS_DATE)를
//   주입해 100% 동일한 조건으로 비교 실행할 수 있어야 한다.
// [동작] @ConfigurationProperties(prefix = "experiment")로 실행 설정을 바인딩하고 안전한 기본값을 적용한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] 통제 변인 고정을 위해 병렬 파티션 수는 의도적으로 1(단일 스레드)로 양 대조군에 동일 적용한다.

package com.settlebook.exp.jpafirst;

import com.settlebook.exp.common.DeterministicDatasetSpec;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "experiment")
public record JpaExperimentProperties(
	int ordersPerTenant,
	String businessDate,
	String runId,
	int cutoffHourKst,
	String cutoffTimezone,
	boolean autoRunOnStartup
) {
	public JpaExperimentProperties {
		ordersPerTenant = ordersPerTenant <= 0 ? DeterministicDatasetSpec.DEFAULT_ORDERS_PER_TENANT : ordersPerTenant;
		businessDate = businessDate == null ? "" : businessDate.trim();
		runId = runId == null ? "" : runId.trim();
		cutoffHourKst = (cutoffHourKst < 0 || cutoffHourKst > 23) ? 3 : cutoffHourKst;
		cutoffTimezone = (cutoffTimezone == null || cutoffTimezone.isBlank()) ? "Asia/Seoul" : cutoffTimezone.trim();
	}

	public ZoneId zoneId() {
		return ZoneId.of(cutoffTimezone);
	}
}
