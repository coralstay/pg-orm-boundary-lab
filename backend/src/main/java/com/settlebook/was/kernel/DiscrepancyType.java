// ---
// title: settlebook-was-batch/kernel/DiscrepancyType
// description: '주문·원장·외부 회계 전표·결제 대행사(PG) 4자 대사 불일치 원인 분류 열거형'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 총액 차액만 기록하면 장애 원인을 추적할 수 없으므로, 자바 WAS 대사 엔진이 주문 단위로
//   정확한 불일치 원인을 분류해 reconciliation_discrepancies 테이블에 적재해야 한다.
// [동작] 누락(원장·전표·PG), 금액 불일치(원장·전표·PG), 미전송 전표, 고아 원장/전표 8종 코드를 선언한다.
// [확인] WasMultiPartyReconciliationEngineTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 부분 정산·분할 입금(1주문 다건 PG 입금)은 합산 금액 비교 기준으로 판정한다.

package com.settlebook.was.kernel;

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
