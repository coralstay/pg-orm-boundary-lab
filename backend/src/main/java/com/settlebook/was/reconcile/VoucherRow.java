// ---
// title: settlebook-was-batch/reconcile/VoucherRow
// description: '단일 테이블 키셋 스트리밍으로 추출한 외부 회계 전표 원천 행 레코드'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] DB 조인 없이 자바 WAS 메모리에서 주문별 전송 완료 전표 합계와 미전송(PENDING/FAILED/DEAD_LETTER) 건을 판별한다.
// [동작] erp_vouchers 단일 테이블 키셋 스캔 결과를 불변 레코드로 보관하며 isSent() 판정 도우미를 제공한다.
// [확인] WasMultiPartyReconciliationEngineTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 외부 ERP 실시간 원격 조회는 포함하지 않으며 로컬 전표 스냅샷 기준이다.

package com.settlebook.was.reconcile;

import java.time.LocalDate;
import java.util.UUID;

public record VoucherRow(
	UUID id,
	UUID tenantId,
	LocalDate businessDate,
	UUID orderId,
	String voucherStatus,
	long amountKrw
) {
	public boolean isSent() {
		return "SENT".equalsIgnoreCase(voucherStatus);
	}
}
