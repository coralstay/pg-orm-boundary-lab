// ---
// title: benchmark-runner/NarrowOrderEntity
// description: 'delivery_orders 커버링 INCLUDE 컬럼만 매핑한 @Immutable 좁은 읽기 전용 Hibernate 7 엔티티 (EXP-02 A2)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 전체 컬럼 엔티티(A1)의 힙 페치 비용과 커버링 Index-Only Scan 엔티티(A2)의 차이를 순수 분리 계측해야 한다.
// [동작] idx_orders_cov 커버링 컬럼(tenant_id, business_date, order_id, gross_amount_krw, expected_fee_krw, order_status)만 @Immutable 매핑한다.
// [확인] Exp01AndExp02IntegrationTest에서 A2 실행 및 동등성을 검증한다.
// [한계] 쓰기 작업에는 사용하지 않으며 읽기 전용 세션에서만 조회한다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.OrderView;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "delivery_orders")
public class NarrowOrderEntity implements OrderView {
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

	protected NarrowOrderEntity() {
	}

	@Override public UUID tenantId() { return tenantId; }
	@Override public LocalDate businessDate() { return businessDate; }
	@Override public UUID orderId() { return orderId; }
	@Override public long grossAmountKrw() { return grossAmountKrw; }
	@Override public long expectedFeeKrw() { return expectedFeeKrw; }
	@Override public String orderStatus() { return orderStatus; }
}
