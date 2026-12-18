// ---
// title: jpa-first/test/JpaFirstExperimentIntegrationTest
// description: '대조군 A(JPA 중심)의 ArchUnit 순수 JPA 격리(0 jOOQ/0 원시 JDBC)와 PostgreSQL 18 Spring Batch 6.1 실행·Hibernate 계측을 검증하는 통합 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 대조군 A가 혼란 변인 없이 순수 Spring Data JPA + Hibernate 7만으로 동작하며,
//   동일 결정론적 데이터셋(200건)에 대해 정확한 4자 대사 합계·불일치 3건·Hibernate SQL 통계를 기록함을 증명해야 한다.
// [동작] ArchUnit 규칙(jOOQ·JdbcClient·JdbcTemplate 금지)과 Testcontainers PostgreSQL 18 위 Spring Batch 실행을 검증한다.
// [확인] ./gradlew :jpa-first:check로 검증한다.
// [한계] 라이브 Cloud SQL 네트워크 지연 계측은 Cloud Workflows 실실행으로 수집한다.

package com.settlebook.exp.jpafirst;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.settlebook.exp.common.BenchmarkMetrics;
import com.settlebook.exp.common.ExperimentMode;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = "experiment.auto-run-on-startup=false")
@Import(JpaFirstExperimentIntegrationTest.PgConfig.class)
class JpaFirstExperimentIntegrationTest {

	@TestConfiguration(proxyBeanMethods = false)
	static class PgConfig {
		@Bean
		@ServiceConnection
		PostgreSQLContainer postgres() {
			return new PostgreSQLContainer("postgres:18-alpine")
				.withDatabaseName("settlebook_was_batch")
				.withUsername("was_batch_admin")
				.withPassword("was_batch_test");
		}
	}

	@Autowired
	private JobOperator jobOperator;

	@Autowired
	private Job jpaFirstDailyCutoffJob;

	@Autowired
	private AtomicReference<BenchmarkMetrics.BenchmarkRunSnapshot> lastJpaSnapshotHolder;

	@Test
	void archUnitEnforcesPureJpaWithoutJooqOrRawJdbc() {
		JavaClasses classes = new ClassFileImporter()
			.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
			.importPackages("com.settlebook.exp.jpafirst");

		noClasses()
			.that().resideInAPackage("com.settlebook.exp.jpafirst..")
			.should().dependOnClassesThat().resideInAnyPackage(
				"org.jooq..",
				"org.springframework.jdbc.."
			)
			.because("Control Group A (jpa-first) must use pure Spring Data JPA + Hibernate with zero jOOQ or raw JDBC")
			.check(classes);
	}

	@Test
	void executesJpaFirstCutoffBatchAndRecordsExactParityAndHibernateTelemetry() throws Exception {
		LocalDate targetDate = LocalDate.of(2026, 12, 17);
		JobExecution exec = jobOperator.start(
			jpaFirstDailyCutoffJob,
			new JobParametersBuilder()
				.addString("businessDate", targetDate.toString())
				.addLong("ordersPerTenant", 100L)
				.addString("experimentRunId", "test-parity-run-1")
				.addLong("runEpochMs", System.currentTimeMillis())
				.toJobParameters()
		);

		assertThat(exec.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		BenchmarkMetrics.BenchmarkRunSnapshot snap = lastJpaSnapshotHolder.get();
		assertThat(snap).isNotNull();
		assertThat(snap.mode()).isEqualTo(ExperimentMode.JPA_FIRST);
		assertThat(snap.totalOrderCount()).isEqualTo(200);
		assertThat(snap.discrepancyCount()).isEqualTo(3);
		assertThat(snap.platformTotalKrw() - snap.ledgerTotalKrw()).isEqualTo(20_000L);
		assertThat(snap.platformTotalKrw() - snap.voucherTotalKrw()).isEqualTo(30_000L);
		assertThat(snap.platformTotalKrw() - snap.pgTotalKrw()).isEqualTo(1_500L);
		assertThat(snap.sqlStatementCount()).isGreaterThan(0L);
	}
}
