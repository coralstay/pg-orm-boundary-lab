// ---
// title: benchmark-runner/NarrowVoucherEntity
// description: 'erp_vouchers 커버링 INCLUDE 컬럼만 매핑한 @Immutable 좁은 읽기 전용 Hibernate 7 엔티티 (EXP-02 A2)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] erp_ref_code·external_tx_uuid 힙 페치를 제거하고 고유 @Id(voucher_id) 포함 커버링 컬럼으로 A2/A3/A4를 대칭화해야 한다.
// [동작] idx_vouchers_cov 커버링 6컬럼만 @Immutable 매핑한다.
// [확인] Exp01AndExp02IntegrationTest에서 검증한다.
// [한계] 읽기 전용 엔티티이다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.VoucherView;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "erp_vouchers")
public class NarrowVoucherEntity implements VoucherView {
	@Id
	@Column(name = "voucher_id", nullable = false)
	private UUID voucherId;

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "business_date", nullable = false)
	private LocalDate businessDate;

	@Column(name = "order_id", nullable = false)
	private UUID orderId;

	@Column(name = "voucher_status", nullable = false)
	private String voucherStatus;

	@Column(name = "amount_krw", nullable = false)
	private long amountKrw;

	protected NarrowVoucherEntity() {
	}

	@Override public UUID tenantId() { return tenantId; }
	@Override public LocalDate businessDate() { return businessDate; }
	@Override public UUID orderId() { return orderId; }
	@Override public UUID voucherId() { return voucherId; }
	@Override public String voucherStatus() { return voucherStatus; }
	@Override public long amountKrw() { return amountKrw; }
}
