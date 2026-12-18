// ---
// title: settlebook-was-batch/reconcile/LedgerRow
// description: '단일 테이블 키셋 스트리밍으로 추출한 원장 분개 원천 행 레코드'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] DB 조인 없이 자바 WAS 메모리에서 주문 ID별 원장 순합계(ORIGINAL + REVERSAL)를 직접 계산해야 한다.
// [동작] ledger_entries 단일 테이블 키셋 스캔 결과를 불변 레코드로 보관한다.
// [확인] WasMultiPartyReconciliationEngineTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 역분개(REVERSAL)는 음수 netLedgerKrw로 저장된 원장 순이동 기준을 따른다.

package com.settlebook.was.reconcile;

import java.time.LocalDate;
import java.util.UUID;

public record LedgerRow(
	UUID id,
	UUID tenantId,
	LocalDate businessDate,
	UUID orderId,
	String entryType,
	long netLedgerKrw
) {
}
