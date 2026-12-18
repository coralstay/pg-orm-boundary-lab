// ---
// title: benchmark-runner/LedgerLineId
// description: 'ledger_lines 복합 기본 키(ledger_entry_id, line_no) Hibernate 7 @IdClass 식별자'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] ledger_lines 테이블의 복합 기본 키를 Hibernate 7 엔티티(전체·좁은 읽기 모델)에서 안전하게 매핑해야 한다.
// [동작] Serializable 복합 키(ledgerEntryId, lineNo) 동등성·해시 코드를 제공한다.
// [확인] Exp01AndExp02IntegrationTest와 Exp03AndExp05IntegrationTest로 검증한다.
// [한계] 내부 영속성 매핑 전용 식별자이다.

package com.pgorm.lab.exp02;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

public class LedgerLineId implements Serializable {
	private UUID ledgerEntryId;
	private int lineNo;

	public LedgerLineId() {
	}

	public LedgerLineId(UUID ledgerEntryId, int lineNo) {
		this.ledgerEntryId = ledgerEntryId;
		this.lineNo = lineNo;
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof LedgerLineId that)) {
			return false;
		}
		return lineNo == that.lineNo && Objects.equals(ledgerEntryId, that.ledgerEntryId);
	}

	@Override
	public int hashCode() {
		return Objects.hash(ledgerEntryId, lineNo);
	}
}
