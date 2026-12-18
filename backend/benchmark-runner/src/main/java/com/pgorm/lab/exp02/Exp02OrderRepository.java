// ---
// title: benchmark-runner/Exp02OrderRepository
// description: 'EXP-02 A3 Spring Data JPQL Java record DTO 스트림 조회용 delivery_orders 리포지토리'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] A3 처리군이 영속성 컨텍스트를 우회하는 표준 Spring Data JPQL record DTO 스트림을 공정하게 실행해야 한다.
// [동작] idx_orders_cov 커버링 컬럼만 조회해 OrderRow record 스트림으로 반환한다(fetchSize=2000, readOnly=true).
// [확인] Exp01AndExp02IntegrationTest에서 A3 동등성 및 실행을 검증한다.
// [한계] 읽기 전용 스트림이므로 @Transactional(readOnly=true) 내부에서 try-with-resources로 닫아야 한다.

package com.pgorm.lab.exp02;

import com.pgorm.lab.contract.SettlementFixtures.OrderRow;
import jakarta.persistence.QueryHint;
import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.Stream;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface Exp02OrderRepository extends JpaRepository<NarrowOrderEntity, UUID> {
	@QueryHints({
		@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "2000"),
		@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true")
	})
	@Query("""
		SELECT new com.pgorm.lab.contract.SettlementFixtures$OrderRow(
		    o.tenantId, o.businessDate, o.orderId, o.grossAmountKrw, o.expectedFeeKrw, o.orderStatus
		)
		FROM NarrowOrderEntity o
		WHERE o.tenantId = :tenantId AND o.businessDate = :businessDate
		ORDER BY o.orderId ASC
		""")
	Stream<OrderRow> streamCoveringDtos(@Param("tenantId") UUID tenantId, @Param("businessDate") LocalDate businessDate);
}
