// ---
// title: settlebook-was-batch/batch/BatchCliRunner
// description: 'Cloud Run Job 배치 모드(SETTLEBOOK_WAS_MODE=batch)에서 기동 즉시 03:00 KST 마감 배치를 1회 실행하는 러너'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] Cloud Scheduler가 매일 새벽 03:00 KST에 Cloud Run Job을 기동할 때
//   웹 서버를 띄우지 않고 배치만 정확히 1회 실행 후 정상 종료 코드(0)로 빠져나와 과금을 최소화해야 한다.
// [동작] properties.isBatchMode()가 true일 때만 DailyCutoffJobTriggerService.triggerCutoff()를 실행한다.
// [확인] DailyCutoffBatchJobIntegrationTest 및 Cloud Run Job 실실행으로 검증한다.
// [한계] web 모드에서는 아무 작업도 실행하지 않고 REST 제어판 서빙만 수행한다.

package com.settlebook.was.batch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class BatchCliRunner implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(BatchCliRunner.class);

	private final BatchRuntimeProperties properties;
	private final DailyCutoffJobTriggerService triggerService;

	public BatchCliRunner(
		BatchRuntimeProperties properties,
		DailyCutoffJobTriggerService triggerService
	) {
		this.properties = properties;
		this.triggerService = triggerService;
	}

	@Override
	public void run(ApplicationArguments args) {
		if (!properties.isBatchMode()) {
			return;
		}
		String businessDate = args.containsOption("businessDate")
			? args.getOptionValues("businessDate").getFirst()
			: properties.businessDate();
		String strategy = args.containsOption("strategy")
			? args.getOptionValues("strategy").getFirst()
			: "";
		DailyCutoffJobTriggerService.BatchRunSummary summary = triggerService.triggerCutoff(businessDate, strategy);
		log.info(
			"Cloud Run Job 03:00 KST WAS cutoff batch finished: jobExecutionId={} businessDate={} status={} partitions={}",
			summary.jobExecutionId(), summary.businessDate(), summary.batchStatus(), summary.partitionCount()
		);
	}
}
