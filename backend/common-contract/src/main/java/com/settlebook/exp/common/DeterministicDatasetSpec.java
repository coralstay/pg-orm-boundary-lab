// ---
// title: common-contract/DeterministicDatasetSpec
// description: 'jpa-first와 schema-first-db에 100% 동일한 4자 정산 데이터셋(정상·취소 역분개·복식부기 차변/대변·의도 불일치 3종)을 결정론적으로 생성하는 명세'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 공정한 A/B 대조 실험을 위해 두 대조군이 1비트도 다르지 않은 동일한 주문·복식부기 원장(차변/대변 2라인)·전표·PG 데이터셋으로
//   시딩·대사·검증되어야 하며, 특히 schema-first-db의 지연 대차균형 트리거를 통과하는 정상 복식부기 분개를 공통 생성해야 한다.
// [동작] 지정한 businessDate와 ordersPerTenant(기본 1,000건/테넌트)에 대해 결정론적 UUID로
//   CHICKEN_KING(100% 일치 + 5% 취소 역분개)과 BURGER_LAB(일치 + 원장 누락·미전송 전표·PG 차액 불일치)을 생성한다.
// [확인] CommonContractTest 및 양 모듈 종단 통합 테스트로 1원 동등성을 검증한다.
// [한계] 메모리 부담을 줄이기 위해 1회 실행당 ordersPerTenant는 10..50,000 범위로 제한한다.

