// ---
// title: jpa-first/domain/JpaLedgerEntryEntity
// description: '대조군 A(JPA 중심) 복식부기 원장 애그리거트 루트(@OneToMany lines 영속성 전이 + 자바 도메인 대차균형 검증)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 스키마 우선 DB가 PostgreSQL 지연 제약 트리거로 대차균형을 검증하는 것과 대조해,
//   JPA 중심 설계는 애그리거트 루트(JpaLedgerEntryEntity)가 자식 라인(JpaLedgerLineEntity)의 차변=대변 불변식을 자바에서 검증·영속화한다.
// [동작] @OneToMany(mappedBy="ledgerEntry", cascade=ALL, fetch=LAZY)로 차변/대변 2라인을 함께 저장하고 assertBalanced()로 검증한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] DB 외부 직접 SQL 삽입 시에는 자바 애그리거트 검증을 우회할 수 있다(schema-first-db 트리거와의 핵심 대조점).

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
@Table(name = "ledger_entries")
public class JpaLedgerEntryEntity implements Persistable<UUID> {

	@Id
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "business_date", nullable = false, updatable = false)
	private LocalDate businessDate;

	@Column(name = "order_id", nullable = false, updatable = false)
	private UUID orderId;

	@Column(name = "entry_type", nullable = false, length = 32, updatable = false)
	private String entryType;

	@Column(name = "net_ledger_krw", nullable = false, updatable = false)
	private long netLedgerKrw;

	@Column(name = "total_debit_krw", nullable = false, updatable = false)
	private long totalDebitKrw;

	@Column(name = "total_credit_krw", nullable = false, updatable = false)
	private long totalCreditKrw;

	@Column(name = "posted_at", nullable = false, updatable = false)
	private Instant postedAt;

	@OneToMany(mappedBy = "ledgerEntry", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
	private List<JpaLedgerLineEntity> lines = new ArrayList<>();

	@Transient
	private boolean isNew = true;

	protected JpaLedgerEntryEntity() {
	}

	public JpaLedgerEntryEntity(
		UUID id,
		UUID tenantId,
		LocalDate businessDate,
		UUID orderId,
		String entryType,
		long netLedgerKrw,
		long totalDebitKrw,
		long totalCreditKrw,
		Instant postedAt
	) {
		this.id = id;
		this.tenantId = tenantId;
		this.businessDate = businessDate;
		this.orderId = orderId;
		this.entryType = entryType;
		this.netLedgerKrw = netLedgerKrw;
		this.totalDebitKrw = totalDebitKrw;
		this.totalCreditKrw = totalCreditKrw;
		this.postedAt = postedAt;
		this.isNew = true;
	}

	public void addBalancedPair(UUID debitLineId, UUID creditLineId, long amountKrw) {
		long abs = Math.abs(amountKrw);
		this.lines.add(new JpaLedgerLineEntity(debitLineId, this, (short) 1, "DEBIT", "1080", abs));
		this.lines.add(new JpaLedgerLineEntity(creditLineId, this, (short) 2, "CREDIT", "4010", abs));
		assertBalanced();
	}

	public void assertBalanced() {
		long debits = 0L;
		long credits = 0L;
		for (JpaLedgerLineEntity line : lines) {
			if ("DEBIT".equals(line.getEntrySide())) {
				debits = Math.addExact(debits, line.getAmountKrw());
			} else {
				credits = Math.addExact(credits, line.getAmountKrw());
			}
		}
		if (debits != credits || debits != totalDebitKrw || credits != totalCreditKrw) {
			throw new IllegalStateException("Unbalanced JPA ledger entry: debit=" + debits + " credit=" + credits);
		}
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

	public long getNetLedgerKrw() {
		return netLedgerKrw;
	}

	public List<JpaLedgerLineEntity> getLines() {
		return Collections.unmodifiableList(lines);
	}
}
