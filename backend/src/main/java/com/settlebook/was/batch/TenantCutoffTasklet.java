// ---
// title: settlebook-was-batch/batch/TenantCutoffTasklet
// description: 'Spring Batch 워커 파티션 안에서 단일 테넌트의 WAS 4자 대사·결과 적재를 실행하는 Tasklet'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 각 파티션 워커가 JobParameters(businessDate, cutoffVersion, strategy)와 파티션 ExecutionContext(tenantId)를 읽어
//   WAS 4자 대사를 독립 실행하고 StepExecution 지표(처리 주문 수·불일치 건수)를 Spring Batch 메타데이터에 기록해야 한다.
// [동작] WasMultiPartyReconciliationService.reconcileTenant()를 호출하고 StepExecutionContext에 실행 결과 요약을 저장한다.
// [확인] DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 개별 테넌트 실패 시 Spring Batch 파티션 실패로 집계되며 Cloud Run Job 재시도 정책으로 재실행된다.

package com.settlebook.was.batch;

import com.settlebook.was.reconcile.WasMultiPartyReconciliationService;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.stereotype.Component;

@Component
public class TenantCutoffTasklet implements Tasklet {

	public static final String PARAM_BUSINESS_DATE = "businessDate";
	public static final String PARAM_CUTOFF_VERSION = "cutoffVersion";
	public static final String PARAM_STRATEGY = "strategy";

	private final WasMultiPartyReconciliationService reconciliationService;
	private final BatchRuntimeProperties properties;

	public TenantCutoffTasklet(
		WasMultiPartyReconciliationService reconciliationService,
		BatchRuntimeProperties properties
	) {
		this.reconciliationService = reconciliationService;
		this.properties = properties;
	}

	@Override
	public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
		ExecutionContext stepCtx = chunkContext.getStepContext().getStepExecution().getExecutionContext();
		UUID tenantId = UUID.fromString(stepCtx.getString(TenantCutoffPartitioner.CTX_TENANT_ID));

		var jobParams = chunkContext.getStepContext().getJobParameters();
		LocalDate businessDate = LocalDate.parse(String.valueOf(jobParams.get(PARAM_BUSINESS_DATE)));
		String cutoffVersion = String.valueOf(jobParams.get(PARAM_CUTOFF_VERSION));
		Object rawStrategy = jobParams.get(PARAM_STRATEGY);
		String strategyOverride = rawStrategy == null ? "" : String.valueOf(rawStrategy);

		WasMultiPartyReconciliationService.TenantReconciliationOutcome outcome =
			reconciliationService.reconcileTenant(
				tenantId,
				businessDate,
				cutoffVersion,
				properties.keysetPageSize(),
				strategyOverride
			);

		stepCtx.putString("runId", outcome.runId().toString());
		stepCtx.putString("status", outcome.result().status().name());
		stepCtx.putInt("orderCount", outcome.result().orderCount());
		stepCtx.putInt("discrepancyCount", outcome.result().discrepancies().size());
		stepCtx.putInt("dbQueryCount", outcome.dbQueryCount());
		stepCtx.putLong("wasComputeMs", outcome.wasComputeMs());
		contribution.incrementWriteCount(outcome.result().orderCount());
		return RepeatStatus.FINISHED;
	}
}
