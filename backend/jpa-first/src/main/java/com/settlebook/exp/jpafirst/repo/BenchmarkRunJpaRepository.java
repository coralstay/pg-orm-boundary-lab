// ---
// title: jpa-first/repo/BenchmarkRunJpaRepository
// description: '공용 계측 테이블(public.experiment_benchmark_runs)에 jpa-first 실측 결과를 저장하는 JPA 저장소'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] jpa-first 모듈에 원시 JDBC를 일절 도입하지 않고 순수 JPA로 공용 벤치마크 테이블에 결과를 기록해야 한다.
// [동작] BenchmarkRunEntity의 저장과 조회를 제공한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] 비교 조회 REST API는 benchmark-api 모듈이 담당한다.

package com.settlebook.exp.jpafirst.repo;

import com.settlebook.exp.jpafirst.domain.BenchmarkRunEntity;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BenchmarkRunJpaRepository extends JpaRepository<BenchmarkRunEntity, UUID> {
}
