// ---
// title: benchmark-runner/FullLedgerEntryEntity
// description: 'ledger_entries 전체 컬럼 Hibernate 7 엔티티 (EXP-02 A0/A1 및 EXP-03 T1/T2 공용, 무복사 LedgerEntryView 구현)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] EXP-02 전체 컬럼 수화와 EXP-03 Hibernate 배치 적재에서 평면 스칼라 외래 키와 고정 INSERT SQL을 보장해야 한다.
// [동작] ledger_entries 전체 8컬럼을 매핑하고 LedgerEntryView를 구현한다.
// [확인] Exp01AndExp02IntegrationTest 및 Exp03AndExp05IntegrationTest로 검증한다.
// [한계] 좁은 커버링 읽기 전용 모델은 NarrowLedgerEntryEntity로 분리한다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.LedgerEntryView;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "ledger_entries")
public class FullLedgerEntryEntity implements LedgerEntryView {
	@Id
	@Column(name = "ledger_entry_id", nullable = false)
	private UUID ledgerEntryId;

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "business_date", nullable = false)
	private LocalDate businessDate;

	@Column(name = "order_id", nullable = false)
	private UUID orderId;

	@Column(name = "entry_type", nullable = false)
	private String entryType;

	@Column(name = "total_debit_krw", nullable = false)
	private long totalDebitKrw;

	@Column(name = "total_credit_krw", nullable = false)
	private long totalCreditKrw;

	@Column(name = "memo", nullable = false)
	private String memo;

	protected FullLedgerEntryEntity() {
	}

	public FullLedgerEntryEntity(
		UUID ledgerEntryId,
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		String entryType,
		long totalDebitKrw,
		long totalCreditKrw,
		String memo
	) {
		this.ledgerEntryId = ledgerEntryId;
		this.tenantId = tenantId;
		this.businessDate = businessDate;
		this.orderId = orderId;
		this.entryType = entryType;
		this.totalDebitKrw = totalDebitKrw;
		this.totalCreditKrw = totalCreditKrw;
		this.memo = memo;
	}

	@Override public UUID tenantId() { return tenantId; }
	@Override public LocalDate businessDate() { return businessDate; }
	@Override public UUID orderId() { return orderId; }
	@Override public UUID ledgerEntryId() { return ledgerEntryId; }
	@Override public String entryType() { return entryType; }
	@Override public long totalDebitKrw() { return totalDebitKrw; }
	@Override public long totalCreditKrw() { return totalCreditKrw; }
}
