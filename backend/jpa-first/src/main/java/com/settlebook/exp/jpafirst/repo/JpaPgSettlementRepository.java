// ---
// title: jpa-first/repo/JpaPgSettlementRepository
// description: '대조군 A(JPA 중심) PG 정산 입금 Spring Data JPA 저장소'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] JPA 엔티티 컬렉션으로 영업일 PG 정산 입금을 로드해 4자 객체 그래프 대사를 수행한다.
// [동작] findByTenantIdAndBusinessDate 및 deleteByBusinessDate를 제공한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] 평면 테이블 기반이다.

package com.settlebook.exp.jpafirst.repo;

import com.settlebook.exp.jpafirst.domain.JpaPgSettlementEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JpaPgSettlementRepository extends JpaRepository<JpaPgSettlementEntity, UUID> {
	List<JpaPgSettlementEntity> findByTenantIdAndBusinessDate(UUID tenantId, LocalDate businessDate);
	void deleteByBusinessDate(LocalDate businessDate);
}
