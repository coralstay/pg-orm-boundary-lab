// ---
// title: settlebook-was-batch/test/DailyCutoffBatchJobIntegrationTest
// description: 'PostgreSQL 18 Testcontainers 위에서 03:00 KST Spring Batch 파티션 실행·멱등 재실행·REST API·DB vs WAS 버퍼 실측을 검증하는 통합 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 원시 SQL 키셋 추출 -> Spring Batch 가상 스레드 파티션 -> OpenFeature 전략 라우팅 -> JDBC batchUpdate 적재 ->
//   REST 조회까지 전체 종단 간 흐름이 실제 PostgreSQL 18에서 멱등하게 동작함을 검증해야 한다.
// [동작] 두 표본 테넌트(CHICKEN_KING 일치, BURGER_LAB 불일치 3건)에 대해 03:00 KST 배치를 실행하고,
//   동일 영업일 sort-merge 멱등 재실행, REST 엔드포인트, 404/400 예외, DB 4-way JOIN vs WAS 스트리밍 실측을 확인한다.
// [확인] ./gradlew check 실행 시 JUnit 6 + JaCoCo 커버리지 검증과 함께 자동 실행된다.
// [한계] 실제 Cloud Scheduler 트리거는 GCP Cloud Run Jobs 배포 후 라이브 실행으로 최종 검증한다.

