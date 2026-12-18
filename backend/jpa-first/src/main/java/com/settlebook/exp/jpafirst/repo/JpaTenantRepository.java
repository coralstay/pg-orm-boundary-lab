// ---
// title: jpa-first/repo/JpaTenantRepository
// description: '대조군 A(JPA 중심) 테넌트 Spring Data JPA 저장소'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 원시 SQL 없이 Spring Data JPA만으로 활성 테넌트 목록 조회 및 영속화를 수행한다.
// [동작] findByStatusOrderByCodeAsc 파생 쿼리를 제공한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] exp_jpa_first 스키마 전용이다.

package com.settlebook.exp.jpafirst.repo;

import com.settlebook.exp.jpafirst.domain.JpaTenantEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JpaTenantRepository extends JpaRepository<JpaTenantEntity, UUID> {
	List<JpaTenantEntity> findByStatusOrderByCodeAsc(String status);
}
