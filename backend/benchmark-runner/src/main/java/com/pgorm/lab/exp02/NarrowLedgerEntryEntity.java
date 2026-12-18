// ---
// title: benchmark-runner/NarrowLedgerEntryEntity
// description: 'ledger_entries 커버링 INCLUDE 컬럼만 매핑한 @Immutable 좁은 읽기 전용 Hibernate 7 엔티티 (EXP-02 A2)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] memo 컬럼 힙 페치를 제거해 A2·A3·A4 전원이 idx_ledger_entries_cov Index-Only Scan으로 대칭 수렴하게 해야 한다.
// [동작] idx_ledger_entries_cov 커버링 7컬럼만 @Immutable 매핑한다.
// [확인] Exp01AndExp02IntegrationTest에서 검증한다.
// [한계] 읽기 전용 모델이며 쓰기는 FullLedgerEntryEntity가 담당한다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.LedgerEntryView;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "ledger_entries")
public class NarrowLedgerEntryEntity implements LedgerEntryView {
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

	protected NarrowLedgerEntryEntity() {
	}

	@Override public UUID tenantId() { return tenantId; }
	@Override public LocalDate businessDate() { return businessDate; }
	@Override public UUID orderId() { return orderId; }
	@Override public UUID ledgerEntryId() { return ledgerEntryId; }
	@Override public String entryType() { return entryType; }
	@Override public long totalDebitKrw() { return totalDebitKrw; }
	@Override public long totalCreditKrw() { return totalCreditKrw; }
}
