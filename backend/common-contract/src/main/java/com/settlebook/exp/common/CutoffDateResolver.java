// ---
// title: common-contract/CutoffDateResolver
// description: '양 대조군이 동일하게 사용하는 새벽 03:00 KST 정산 마감 영업일 산출기'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 두 대조 배치가 Google Cloud Workflows에서 순차 실행될 때 03:00 KST 마감 기준 영업일을 100% 동일하게 해석해야 한다.
// [동작] 명시 businessDate가 없으면 Asia/Seoul 기준 03:00 이상일 때 D-1, 미만일 때 D-2를 반환한다.
// [확인] CommonContractTest로 02:59:59 vs 03:00:00 경계를 검증한다.
// [한계] Asia/Seoul 단일 타임존 기준이다.

package com.settlebook.exp.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;

public final class CutoffDateResolver {

	public static final ZoneId KST = ZoneId.of("Asia/Seoul");
	public static final int DEFAULT_CUTOFF_HOUR = 3;

	private CutoffDateResolver() {
	}

	public static LocalDate resolveTargetBusinessDate(
		Instant now,
		ZoneId zoneId,
		int cutoffHour,
		String explicitBusinessDate
	) {
		if (explicitBusinessDate != null && !explicitBusinessDate.isBlank()) {
			return LocalDate.parse(explicitBusinessDate.trim());
		}
		Objects.requireNonNull(now, "now must not be null");
		ZoneId zone = zoneId == null ? KST : zoneId;
		if (cutoffHour < 0 || cutoffHour > 23) {
			throw new IllegalArgumentException("cutoffHour must be 0..23: " + cutoffHour);
		}
		ZonedDateTime local = now.atZone(zone);
		return local.getHour() >= cutoffHour
			? local.toLocalDate().minusDays(1)
			: local.toLocalDate().minusDays(2);
	}
}
