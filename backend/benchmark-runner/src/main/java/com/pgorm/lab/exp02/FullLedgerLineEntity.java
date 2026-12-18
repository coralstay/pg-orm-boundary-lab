// ---
// title: benchmark-runner/FullLedgerLineEntity
// description: 'ledger_lines 전체 컬럼 Hibernate 7 엔티티 (복합 PK LedgerLineId, 무복사 LedgerLineView 구현)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 복식부기 라인 테이블의 평면 스칼라 외래 키 매핑으로 EXP-02와 EXP-03의 Hibernate 7 처리군을 공정 구성해야 한다.
// [동작] ledger_lines 전체 8컬럼을 복합 기본 키로 매핑하고 LedgerLineView를 구현한다.
// [확인] Exp01AndExp02IntegrationTest 및 Exp03AndExp05IntegrationTest로 검증한다.
// [한계] 좁은 읽기 모델은 NarrowLedgerLineEntity와 동일 컬럼(전수 커버)으로 유지한다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.LedgerLineView;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "ledger_lines")
@IdClass(LedgerLineId.class)
public class FullLedgerLineEntity implements LedgerLineView {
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

	protected FullLedgerLineEntity() {
	}

	public FullLedgerLineEntity(
		UUID ledgerEntryId,
		int lineNo,
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		String accountCode,
		String side,
		long amountKrw
	) {
		this.ledgerEntryId = ledgerEntryId;
		this.lineNo = lineNo;
		this.tenantId = tenantId;
		this.businessDate = businessDate;
		this.orderId = orderId;
		this.accountCode = accountCode;
		this.side = side;
		this.amountKrw = amountKrw;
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
