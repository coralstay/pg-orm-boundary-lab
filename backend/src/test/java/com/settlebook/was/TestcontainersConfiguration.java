// ---
// title: settlebook-was-batch/test/TestcontainersConfiguration
// description: '실제 PostgreSQL 18 컨테이너를 @ServiceConnection으로 주입하는 통합 테스트 설정 클래스'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 인메모리 H2 대신 실제 PostgreSQL 18에서 Flyway 마이그레이션·EXPLAIN (FORMAT JSON)·Spring Batch 6.1 메타데이터를 검증해야 한다.
// [동작] postgres:18-alpine Testcontainer를 생성하고 @ServiceConnection으로 Spring DataSource에 자동 바인딩한다.
// [확인] SqlExplainOffloadContractTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 로컬 Docker 데몬이 실행 중인 환경에서만 컨테이너가 기동한다.

package com.settlebook.was;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	public PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer("postgres:18-alpine")
			.withDatabaseName("settlebook_was_batch")
			.withUsername("was_batch_admin")
			.withPassword("was_batch_test");
	}
}