package com.settlebook.exp.common;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class DeterministicDatasetSpec {

	public static final UUID TENANT_MATCHED_ID = stableUuid("exp-tenant-chicken-king");
	public static final UUID TENANT_MISMATCH_ID = stableUuid("exp-tenant-burger-lab");
	public static final int DEFAULT_ORDERS_PER_TENANT = 1_000;

	public record TenantFixture(UUID id, String code, String tenantName) {
	}

	public record OrderFixture(
		UUID id,
		UUID tenantId,
		LocalDate businessDate,
		String externalOrderId,
		String platformCode,
		String orderStatus,
		long netPaymentKrw
	) {
	}

	public record LedgerEntryFixture(
		UUID id,
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		String entryType,
		long netLedgerKrw,
		long debitKrw,
		long creditKrw
	) {
	}

	public record VoucherFixture(
		UUID id,
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		String voucherStatus,
		long amountKrw
	) {
	}

	public record PgSettlementFixture(
		UUID id,
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		String pgProvider,
		long payoutKrw
	) {
	}

	public record DatasetBundle(
		LocalDate businessDate,
		int ordersPerTenant,
		List<TenantFixture> tenants,
		List<OrderFixture> orders,
		List<LedgerEntryFixture> ledgers,
		List<VoucherFixture> vouchers,
		List<PgSettlementFixture> pgSettlements
	) {
	}

	private DeterministicDatasetSpec() {
	}

	public static DatasetBundle generate(LocalDate businessDate, int ordersPerTenant) {
		int n = Math.max(10, Math.min(ordersPerTenant, 50_000));
		List<TenantFixture> tenants = List.of(
			new TenantFixture(TENANT_MATCHED_ID, "CHICKEN_KING", "치킨킹 프랜차이즈 (4자 완전 일치)"),
			new TenantFixture(TENANT_MISMATCH_ID, "BURGER_LAB", "버거랩 프랜차이즈 (의도 불일치 3종)")
		);
		List<OrderFixture> orders = new ArrayList<>(n * 2);
		List<LedgerEntryFixture> ledgers = new ArrayList<>(n * 2 + n / 5);
		List<VoucherFixture> vouchers = new ArrayList<>(n * 2 + n / 5);
		List<PgSettlementFixture> pg = new ArrayList<>(n * 2 + n / 5);

		// Tenant 1: 95% completed + 5% cancelled with exact reversal => 100% MATCHED
		for (int i = 1; i <= n; i++) {
			boolean cancelled = (i % 20 == 0);
			String extId = "CK-" + businessDate + "-" + String.format("%05d", i);
			UUID orderId = stableUuid("ord:" + extId);
			long amt = 15_000L + ((i % 40) * 500L);
			String platform = (i % 2 == 0) ? "BAEMIN" : "COUPANG_EATS";
			orders.add(new OrderFixture(orderId, TENANT_MATCHED_ID, businessDate, extId, platform, cancelled ? "CANCELLED" : "COMPLETED", amt));
			ledgers.add(new LedgerEntryFixture(stableUuid("ldg-o:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "ORIGINAL", amt, amt, amt));
			vouchers.add(new VoucherFixture(stableUuid("vch-o:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "SENT", amt));
			pg.add(new PgSettlementFixture(stableUuid("pg-o:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "TOSS_PG", amt));
			if (cancelled) {
				ledgers.add(new LedgerEntryFixture(stableUuid("ldg-r:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "REVERSAL", -amt, amt, amt));
				vouchers.add(new VoucherFixture(stableUuid("vch-r:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "SENT", -amt));
				pg.add(new PgSettlementFixture(stableUuid("pg-r:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "TOSS_PG", -amt));
			}
		}

		// Tenant 2: (n - 3) clean orders + 3 deterministic discrepancies (MISSING_LEDGER, UNSENT_VOUCHER, PG_AMOUNT_MISMATCH)
		int cleanCount = n - 3;
		for (int i = 1; i <= cleanCount; i++) {
			String extId = "BL-" + businessDate + "-" + String.format("%05d", i);
			UUID orderId = stableUuid("ord:" + extId);
			long amt = 18_000L + ((i % 25) * 400L);
			orders.add(new OrderFixture(orderId, TENANT_MISMATCH_ID, businessDate, extId, "BAEMIN", "COMPLETED", amt));
			ledgers.add(new LedgerEntryFixture(stableUuid("ldg:" + extId), TENANT_MISMATCH_ID, businessDate, orderId, "ORIGINAL", amt, amt, amt));
			vouchers.add(new VoucherFixture(stableUuid("vch:" + extId), TENANT_MISMATCH_ID, businessDate, orderId, "SENT", amt));
			pg.add(new PgSettlementFixture(stableUuid("pg:" + extId), TENANT_MISMATCH_ID, businessDate, orderId, "NICE_PG", amt));
		}

		// Discrepancy 1: MISSING_LEDGER (20,000 KRW)
		String d1 = "BL-DISC-NO-LEDGER-" + businessDate;
		UUID d1Id = stableUuid("ord:" + d1);
		orders.add(new OrderFixture(d1Id, TENANT_MISMATCH_ID, businessDate, d1, "BAEMIN", "COMPLETED", 20_000L));
		vouchers.add(new VoucherFixture(stableUuid("vch:" + d1), TENANT_MISMATCH_ID, businessDate, d1Id, "SENT", 20_000L));
		pg.add(new PgSettlementFixture(stableUuid("pg:" + d1), TENANT_MISMATCH_ID, businessDate, d1Id, "NICE_PG", 20_000L));

		// Discrepancy 2: UNSENT_VOUCHER (FAILED, 30,000 KRW)
		String d2 = "BL-DISC-UNSENT-VCH-" + businessDate;
		UUID d2Id = stableUuid("ord:" + d2);
		orders.add(new OrderFixture(d2Id, TENANT_MISMATCH_ID, businessDate, d2, "COUPANG_EATS", "COMPLETED", 30_000L));
		ledgers.add(new LedgerEntryFixture(stableUuid("ldg:" + d2), TENANT_MISMATCH_ID, businessDate, d2Id, "ORIGINAL", 30_000L, 30_000L, 30_000L));
		vouchers.add(new VoucherFixture(stableUuid("vch:" + d2), TENANT_MISMATCH_ID, businessDate, d2Id, "FAILED", 30_000L));
		pg.add(new PgSettlementFixture(stableUuid("pg:" + d2), TENANT_MISMATCH_ID, businessDate, d2Id, "NICE_PG", 30_000L));

		// Discrepancy 3: PG_AMOUNT_MISMATCH (-1,500 KRW)
		String d3 = "BL-DISC-PG-SHORT-" + businessDate;
		UUID d3Id = stableUuid("ord:" + d3);
		orders.add(new OrderFixture(d3Id, TENANT_MISMATCH_ID, businessDate, d3, "BAEMIN", "COMPLETED", 25_000L));
		ledgers.add(new LedgerEntryFixture(stableUuid("ldg:" + d3), TENANT_MISMATCH_ID, businessDate, d3Id, "ORIGINAL", 25_000L, 25_000L, 25_000L));
		vouchers.add(new VoucherFixture(stableUuid("vch:" + d3), TENANT_MISMATCH_ID, businessDate, d3Id, "SENT", 25_000L));
		pg.add(new PgSettlementFixture(stableUuid("pg:" + d3), TENANT_MISMATCH_ID, businessDate, d3Id, "NICE_PG", 23_500L));

		return new DatasetBundle(
			businessDate,
			n,
			tenants,
			List.copyOf(orders),
			List.copyOf(ledgers),
			List.copyOf(vouchers),
			List.copyOf(pg)
		);
	}

	public static UUID stableUuid(String seed) {
		return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
	}
}
