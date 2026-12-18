// ---
// title: jpa-first/domain/JpaPgSettlementEntity
// description: '대조군 A(JPA 중심) 결제 대행사(PG) 정산 입금 JPA 엔티티'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 4자 정산 대사의 네 번째 당사자인 PG 입금 내역을 JPA 엔티티 컬렉션으로 적재·조회해야 한다.
// [동작] pg_settlements 테이블에 매핑되며 Persistable<UUID>로 불필요한 SELECT 없는 삽입을 수행한다.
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
@Table(name = "pg_settlements")
public class JpaPgSettlementEntity implements Persistable<UUID> {

	@Id
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "business_date", nullable = false, updatable = false)
	private LocalDate businessDate;

	@Column(name = "order_id", nullable = false, updatable = false)
	private UUID orderId;

	@Column(name = "pg_provider", nullable = false, length = 64, updatable = false)
	private String pgProvider;

	@Column(name = "payout_krw", nullable = false)
	private long payoutKrw;

	@Column(name = "settled_at", nullable = false, updatable = false)
	private Instant settledAt;

	@Transient
	private boolean isNew = true;

	protected JpaPgSettlementEntity() {
	}

	public JpaPgSettlementEntity(
		UUID id,
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		String pgProvider,
		long payoutKrw,
		Instant settledAt
	) {
		this.id = id;
		this.tenantId = tenantId;
		this.businessDate = businessDate;
		this.orderId = orderId;
		this.pgProvider = pgProvider;
		this.payoutKrw = payoutKrw;
		this.settledAt = settledAt;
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

	public UUID getOrderId() {
		return orderId;
	}

	public long getPayoutKrw() {
		return payoutKrw;
	}
}
