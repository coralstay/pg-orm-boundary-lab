// ---
// title: benchmark-runner/FullVoucherEntity
// description: 'erp_vouchers 전체 컬럼 Hibernate 7 엔티티 (EXP-02 A0/A1 및 EXP-03 T1/T2 공용, 무복사 VoucherView 구현)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] erp_vouchers 전체 컬럼 조회(힙 페치 발생)와 좁은 커버링 엔티티(Index-Only Scan) 차이를 정량화해야 한다.
// [동작] erp_vouchers 전체 8컬럼을 매핑하고 VoucherView를 구현한다.
// [확인] Exp01AndExp02IntegrationTest 및 Exp03AndExp05IntegrationTest로 검증한다.
// [한계] 좁은 커버링 모델은 NarrowVoucherEntity로 분리한다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.VoucherView;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "erp_vouchers")
public class FullVoucherEntity implements VoucherView {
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

	@Column(name = "external_tx_uuid", nullable = false)
	private UUID externalTxUuid;

	@Column(name = "erp_ref_code", nullable = false)
	private String erpRefCode;

	protected FullVoucherEntity() {
	}

	public FullVoucherEntity(
		UUID voucherId,
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		String voucherStatus,
		long amountKrw,
		UUID externalTxUuid,
		String erpRefCode
	) {
		this.voucherId = voucherId;
		this.tenantId = tenantId;
		this.businessDate = businessDate;
		this.orderId = orderId;
		this.voucherStatus = voucherStatus;
		this.amountKrw = amountKrw;
		this.externalTxUuid = externalTxUuid;
		this.erpRefCode = erpRefCode;
	}

	@Override public UUID tenantId() { return tenantId; }
	@Override public LocalDate businessDate() { return businessDate; }
	@Override public UUID orderId() { return orderId; }
	@Override public UUID voucherId() { return voucherId; }
	@Override public String voucherStatus() { return voucherStatus; }
	@Override public long amountKrw() { return amountKrw; }
}
