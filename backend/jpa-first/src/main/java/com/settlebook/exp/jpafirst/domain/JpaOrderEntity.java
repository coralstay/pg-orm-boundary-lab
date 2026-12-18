// ---
// title: jpa-first/domain/JpaOrderEntity
// description: '대조군 A(JPA 중심) 배달 주문 JPA 엔티티(취소 상태 유효 순결제액 도메인 메서드 캡슐화)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] JPA 중심 설계에서는 주문 상태별 유효 순결제액 규칙을 SQL CASE 대신 엔티티 도메인 메서드로 표현한다.
// [동작] delivery_orders 테이블에 매핑되며 effectiveNetPaymentKrw() 메서드로 CANCELLED 시 0원 규칙을 캡슐화한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] 월별 파티셔닝 없이 평면 테이블로 운영된다.

package com.settlebook.exp.jpafirst.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "delivery_orders")
public class JpaOrderEntity implements Persistable<UUID> {

	@Id
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "business_date", nullable = false, updatable = false)
	private LocalDate businessDate;

	@Column(name = "external_order_id", nullable = false, length = 128, updatable = false)
	private String externalOrderId;

	@Column(name = "platform_code", nullable = false, length = 32, updatable = false)
	private String platformCode;

	@Column(name = "order_status", nullable = false, length = 32)
	private String orderStatus;

	@Column(name = "net_payment_krw", nullable = false)
	private long netPaymentKrw;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Transient
	private boolean isNew = true;

	protected JpaOrderEntity() {
	}

	public JpaOrderEntity(
		UUID id,
		UUID tenantId,
		LocalDate businessDate,
		String externalOrderId,
		String platformCode,
		String orderStatus,
		long netPaymentKrw,
		Instant createdAt
	) {
		this.id = id;
		this.tenantId = tenantId;
		this.businessDate = businessDate;
		this.externalOrderId = externalOrderId;
		this.platformCode = platformCode;
		this.orderStatus = orderStatus;
		this.netPaymentKrw = netPaymentKrw;
		this.createdAt = createdAt;
		this.isNew = true;
	}

	public long effectiveNetPaymentKrw() {
		return "CANCELLED".equalsIgnoreCase(orderStatus) ? 0L : netPaymentKrw;
	}

	@Override
	public UUID getId() {
		return id;
	}

	@Override
	public boolean isNew() {
		return isNew;
	}

	@PostLoad
	@PostPersist
	void markNotNew() {
		this.isNew = false;
	}

	public UUID getTenantId() {
		return tenantId;
	}

	public LocalDate getBusinessDate() {
		return businessDate;
	}

	public String getExternalOrderId() {
		return externalOrderId;
	}

	public String getOrderStatus() {
		return orderStatus;
	}

	public long getNetPaymentKrw() {
		return netPaymentKrw;
	}
}
