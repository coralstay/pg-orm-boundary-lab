// ---
// title: settlebook-was-batch/test/WasMultiPartyReconciliationEngineTest
// description: 'HashJoin과 SortMerge 두 자바 WAS 4자 대사 전략의 1원 오차 없는 결과 동등성과 8종 불일치 탐지를 검증하는 단위 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] DB 조인을 제거하고 WAS에서 HashJoin 및 SortMerge 두 전략을 OpenFeature로 전환할 때,
//   두 전략이 모든 정상·취소·누락·금액불일치·미전송·고아 레코드 케이스에서 1원 오차 없이 동일한 결과를 내야 한다.
// [동작] 양 전략에 동일 4자 스트림을 투입해 합계·차액·상태·불일치 유형 목록의 완전 일치 및 3자 모드 전환을 검증한다.
// [확인] ./gradlew test 실행 시 JUnit 6으로 자동 검증된다.
// [한계] 실제 PostgreSQL 키셋 스트리밍과의 결합은 DailyCutoffBatchJobIntegrationTest에서 별도 검증한다.

package com.settlebook.was;

import static org.assertj.core.api.Assertions.assertThat;

import com.settlebook.was.kernel.DiscrepancyType;
import com.settlebook.was.kernel.MoneyKrw;
import com.settlebook.was.kernel.ReconciliationStatus;
import com.settlebook.was.reconcile.DiscrepancyItem;
import com.settlebook.was.reconcile.HashJoinInMemoryStrategy;
import com.settlebook.was.reconcile.LedgerRow;
import com.settlebook.was.reconcile.MultiPartyReconciliationResult;
import com.settlebook.was.reconcile.OrderRow;
import com.settlebook.was.reconcile.PgSettlementRow;
import com.settlebook.was.reconcile.ReconciliationComputeStrategy;
import com.settlebook.was.reconcile.SortMergeBoundedMemoryStrategy;
import com.settlebook.was.reconcile.VoucherRow;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WasMultiPartyReconciliationEngineTest {

	private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final LocalDate BIZ_DATE = LocalDate.of(2026, 12, 17);

	private final ReconciliationComputeStrategy hashStrategy = new HashJoinInMemoryStrategy();
	private final ReconciliationComputeStrategy sortMergeStrategy = new SortMergeBoundedMemoryStrategy();

	@Test
	void matchedOrdersAndCancelledReversalsProduceIdenticalZeroDiscrepancyAcrossBothStrategies() {
		UUID ord1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
		UUID ord2 = UUID.fromString("00000000-0000-0000-0000-000000000002");

		List<OrderRow> orders = List.of(
			new OrderRow(ord1, TENANT_ID, BIZ_DATE, "ORD-1", "BAEMIN", "COMPLETED", 25_000L),
			new OrderRow(ord2, TENANT_ID, BIZ_DATE, "ORD-2", "COUPANG_EATS", "CANCELLED", 18_000L)
		);
		List<LedgerRow> ledgers = List.of(
			new LedgerRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ord1, "ORIGINAL", 25_000L),
			new LedgerRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ord2, "ORIGINAL", 18_000L),
			new LedgerRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ord2, "REVERSAL", -18_000L)
		);
		List<VoucherRow> vouchers = List.of(
			new VoucherRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ord1, "SENT", 25_000L),
			new VoucherRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ord2, "SENT", 18_000L),
			new VoucherRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ord2, "SENT", -18_000L)
		);
		List<PgSettlementRow> pg = List.of(
			new PgSettlementRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ord1, "TOSS_PG", 25_000L),
			new PgSettlementRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ord2, "TOSS_PG", 18_000L),
			new PgSettlementRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ord2, "TOSS_PG", -18_000L)
		);

		MultiPartyReconciliationResult hashRes = hashStrategy.reconcile(orders, ledgers, vouchers, pg, true);
		MultiPartyReconciliationResult sortRes = sortMergeStrategy.reconcile(orders, ledgers, vouchers, pg, true);

		assertThat(hashRes.strategyName()).isEqualTo(HashJoinInMemoryStrategy.NAME);
		assertThat(sortRes.strategyName()).isEqualTo(SortMergeBoundedMemoryStrategy.NAME);
		assertThat(hashRes.status()).isEqualTo(ReconciliationStatus.MATCHED);
		assertThat(hashRes.platformTotal()).isEqualTo(MoneyKrw.of(25_000L));
		assertThat(hashRes.discrepancy()).isEqualTo(MoneyKrw.ZERO);
		assertThat(hashRes.discrepancies()).isEmpty();
		assertParity(hashRes, sortRes);
	}

	@Test
	void detectsAllEightDiscrepancyTypesWithExactParityBetweenHashJoinAndSortMerge() {
		UUID ordMissingLedger = UUID.fromString("00000000-0000-0000-0000-000000000101");
		UUID ordMissingVoucher = UUID.fromString("00000000-0000-0000-0000-000000000102");
		UUID ordMissingPg = UUID.fromString("00000000-0000-0000-0000-000000000103");
		UUID ordLedgerMismatch = UUID.fromString("00000000-0000-0000-0000-000000000104");
		UUID ordVoucherMismatch = UUID.fromString("00000000-0000-0000-0000-000000000105");
		UUID ordPgMismatch = UUID.fromString("00000000-0000-0000-0000-000000000106");
		UUID ordUnsentVoucher = UUID.fromString("00000000-0000-0000-0000-000000000107");
		UUID orphanOrderId = UUID.fromString("00000000-0000-0000-0000-000000000999");

		List<OrderRow> orders = List.of(
			new OrderRow(ordMissingLedger, TENANT_ID, BIZ_DATE, "D-NO-LDG", "BAEMIN", "COMPLETED", 10_000L),
			new OrderRow(ordMissingVoucher, TENANT_ID, BIZ_DATE, "D-NO-VCH", "BAEMIN", "COMPLETED", 11_000L),
			new OrderRow(ordMissingPg, TENANT_ID, BIZ_DATE, "D-NO-PG", "BAEMIN", "COMPLETED", 12_000L),
			new OrderRow(ordLedgerMismatch, TENANT_ID, BIZ_DATE, "D-LDG-DIFF", "BAEMIN", "COMPLETED", 13_000L),
			new OrderRow(ordVoucherMismatch, TENANT_ID, BIZ_DATE, "D-VCH-DIFF", "BAEMIN", "COMPLETED", 14_000L),
			new OrderRow(ordPgMismatch, TENANT_ID, BIZ_DATE, "D-PG-DIFF", "BAEMIN", "COMPLETED", 15_000L),
			new OrderRow(ordUnsentVoucher, TENANT_ID, BIZ_DATE, "D-UNSENT", "BAEMIN", "COMPLETED", 16_000L)
		);
		List<LedgerRow> ledgers = List.of(
			new LedgerRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordMissingVoucher, "ORIGINAL", 11_000L),
			new LedgerRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordMissingPg, "ORIGINAL", 12_000L),
			new LedgerRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordLedgerMismatch, "ORIGINAL", 12_500L),
			new LedgerRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordVoucherMismatch, "ORIGINAL", 14_000L),
			new LedgerRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordPgMismatch, "ORIGINAL", 15_000L),
			new LedgerRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordUnsentVoucher, "ORIGINAL", 16_000L),
			new LedgerRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, orphanOrderId, "ORIGINAL", 5_000L)
		);
		List<VoucherRow> vouchers = List.of(
			new VoucherRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordMissingLedger, "SENT", 10_000L),
			new VoucherRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordMissingPg, "SENT", 12_000L),
			new VoucherRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordLedgerMismatch, "SENT", 13_000L),
			new VoucherRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordVoucherMismatch, "SENT", 13_000L),
			new VoucherRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordPgMismatch, "SENT", 15_000L),
			new VoucherRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordUnsentVoucher, "FAILED", 16_000L)
		);
		List<PgSettlementRow> pg = List.of(
			new PgSettlementRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordMissingLedger, "NICE_PG", 10_000L),
			new PgSettlementRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordMissingVoucher, "NICE_PG", 11_000L),
			new PgSettlementRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordLedgerMismatch, "NICE_PG", 13_000L),
			new PgSettlementRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordVoucherMismatch, "NICE_PG", 14_000L),
			new PgSettlementRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordPgMismatch, "NICE_PG", 14_200L),
			new PgSettlementRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ordUnsentVoucher, "NICE_PG", 16_000L)
		);

		MultiPartyReconciliationResult hashRes = hashStrategy.reconcile(orders, ledgers, vouchers, pg, true);
		MultiPartyReconciliationResult sortRes = sortMergeStrategy.reconcile(orders, ledgers, vouchers, pg, true);

		assertThat(hashRes.status()).isEqualTo(ReconciliationStatus.MISMATCHED);
		assertThat(hashRes.discrepancies())
			.extracting(DiscrepancyItem::discrepancyType)
			.containsExactlyInAnyOrder(
				DiscrepancyType.MISSING_LEDGER,
				DiscrepancyType.MISSING_VOUCHER,
				DiscrepancyType.MISSING_PG_PAYOUT,
				DiscrepancyType.LEDGER_AMOUNT_MISMATCH,
				DiscrepancyType.VOUCHER_AMOUNT_MISMATCH,
				DiscrepancyType.PG_AMOUNT_MISMATCH,
				DiscrepancyType.UNSENT_VOUCHER,
				DiscrepancyType.ORPHAN_RECORD
			);
		assertParity(hashRes, sortRes);
	}

	@Test
	void threePartyModeSkipsPgChecksWhenFourPartyFlagDisabled() {
		UUID ord = UUID.fromString("00000000-0000-0000-0000-000000000201");
		List<OrderRow> orders = List.of(new OrderRow(ord, TENANT_ID, BIZ_DATE, "ORD-3P", "BAEMIN", "COMPLETED", 20_000L));
		List<LedgerRow> ledgers = List.of(new LedgerRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ord, "ORIGINAL", 20_000L));
		List<VoucherRow> vouchers = List.of(new VoucherRow(UUID.randomUUID(), TENANT_ID, BIZ_DATE, ord, "SENT", 20_000L));

		MultiPartyReconciliationResult hash3p = hashStrategy.reconcile(orders, ledgers, vouchers, List.of(), false);
		MultiPartyReconciliationResult sort3p = sortMergeStrategy.reconcile(orders, ledgers, vouchers, List.of(), false);

		assertThat(hash3p.status()).isEqualTo(ReconciliationStatus.MATCHED);
		assertThat(hash3p.pgTotal()).isEqualTo(MoneyKrw.ZERO);
		assertParity(hash3p, sort3p);
	}

	private static void assertParity(MultiPartyReconciliationResult left, MultiPartyReconciliationResult right) {
		assertThat(right.status()).isEqualTo(left.status());
		assertThat(right.orderCount()).isEqualTo(left.orderCount());
		assertThat(right.platformTotal()).isEqualTo(left.platformTotal());
		assertThat(right.ledgerTotal()).isEqualTo(left.ledgerTotal());
		assertThat(right.voucherTotal()).isEqualTo(left.voucherTotal());
		assertThat(right.pgTotal()).isEqualTo(left.pgTotal());
		assertThat(right.discrepancy()).isEqualTo(left.discrepancy());
		assertThat(right.discrepancies()).containsExactlyInAnyOrderElementsOf(left.discrepancies());
	}
}
