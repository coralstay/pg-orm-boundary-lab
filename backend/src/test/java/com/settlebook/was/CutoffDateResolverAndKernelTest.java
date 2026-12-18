// ---
// title: settlebook-was-batch/test/CutoffDateResolverAndKernelTest
// description: '03:00 KST 정산 마감 시각 경계와 MoneyKrw 오버플로 안전 연산을 검증하는 도메인 커널 단위 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 02:59:59 KST와 03:00:00 KST 1초 경계 오차나 long 오버플로 침묵은 영업일 전체 정산 오류로 직결된다.
// [동작] CutoffDateResolver의 명시일·02:59:59·03:00:00·예외 입력과 MoneyKrw 사칙연산·오버플로 예외를 검증한다.
// [확인] ./gradlew test 실행 시 JUnit 6으로 자동 검증된다.
// [한계] 서머타임(DST)이 없는 Asia/Seoul 고정 오프셋(+09:00) 기준을 검증한다.

package com.settlebook.was;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.settlebook.was.kernel.CutoffDateResolver;
import com.settlebook.was.kernel.MoneyKrw;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;

class CutoffDateResolverAndKernelTest {

	@Test
	void resolvesDMinus1AtAndAfter0300KstAndDMinus2Before0300Kst() {
		Instant beforeCutoff = ZonedDateTime.of(2026, 12, 18, 2, 59, 59, 0, CutoffDateResolver.KST).toInstant();
		Instant exactCutoff = ZonedDateTime.of(2026, 12, 18, 3, 0, 0, 0, CutoffDateResolver.KST).toInstant();
		Instant evening = ZonedDateTime.of(2026, 12, 18, 23, 30, 0, 0, CutoffDateResolver.KST).toInstant();

		assertThat(CutoffDateResolver.resolveTargetBusinessDate(beforeCutoff, CutoffDateResolver.KST, 3, null))
			.isEqualTo(LocalDate.of(2026, 12, 16));
		assertThat(CutoffDateResolver.resolveTargetBusinessDate(exactCutoff, CutoffDateResolver.KST, 3, ""))
			.isEqualTo(LocalDate.of(2026, 12, 17));
		assertThat(CutoffDateResolver.resolveTargetBusinessDate(evening, null, 3, "   "))
			.isEqualTo(LocalDate.of(2026, 12, 17));
	}

	@Test
	void explicitBusinessDateOverridesClockAndValidatesCutoffHour() {
		Instant now = Instant.parse("2026-12-18T18:00:00Z");
		assertThat(CutoffDateResolver.resolveTargetBusinessDate(now, CutoffDateResolver.KST, 3, " 2026-12-10 "))
			.isEqualTo(LocalDate.of(2026, 12, 10));
		assertThat(CutoffDateResolver.cutoffVersionTag(3)).isEqualTo("03:00-KST");

		assertThatThrownBy(() -> CutoffDateResolver.resolveTargetBusinessDate(now, CutoffDateResolver.KST, 24, null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> CutoffDateResolver.resolveTargetBusinessDate(now, CutoffDateResolver.KST, -1, null))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void moneyKrwSupportsExactArithmeticAndRejectsOverflow() {
		MoneyKrw a = MoneyKrw.of(25_000L);
		MoneyKrw b = MoneyKrw.of(10_500L);

		assertThat(MoneyKrw.of(0L)).isSameAs(MoneyKrw.ZERO);
		assertThat(MoneyKrw.ZERO.isZero()).isTrue();
		assertThat(a.isZero()).isFalse();
		assertThat(a.plus(b)).isEqualTo(MoneyKrw.of(35_500L));
		assertThat(b.minus(a)).isEqualTo(MoneyKrw.of(-14_500L));
		assertThat(b.minus(a).abs()).isEqualTo(MoneyKrw.of(14_500L));

		assertThatThrownBy(() -> MoneyKrw.of(Long.MAX_VALUE).plus(MoneyKrw.of(1L)))
			.isInstanceOf(ArithmeticException.class);
		assertThatThrownBy(() -> MoneyKrw.of(Long.MIN_VALUE).abs())
			.isInstanceOf(ArithmeticException.class);
	}
}
