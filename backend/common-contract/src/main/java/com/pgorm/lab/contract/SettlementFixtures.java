// ---
// title: common-contract/SettlementFixtures
// description: '5개 정산 팩트 테이블의 중립 Java record DTO, Hibernate 엔티티와 공유하는 무복사 읽기 인터페이스, 대사 결과·동등성 요약 레코드'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] EXP-02에서 Hibernate @Entity와 JPQL/JdbcClient record DTO가 동일한 ReconciliationCore.reconcileHashJoin을 무복사로 호출해야 공정 비교가 성립한다.
// [동작] 5개 테이블의 공통 View 인터페이스, 중립 record 구현체, 4자 대사 요약·불일치 레코드, 데이터셋 묶음 레코드를 정의한다.
// [확인] CommonContractTest 및 EXP-01~EXP-06 통합 테스트로 검증한다.
// [한계] 직렬화 포맷은 내부 벤치마크 및 JSONL 출력용이다.

package com.pgorm.lab.contract;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class SettlementFixtures {
	private SettlementFixtures() {
	}

	public interface OrderView {
		UUID tenantId();
		LocalDate businessDate();
		UUID orderId();
		long grossAmountKrw();
		long expectedFeeKrw();
		String orderStatus();
	}

	public interface LedgerEntryView {
		UUID tenantId();
		LocalDate businessDate();
		UUID orderId();
		UUID ledgerEntryId();
		String entryType();
		long totalDebitKrw();
		long totalCreditKrw();
	}

	public interface LedgerLineView {
		UUID tenantId();
		LocalDate businessDate();
		UUID orderId();
		UUID ledgerEntryId();
		int lineNo();
		String accountCode();
		String side();
		long amountKrw();
	}

	public interface VoucherView {
		UUID tenantId();
		LocalDate businessDate();
		UUID orderId();
		UUID voucherId();
		String voucherStatus();
		long amountKrw();
	}

	public interface PgSettlementView {
		UUID tenantId();
		LocalDate settlementDate();
		LocalDate orderBusinessDate();
		UUID orderId();
		UUID payoutId();
		long settledAmountKrw();
		long feeKrw();
		long vatKrw();
	}

	public record OrderRow(
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		long grossAmountKrw,
		long expectedFeeKrw,
		String orderStatus,
		UUID externalTxUuid,
		String payloadJson
	) implements OrderView {
		public OrderRow(
			UUID tenantId,
			LocalDate businessDate,
			UUID orderId,
			long grossAmountKrw,
			long expectedFeeKrw,
			String orderStatus
		) {
			this(tenantId, businessDate, orderId, grossAmountKrw, expectedFeeKrw, orderStatus, orderId, "{}");
		}
	}

	public record LedgerEntryRow(
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		UUID ledgerEntryId,
		String entryType,
		long totalDebitKrw,
		long totalCreditKrw,
		String memo
	) implements LedgerEntryView {
		public LedgerEntryRow(
			UUID tenantId,
			LocalDate businessDate,
			UUID orderId,
			UUID ledgerEntryId,
			String entryType,
			long totalDebitKrw,
			long totalCreditKrw
		) {
			this(tenantId, businessDate, orderId, ledgerEntryId, entryType, totalDebitKrw, totalCreditKrw, "");
		}
	}

	public record LedgerLineRow(
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		UUID ledgerEntryId,
		int lineNo,
		String accountCode,
		String side,
		long amountKrw
	) implements LedgerLineView {
	}

	public record VoucherRow(
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		UUID voucherId,
		String voucherStatus,
		long amountKrw,
		UUID externalTxUuid,
		String erpRefCode
	) implements VoucherView {
		public VoucherRow(
			UUID tenantId,
			LocalDate businessDate,
			UUID orderId,
			UUID voucherId,
			String voucherStatus,
			long amountKrw
		) {
			this(tenantId, businessDate, orderId, voucherId, voucherStatus, amountKrw, voucherId, "");
		}
	}

	public record PgSettlementRow(
		UUID tenantId,
		LocalDate settlementDate,
		LocalDate orderBusinessDate,
		UUID orderId,
		UUID payoutId,
		long settledAmountKrw,
		long feeKrw,
		long vatKrw,
		UUID externalTxUuid,
		String pgProvider
	) implements PgSettlementView {
		public PgSettlementRow(
			UUID tenantId,
			LocalDate settlementDate,
			LocalDate orderBusinessDate,
			UUID orderId,
			UUID payoutId,
			long settledAmountKrw,
			long feeKrw,
			long vatKrw
		) {
			this(tenantId, settlementDate, orderBusinessDate, orderId, payoutId, settledAmountKrw, feeKrw, vatKrw, payoutId, "TOSS");
		}
	}

	public record DiscrepancyRecord(
		UUID tenantId,
		UUID orderId,
		DiscrepancyType discrepancyType,
		long expectedKrw,
		long actualKrw,
		long diffKrw
	) implements Comparable<DiscrepancyRecord> {
		@Override
		public int compareTo(DiscrepancyRecord o) {
			int t = UuidV7Generator.compareUnsigned(this.tenantId, o.tenantId);
			if (t != 0) {
				return t;
			}
			int ord = UuidV7Generator.compareUnsigned(this.orderId, o.orderId);
			if (ord != 0) {
				return ord;
			}
			int typ = this.discrepancyType.name().compareTo(o.discrepancyType.name());
			if (typ != 0) {
				return typ;
			}
			return Long.compare(this.diffKrw, o.diffKrw);
		}
	}

	public record ReconciliationResult(
		UUID tenantId,
		LocalDate businessDate,
		int orderCount,
		long platformTotalKrw,
		long ledgerTotalKrw,
		long voucherTotalKrw,
		long pgTotalKrw,
		List<DiscrepancyRecord> discrepancies
	) {
		public int discrepancyCount() {
			return discrepancies.size();
		}
	}

	public record GeneratedDataset(
		LocalDate businessDate,
		List<UUID> tenantIdsOrderedByVolumeDesc,
		List<OrderRow> orders,
		List<LedgerEntryRow> ledgerEntries,
		List<LedgerLineRow> ledgerLines,
		List<VoucherRow> vouchers,
		List<PgSettlementRow> pgSettlements
	) {
		public long totalPhysicalRows() {
			return (long) orders.size()
				+ ledgerEntries.size()
				+ ledgerLines.size()
				+ vouchers.size()
				+ pgSettlements.size();
		}
	}
}
