// ---
// title: jpa-first/repo/JpaOrderRepository
// description: '대조군 A(JPA 중심) 주문 Spring Data JPA 저장소'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] JPA 영속성 컨텍스트로 영업일별 주문 엔티티 그래프를 적재·조회·삭제한다.
// [동작] findByTenantIdAndBusinessDate 및 deleteByBusinessDate 파생 쿼리를 제공한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] 평면 테이블 기반이다.

package com.settlebook.exp.jpafirst.repo;

import com.settlebook.exp.jpafirst.domain.JpaOrderEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JpaOrderRepository extends JpaRepository<JpaOrderEntity, UUID> {
	List<JpaOrderEntity> findByTenantIdAndBusinessDate(UUID tenantId, LocalDate businessDate);
	long countByBusinessDate(LocalDate businessDate);
	void deleteByBusinessDate(LocalDate businessDate);
}
