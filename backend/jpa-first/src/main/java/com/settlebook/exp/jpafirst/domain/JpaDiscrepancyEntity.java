// ---
// title: jpa-first/domain/JpaDiscrepancyEntity
// description: '대조군 A(JPA 중심) 주문별 4자 대사 불일치 상세 자식 엔티티'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] JpaReconciliationRunEntity 애그리거트 하위 컬렉션으로 주문별 불일치 원인을 영속화한다.
// [동작] reconciliation_discrepancies 테이블에 매핑되며 @ManyToOne(fetch = LAZY)로 부모 실행을 참조한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] 부모 실행(JpaReconciliationRunEntity) 수명 주기에 종속된다.

package com.settlebook.exp.jpafirst.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "reconciliation_discrepancies")
public class JpaDiscrepancyEntity implements Persistable<UUID> {

	@Id
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "run_id", nullable = false, updatable = false)
	private JpaReconciliationRunEntity run;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "business_date", nullable = false, updatable = false)
	private LocalDate businessDate;

	@Column(name = "order_id", nullable = false, updatable = false)
	private UUID orderId;

	@Column(name = "external_order_id", nullable = false, length = 128, updatable = false)
	private String externalOrderId;

	@Column(name = "discrepancy_type", nullable = false, length = 64, updatable = false)
	private String discrepancyType;

	@Column(name = "expected_krw", nullable = false, updatable = false)
	private long expectedKrw;

	@Column(name = "actual_krw", nullable = false, updatable = false)
	private long actualKrw;

	@Column(name = "diff_krw", nullable = false, updatable = false)
	private long diffKrw;

	@Column(name = "detail", nullable = false, length = 500, updatable = false)
	private String detail;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Transient
	private boolean isNew = true;

	protected JpaDiscrepancyEntity() {
	}

	public JpaDiscrepancyEntity(
		UUID id,
		JpaReconciliationRunEntity run,
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		String externalOrderId,
		String discrepancyType,
		long expectedKrw,
		long actualKrw,
		long diffKrw,
		String detail,
		Instant createdAt
	) {
		this.id = id;
		this.run = run;
		this.tenantId = tenantId;
		this.businessDate = businessDate;
		this.orderId = orderId;
		this.externalOrderId = externalOrderId;
		this.discrepancyType = discrepancyType;
		this.expectedKrw = expectedKrw;
		this.actualKrw = actualKrw;
		this.diffKrw = diffKrw;
		this.detail = detail;
		this.createdAt = createdAt;
		this.isNew = true;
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

	public String getDiscrepancyType() {
		return discrepancyType;
	}
}
