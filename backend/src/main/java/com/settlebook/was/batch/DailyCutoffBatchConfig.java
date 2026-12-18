// ---
// title: settlebook-was-batch/batch/DailyCutoffBatchConfig
// description: 'Java 25 가상 스레드 파티션 핸들러로 새벽 03:00 KST 정산 마감 Spring Batch 잡을 조립하는 설정 클래스'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 데이터베이스 스레드 대신 WAS Java 25 가상 스레드 풀에서 테넌트별 대사 파티션을 병렬 실행해
//   배치 실행 시간을 단축하고 Cloud Run Jobs 과금 초(billable seconds)를 최소화해야 한다.
// [동작] Clock 빈, tenantWorkerStep, virtual-thread TaskExecutorPartitionHandler 기반
//   partitionedCutoffMasterStep, dailyWasCutoffReconciliationJob을 조립한다.
// [확인] DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 동시성 상한은 HikariCP 풀 크기(기본 6)를 초과하지 않도록 concurrencyLimit=4로 제한한다.

package com.settlebook.was.batch;

import java.time.Clock;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.partition.PartitionHandler;
import org.springframework.batch.core.partition.support.TaskExecutorPartitionHandler;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class DailyCutoffBatchConfig {

	public static final String DAILY_CUTOFF_JOB_NAME = "dailyWasCutoffReconciliationJob";

	@Bean
	public Clock systemUtcClock() {
		return Clock.systemUTC();
	}

	@Bean
	public Step tenantWorkerStep(
		JobRepository jobRepository,
		PlatformTransactionManager transactionManager,
		TenantCutoffTasklet tasklet
	) {
		return new StepBuilder("tenantCutoffWorkerStep", jobRepository)
			.tasklet(tasklet, transactionManager)
			.build();
	}

	@Bean
	public PartitionHandler tenantPartitionHandler(Step tenantWorkerStep) {
		SimpleAsyncTaskExecutor virtualThreadExecutor = new SimpleAsyncTaskExecutor("was-cutoff-vt-");
		virtualThreadExecutor.setVirtualThreads(true);
		virtualThreadExecutor.setConcurrencyLimit(4);

		TaskExecutorPartitionHandler handler = new TaskExecutorPartitionHandler(tenantWorkerStep, virtualThreadExecutor);
		handler.setGridSize(4);
		return handler;
	}

	@Bean
	public Step partitionedCutoffMasterStep(
		JobRepository jobRepository,
		TenantCutoffPartitioner partitioner,
		PartitionHandler tenantPartitionHandler
	) {
		return new StepBuilder("partitionedCutoffMasterStep", jobRepository)
			.partitioner("tenantCutoffWorkerStep", partitioner)
			.partitionHandler(tenantPartitionHandler)
			.build();
	}

	@Bean
	public Job dailyWasCutoffReconciliationJob(
		JobRepository jobRepository,
		Step partitionedCutoffMasterStep
	) {
		return new JobBuilder(DAILY_CUTOFF_JOB_NAME, jobRepository)
			.start(partitionedCutoffMasterStep)
			.build();
	}
}
