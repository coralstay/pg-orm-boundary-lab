// ---
// title: jpa-first/domain/JpaLedgerLineEntity
// description: '대조군 A(JPA 중심) 복식부기 분개 라인 자식 엔티티(@ManyToOne FetchType.LAZY)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] JPA 애그리거트 영속성 전이(CascadeType.ALL)로 원장 헤더와 차변/대변 라인을 함께 저장하는 실무 JPA 패턴을 구현한다.
// [동작] ledger_lines 테이블에 매핑되며 @ManyToOne(fetch = LAZY)로 JpaLedgerEntryEntity를 참조한다.
// [확인] JpaFirstExperimentIntegrationTest 및 ArchUnit 규칙으로 검증한다.
// [한계] 독립 저장소 없이 부모 애그리거트(JpaLedgerEntryEntity)를 통해서만 생성된다.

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
import java.util.UUID;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "ledger_lines")
public class JpaLedgerLineEntity implements Persistable<UUID> {

	@Id
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "ledger_entry_id", nullable = false, updatable = false)
	private JpaLedgerEntryEntity ledgerEntry;

	@Column(name = "line_no", nullable = false, updatable = false)
	private short lineNo;

	@Column(name = "entry_side", nullable = false, length = 10, updatable = false)
	private String entrySide;

	@Column(name = "account_code", nullable = false, length = 32, updatable = false)
	private String accountCode;

	@Column(name = "amount_krw", nullable = false, updatable = false)
	private long amountKrw;

	@Transient
	private boolean isNew = true;

	protected JpaLedgerLineEntity() {
	}

	public JpaLedgerLineEntity(
		UUID id,
		JpaLedgerEntryEntity ledgerEntry,
		short lineNo,
		String entrySide,
		String accountCode,
		long amountKrw
	) {
		this.id = id;
		this.ledgerEntry = ledgerEntry;
		this.lineNo = lineNo;
		this.entrySide = entrySide;
		this.accountCode = accountCode;
		this.amountKrw = amountKrw;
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

	public String getEntrySide() {
		return entrySide;
	}

	public long getAmountKrw() {
		return amountKrw;
	}
}
