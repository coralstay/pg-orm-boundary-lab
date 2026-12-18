// ---
// title: common-contract/MoneyKrw
// description: '오버플로 안전 원화(KRW) 정수 산술 유틸리티 (부동소수점 전면 금지)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 금융 4자 정산 대사와 복식부기 검증에서 1원 단위 반올림 오차·정수 오버플로를 원천 차단해야 한다.
// [동작] long 기반 Math.addExact/subtractExact와 수수료·부가세 정수 계산을 제공한다.
// [확인] CommonContractTest에서 오버플로 예외와 1원 정밀도를 검증한다.
// [한계] 단일 통화(KRW, 소수점 0자리) 전용이며 다중 통화 환율 환산은 범위 밖이다.

package com.pgorm.lab.contract;

public final class MoneyKrw {
	private MoneyKrw() {
	}

	public static long add(long a, long b) {
		return Math.addExact(a, b);
	}

	public static long subtract(long a, long b) {
		return Math.subtractExact(a, b);
	}

	public static long feeBps(long grossKrw, int basisPoints) {
		return Math.multiplyExact(grossKrw, basisPoints) / 10_000L;
	}

	public static long vat10Pct(long feeKrw) {
		return feeKrw / 10L;
	}
}
