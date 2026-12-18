// ---
// title: settlebook-was-batch/feature/FlagLifecycleAuditor
// description: '임시 피처 플래그(RELEASE · EXPERIMENT)의 소유자 누락·만료 초과를 차단하는 수명 감사기'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 임시 출시·실험 플래그가 방치되어 좀비 분기가 남는 기술 부채를 빌드 단계에서 차단한다.
// [동작] 소유자 공백, 단기 플래그 만료일 누락, 기준일 초과 만료를 검사해 위반 목록을 반환한다.
// [확인] OpenFeatureOopTest로 검증한다.
// [한계] 만료 연장은 PR 리뷰를 거쳐 expiresAt을 명시 갱신한다.

package com.settlebook.was.feature;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class FlagLifecycleAuditor {

	public record FlagAuditViolation(String flagKey, String code, String message) {
	}

	public List<FlagAuditViolation> audit(Collection<FeatureFlagDefinition> definitions, LocalDate referenceDate) {
		LocalDate today = referenceDate == null ? LocalDate.now(ZoneOffset.UTC) : referenceDate;
		List<FlagAuditViolation> out = new ArrayList<>();
		for (FeatureFlagDefinition def : definitions) {
			if (def.owner().isBlank()) {
				out.add(new FlagAuditViolation(def.key(), "FLAG_MISSING_OWNER", "missing owner: " + def.key()));
			}
			if (def.category().requiresExpiration()) {
				if (def.expiresAt() == null) {
					out.add(new FlagAuditViolation(def.key(), "TEMP_FLAG_MISSING_EXPIRATION", "missing expiresAt: " + def.key()));
				} else if (def.expiresAt().isBefore(today)) {
					out.add(new FlagAuditViolation(def.key(), "TEMP_FLAG_EXPIRED", "expired: " + def.key()));
				}
			}
		}
		return List.copyOf(out);
	}
}
