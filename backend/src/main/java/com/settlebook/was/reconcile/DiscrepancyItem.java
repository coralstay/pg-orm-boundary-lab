// ---
// title: settlebook-was-batch/reconcile/DiscrepancyItem
// description: '자바 WAS 4자 대사 엔진이 주문 단위로 탐지한 불일치 상세 레코드'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 차액 발생 시 주문 ID·불일치 유형·기대액·실제액·차액을 구조화해 reconciliation_discrepancies로 일괄 적재한다.
// [동작] 불변 레코드로 단일 불일치 항목을 표현한다.
// [확인] WasMultiPartyReconciliationEngineTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 대사 결과 저장 전용 값 객체이며 자동 보정 분개는 생성하지 않는다.

package com.settlebook.was.reconcile;

import com.settlebook.was.kernel.DiscrepancyType;
import java.util.UUID;

public record DiscrepancyItem(
	UUID orderId,
	String externalOrderId,
	DiscrepancyType discrepancyType,
	long expectedKrw,
	long actualKrw,
	long diffKrw,
	String detail
) {
}
