// ---
// title: common-contract/DiscrepancyType
// description: 'jpa-first와 schema-first-db 양 대조군이 동일 코드로 판정해야 하는 4자 정산 불일치 유형 열거형'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 두 영속성 구현이 속도만 비교하는 것이 아니라 정확히 동일한 정합성 판정을 내림을 1원·1건 단위로 교차 검증해야 한다.
// [동작] 원장 누락, 미전송 전표, PG 차액, 원장 차액, 전표 차액, PG 누락, 전표 누락, 고아 레코드 8종 코드를 정의한다.
// [확인] 양 모듈 통합 테스트 및 동등성 비교 테스트로 검증한다.
// [한계] 부분 정산 분할 입금은 주문별 합산 비교 기준으로 판정한다.

package com.settlebook.exp.common;

public enum DiscrepancyType {
	MISSING_LEDGER,
	MISSING_VOUCHER,
	MISSING_PG_PAYOUT,
	LEDGER_AMOUNT_MISMATCH,
	VOUCHER_AMOUNT_MISMATCH,
	PG_AMOUNT_MISMATCH,
	UNSENT_VOUCHER,
	ORPHAN_RECORD
}