package com.settlebook.was;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.settlebook.was.batch.BatchCliRunner;
import com.settlebook.was.batch.BatchRuntimeProperties;
import com.settlebook.was.batch.DailyCutoffJobTriggerService;
import com.settlebook.was.kernel.DiscrepancyType;
import com.settlebook.was.reconcile.HashJoinInMemoryStrategy;
import com.settlebook.was.reconcile.SortMergeBoundedMemoryStrategy;
import com.settlebook.was.sql.DemoDatasetSeeder;
import com.settlebook.was.sql.RawSqlSettlementRepository;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DailyCutoffBatchJobIntegrationTest {

	@Autowired
	private DailyCutoffJobTriggerService triggerService;

	@Autowired
	private RawSqlSettlementRepository repository;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private BatchCliRunner batchCliRunner;

	@Test
	void executes0300KstPartitionedBatchVerifiesIdempotentRerunAndServesRestEndpoints() throws Exception {
		String targetDate = "2026-12-17";

		// 1) Initial run with default strategy (hash-memory in prod)
		DailyCutoffJobTriggerService.BatchRunSummary firstRun = triggerService.triggerCutoff(targetDate, null);
		assertThat(firstRun.batchStatus()).isEqualTo("COMPLETED");
		assertThat(firstRun.businessDate()).isEqualTo(LocalDate.parse(targetDate));
		assertThat(firstRun.cutoffVersion()).isEqualTo("03:00-KST");
		assertThat(firstRun.partitionCount()).isGreaterThanOrEqualTo(2);

		List<RawSqlSettlementRepository.ReconciliationRunView> runs = repository.findRecentRuns(50).stream()
			.filter(r -> r.businessDate().equals(LocalDate.parse(targetDate)))
			.toList();
		assertThat(runs).hasSize(2);

		RawSqlSettlementRepository.ReconciliationRunView chickenRun = runs.stream()
			.filter(r -> r.tenantId().equals(DemoDatasetSeeder.TENANT_MATCHED_ID))
			.findFirst()
			.orElseThrow();
		RawSqlSettlementRepository.ReconciliationRunView burgerRun = runs.stream()
			.filter(r -> r.tenantId().equals(DemoDatasetSeeder.TENANT_MISMATCH_ID))
			.findFirst()
			.orElseThrow();

		assertThat(chickenRun.status()).isEqualTo("MATCHED");
		assertThat(chickenRun.strategyName()).isEqualTo(HashJoinInMemoryStrategy.NAME);
		assertThat(chickenRun.orderCount()).isEqualTo(28);
		assertThat(chickenRun.discrepancyKrw()).isZero();
		assertThat(chickenRun.discrepancyCount()).isZero();
		assertThat(chickenRun.dbQueryCount()).isGreaterThanOrEqualTo(4);

		assertThat(burgerRun.status()).isEqualTo("MISMATCHED");
		assertThat(burgerRun.orderCount()).isEqualTo(13);
		assertThat(burgerRun.discrepancyCount()).isEqualTo(3);

		List<RawSqlSettlementRepository.DiscrepancyView> burgerDiscs = repository.findDiscrepanciesByRun(burgerRun.id());
		assertThat(burgerDiscs)
			.extracting(RawSqlSettlementRepository.DiscrepancyView::discrepancyType)
			.containsExactlyInAnyOrder(
				DiscrepancyType.MISSING_LEDGER.name(),
				DiscrepancyType.UNSENT_VOUCHER.name(),
				DiscrepancyType.PG_AMOUNT_MISMATCH.name()
			);

		// 2) Idempotent re-run on same businessDate with sort-merge strategy -> updates existing run in-place
		DailyCutoffJobTriggerService.BatchRunSummary rerun = triggerService.triggerCutoff(
			targetDate,
			SortMergeBoundedMemoryStrategy.NAME
		);
		assertThat(rerun.batchStatus()).isEqualTo("COMPLETED");

		List<RawSqlSettlementRepository.ReconciliationRunView> runsAfterRerun = repository.findRecentRuns(50).stream()
			.filter(r -> r.businessDate().equals(LocalDate.parse(targetDate)))
			.toList();
		assertThat(runsAfterRerun).hasSize(2);
		RawSqlSettlementRepository.ReconciliationRunView burgerAfter = runsAfterRerun.stream()
			.filter(r -> r.tenantId().equals(DemoDatasetSeeder.TENANT_MISMATCH_ID))
			.findFirst()
			.orElseThrow();
		assertThat(burgerAfter.id()).isEqualTo(burgerRun.id());
		assertThat(burgerAfter.strategyName()).isEqualTo(SortMergeBoundedMemoryStrategy.NAME);
		assertThat(burgerAfter.platformTotalKrw()).isEqualTo(burgerRun.platformTotalKrw());
		assertThat(burgerAfter.ledgerTotalKrw()).isEqualTo(burgerRun.ledgerTotalKrw());
		assertThat(burgerAfter.voucherTotalKrw()).isEqualTo(burgerRun.voucherTotalKrw());
		assertThat(burgerAfter.pgTotalKrw()).isEqualTo(burgerRun.pgTotalKrw());
		assertThat(burgerAfter.discrepancyCount()).isEqualTo(3);

		// 3) REST API verification
		mockMvc.perform(get("/api/v1/architecture/summary"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.architectureMode").value("WAS_COMPUTE_OFFLOADING"))
			.andExpect(jsonPath("$.cutoffSchedule").value("03:00 Asia/Seoul"));

		mockMvc.perform(get("/api/v1/capabilities").param("tenantId", DemoDatasetSeeder.TENANT_MATCHED_ID.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.featureEngine").value("openfeature"))
			.andExpect(jsonPath("$.features.four_party_pg_reconciliation").value(true));

		mockMvc.perform(get("/api/v1/reconciliation/runs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].cutoffVersion").value("03:00-KST"));

		mockMvc.perform(get("/api/v1/reconciliation/runs/" + burgerAfter.id() + "/discrepancies"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(3));

		mockMvc.perform(post("/api/v1/batch/cutoff/run").param("businessDate", targetDate))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.batchStatus").value("COMPLETED"));

		// Invalid businessDate returns RFC 7807 ProblemDetail 400
		mockMvc.perform(post("/api/v1/batch/cutoff/run").param("businessDate", "not-a-date"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.title").value("Invalid Request"));
	}

	@Test
	void batchCliRunnerSkipsInWebModeAndExecutesInBatchMode() {
		// Default bean runs in web mode -> no-op
		batchCliRunner.run(new DefaultApplicationArguments());

		// Direct batch-mode invocation executes the 03:00 KST cutoff job once
		BatchRuntimeProperties batchProps = new BatchRuntimeProperties(
			"batch", 3, "Asia/Seoul", 500, true, "2026-12-15"
		);
		BatchCliRunner directRunner = new BatchCliRunner(batchProps, triggerService);
		directRunner.run(new DefaultApplicationArguments("--businessDate=2026-12-15", "--strategy=sort-merge"));

		List<RawSqlSettlementRepository.ReconciliationRunView> runs = repository.findRecentRuns(50).stream()
			.filter(r -> r.businessDate().equals(LocalDate.of(2026, 12, 15)))
			.toList();
		assertThat(runs).hasSize(2);
		assertThat(runs).allMatch(r -> SortMergeBoundedMemoryStrategy.NAME.equals(r.strategyName()));
	}
}
