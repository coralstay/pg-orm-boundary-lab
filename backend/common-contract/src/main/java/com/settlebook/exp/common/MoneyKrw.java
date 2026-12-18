// ---
// title: common-contract/MoneyKrw
// description: '부동소수점 없이 원화 정수(long) 오버플로 안전 연산을 강제하는 공유 불변 화폐 값 객체'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 두 대조군(jpa-first, schema-first-db)이 1원 오차 없는 동일한 화폐 정수 연산 계약을 공유해야 한다.
// [동작] 원화 정수를 불변 레코드로 감싸고 Math.addExact/subtractExact/absExact 연산을 제공한다.
// [확인] CommonContractTest 및 양 모듈 ArchUnit 규칙으로 검증한다.
// [한계] KRW 정수 원 단위 전용이다.

package com.settlebook.exp.common;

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
}
