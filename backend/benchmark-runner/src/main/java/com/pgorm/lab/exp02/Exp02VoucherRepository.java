// ---
// title: benchmark-runner/Exp02VoucherRepository
// description: 'EXP-02 A3 Spring Data JPQL Java record DTO 스트림 조회용 erp_vouchers 리포지토리'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] A3에서 erp_vouchers를 고유 voucher_id 포함 커버링 컬럼으로 A2/A4와 대칭 조회해야 한다.
// [동작] idx_vouchers_cov 커버링 6컬럼을 VoucherRow record 스트림으로 반환한다.
// [확인] Exp01AndExp02IntegrationTest에서 검증한다.
// [한계] 읽기 전용 트랜잭션 내에서 스트림을 닫아야 한다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.VoucherRow;
import jakarta.persistence.QueryHint;
import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.Stream;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface Exp02VoucherRepository extends JpaRepository<NarrowVoucherEntity, UUID> {
	@QueryHints({
		@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "2000"),
		@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true")
	})
	@Query("""
		SELECT new com.pgorm.lab.contract.SettlementFixtures$VoucherRow(
		    v.tenantId, v.businessDate, v.orderId, v.voucherId, v.voucherStatus, v.amountKrw
		)
		FROM NarrowVoucherEntity v
		WHERE v.tenantId = :tenantId AND v.businessDate = :businessDate
		ORDER BY v.orderId ASC, v.voucherId ASC
		""")
	Stream<VoucherRow> streamCoveringDtos(@Param("tenantId") UUID tenantId, @Param("businessDate") LocalDate businessDate);
}
