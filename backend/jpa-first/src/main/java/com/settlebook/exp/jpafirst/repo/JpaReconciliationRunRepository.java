// ---
// title: jpa-first/repo/JpaReconciliationRunRepository
// description: '대조군 A(JPA 중심) 대사 실행 결과 애그리거트 Spring Data JPA 저장소'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 동일 영업일 재실행 시 기존 JpaReconciliationRunEntity를 조회해 더티 체킹과 orphanRemoval로 갱신한다.
// [동작] findByTenantIdAndBusinessDate 파생 쿼리를 제공한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] 대규모 불일치 컬렉션 교체 시 엔티티 단위 SQL이 발생한다.

package com.settlebook.exp.jpafirst.repo;

import com.settlebook.exp.jpafirst.domain.JpaReconciliationRunEntity;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JpaReconciliationRunRepository extends JpaRepository<JpaReconciliationRunEntity, UUID> {
	Optional<JpaReconciliationRunEntity> findByTenantIdAndBusinessDate(UUID tenantId, LocalDate businessDate);
}
