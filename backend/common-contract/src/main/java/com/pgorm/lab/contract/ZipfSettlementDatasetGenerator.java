// ---
// title: common-contract/ZipfSettlementDatasetGenerator
// description: 'Zipf(s=1.2) 다중 테넌트 편중·T+1~T+3 정산 시차·2~4라인 복식부기·8종 불일치(ORPHAN_RECORD 포함) 결정론적 정산 코퍼스 생성기'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 2개 균등 테넌트·고정 3건 불일치는 현실 금융 편중과 T+1~T+3 정산 시차·고아 외부 피드를 반영하지 못하므로 결정론적 Zipf 다중 테넌트 생성기가 필요하다.
// [동작] 고정 시드로 Zipf(s=1.2) 테넌트별 주문 배분, 2~4라인 차대균형 복식부기, D..D+3 PG 정산 시차, UUIDv4 외부 거래 키, 8종 불일치를 결정론적으로 생성한다.
// [확인] CommonContractTest에서 시드 재현성·8종 불일치 생성·Zipf 단조 내림차순 배분을 검증한다.
// [한계] 매우 큰 24개월 다년 코퍼스(EXP-04 S3)는 월별 청크 스트리밍으로 반복 호출해 메모리를 절약한다.

package com.pgorm.lab.contract;

import com.pgorm.lab.contract.SettlementFixtures.GeneratedDataset;
import com.pgorm.lab.contract.SettlementFixtures.LedgerEntryRow;
import com.pgorm.lab.contract.SettlementFixtures.LedgerLineRow;
import com.pgorm.lab.contract.SettlementFixtures.OrderRow;
import com.pgorm.lab.contract.SettlementFixtures.PgSettlementRow;
import com.pgorm.lab.contract.SettlementFixtures.VoucherRow;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

public final class ZipfSettlementDatasetGenerator {

	private static final double ZIPF_EXPONENT = 1.2;

	private ZipfSettlementDatasetGenerator() {
	}

	public static List<UUID> deterministicTenantIds(int tenantCount) {
		List<UUID> ids = new ArrayList<>(tenantCount);
		for (int i = 1; i <= tenantCount; i++) {
			ids.add(new UUID(0x0195000000007000L + i, 0x8000000000000000L + i));
		}
		return List.copyOf(ids);
	}

	public static int[] allocateZipfOrders(int totalOrders, int tenantCount) {
		if (totalOrders < tenantCount) {
			throw new IllegalArgumentException("totalOrders must be >= tenantCount");
		}
		double[] weights = new double[tenantCount];
		double sum = 0.0;
		for (int i = 0; i < tenantCount; i++) {
			weights[i] = 1.0 / Math.pow(i + 1, ZIPF_EXPONENT);
			sum += weights[i];
		}
		int[] counts = new int[tenantCount];
		int assigned = 0;
		for (int i = 0; i < tenantCount; i++) {
			int c = Math.max(1, (int) Math.floor((weights[i] / sum) * totalOrders));
			counts[i] = c;
			assigned += c;
		}
		int idx = 0;
		while (assigned < totalOrders) {
			counts[idx % tenantCount]++;
			assigned++;
			idx++;
		}
		while (assigned > totalOrders) {
			for (int i = 0; i < tenantCount && assigned > totalOrders; i++) {
				if (counts[i] > 1) {
					counts[i]--;
					assigned--;
				}
			}
		}
		return counts;
	}

