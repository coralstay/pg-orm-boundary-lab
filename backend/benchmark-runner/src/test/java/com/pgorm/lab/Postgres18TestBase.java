// ---
// title: benchmark-runner/Postgres18TestBase
// description: '전 6축 0계층 통합 테스트가 공유하는 단일 PostgreSQL 18 Testcontainers 기반 클래스(wal_compression=lz4, max_parallel_workers_per_gather=0)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 여러 테스트 클래스가 각기 PostgreSQL 컨테이너를 기동하면 로컬 Docker 메모리를 낭비하고 CI 시간이 불어나므로 단일 싱글턴 PostgreSQL 18 컨테이너를 공유해야 한다.
// [동작] postgres:18-alpine 컨테이너를 V5 표준 설정(wal_compression=lz4, max_parallel_workers_per_gather=0, plan_cache_mode=force_custom_plan)으로 1회 기동하고 DynamicPropertySource로 Spring에 주입한다.
// [확인] ./gradlew :benchmark-runner:check 로 검증한다.
// [한계] 로컬 0계층 스모크(DEV_SMOKE_ONLY) 전용이며 지연·처리량 권위 수치는 1계층 Linux 호스트에서 산출한다.

package com.pgorm.lab;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

@SpringBootTest
public abstract class Postgres18TestBase {

	protected static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18-alpine")
		.withDatabaseName("pg_orm_lab")
		.withUsername("postgres")
		.withPassword("postgres")
		.withCommand(
			"postgres",
			"-c", "wal_compression=lz4",
			"-c", "max_parallel_workers_per_gather=0",
			"-c", "plan_cache_mode=force_custom_plan",
			"-c", "jit=off"
		);

	static {
		POSTGRES.start();
	}

	@DynamicPropertySource
	static void registerProps(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url",
			() -> POSTGRES.getJdbcUrl() + "&reWriteBatchedInserts=true&binaryTransfer=true&prepareThreshold=5");
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
	}
}
