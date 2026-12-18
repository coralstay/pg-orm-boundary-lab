// ---
// title: settlebook-was-batch/kernel/MoneyKrw
// description: '부동소수점 없이 원화 정수(long) 오버플로 안전 연산을 강제하는 불변 화폐 값 객체'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 정산 다자 대사 금액 집계에서 부동소수점(float/double) 오차와 long 오버플로 침묵을 원천 차단해야 한다.
// [동작] 원화 정수를 record로 감싸고 Math.addExact/Math.subtractExact 기반 사칙 연산과 0원 판정을 제공한다.
// [확인] CutoffDateResolverAndKernelTest 및 ArchitectureBoundaryTest로 검증한다.
// [한계] KRW 정수 원 단위 전용이며 외화 소수점 통화가 필요하면 통화 단위 값 객체로 확장한다.

package com.settlebook.was.kernel;

public record MoneyKrw(long amountKrw) {

	public static final MoneyKrw ZERO = new MoneyKrw(0L);

	public static MoneyKrw of(long amountKrw) {
		return amountKrw == 0L ? ZERO : new MoneyKrw(amountKrw);
	}

	public MoneyKrw plus(MoneyKrw other) {
		return of(Math.addExact(this.amountKrw, other.amountKrw));
	}

	public MoneyKrw minus(MoneyKrw other) {
		return of(Math.subtractExact(this.amountKrw, other.amountKrw));
	}

	public MoneyKrw abs() {
		return of(Math.absExact(this.amountKrw));
	}

	public boolean isZero() {
		return this.amountKrw == 0L;
	}
}
