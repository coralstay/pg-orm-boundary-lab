// ---
// title: settlebook-was-batch/kernel/CutoffDateResolver
// description: '새벽 03:00 KST 정산 마감 시각을 기준으로 대사 대상 영업일(businessDate)을 결정론적으로 산출하는 도메인 계산기'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 배달 플랫폼 주문은 자정을 넘어 새벽 03:00 KST까지 전일 영업일로 정산 마감된다.
//   배치가 03:00 KST에 실행되면 전일(D-1)을 마감하고, 03:00 KST 이전에 실행되면 미마감 전일 대신 D-2를 기준으로 삼아야 한다.
// [동작] 명시적 businessDate가 주어지면 그대로 사용하고, 비어 있으면 Asia/Seoul 기준 현재 시각이 cutoffHour(기본 3시)
//   이상이면 D-1, 미만이면 D-2를 반환한다.
// [확인] CutoffDateResolverAndKernelTest 단위 테스트로 경계 시각(02:59:59 vs 03:00:00)을 검증한다.
// [한계] 테넌트별 개별 마감 시각(예: 04:00 KST)이 필요하면 테넌트 메타데이터 필드로 확장한다.

package com.settlebook.was.kernel;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;

public final class CutoffDateResolver {

	public static final ZoneId KST = ZoneId.of("Asia/Seoul");
	public static final int DEFAULT_CUTOFF_HOUR_KST = 3;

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
		ZoneId effectiveZone = zoneId == null ? KST : zoneId;
		if (cutoffHour < 0 || cutoffHour > 23) {
			throw new IllegalArgumentException("cutoffHour must be 0..23: " + cutoffHour);
		}
		ZonedDateTime local = now.atZone(effectiveZone);
		if (local.getHour() >= cutoffHour) {
			return local.toLocalDate().minusDays(1);
		}
		return local.toLocalDate().minusDays(2);
	}

	public static String cutoffVersionTag(int cutoffHour) {
		return String.format("%02d:00-KST", cutoffHour);
	}
}
