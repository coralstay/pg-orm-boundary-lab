// ---
// title: settlebook-was-batch/reconcile/HashJoinInMemoryStrategy
// description: '데이터베이스 조인·집계 없이 자바 WAS 힙에서 O(N) 해시 인덱스로 주문·원장·전표·PG 4자 대사를 수행하는 전략'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 비싼 데이터베이스 CPU에서 4테이블 Hash Join과 GROUP BY를 제거하고,
//   수평 확장 가능한 자바 WAS(Cloud Run Jobs) 메모리에서 O(N) 단일 패스로 4자 대사를 완결한다.
// [동작] 원장·전표·PG 스트림을 orderId 기준 해시 맵으로 집계하고 주문 스트림과 대조해
//   누락·금액 불일치·미전송 전표·고아 레코드를 1원 단위 정확도로 판정한다.
// [확인] WasMultiPartyReconciliationEngineTest에서 SortMergeBoundedMemoryStrategy와 100% 1원 일치 검증한다.
// [한계] 단일 파티션(테넌트×영업일) 주문 건수가 수백만 건을 넘으면 SortMergeBoundedMemoryStrategy로 전환한다.

package com.settlebook.was.reconcile;

import com.settlebook.was.kernel.DiscrepancyType;
import com.settlebook.was.kernel.MoneyKrw;
import com.settlebook.was.kernel.ReconciliationStatus;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class HashJoinInMemoryStrategy implements ReconciliationComputeStrategy {

	public static final String NAME = "hash-memory";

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
		Map<UUID, Long> ledgerByOrder = new HashMap<>();
		Set<UUID> ledgerSeen = new HashSet<>();
		long ledgerTotal = 0L;
		for (LedgerRow row : ledgers) {
			ledgerSeen.add(row.orderId());
			ledgerByOrder.merge(row.orderId(), row.netLedgerKrw(), Math::addExact);
			ledgerTotal = Math.addExact(ledgerTotal, row.netLedgerKrw());
		}

		Map<UUID, Long> sentVoucherByOrder = new HashMap<>();
		Set<UUID> voucherSeen = new HashSet<>();
		Set<UUID> unsentOrders = new HashSet<>();
		long voucherTotal = 0L;
		for (VoucherRow row : vouchers) {
			voucherSeen.add(row.orderId());
			if (row.isSent()) {
				sentVoucherByOrder.merge(row.orderId(), row.amountKrw(), Math::addExact);
				voucherTotal = Math.addExact(voucherTotal, row.amountKrw());
			} else {
				unsentOrders.add(row.orderId());
			}
		}

		Map<UUID, Long> pgByOrder = new HashMap<>();
		Set<UUID> pgSeen = new HashSet<>();
		long pgTotal = 0L;
		if (includePgFourthParty) {
			for (PgSettlementRow row : pgSettlements) {
				pgSeen.add(row.orderId());
				pgByOrder.merge(row.orderId(), row.payoutKrw(), Math::addExact);
				pgTotal = Math.addExact(pgTotal, row.payoutKrw());
			}
		}

		long platformTotal = 0L;
		Set<UUID> knownOrderIds = new HashSet<>();
		List<DiscrepancyItem> discrepancies = new ArrayList<>();

		for (OrderRow order : orders) {
			knownOrderIds.add(order.id());
			long expected = order.expectedEffectiveNetKrw();
			platformTotal = Math.addExact(platformTotal, expected);

			evaluateSingleOrder(
				order,
				expected,
				ledgerSeen.contains(order.id()),
				ledgerByOrder.getOrDefault(order.id(), 0L),
				voucherSeen.contains(order.id()),
				unsentOrders.contains(order.id()),
				sentVoucherByOrder.getOrDefault(order.id(), 0L),
				includePgFourthParty,
				pgSeen.contains(order.id()),
				pgByOrder.getOrDefault(order.id(), 0L),
				discrepancies
			);
		}

		detectOrphans(knownOrderIds, ledgerByOrder, "LEDGER", discrepancies);
		detectOrphans(knownOrderIds, sentVoucherByOrder, "VOUCHER", discrepancies);
		if (includePgFourthParty) {
			detectOrphans(knownOrderIds, pgByOrder, "PG_SETTLEMENT", discrepancies);
		}

		long maxDiscrepancy = computeMaxDiscrepancy(platformTotal, ledgerTotal, voucherTotal, pgTotal, includePgFourthParty);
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

	static void evaluateSingleOrder(
		OrderRow order,
		long expected,
		boolean hasLedger,
		long actualLedger,
		boolean hasVoucher,
		boolean hasUnsentVoucher,
		long actualSentVoucher,
		boolean includePgFourthParty,
		boolean hasPg,
		long actualPg,
		List<DiscrepancyItem> out
	) {
		if (!hasLedger) {
			out.add(new DiscrepancyItem(
				order.id(), order.externalOrderId(), DiscrepancyType.MISSING_LEDGER,
				expected, 0L, Math.subtractExact(0L, expected), "주문에 대응하는 복식부기 원장 행 누락"
			));
		} else if (actualLedger != expected) {
			out.add(new DiscrepancyItem(
				order.id(), order.externalOrderId(), DiscrepancyType.LEDGER_AMOUNT_MISMATCH,
				expected, actualLedger, Math.subtractExact(actualLedger, expected), "주문 순결제액과 원장 순합계 불일치"
			));
		}

		if (!hasVoucher) {
			out.add(new DiscrepancyItem(
				order.id(), order.externalOrderId(), DiscrepancyType.MISSING_VOUCHER,
				expected, 0L, Math.subtractExact(0L, expected), "외부 회계 전표 행 누락"
			));
		} else {
			if (hasUnsentVoucher) {
				out.add(new DiscrepancyItem(
					order.id(), order.externalOrderId(), DiscrepancyType.UNSENT_VOUCHER,
					expected, actualSentVoucher, Math.subtractExact(actualSentVoucher, expected),
					"미전송(PENDING/FAILED/DEAD_LETTER) 상태 전표 존재"
				));
			} else if (actualSentVoucher != expected) {
				out.add(new DiscrepancyItem(
					order.id(), order.externalOrderId(), DiscrepancyType.VOUCHER_AMOUNT_MISMATCH,
					expected, actualSentVoucher, Math.subtractExact(actualSentVoucher, expected),
					"주문 순결제액과 ERP 전송 완료 전표 합계 불일치"
				));
			}
		}

		if (includePgFourthParty) {
			if (!hasPg && expected != 0L) {
				out.add(new DiscrepancyItem(
					order.id(), order.externalOrderId(), DiscrepancyType.MISSING_PG_PAYOUT,
					expected, 0L, Math.subtractExact(0L, expected), "결제 대행사(PG) 정산 입금 행 누락"
				));
			} else if (actualPg != expected) {
				out.add(new DiscrepancyItem(
					order.id(), order.externalOrderId(), DiscrepancyType.PG_AMOUNT_MISMATCH,
					expected, actualPg, Math.subtractExact(actualPg, expected), "주문 순결제액과 PG 입금액 불일치"
				));
			}
		}
	}

	private static void detectOrphans(
		Set<UUID> knownOrderIds,
		Map<UUID, Long> streamSums,
		String sourceLabel,
		List<DiscrepancyItem> out
	) {
		for (Map.Entry<UUID, Long> entry : streamSums.entrySet()) {
			if (!knownOrderIds.contains(entry.getKey()) && entry.getValue() != 0L) {
				out.add(new DiscrepancyItem(
					entry.getKey(), "ORPHAN-" + entry.getKey().toString().substring(0, 8),
					DiscrepancyType.ORPHAN_RECORD, 0L, entry.getValue(), entry.getValue(),
					sourceLabel + " 측에만 존재하는 고아 레코드"
				));
			}
		}
	}

	static long computeMaxDiscrepancy(
		long platformTotal,
		long ledgerTotal,
		long voucherTotal,
		long pgTotal,
		boolean includePgFourthParty
	) {
		long d1 = Math.absExact(Math.subtractExact(platformTotal, ledgerTotal));
		long d2 = Math.absExact(Math.subtractExact(ledgerTotal, voucherTotal));
		long max = Math.max(d1, d2);
		if (includePgFourthParty) {
			long d3 = Math.absExact(Math.subtractExact(platformTotal, pgTotal));
			max = Math.max(max, d3);
		}
		return max;
	}
}
