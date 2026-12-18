// ---
// title: settlebook-was-batch/batch/BatchRuntimeProperties
// description: '03:00 KST 정산 마감 시각·타임존·키셋 청크 크기·실행 모드(web/batch) 바인딩 설정 레코드'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] Cloud Run Service(web)와 Cloud Run Job(batch)이 동일 이미지에서 환경 변수만으로
//   03:00 KST 마감 시각·키셋 페이지 크기·대상 영업일을 제어해야 한다.
// [동작] @ConfigurationProperties(prefix = "settlebook.was")로 실행 모드·마감 시각·청크 크기·데모 시딩 옵션을 바인딩한다.
// [확인] DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] businessDate가 비어 있으면 CutoffDateResolver가 Asia/Seoul 03:00 KST 기준으로 D-1 영업일을 자동 산출한다.

package com.settlebook.was.batch;

import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "settlebook.was")
public record BatchRuntimeProperties(
	String mode,
	int cutoffHourKst,
	String cutoffTimezone,
	int keysetPageSize,
	boolean seedDemoOnStartup,
	String businessDate
) {
	public BatchRuntimeProperties {
		mode = (mode == null || mode.isBlank()) ? "web" : mode.trim().toLowerCase();
		cutoffHourKst = (cutoffHourKst < 0 || cutoffHourKst > 23) ? 3 : cutoffHourKst;
		cutoffTimezone = (cutoffTimezone == null || cutoffTimezone.isBlank()) ? "Asia/Seoul" : cutoffTimezone.trim();
		keysetPageSize = keysetPageSize <= 0 ? 500 : keysetPageSize;
		businessDate = businessDate == null ? "" : businessDate.trim();
	}

	public boolean isBatchMode() {
		return "batch".equalsIgnoreCase(mode);
	}

	public ZoneId zoneId() {
		return ZoneId.of(cutoffTimezone);
	}
}
