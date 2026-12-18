// ---
// title: settlebook-was-batch/batch/DailyCutoffJobTriggerService
// description: '03:00 KST 영업일 산출 후 Spring Batch dailyWasCutoffReconciliationJob을 실행하고 결과 요약을 반환하는 서비스'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] Cloud Run Job 배치 모드(BatchCliRunner)와 REST 수동 재실행 엔드포인트가
//   동일한 03:00 KST 영업일 해석·Spring Batch 실행·결과 집계 로직을 공유해야 한다.
// [동작] CutoffDateResolver로 대상 영업일을 계산하고 JobOperator.start()로 파티션 배치를 실행한다.
// [확인] DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 동일 영업일 수동 재실행 시 Spring Batch 고유 실행 ID를 위해 runEpochMs 파라미터를 함께 부여한다.

package com.settlebook.was.batch;

import com.settlebook.was.kernel.CutoffDateResolver;
import com.settlebook.was.sql.DemoDatasetSeeder;
import java.time.Clock;
import java.time.LocalDate;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.stereotype.Service;

@Service
public class DailyCutoffJobTriggerService {

	public record BatchRunSummary(
		long jobExecutionId,
		String jobName,
		LocalDate businessDate,
		String cutoffVersion,
		String batchStatus,
		int partitionCount
	) {
	}

	private final JobOperator jobOperator;
	private final Job dailyWasCutoffReconciliationJob;
	private final BatchRuntimeProperties properties;
	private final DemoDatasetSeeder demoDatasetSeeder;
	private final Clock clock;

	public DailyCutoffJobTriggerService(
		JobOperator jobOperator,
		Job dailyWasCutoffReconciliationJob,
		BatchRuntimeProperties properties,
		DemoDatasetSeeder demoDatasetSeeder,
		Clock clock
	) {
		this.jobOperator = jobOperator;
		this.dailyWasCutoffReconciliationJob = dailyWasCutoffReconciliationJob;
		this.properties = properties;
		this.demoDatasetSeeder = demoDatasetSeeder;
		this.clock = clock;
	}

	public BatchRunSummary triggerCutoff(String explicitBusinessDate, String strategyOverride) {
		String rawDate = (explicitBusinessDate != null && !explicitBusinessDate.isBlank())
			? explicitBusinessDate
			: properties.businessDate();
		LocalDate targetDate = CutoffDateResolver.resolveTargetBusinessDate(
			clock.instant(),
			properties.zoneId(),
			properties.cutoffHourKst(),
			rawDate
		);
		String cutoffVersion = CutoffDateResolver.cutoffVersionTag(properties.cutoffHourKst());

		if (properties.seedDemoOnStartup()) {
			demoDatasetSeeder.seedForBusinessDate(targetDate);
		}

		JobParameters params = new JobParametersBuilder()
			.addString(TenantCutoffTasklet.PARAM_BUSINESS_DATE, targetDate.toString())
			.addString(TenantCutoffTasklet.PARAM_CUTOFF_VERSION, cutoffVersion)
			.addString(TenantCutoffTasklet.PARAM_STRATEGY, strategyOverride == null ? "" : strategyOverride.trim())
			.addLong("runEpochMs", clock.millis())
			.toJobParameters();

		try {
			JobExecution execution = jobOperator.start(dailyWasCutoffReconciliationJob, params);
			int workerSteps = (int) execution.getStepExecutions().stream()
				.filter(s -> s.getStepName().startsWith("tenantCutoffWorkerStep"))
				.count();
			if (execution.getStatus() != BatchStatus.COMPLETED) {
				throw new IllegalStateException("Batch job did not complete cleanly: status=" + execution.getStatus());
			}
			return new BatchRunSummary(
				execution.getId(),
				dailyWasCutoffReconciliationJob.getName(),
				targetDate,
				cutoffVersion,
				execution.getStatus().name(),
				workerSteps
			);
		} catch (RuntimeException ex) {
			throw ex;
		} catch (Exception ex) {
			throw new IllegalStateException("Failed to launch daily WAS cutoff reconciliation job", ex);
		}
	}
}
