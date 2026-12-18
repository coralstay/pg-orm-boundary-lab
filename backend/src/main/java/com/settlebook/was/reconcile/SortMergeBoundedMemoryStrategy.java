// ---
// title: settlebook-was-batch/reconcile/SortMergeBoundedMemoryStrategy
// description: '주문 ID 정렬 병합(Sort-Merge)으로 자바 WAS 힙 해시 테이블 오버헤드를 줄이는 4자 대사 전략'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 대규모 테넌트 배치에서 다중 HashMap 리해싱과 메모리 단편화를 피하고,
//   정렬된 포인터 병합(Sort-Merge Join)을 순수 자바에서 수행하는 대안 전략을 OpenFeature로 전환 가능하게 제공한다.
// [동작] 4개 스트림을 orderId 오름차순으로 정렬한 뒤 4-포인터 순차 병합으로 1회 선형 스캔하며
//   HashJoinInMemoryStrategy와 동일한 1원 단위 판정 규칙을 적용한다.
// [확인] WasMultiPartyReconciliationEngineTest에서 HashJoinInMemoryStrategy와 100% 결과 동등성을 단언한다.
// [한계] 입력 리스트 정렬은 인메모리 TimSort를 사용하며 외부 디스크 정렬 확장은 추후 동일 인터페이스로 추가한다.

package com.settlebook.was.reconcile;

