// ---
// title: jpa-first/domain/JpaVoucherEntity
// description: '대조군 A(JPA 중심) 외부 회계 전표 JPA 엔티티'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] JPA 중심 대조군에서 주문별 전송 완료(SENT) 및 미전송 전표 판정을 자바 엔티티 메서드로 캡슐화한다.
// [동작] erp_vouchers 테이블에 매핑되며 isSent() 판정과 Persistable<UUID> 직접 삽입을 제공한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] 평면 테이블 기반이다.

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
@Table(name = "erp_vouchers")
public class JpaVoucherEntity implements Persistable<UUID> {

	@Id
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "business_date", nullable = false, updatable = false)
	private LocalDate businessDate;

	@Column(name = "order_id", nullable = false, updatable = false)
	private UUID orderId;

	@Column(name = "voucher_status", nullable = false, length = 32)
	private String voucherStatus;

	@Column(name = "amount_krw", nullable = false)
	private long amountKrw;

	@Column(name = "sent_at")
	private Instant sentAt;

	@Transient
	private boolean isNew = true;

	protected JpaVoucherEntity() {
	}

	public JpaVoucherEntity(
		UUID id,
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		String voucherStatus,
		long amountKrw,
		Instant sentAt
	) {
		this.id = id;
		this.tenantId = tenantId;
		this.businessDate = businessDate;
		this.orderId = orderId;
		this.voucherStatus = voucherStatus;
		this.amountKrw = amountKrw;
		this.sentAt = sentAt;
		this.isNew = true;
	}

	public boolean isSent() {
		return "SENT".equalsIgnoreCase(voucherStatus);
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

	public UUID getOrderId() {
		return orderId;
	}

	public long getAmountKrw() {
		return amountKrw;
	}
}
