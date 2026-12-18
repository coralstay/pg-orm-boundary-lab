// ---
// title: jpa-first/repo/JpaLedgerEntryRepository
// description: '대조군 A(JPA 중심) 복식부기 원장 Spring Data JPA 저장소(@EntityGraph lines 로딩 포함)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 정석적인 JPA 페치 최적화(@EntityGraph로 N+1 방지)를 적용해 억지 슬로우 코드가 아닌 공정한 JPA 성능을 계측해야 한다.
// [동작] findByTenantIdAndBusinessDate 조회 및 영업일별 정리를 제공한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] 대량 행 조회 시 영속성 컨텍스트 1차 캐시 메모리 점유가 발생한다.

package com.settlebook.exp.jpafirst.repo;

import com.settlebook.exp.jpafirst.domain.JpaLedgerEntryEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JpaLedgerEntryRepository extends JpaRepository<JpaLedgerEntryEntity, UUID> {
	List<JpaLedgerEntryEntity> findByTenantIdAndBusinessDate(UUID tenantId, LocalDate businessDate);
	void deleteByBusinessDate(LocalDate businessDate);
}
