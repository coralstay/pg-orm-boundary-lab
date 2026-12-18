// ---
// title: settlebook-was-batch/reconcile/MultiPartyReconciliationResult
// description: '자바 WAS 4자 대사(주문·원장·전표·PG) 계산 결과와 불일치 목록을 담는 불변 도메인 결과 레코드'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] HashJoin 및 SortMerge 두 WAS 연산 전략이 동일한 결과 계약을 반환해 1원 오차 없는 동등성을 검증해야 한다.
// [동작] 4자 합계(원화 정수), 최대 차액, MATCHED/MISMATCHED 상태, 주문 건수, 불일치 목록을 불변 레코드로 반환한다.
// [확인] WasMultiPartyReconciliationEngineTest로 검증한다.
// [한계] DB 쿼리 수와 WAS 소요 시간 메타데이터는 서비스 계층에서 저장 시 결합한다.

package com.settlebook.was.reconcile;

import com.settlebook.was.kernel.MoneyKrw;
import com.settlebook.was.kernel.ReconciliationStatus;
import java.util.List;

public record MultiPartyReconciliationResult(
	String strategyName,
	ReconciliationStatus status,
	int orderCount,
	MoneyKrw platformTotal,
	MoneyKrw ledgerTotal,
	MoneyKrw voucherTotal,
	MoneyKrw pgTotal,
	MoneyKrw discrepancy,
	List<DiscrepancyItem> discrepancies
) {
}
