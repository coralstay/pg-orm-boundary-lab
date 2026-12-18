// ---
// title: schema-first-db/batch/SchemaFirstCutoffBatchConfig
// description: '대조군 B(스키마 우선 DB) 매일 03:00 KST 마감 Spring Batch 6.1 잡 및 Cloud Run Job 실행기'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 대조군 A(jpa-first)와 완전히 동일한 Spring Batch 6.1 생명주기 아래에서 대조군 B(schema-first-db)를 실행해야 한다.
// [동작] schemaFirstDailyCutoffJob을 정의하고 기동 시 autoRunOnStartup=true이면 1회 실행한다.
// [확인] SchemaFirstExperimentIntegrationTest 및 Cloud Workflows 라이브 실행으로 검증한다.
// [한계] 통제 변인 고정을 위해 단일 스레드 순차 실행을 사용한다.

package com.settlebook.exp.schemafirst.batch;

import com.settlebook.exp.common.BenchmarkMetrics;
import com.settlebook.exp.common.CutoffDateResolver;
import com.settlebook.exp.common.DeterministicDatasetSpec;
import com.settlebook.exp.schemafirst.SchemaExperimentProperties;
import com.settlebook.exp.schemafirst.engine.SchemaFirstSqlReconciliationService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
@EnableConfigurationProperties(SchemaExperimentProperties.class)
public class SchemaFirstCutoffBatchConfig {

	public static final String JOB_NAME = "schemaFirstDailyCutoffJob";

	@Bean
	public Clock systemClock() {
		return Clock.systemUTC();
	}

	@Bean
	public AtomicReference<BenchmarkMetrics.BenchmarkRunSnapshot> lastSchemaSnapshotHolder() {
		return new AtomicReference<>();
	}

	@Bean
	public Step schemaFirstReconcileStep(
		JobRepository jobRepository,
		PlatformTransactionManager transactionManager,
		SchemaFirstSqlReconciliationService service,
		AtomicReference<BenchmarkMetrics.BenchmarkRunSnapshot> lastSchemaSnapshotHolder
	) {
		return new StepBuilder("schemaFirstReconcileStep", jobRepository)
			.tasklet((contribution, chunkContext) -> {
				var params = contribution.getStepExecution().getJobExecution().getJobParameters();
				LocalDate businessDate = LocalDate.parse(params.getString("businessDate"));
				int ordersPerTenant = Math.toIntExact(params.getLong("ordersPerTenant"));
				String experimentRunId = params.getString("experimentRunId");

				DeterministicDatasetSpec.DatasetBundle bundle = DeterministicDatasetSpec.generate(businessDate, ordersPerTenant);
				long seedMs = service.seedDatasetViaJdbcBatch(bundle);
				BenchmarkMetrics.BenchmarkRunSnapshot snap = service.executeReconciliationAndRecordMetrics(
					experimentRunId, businessDate, ordersPerTenant, seedMs
				);
				lastSchemaSnapshotHolder.set(snap);
				return RepeatStatus.FINISHED;
			}, transactionManager)
			.build();
	}

	@Bean
	public Job schemaFirstDailyCutoffJob(JobRepository jobRepository, Step schemaFirstReconcileStep) {
		return new JobBuilder(JOB_NAME, jobRepository)
			.start(schemaFirstReconcileStep)
			.build();
	}

	@Bean
	public ApplicationRunner schemaFirstStartupRunner(
		SchemaExperimentProperties props,
		JobOperator jobOperator,
		Job schemaFirstDailyCutoffJob,
		Clock clock
	) {
		return args -> {
			if (!props.autoRunOnStartup()) {
				return;
			}
			LocalDate targetDate = CutoffDateResolver.resolveTargetBusinessDate(
				clock.instant(), props.zoneId(), props.cutoffHourKst(), props.businessDate()
			);
			String runId = props.runId().isBlank() ? ("cutoff-" + targetDate + "-" + clock.millis()) : props.runId();
			JobParameters params = new JobParametersBuilder()
				.addString("businessDate", targetDate.toString())
				.addLong("ordersPerTenant", (long) props.ordersPerTenant())
				.addString("experimentRunId", runId)
				.addLong("runEpochMs", clock.millis())
				.toJobParameters();
			JobExecution exec = jobOperator.start(schemaFirstDailyCutoffJob, params);
			if (exec.getStatus() != BatchStatus.COMPLETED) {
				throw new IllegalStateException("schemaFirstDailyCutoffJob failed: " + exec.getStatus());
			}
		};
	}
}
