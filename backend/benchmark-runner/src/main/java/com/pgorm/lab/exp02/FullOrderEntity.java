// ---
// title: benchmark-runner/FullOrderEntity
// description: 'delivery_orders 전체 컬럼 Hibernate 7 엔티티 (EXP-02 A0/A1 및 EXP-03 T1/T2 공용, 무복사 OrderView 구현)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] EXP-02 A1(전체 컬럼 엔티티 수화)과 EXP-03 T1/T2(평면 스칼라 UUID 배치 적재)가 공정한 Hibernate 7 표준 설정(@DynamicInsert(false))을 사용해야 한다.
// [동작] delivery_orders 전체 8컬럼을 매핑하고 OrderView를 구현해 ReconciliationCore에 무복사로 전달한다.
// [확인] Exp01AndExp02IntegrationTest 및 Exp03AndExp05IntegrationTest로 검증한다.
// [한계] 좁은 커버링 읽기 전용 모델은 NarrowOrderEntity로 분리한다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.OrderView;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "delivery_orders")
public class FullOrderEntity implements OrderView {
	@Id
	@Column(name = "order_id", nullable = false)
	private UUID orderId;

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "business_date", nullable = false)
	private LocalDate businessDate;

	@Column(name = "gross_amount_krw", nullable = false)
	private long grossAmountKrw;

	@Column(name = "expected_fee_krw", nullable = false)
	private long expectedFeeKrw;

	@Column(name = "order_status", nullable = false)
	private String orderStatus;

	@Column(name = "external_tx_uuid", nullable = false)
	private UUID externalTxUuid;

	@Column(name = "payload_json", nullable = false)
	private String payloadJson;

	protected FullOrderEntity() {
	}

	public FullOrderEntity(
		UUID orderId,
		UUID tenantId,
		LocalDate businessDate,
		long grossAmountKrw,
		long expectedFeeKrw,
		String orderStatus,
		UUID externalTxUuid,
		String payloadJson
	) {
		this.orderId = orderId;
		this.tenantId = tenantId;
		this.businessDate = businessDate;
		this.grossAmountKrw = grossAmountKrw;
		this.expectedFeeKrw = expectedFeeKrw;
		this.orderStatus = orderStatus;
		this.externalTxUuid = externalTxUuid;
		this.payloadJson = payloadJson;
	}

	@Override public UUID tenantId() { return tenantId; }
	@Override public LocalDate businessDate() { return businessDate; }
	@Override public UUID orderId() { return orderId; }
	@Override public long grossAmountKrw() { return grossAmountKrw; }
	@Override public long expectedFeeKrw() { return expectedFeeKrw; }
	@Override public String orderStatus() { return orderStatus; }
}
