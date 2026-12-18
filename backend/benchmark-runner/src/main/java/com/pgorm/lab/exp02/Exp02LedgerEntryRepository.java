// ---
// title: benchmark-runner/Exp02LedgerEntryRepository
// description: 'EXP-02 A3 Spring Data JPQL Java record DTO 스트림 조회용 ledger_entries 리포지토리'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] A3에서 ledger_entries를 커버링 컬럼 기반 무상태 record DTO 스트림으로 조회해야 한다.
// [동작] idx_ledger_entries_cov 커버링 7컬럼만 LedgerEntryRow 스트림으로 반환한다.
// [확인] Exp01AndExp02IntegrationTest에서 검증한다.
// [한계] 읽기 전용 트랜잭션 내에서 스트림을 소비하고 닫아야 한다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.LedgerEntryRow;
import jakarta.persistence.QueryHint;
import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.Stream;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface Exp02LedgerEntryRepository extends JpaRepository<NarrowLedgerEntryEntity, UUID> {
	@QueryHints({
		@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "2000"),
		@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true")
	})
	@Query("""
		SELECT new com.pgorm.lab.contract.SettlementFixtures$LedgerEntryRow(
		    e.tenantId, e.businessDate, e.orderId, e.ledgerEntryId, e.entryType, e.totalDebitKrw, e.totalCreditKrw
		)
		FROM NarrowLedgerEntryEntity e
		WHERE e.tenantId = :tenantId AND e.businessDate = :businessDate
		ORDER BY e.orderId ASC, e.ledgerEntryId ASC
		""")
	Stream<LedgerEntryRow> streamCoveringDtos(@Param("tenantId") UUID tenantId, @Param("businessDate") LocalDate businessDate);
}
