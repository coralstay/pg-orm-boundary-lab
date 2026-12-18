// ---
// title: settlebook-was-batch/reconcile/OrderRow
// description: '단일 테이블 키셋 스트리밍으로 추출한 배달 주문 원천 행 레코드'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] JPA 엔티티 프록시·1차 캐시 오버헤드 없이 순수 불변 레코드로 대량 주문 스트림을 WAS 메모리에서 처리한다.
// [동작] delivery_orders 단일 테이블 키셋 스캔 결과를 불변 레코드로 보관한다.
// [확인] WasMultiPartyReconciliationEngineTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 스트리밍 처리 전용 DTO이며 상태 변경 메서드를 갖지 않는다.

package com.settlebook.was.reconcile;

import java.time.LocalDate;
import java.util.UUID;

public record OrderRow(
	UUID id,
	UUID tenantId,
	LocalDate businessDate,
	String externalOrderId,
	String platformCode,
	String orderStatus,
	long netPaymentKrw
) {
	public long expectedEffectiveNetKrw() {
		return "CANCELLED".equalsIgnoreCase(orderStatus) ? 0L : netPaymentKrw;
	}
}
