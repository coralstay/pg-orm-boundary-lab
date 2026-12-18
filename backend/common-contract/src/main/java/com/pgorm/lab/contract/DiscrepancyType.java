// ---
// title: common-contract/DiscrepancyType
// description: '4자 정산 대사(주문·복식부기 원장·ERP 전표·PG 정산)에서 판정하는 8종 금융 불일치 표준 분류'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 모든 대사 처리군(EXP-01 T1~T3, EXP-02 A0~A4/B1~B2, EXP-04 W1, EXP-06 T1~T4)이 동일한 8종 불일치 판정을 1원·1건 오차 없이 일치시켜야 한다.
// [동작] 누락·금액 불일치·복식부기 불균형·외부 고아 레코드(ORPHAN_RECORD)까지 8종 열거형 코드를 고정한다.
// [확인] CommonContractTest 및 PostgreSQL 18 통합 동등성 게이트로 검증한다.
// [한계] 차지백·부분 환불 상태 머신은 V5 범위 경계에 따라 제외한다.

package com.pgorm.lab.contract;

public enum DiscrepancyType {
	MISSING_LEDGER,
	LEDGER_AMOUNT_MISMATCH,
	LEDGER_UNBALANCED,
	MISSING_VOUCHER,
	VOUCHER_AMOUNT_MISMATCH,
	MISSING_PG_SETTLEMENT,
	PG_AMOUNT_MISMATCH,
	ORPHAN_RECORD
}
