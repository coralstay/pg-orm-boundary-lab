// ---
// title: benchmark-runner/Exp02LedgerLineRepository
// description: 'EXP-02 A3 Spring Data JPQL Java record DTO 스트림 조회용 ledger_lines 리포지토리'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] A3에서 ledger_lines를 커버링 컬럼 기반 무상태 record DTO 스트림으로 조회해야 한다.
// [동작] idx_ledger_lines_cov 커버링 8컬럼만 LedgerLineRow 스트림으로 반환한다.
// [확인] Exp01AndExp02IntegrationTest에서 검증한다.
// [한계] 읽기 전용 트랜잭션 내에서 스트림을 닫아야 한다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.LedgerLineRow;
import jakarta.persistence.QueryHint;
import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.Stream;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface Exp02LedgerLineRepository extends JpaRepository<NarrowLedgerLineEntity, LedgerLineId> {
	@QueryHints({
		@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "2000"),
		@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true")
	})
	@Query("""
		SELECT new com.pgorm.lab.contract.SettlementFixtures$LedgerLineRow(
		    l.tenantId, l.businessDate, l.orderId, l.ledgerEntryId, l.lineNo, l.accountCode, l.side, l.amountKrw
		)
		FROM NarrowLedgerLineEntity l
		WHERE l.tenantId = :tenantId AND l.businessDate = :businessDate
		ORDER BY l.orderId ASC, l.ledgerEntryId ASC, l.lineNo ASC
		""")
	Stream<LedgerLineRow> streamCoveringDtos(@Param("tenantId") UUID tenantId, @Param("businessDate") LocalDate businessDate);
}
