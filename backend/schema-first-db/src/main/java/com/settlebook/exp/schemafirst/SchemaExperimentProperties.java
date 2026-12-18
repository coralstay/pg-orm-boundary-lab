// ---
// title: schema-first-db/SchemaExperimentProperties
// description: '대조군 B(스키마 우선 DB) 실험 규모·영업일·실행 ID·03:00 KST 마감 설정 바인딩 레코드'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 대조군 A(jpa-first)와 완전히 동일한 환경 변수(EXPERIMENT_*)로 통제 변인을 100% 고정해야 한다.
// [동작] @ConfigurationProperties(prefix = "experiment")로 설정을 바인딩한다.
// [확인] SchemaFirstExperimentIntegrationTest로 검증한다.
// [한계] 통제 변인 고정을 위해 단일 스레드 순차 실행을 유지한다.

package com.settlebook.exp.schemafirst;

import com.settlebook.exp.common.DeterministicDatasetSpec;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "experiment")
public record SchemaExperimentProperties(
	int ordersPerTenant,
	String businessDate,
	String runId,
	int cutoffHourKst,
	String cutoffTimezone,
	boolean autoRunOnStartup
) {
	public SchemaExperimentProperties {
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
