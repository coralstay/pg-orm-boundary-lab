// ---
// title: benchmark-runner/NarrowLedgerLineEntity
// description: 'ledger_lines 커버링 INCLUDE 컬럼만 매핑한 @Immutable 좁은 읽기 전용 Hibernate 7 엔티티 (EXP-02 A2)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] A2 좁은 읽기 모델에서도 5개 테이블 전수 Index-Only Scan 대칭을 유지해야 한다.
// [동작] idx_ledger_lines_cov 커버링 8컬럼을 복합 키 LedgerLineId로 @Immutable 매핑한다.
// [확인] Exp01AndExp02IntegrationTest에서 검증한다.
// [한계] 읽기 전용 엔티티이다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.LedgerLineView;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "ledger_lines")
@IdClass(LedgerLineId.class)
public class NarrowLedgerLineEntity implements LedgerLineView {
	@Id
	@Column(name = "ledger_entry_id", nullable = false)
	private UUID ledgerEntryId;

	@Id
	@Column(name = "line_no", nullable = false)
	private int lineNo;

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "business_date", nullable = false)
	private LocalDate businessDate;

	@Column(name = "order_id", nullable = false)
	private UUID orderId;

	@Column(name = "account_code", nullable = false)
	private String accountCode;

	@Column(name = "side", nullable = false)
	private String side;

	@Column(name = "amount_krw", nullable = false)
	private long amountKrw;

	protected NarrowLedgerLineEntity() {
	}

	@Override public UUID tenantId() { return tenantId; }
	@Override public LocalDate businessDate() { return businessDate; }
	@Override public UUID orderId() { return orderId; }
	@Override public UUID ledgerEntryId() { return ledgerEntryId; }
	@Override public int lineNo() { return lineNo; }
	@Override public String accountCode() { return accountCode; }
	@Override public String side() { return side; }
	@Override public long amountKrw() { return amountKrw; }
}
