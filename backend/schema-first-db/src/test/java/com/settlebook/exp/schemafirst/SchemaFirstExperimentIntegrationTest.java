// ---
// title: schema-first-db/test/SchemaFirstExperimentIntegrationTest
// description: '대조군 B(스키마 우선 DB)의 ArchUnit 순수 SQL 격리(0 JPA/0 jOOQ)·지연 대차균형 트리거 불균형 차단·PostgreSQL 18 EXPLAIN BUFFERS 계측을 검증하는 통합 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 대조군 B가 JPA·jOOQ 없이 순수 PostgreSQL 18 스키마 기능과 원시 SQL만으로 동작하며,
//   지연 대차균형 제약 트리거가 불균형 직접 SQL 삽입을 커밋 시점에 거부하고,
//   동일 결정론적 데이터셋(200건)에서 jpa-first와 1원 오차 없는 동일한 정산 결과를 내는지 검증해야 한다.
// [동작] ArchUnit 규칙, 불균형 복식부기 COMMIT 거부 증명, Spring Batch 6.1 실행 및 EXPLAIN BUFFERS 계측을 검증한다.
// [확인] ./gradlew :schema-first-db:check로 검증한다.
// [한계] 라이브 Cloud SQL 지연 계측은 Cloud Workflows 실실행으로 수집한다.

package com.settlebook.exp.schemafirst;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.settlebook.exp.common.BenchmarkMetrics;
import com.settlebook.exp.common.DeterministicDatasetSpec;
import com.settlebook.exp.common.ExperimentMode;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = "experiment.auto-run-on-startup=false")
@Import(SchemaFirstExperimentIntegrationTest.PgConfig.class)
class SchemaFirstExperimentIntegrationTest {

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
	private Job schemaFirstDailyCutoffJob;

	@Autowired
	private AtomicReference<BenchmarkMetrics.BenchmarkRunSnapshot> lastSchemaSnapshotHolder;

	@Autowired
	private JdbcClient jdbcClient;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Test
	void archUnitEnforcesZeroJpaHibernateOrJooqInSchemaFirstModule() {
		JavaClasses classes = new ClassFileImporter()
			.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
			.importPackages("com.settlebook.exp.schemafirst");

		noClasses()
			.that().resideInAPackage("com.settlebook.exp.schemafirst..")
			.should().dependOnClassesThat().resideInAnyPackage(
				"jakarta.persistence..",
				"org.hibernate..",
				"org.springframework.data.jpa..",
				"org.jooq.."
			)
			.because("Control Group B (schema-first-db) must use pure PostgreSQL DDL + raw SQL + JdbcClient with zero JPA/jOOQ")
			.check(classes);
	}

	@Test
	void executesSchemaFirstCutoffBatchWithExactParityAndExplainBuffers() throws Exception {
		LocalDate targetDate = LocalDate.of(2026, 12, 17);
		JobExecution exec = jobOperator.start(
			schemaFirstDailyCutoffJob,
			new JobParametersBuilder()
				.addString("businessDate", targetDate.toString())
				.addLong("ordersPerTenant", 100L)
				.addString("experimentRunId", "test-parity-run-1")
				.addLong("runEpochMs", System.currentTimeMillis())
				.toJobParameters()
		);

		assertThat(exec.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		BenchmarkMetrics.BenchmarkRunSnapshot snap = lastSchemaSnapshotHolder.get();
		assertThat(snap).isNotNull();
		assertThat(snap.mode()).isEqualTo(ExperimentMode.SCHEMA_FIRST_DB);
		assertThat(snap.totalOrderCount()).isEqualTo(200);
		assertThat(snap.discrepancyCount()).isEqualTo(3);
		assertThat(snap.platformTotalKrw() - snap.ledgerTotalKrw()).isEqualTo(20_000L);
		assertThat(snap.platformTotalKrw() - snap.voucherTotalKrw()).isEqualTo(30_000L);
		assertThat(snap.platformTotalKrw() - snap.pgTotalKrw()).isEqualTo(1_500L);
		assertThat(snap.sqlStatementCount()).isLessThanOrEqualTo(12L);
		assertThat(snap.dbSharedBufferHits() + snap.dbSharedBufferReads()).isGreaterThan(0L);
	}

	@Test
	void postgresqlDeferredBalanceTriggerRejectsUnbalancedDirectSqlAtCommit() {
		TransactionTemplate tx = new TransactionTemplate(transactionManager);
		UUID tenantId = DeterministicDatasetSpec.TENANT_MATCHED_ID;
		LocalDate bizDate = LocalDate.of(2026, 12, 17);
		Instant now = Instant.now();

		// Ensure tenant exists before testing trigger
		tx.executeWithoutResult(status -> jdbcClient.sql("""
			INSERT INTO exp_schema_first.tenants (id, code, tenant_name, status, created_at)
			VALUES (:id, 'CHICKEN_KING', 'Test', 'ACTIVE', :now)
			ON CONFLICT (code) DO NOTHING
			""")
			.param("id", tenantId)
			.param("now", Timestamp.from(now))
			.update());

		assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
			UUID badEntryId = UUID.randomUUID();
			jdbcClient.sql("""
				INSERT INTO exp_schema_first.ledger_entries
				(id, tenant_id, business_date, order_id, entry_type, net_ledger_krw, total_debit_krw, total_credit_krw, posted_at)
				VALUES (:id, :tid, :d, :oid, 'ORIGINAL', 10000, 10000, 10000, :now)
				""")
				.param("id", badEntryId)
				.param("tid", tenantId)
				.param("d", Date.valueOf(bizDate))
				.param("oid", UUID.randomUUID())
				.param("now", Timestamp.from(now))
				.update();
			// Intentionally insert unbalanced lines (DEBIT 10000 vs CREDIT 9000) -> must fail at COMMIT!
			jdbcClient.sql("""
				INSERT INTO exp_schema_first.ledger_lines
				(id, business_date, ledger_entry_id, line_no, entry_side, account_code, amount_krw)
				VALUES (:id, :d, :eid, 1, 'DEBIT', '1080', 10000)
				""")
				.param("id", UUID.randomUUID())
				.param("d", Date.valueOf(bizDate))
				.param("eid", badEntryId)
				.update();
			jdbcClient.sql("""
				INSERT INTO exp_schema_first.ledger_lines
				(id, business_date, ledger_entry_id, line_no, entry_side, account_code, amount_krw)
				VALUES (:id, :d, :eid, 2, 'CREDIT', '4010', 9000)
				""")
				.param("id", UUID.randomUUID())
				.param("d", Date.valueOf(bizDate))
				.param("eid", badEntryId)
				.update();
		})).isInstanceOf(TransactionSystemException.class)
			.hasStackTraceContaining("Unbalanced double-entry ledger");
	}
}
