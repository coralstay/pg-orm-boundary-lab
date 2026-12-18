// ---
// title: jpa-first/domain/JpaReconciliationRunEntity
// description: '대조군 A(JPA 중심) 대사 실행 결과 및 자식 불일치 컬렉션(@OneToMany orphanRemoval) 애그리거트 루트 엔티티'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] JPA 더티 체킹과 orphanRemoval 컬렉션 동기화로 동일 영업일 재실행 시 기존 대사 결과와 불일치 목록을 객체지향 방식으로 갱신한다.
// [동작] reconciliation_runs에 매핑되며 updateOutcome()으로 합계·불일치 자식 컬렉션을 원자 교체한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] 대규모 불일치(수만 건) 발생 시 orphanRemoval 단건 DELETE 비용이 커지는 점이 schema-first-db와의 핵심 대조 특성이다.

package com.settlebook.exp.jpafirst.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "reconciliation_runs")
public class JpaReconciliationRunEntity implements Persistable<UUID> {

	@Id
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "business_date", nullable = false, updatable = false)
	private LocalDate businessDate;

	@Column(name = "status", nullable = false, length = 32)
	private String status;

	@Column(name = "order_count", nullable = false)
	private int orderCount;

	@Column(name = "platform_total_krw", nullable = false)
	private long platformTotalKrw;

	@Column(name = "ledger_total_krw", nullable = false)
	private long ledgerTotalKrw;

	@Column(name = "voucher_total_krw", nullable = false)
	private long voucherTotalKrw;

	@Column(name = "pg_total_krw", nullable = false)
	private long pgTotalKrw;

	@Column(name = "discrepancy_krw", nullable = false)
	private long discrepancyKrw;

	@Column(name = "discrepancy_count", nullable = false)
	private int discrepancyCount;

	@Column(name = "executed_at", nullable = false)
	private Instant executedAt;

	@OneToMany(mappedBy = "run", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
	private List<JpaDiscrepancyEntity> discrepancies = new ArrayList<>();

	@Transient
	private boolean isNew = true;

	protected JpaReconciliationRunEntity() {
	}

	public JpaReconciliationRunEntity(UUID id, UUID tenantId, LocalDate businessDate) {
		this.id = id;
		this.tenantId = tenantId;
		this.businessDate = businessDate;
		this.status = "MATCHED";
		this.executedAt = Instant.now();
		this.isNew = true;
	}

	public void updateOutcome(
		String status,
		int orderCount,
		long platformTotalKrw,
		long ledgerTotalKrw,
		long voucherTotalKrw,
		long pgTotalKrw,
		long discrepancyKrw,
		Instant executedAt,
		List<JpaDiscrepancyEntity> newDiscrepancies
	) {
		this.status = status;
		this.orderCount = orderCount;
		this.platformTotalKrw = platformTotalKrw;
		this.ledgerTotalKrw = ledgerTotalKrw;
		this.voucherTotalKrw = voucherTotalKrw;
		this.pgTotalKrw = pgTotalKrw;
		this.discrepancyKrw = discrepancyKrw;
		this.discrepancyCount = newDiscrepancies.size();
		this.executedAt = executedAt;
		this.discrepancies.clear();
		this.discrepancies.addAll(newDiscrepancies);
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

	public String getStatus() {
		return status;
	}

	public int getOrderCount() {
		return orderCount;
	}

	public int getDiscrepancyCount() {
		return discrepancyCount;
	}

	public List<JpaDiscrepancyEntity> getDiscrepancies() {
		return Collections.unmodifiableList(discrepancies);
	}
}