import com.settlebook.was.kernel.DiscrepancyType;
import com.settlebook.was.kernel.MoneyKrw;
import com.settlebook.was.kernel.ReconciliationStatus;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public final class SortMergeBoundedMemoryStrategy implements ReconciliationComputeStrategy {

	public static final String NAME = "sort-merge";

	@Override
	public String strategyName() {
		return NAME;
	}

	@Override
	public MultiPartyReconciliationResult reconcile(
		List<OrderRow> orders,
		List<LedgerRow> ledgers,
		List<VoucherRow> vouchers,
		List<PgSettlementRow> pgSettlements,
		boolean includePgFourthParty
	) {
		List<OrderRow> sortedOrders = new ArrayList<>(orders);
		sortedOrders.sort(Comparator.comparing(OrderRow::id));

		List<LedgerRow> sortedLedgers = new ArrayList<>(ledgers);
		sortedLedgers.sort(Comparator.comparing(LedgerRow::orderId));

		List<VoucherRow> sortedVouchers = new ArrayList<>(vouchers);
		sortedVouchers.sort(Comparator.comparing(VoucherRow::orderId));

		List<PgSettlementRow> sortedPgs = includePgFourthParty ? new ArrayList<>(pgSettlements) : List.of();
		if (includePgFourthParty) {
			sortedPgs.sort(Comparator.comparing(PgSettlementRow::orderId));
		}

		int oi = 0;
		int li = 0;
		int vi = 0;
		int pi = 0;

		long platformTotal = 0L;
		long ledgerTotal = 0L;
		long voucherTotal = 0L;
		long pgTotal = 0L;
		List<DiscrepancyItem> discrepancies = new ArrayList<>();

		while (oi < sortedOrders.size()
			|| li < sortedLedgers.size()
			|| vi < sortedVouchers.size()
			|| pi < sortedPgs.size()) {

			UUID currentKey = minKey(sortedOrders, oi, sortedLedgers, li, sortedVouchers, vi, sortedPgs, pi);

			OrderRow matchedOrder = null;
			if (oi < sortedOrders.size() && sortedOrders.get(oi).id().equals(currentKey)) {
				matchedOrder = sortedOrders.get(oi++);
			}

			boolean hasLedger = false;
			long orderLedgerSum = 0L;
			while (li < sortedLedgers.size() && sortedLedgers.get(li).orderId().equals(currentKey)) {
				hasLedger = true;
				long amt = sortedLedgers.get(li++).netLedgerKrw();
				orderLedgerSum = Math.addExact(orderLedgerSum, amt);
				ledgerTotal = Math.addExact(ledgerTotal, amt);
			}

			boolean hasVoucher = false;
			boolean hasUnsentVoucher = false;
			long orderSentVoucherSum = 0L;
			while (vi < sortedVouchers.size() && sortedVouchers.get(vi).orderId().equals(currentKey)) {
				hasVoucher = true;
				VoucherRow row = sortedVouchers.get(vi++);
				if (row.isSent()) {
					orderSentVoucherSum = Math.addExact(orderSentVoucherSum, row.amountKrw());
					voucherTotal = Math.addExact(voucherTotal, row.amountKrw());
				} else {
					hasUnsentVoucher = true;
				}
			}

			boolean hasPg = false;
			long orderPgSum = 0L;
			while (pi < sortedPgs.size() && sortedPgs.get(pi).orderId().equals(currentKey)) {
				hasPg = true;
				long amt = sortedPgs.get(pi++).payoutKrw();
				orderPgSum = Math.addExact(orderPgSum, amt);
				pgTotal = Math.addExact(pgTotal, amt);
			}

			if (matchedOrder != null) {
				long expected = matchedOrder.expectedEffectiveNetKrw();
				platformTotal = Math.addExact(platformTotal, expected);
				HashJoinInMemoryStrategy.evaluateSingleOrder(
					matchedOrder, expected,
					hasLedger, orderLedgerSum,
					hasVoucher, hasUnsentVoucher, orderSentVoucherSum,
					includePgFourthParty, hasPg, orderPgSum,
					discrepancies
				);
			} else {
				if (orderLedgerSum != 0L) {
					discrepancies.add(new DiscrepancyItem(
						currentKey, "ORPHAN-" + currentKey.toString().substring(0, 8),
						DiscrepancyType.ORPHAN_RECORD, 0L, orderLedgerSum, orderLedgerSum,
						"LEDGER 측에만 존재하는 고아 레코드"
					));
				}
				if (orderSentVoucherSum != 0L) {
					discrepancies.add(new DiscrepancyItem(
						currentKey, "ORPHAN-" + currentKey.toString().substring(0, 8),
						DiscrepancyType.ORPHAN_RECORD, 0L, orderSentVoucherSum, orderSentVoucherSum,
						"VOUCHER 측에만 존재하는 고아 레코드"
					));
				}
				if (includePgFourthParty && orderPgSum != 0L) {
					discrepancies.add(new DiscrepancyItem(
						currentKey, "ORPHAN-" + currentKey.toString().substring(0, 8),
						DiscrepancyType.ORPHAN_RECORD, 0L, orderPgSum, orderPgSum,
						"PG_SETTLEMENT 측에만 존재하는 고아 레코드"
					));
				}
			}
		}

		long maxDiscrepancy = HashJoinInMemoryStrategy.computeMaxDiscrepancy(
			platformTotal, ledgerTotal, voucherTotal, pgTotal, includePgFourthParty
		);
		ReconciliationStatus status = (maxDiscrepancy == 0L && discrepancies.isEmpty())
			? ReconciliationStatus.MATCHED
			: ReconciliationStatus.MISMATCHED;

		return new MultiPartyReconciliationResult(
			NAME,
			status,
			orders.size(),
			MoneyKrw.of(platformTotal),
			MoneyKrw.of(ledgerTotal),
			MoneyKrw.of(voucherTotal),
			MoneyKrw.of(pgTotal),
			MoneyKrw.of(maxDiscrepancy),
			List.copyOf(discrepancies)
		);
	}

	private static UUID minKey(
		List<OrderRow> orders, int oi,
		List<LedgerRow> ledgers, int li,
		List<VoucherRow> vouchers, int vi,
		List<PgSettlementRow> pgs, int pi
	) {
		UUID min = null;
		if (oi < orders.size()) {
			min = orders.get(oi).id();
		}
		if (li < ledgers.size()) {
			UUID k = ledgers.get(li).orderId();
			min = (min == null || k.compareTo(min) < 0) ? k : min;
		}
		if (vi < vouchers.size()) {
			UUID k = vouchers.get(vi).orderId();
			min = (min == null || k.compareTo(min) < 0) ? k : min;
		}
		if (pi < pgs.size()) {
			UUID k = pgs.get(pi).orderId();
			min = (min == null || k.compareTo(min) < 0) ? k : min;
		}
		return min;
	}
}
