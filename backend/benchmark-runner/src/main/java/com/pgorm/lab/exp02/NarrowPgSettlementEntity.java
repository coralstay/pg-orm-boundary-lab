// ---
// title: benchmark-runner/NarrowPgSettlementEntity
// description: 'pg_settlements 커버링 INCLUDE 컬럼만 매핑한 @Immutable 좁은 읽기 전용 Hibernate 7 엔티티 (EXP-02 A2)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] pg_provider·external_tx_uuid 힙 페치를 제거하고 고유 @Id(payout_id) 포함 커버링 컬럼으로 A2/A3/A4를 대칭화해야 한다.
// [동작] idx_pg_settlements_cov 커버링 8컬럼만 @Immutable 매핑한다.
// [확인] Exp01AndExp02IntegrationTest에서 검증한다.
// [한계] 읽기 전용 엔티티이다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.PgSettlementView;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "pg_settlements")
public class NarrowPgSettlementEntity implements PgSettlementView {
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

	protected NarrowPgSettlementEntity() {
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