	public static GeneratedDataset generate(
		LocalDate businessDate,
		int totalOrders,
		int tenantCount,
		double discrepancyRate,
		long seed
	) {
		List<UUID> tenants = deterministicTenantIds(tenantCount);
		int[] perTenant = allocateZipfOrders(totalOrders, tenantCount);
		long baseMs = businessDate.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();
		UuidV7Generator uuidGen = new UuidV7Generator(seed, baseMs);
		Random rng = new Random(seed ^ 0x5A17_BEEFL);

		List<OrderRow> orders = new ArrayList<>(totalOrders);
		List<LedgerEntryRow> entries = new ArrayList<>(totalOrders);
		List<LedgerLineRow> lines = new ArrayList<>(totalOrders * 3);
		List<VoucherRow> vouchers = new ArrayList<>(totalOrders);
		List<PgSettlementRow> pgRows = new ArrayList<>(totalOrders);

		int anomalyStride = discrepancyRate <= 0.0 ? Integer.MAX_VALUE : Math.max(8, (int) Math.round(1.0 / discrepancyRate));
		int globalIdx = 0;

		for (int t = 0; t < tenantCount; t++) {
			UUID tenantId = tenants.get(t);
			int count = perTenant[t];

			for (int i = 0; i < count; i++) {
				globalIdx++;
				UUID orderId = uuidGen.nextUuidV7();
				long grossKrw = 12_000L + (rng.nextInt(40) * 1_000L);
				long feeKrw = MoneyKrw.feeBps(grossKrw, 300); // 3.00%
				long vatKrw = MoneyKrw.vat10Pct(feeKrw);
				long expectedNetPg = MoneyKrw.subtract(grossKrw, MoneyKrw.add(feeKrw, vatKrw));
				int lagDays = rng.nextInt(4); // D..D+3 realistic settlement lag
				LocalDate settleDate = businessDate.plusDays(lagDays);
				boolean isReversal = (globalIdx % 20 == 0);

				int anomalyKind = (globalIdx % anomalyStride == 0) ? ((globalIdx / anomalyStride) % 7) : -1;

				orders.add(new OrderRow(
					tenantId,
					businessDate,
					orderId,
					grossKrw,
					MoneyKrw.add(feeKrw, vatKrw),
					isReversal ? "REVERSAL" : "COMPLETED",
					uuidGen.nextUuidV4(),
					"{\"channel\":\"DELIVERY\",\"idx\":" + globalIdx + "}"
				));

				// Ledger entry + 2~4 balanced double-entry lines (unless MISSING_LEDGER)
				if (anomalyKind != 0) {
					UUID entryId = uuidGen.nextUuidV7();
					long ledgerGross = (anomalyKind == 1) ? MoneyKrw.subtract(grossKrw, 500L) : grossKrw;
					long creditTotal = (anomalyKind == 2) ? MoneyKrw.subtract(ledgerGross, 200L) : ledgerGross;
					String entryType = isReversal ? "REVERSAL" : "ORIGINAL";

					entries.add(new LedgerEntryRow(
						tenantId,
						businessDate,
						orderId,
						entryId,
						entryType,
						ledgerGross,
						creditTotal,
						"settlement-posting"
					));

					if (!isReversal) {
						long netRevenue = MoneyKrw.subtract(creditTotal, Math.min(feeKrw, creditTotal));
						lines.add(new LedgerLineRow(tenantId, businessDate, orderId, entryId, 1, "1080_AR_PG", "DEBIT", ledgerGross));
						lines.add(new LedgerLineRow(tenantId, businessDate, orderId, entryId, 2, "4010_SALES", "CREDIT", netRevenue));
						if (creditTotal > netRevenue) {
							lines.add(new LedgerLineRow(tenantId, businessDate, orderId, entryId, 3, "5110_PG_FEE", "CREDIT", MoneyKrw.subtract(creditTotal, netRevenue)));
						}
					} else {
						lines.add(new LedgerLineRow(tenantId, businessDate, orderId, entryId, 1, "4010_SALES", "DEBIT", ledgerGross));
						lines.add(new LedgerLineRow(tenantId, businessDate, orderId, entryId, 2, "1080_AR_PG", "CREDIT", creditTotal));
					}
				}

				// ERP voucher (unless MISSING_VOUCHER)
				if (anomalyKind != 3) {
					long voucherAmt = (anomalyKind == 4) ? MoneyKrw.add(grossKrw, 300L) : grossKrw;
					vouchers.add(new VoucherRow(
						tenantId,
						businessDate,
						orderId,
						uuidGen.nextUuidV7(),
						"SENT",
						voucherAmt,
						uuidGen.nextUuidV4(),
						"ERP-" + globalIdx
					));
				}

				// PG settlement (unless MISSING_PG_SETTLEMENT)
				if (anomalyKind != 5) {
					long pgNet = (anomalyKind == 6) ? MoneyKrw.subtract(expectedNetPg, 100L) : expectedNetPg;
					pgRows.add(new PgSettlementRow(
						tenantId,
						settleDate,
						businessDate,
						orderId,
						uuidGen.nextUuidV7(),
						pgNet,
						feeKrw,
						vatKrw,
						uuidGen.nextUuidV4(),
						"TOSS_PG"
					));
				}
			}

			// Inject explicit ORPHAN_RECORD rows (external feeds without matching delivery_orders) for top tenants
			if (discrepancyRate > 0.0 && t < Math.min(tenantCount, 3)) {
				UUID orphanVoucherOrder = uuidGen.nextUuidV7();
				vouchers.add(new VoucherRow(
					tenantId,
					businessDate,
					orphanVoucherOrder,
					uuidGen.nextUuidV7(),
					"SENT",
					15_000L,
					uuidGen.nextUuidV4(),
					"ERP-ORPHAN-" + t
				));
				UUID orphanPgOrder = uuidGen.nextUuidV7();
				pgRows.add(new PgSettlementRow(
					tenantId,
					businessDate.plusDays(1),
					businessDate,
					orphanPgOrder,
					uuidGen.nextUuidV7(),
					14_500L,
					450L,
					45L,
					uuidGen.nextUuidV4(),
					"TOSS_PG"
				));
			}
		}

		return new GeneratedDataset(businessDate, tenants, orders, entries, lines, vouchers, pgRows);
	}
}
