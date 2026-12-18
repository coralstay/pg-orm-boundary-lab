// ---
// title: settlebook-was-batch/reconcile/PgSettlementRow
// description: '단일 테이블 키셋 스트리밍으로 추출한 결제 대행사(PG) 정산 입금 원천 행 레코드'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 주문·원장·ERP 전표에 더해 PG 실제 입금까지 4자 대사를 자바 WAS에서 완결해야 한다.
// [동작] pg_settlements 단일 테이블 키셋 스캔 결과를 불변 레코드로 보관한다.
// [확인] WasMultiPartyReconciliationEngineTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] PG 수수료 차감 후 순입금 기준이 아닌 정산 매칭 금액(payoutKrw) 기준 비교를 수행한다.

package com.settlebook.was.reconcile;

import java.time.LocalDate;
import java.util.UUID;

public record PgSettlementRow(
	UUID id,
	UUID tenantId,
	LocalDate businessDate,
	UUID orderId,
	String pgProvider,
	long payoutKrw
) {
}
