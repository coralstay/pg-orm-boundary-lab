// ---
// title: common-contract/ReconciliationCore
// description: '4자 정산 대사 순수 Java 25 해시 조인 커널 및 8종 불일치 1원·1건 엄격 동등성 검증기'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] EXP-01 T2와 EXP-02 A0~A4 전 처리군이 동일한 Java 해시 조인 커널을 공유하고 모든 6축 대사 결과가 1원·1건까지 정확 일치함을 보장해야 한다.
// [동작] 무복사 View 인터페이스 기반 5테이블 4자 FULL OUTER JOIN·8종 불일치 판정과 두 결과 간 정확 동등성 단언을 수행한다.
// [확인] CommonContractTest 및 EXP-01/EXP-02/EXP-04/EXP-06 PostgreSQL 18 통합 테스트로 검증한다.
// [한계] O(1) 스트리밍 병합 조인(EXP-01 T3)은 동일 8종 판정 함수(evaluateOrder)를 재사용한다.

package com.pgorm.lab.contract;

import com.pgorm.lab.contract.SettlementFixtures.DiscrepancyRecord;
import com.pgorm.lab.contract.SettlementFixtures.LedgerEntryView;
import com.pgorm.lab.contract.SettlementFixtures.LedgerLineView;
import com.pgorm.lab.contract.SettlementFixtures.OrderView;
import com.pgorm.lab.contract.SettlementFixtures.PgSettlementView;
import com.pgorm.lab.contract.SettlementFixtures.ReconciliationResult;
import com.pgorm.lab.contract.SettlementFixtures.VoucherView;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class ReconciliationCore {

	private ReconciliationCore() {
	}

	public static final class OrderLedgerAgg {
		public boolean present;
		public long debitSumKrw;
		public long creditSumKrw;
	}

	/**
	 * Pure 8-type discrepancy evaluation for one order_id. Shared identically by T2 HashJoin, T3 MergeJoin,
	 * and mirrors the exact SQL logic in reconcile_4way_single_pass.sql.
	 */
	public static void evaluateOrder(
		UUID tenantId,
		UUID orderId,
		boolean hasOrder,
		long orderGrossKrw,
		long orderExpectedFeeKrw,
		boolean hasLedger,
		long ledgerDebitKrw,
		long ledgerCreditKrw,
		boolean hasVoucher,
		long voucherAmountKrw,
		boolean hasPg,
		long pgGrossImpliedKrw,
		List<DiscrepancyRecord> out
	) {
		if (!hasOrder) {
			long actualOrphan = MoneyKrw.add(voucherAmountKrw, pgGrossImpliedKrw);
			out.add(new DiscrepancyRecord(tenantId, orderId, DiscrepancyType.ORPHAN_RECORD, 0L, actualOrphan, actualOrphan));
			return;
		}
		if (!hasLedger) {
			out.add(new DiscrepancyRecord(tenantId, orderId, DiscrepancyType.MISSING_LEDGER, orderGrossKrw, 0L, -orderGrossKrw));
		} else {
			if (ledgerDebitKrw != ledgerCreditKrw) {
				out.add(new DiscrepancyRecord(
					tenantId,
					orderId,
					DiscrepancyType.LEDGER_UNBALANCED,
					ledgerDebitKrw,
					ledgerCreditKrw,
					MoneyKrw.subtract(ledgerCreditKrw, ledgerDebitKrw)
				));
			}
			if (ledgerDebitKrw != orderGrossKrw) {
				out.add(new DiscrepancyRecord(
					tenantId,
					orderId,
					DiscrepancyType.LEDGER_AMOUNT_MISMATCH,
					orderGrossKrw,
					ledgerDebitKrw,
					MoneyKrw.subtract(ledgerDebitKrw, orderGrossKrw)
				));
			}
		}
		if (!hasVoucher) {
			out.add(new DiscrepancyRecord(tenantId, orderId, DiscrepancyType.MISSING_VOUCHER, orderGrossKrw, 0L, -orderGrossKrw));
		} else if (voucherAmountKrw != orderGrossKrw) {
			out.add(new DiscrepancyRecord(
				tenantId,
				orderId,
				DiscrepancyType.VOUCHER_AMOUNT_MISMATCH,
				orderGrossKrw,
				voucherAmountKrw,
				MoneyKrw.subtract(voucherAmountKrw, orderGrossKrw)
			));
		}
		long expectedPgNet = MoneyKrw.subtract(orderGrossKrw, orderExpectedFeeKrw);
		if (!hasPg) {
			out.add(new DiscrepancyRecord(tenantId, orderId, DiscrepancyType.MISSING_PG_SETTLEMENT, expectedPgNet, 0L, -expectedPgNet));
		} else if (pgGrossImpliedKrw != expectedPgNet) {
			out.add(new DiscrepancyRecord(
				tenantId,
				orderId,
				DiscrepancyType.PG_AMOUNT_MISMATCH,
				expectedPgNet,
				pgGrossImpliedKrw,
				MoneyKrw.subtract(pgGrossImpliedKrw, expectedPgNet)
			));
		}
	}

	/**
	 * Pre-sized HashMap 4-way FULL OUTER JOIN used identically across EXP-01 T2 and EXP-02 A0..A4.
	 */
	public static ReconciliationResult reconcileHashJoin(
		UUID tenantId,
		LocalDate businessDate,
		List<? extends OrderView> orders,
		List<? extends LedgerEntryView> ledgerEntries,
		List<? extends LedgerLineView> ledgerLines,
		List<? extends VoucherView> vouchers,
		List<? extends PgSettlementView> pgSettlements
	) {
		int cap = Math.max(16, (int) (orders.size() / 0.75f) + 16);
		Map<UUID, OrderView> orderMap = new HashMap<>(cap);
		long platformTotal = 0L;
		for (OrderView o : orders) {
			orderMap.put(o.orderId(), o);
			platformTotal = MoneyKrw.add(platformTotal, o.grossAmountKrw());
		}

		Map<UUID, OrderLedgerAgg> ledgerMap = new HashMap<>(cap);
		for (LedgerEntryView e : ledgerEntries) {
			ledgerMap.computeIfAbsent(e.orderId(), k -> new OrderLedgerAgg()).present = true;
		}
		for (LedgerLineView l : ledgerLines) {
			OrderLedgerAgg agg = ledgerMap.computeIfAbsent(l.orderId(), k -> new OrderLedgerAgg());
			agg.present = true;
			if ("DEBIT".equals(l.side())) {
				agg.debitSumKrw = MoneyKrw.add(agg.debitSumKrw, l.amountKrw());
			} else {
				agg.creditSumKrw = MoneyKrw.add(agg.creditSumKrw, l.amountKrw());
			}
		}
		long ledgerTotal = 0L;
		for (OrderLedgerAgg agg : ledgerMap.values()) {
			ledgerTotal = MoneyKrw.add(ledgerTotal, agg.debitSumKrw);
		}

		Map<UUID, Long> voucherMap = new HashMap<>(cap);
		long voucherTotal = 0L;
		for (VoucherView v : vouchers) {
			voucherMap.merge(v.orderId(), v.amountKrw(), MoneyKrw::add);
			voucherTotal = MoneyKrw.add(voucherTotal, v.amountKrw());
		}

		Map<UUID, Long> pgMap = new HashMap<>(cap);
		long pgTotal = 0L;
		for (PgSettlementView p : pgSettlements) {
			pgMap.merge(p.orderId(), p.settledAmountKrw(), MoneyKrw::add);
			pgTotal = MoneyKrw.add(pgTotal, p.settledAmountKrw());
		}

		Set<UUID> allOrderIds = new HashSet<>(cap);
		allOrderIds.addAll(orderMap.keySet());
		allOrderIds.addAll(ledgerMap.keySet());
		allOrderIds.addAll(voucherMap.keySet());
		allOrderIds.addAll(pgMap.keySet());

		List<DiscrepancyRecord> discrepancies = new ArrayList<>();
		for (UUID orderId : allOrderIds) {
			OrderView o = orderMap.get(orderId);
			OrderLedgerAgg l = ledgerMap.get(orderId);
			Long vAmt = voucherMap.get(orderId);
			Long pAmt = pgMap.get(orderId);
			evaluateOrder(
				tenantId,
				orderId,
				o != null,
				o != null ? o.grossAmountKrw() : 0L,
				o != null ? o.expectedFeeKrw() : 0L,
				l != null && l.present,
				l != null ? l.debitSumKrw : 0L,
				l != null ? l.creditSumKrw : 0L,
				vAmt != null,
				vAmt != null ? vAmt : 0L,
				pAmt != null,
				pAmt != null ? pAmt : 0L,
				discrepancies
			);
		}
		Collections.sort(discrepancies);
		return new ReconciliationResult(
			tenantId,
			businessDate,
			orders.size(),
			platformTotal,
			ledgerTotal,
			voucherTotal,
			pgTotal,
			List.copyOf(discrepancies)
		);
	}

	public static void assertExactParity(String labelA, ReconciliationResult a, String labelB, ReconciliationResult b) {
		if (a.orderCount() != b.orderCount()
			|| a.platformTotalKrw() != b.platformTotalKrw()
			|| a.ledgerTotalKrw() != b.ledgerTotalKrw()
			|| a.voucherTotalKrw() != b.voucherTotalKrw()
			|| a.pgTotalKrw() != b.pgTotalKrw()
			|| !a.discrepancies().equals(b.discrepancies())) {
			throw new IllegalStateException(
				"1-KRW/8-Type Financial Parity VIOLATION between " + labelA + " and " + labelB
					+ " | orders=" + a.orderCount() + " vs " + b.orderCount()
					+ " | platform=" + a.platformTotalKrw() + " vs " + b.platformTotalKrw()
					+ " | ledger=" + a.ledgerTotalKrw() + " vs " + b.ledgerTotalKrw()
					+ " | voucher=" + a.voucherTotalKrw() + " vs " + b.voucherTotalKrw()
					+ " | pg=" + a.pgTotalKrw() + " vs " + b.pgTotalKrw()
					+ " | discrepancies=" + a.discrepancyCount() + " vs " + b.discrepancyCount()
			);
		}
	}
}
