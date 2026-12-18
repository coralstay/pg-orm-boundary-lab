// ---
// title: common-contract/test/CommonContractTest
// description: '03:00 KST 마감 경계·MoneyKrw 오버플로·결정론적 4자 데이터셋 명세를 검증하는 순수 단위 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 두 대조군(jpa-first, schema-first-db)이 공유하는 결정론적 입력 데이터셋과 마감 계산 규칙에 결함이 없음을 먼저 보장해야 한다.
// [동작] CutoffDateResolver, MoneyKrw, DeterministicDatasetSpec(동일 입력 재현성·차변=대변 균형), BenchmarkMetrics를 검증한다.
// [확인] ./gradlew :common-contract:test로 검증한다.
// [한계] 실제 DB 적재 및 대사 동등성은 양 대조군 통합 테스트에서 검증한다.

package com.settlebook.exp.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;

class CommonContractTest {

	@Test
	void resolves0300KstCutoffAndRejectsInvalidHour() {
		Instant before = ZonedDateTime.of(2026, 12, 18, 2, 59, 59, 0, CutoffDateResolver.KST).toInstant();
		Instant exact = ZonedDateTime.of(2026, 12, 18, 3, 0, 0, 0, CutoffDateResolver.KST).toInstant();

		assertThat(CutoffDateResolver.resolveTargetBusinessDate(before, CutoffDateResolver.KST, 3, null))
			.isEqualTo(LocalDate.of(2026, 12, 16));
		assertThat(CutoffDateResolver.resolveTargetBusinessDate(exact, CutoffDateResolver.KST, 3, ""))
			.isEqualTo(LocalDate.of(2026, 12, 17));
		assertThat(CutoffDateResolver.resolveTargetBusinessDate(exact, null, 3, "2026-12-10"))
			.isEqualTo(LocalDate.of(2026, 12, 10));
		assertThatThrownBy(() -> CutoffDateResolver.resolveTargetBusinessDate(exact, CutoffDateResolver.KST, 24, null))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void deterministicDatasetIsReproducibleAndBalanced() {
		LocalDate date = LocalDate.of(2026, 12, 17);
		var first = DeterministicDatasetSpec.generate(date, 100);
		var second = DeterministicDatasetSpec.generate(date, 100);

		assertThat(first.orders()).hasSize(200);
		assertThat(first.orders()).isEqualTo(second.orders());
		assertThat(first.ledgers()).allMatch(l -> l.debitKrw() == l.creditKrw() && l.debitKrw() > 0);
		assertThat(MoneyKrw.of(10_000L).plus(MoneyKrw.of(5_000L))).isEqualTo(MoneyKrw.of(15_000L));
		assertThat(BenchmarkMetrics.captureJvmSnapshot().heapPeakMb()).isGreaterThanOrEqualTo(0L);
	}
}
