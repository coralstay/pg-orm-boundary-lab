// ---
// title: benchmark-runner/FullPgSettlementEntity
// description: 'pg_settlements 전체 컬럼 Hibernate 7 엔티티 (EXP-02 A0/A1 및 EXP-03 T1/T2 공용, 무복사 PgSettlementView 구현)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] pg_settlements 전체 컬럼 조회와 좁은 커버링 엔티티 및 배치 적재 처리군을 동일 스키마 위에서 공정 비교해야 한다.
// [동작] pg_settlements 전체 10컬럼을 매핑하고 PgSettlementView를 구현한다.
// [확인] Exp01AndExp02IntegrationTest 및 Exp03AndExp05IntegrationTest로 검증한다.
// [한계] 좁은 커버링 모델은 NarrowPgSettlementEntity로 분리한다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.PgSettlementView;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "pg_settlements")
public class FullPgSettlementEntity implements PgSettlementView {
	@Id
	@Column(name = "payout_id", nullable = false)
	private UUID payoutId;

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "settlement_date", nullable = false)
	private LocalDate settlementDate;

	@Column(name = "order_business_date", nullable = false)
	private LocalDate orderBusinessDate;

	@Column(name = "order_id", nullable = false)
	private UUID orderId;

	@Column(name = "settled_amount_krw", nullable = false)
	private long settledAmountKrw;

	@Column(name = "fee_krw", nullable = false)
	private long feeKrw;

	@Column(name = "vat_krw", nullable = false)
	private long vatKrw;

	@Column(name = "external_tx_uuid", nullable = false)
	private UUID externalTxUuid;

	@Column(name = "pg_provider", nullable = false)
	private String pgProvider;

	protected FullPgSettlementEntity() {
	}

	public FullPgSettlementEntity(
		UUID payoutId,
		UUID tenantId,
		LocalDate settlementDate,
		LocalDate orderBusinessDate,
		UUID orderId,
		long settledAmountKrw,
		long feeKrw,
		long vatKrw,
		UUID externalTxUuid,
		String pgProvider
	) {
		this.payoutId = payoutId;
		this.tenantId = tenantId;
		this.settlementDate = settlementDate;
		this.orderBusinessDate = orderBusinessDate;
		this.orderId = orderId;
		this.settledAmountKrw = settledAmountKrw;
		this.feeKrw = feeKrw;
		this.vatKrw = vatKrw;
		this.externalTxUuid = externalTxUuid;
		this.pgProvider = pgProvider;
	}

	@Override public UUID tenantId() { return tenantId; }
	@Override public LocalDate settlementDate() { return settlementDate; }
	@Override public LocalDate orderBusinessDate() { return orderBusinessDate; }
	@Override public UUID orderId() { return orderId; }
	@Override public UUID payoutId() { return payoutId; }
	@Override public long settledAmountKrw() { return settledAmountKrw; }
	@Override public long feeKrw() { return feeKrw; }
	@Override public long vatKrw() { return vatKrw; }
}
