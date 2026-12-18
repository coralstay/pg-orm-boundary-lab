// ---
// title: benchmark-runner/Exp04AndExp06IntegrationTest
// description: 'EXP-04(2x2 물리 저장소 x 인덱스 4셀 W1~W4·DETACH CONCURRENTLY) 및 EXP-06(3역할 비소유자 FORCE RLS·5종 유출 0건·6번째 풀 오염 ROLLBACK->RESET->COMMIT) PostgreSQL 18 통합 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] EXP-04 4셀 캘린더(T+3 SQLSTATE 23514 방지)·DETACH CONCURRENTLY 및 EXP-06 비소유자 FORCE RLS·풀 오염 리셋 시퀀스를 실제 PostgreSQL 18에서 검증해야 한다.
// [동작] EXP-04 6개월·120행 4셀 W1~W4 기능 스모크와 EXP-06 단일 테이블 1-RTT 스텁·부분 유출 검사·auto-commit=false 수동 롤백 풀 리셋 스모크를 확인한다.
// [확인] ./gradlew :benchmark-runner:test --tests "*Exp04AndExp06IntegrationTest" 로 0계층 기능 스모크를 검증한다(WAL 절감·4자 대사 RLS는 미검증).
// [한계] 비용 중단으로 1계층 실측 미실행; 4.0~5.5 GiB S3·XFS reflink 콜드 게이트·tc netem 2.0ms·EXP-06 4자 대사 통합 및 SQLSTATE 25P02 복구는 미구현(미검증).

package com.pgorm.lab;

import static org.assertj.core.api.Assertions.assertThat;

import com.pgorm.lab.contract.SettlementFixtures.GeneratedDataset;
import com.pgorm.lab.contract.ZipfSettlementDatasetGenerator;
import com.pgorm.lab.exp04.Exp04PhysicalStorageService;
import com.pgorm.lab.exp04.Exp04PhysicalStorageService.W4RetentionResult;
import com.pgorm.lab.exp04.Exp04PhysicalStorageService.WindowSummary;
import com.pgorm.lab.exp06.Exp06MultiTenantRlsService;
import com.pgorm.lab.exp06.Exp06MultiTenantRlsService.LeakAuditResult;
import com.pgorm.lab.exp06.Exp06MultiTenantRlsService.RlsMode;
import com.pgorm.lab.schema.SsotSchemaProvisioner;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class Exp04AndExp06IntegrationTest extends Postgres18TestBase {

	@Autowired private DataSource dataSource;
	@Autowired private SsotSchemaProvisioner provisioner;
	@Autowired private Exp04PhysicalStorageService exp04;
	@Autowired private Exp06MultiTenantRlsService exp06;

	@Test
	void verifyExp04AllFourFactorialCellsW1ToW4AndDetachConcurrentlyWithout23514() throws Exception {
		// 6-month smoke calendar (m01..m06, NO DEFAULT partition):
		// m01 (2026-07): expired month for W4
		// m03 (2026-09): W1 closing window with T+3 spillover into m04 (2026-10)
		// m05 (2026-11): W3 fresh month ingestion with T+3 spillover into m06 (2026-12)
		LocalDate firstMonth = LocalDate.of(2026, 7, 1);
		LocalDate m01Day = LocalDate.of(2026, 7, 15);
		LocalDate m03Day = LocalDate.of(2026, 9, 29); // T+3 spills into Oct (m04)!
		LocalDate m05Day = LocalDate.of(2026, 11, 29); // T+3 spills into Dec (m06)!

		GeneratedDataset dsM01 = ZipfSettlementDatasetGenerator.generate(m01Day, 120, 4, 0.05, 101L);
		GeneratedDataset dsM03 = ZipfSettlementDatasetGenerator.generate(m03Day, 120, 4, 0.05, 103L);
		GeneratedDataset dsM05 = ZipfSettlementDatasetGenerator.generate(m05Day, 100, 4, 0.05, 105L);
		UUID topTenant = dsM03.tenantIdsOrderedByVolumeDesc().getFirst();
		List<UUID> sampleIds = dsM03.orders().stream().limit(20).map(o -> o.orderId()).toList();

		WindowSummary refW1 = null;
		long flatW4Wal = 0L;
		long partW4Wal = 0L;

		boolean[][] cells = {{false, false}, {false, true}, {true, false}, {true, true}};
		for (boolean[] cell : cells) {
			boolean partitioned = cell[0];
			boolean covering = cell[1];
			String schema = "exp04_" + (partitioned ? "a1_" : "a0_") + (covering ? "b1" : "b0");

			try (Connection c = dataSource.getConnection()) {
				c.setAutoCommit(true);
				exp04.provisionCell(c, schema, partitioned, covering, firstMonth, 6);
				provisioner.bulkCopyDataset(c, schema, dsM01);
				provisioner.bulkCopyDataset(c, schema, dsM03);
			}
			provisioner.vacuumFreezeAnalyze(dataSource, schema);

			try (Connection c = dataSource.getConnection()) {
				c.setAutoCommit(true);
				// W1: 30-day closing window across m03 + T+3 spillover in m04
				WindowSummary w1 = exp04.runW1ClosingWindow(c, schema, topTenant, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30));
				if (refW1 == null) {
					refW1 = w1;
					assertThat(w1.orderCount()).isGreaterThan(0L);
				} else {
					assertThat(w1).isEqualTo(refW1);
				}

				// W2: Non-pruning point lookups under BOTH force_custom_plan and force_generic_plan
				assertThat(exp04.runW2NonPruningPointLookups(c, schema, sampleIds, "force_custom_plan")).isEqualTo(20);
				assertThat(exp04.runW2NonPruningPointLookups(c, schema, sampleIds, "force_generic_plan")).isEqualTo(20);

				// W3: Fresh month UNNEST ingestion with T+3 spillover into m06 (zero SQLSTATE 23514!)
				exp04.runW3CurrentMonthUnnestIngestion(c, schema, dsM05);

				// W4: Monthly retention expiry (DETACH PARTITION CONCURRENTLY -> DROP vs DELETE + VACUUM)
				W4RetentionResult w4 = exp04.runW4MonthlyRetentionExpiry(c, schema, partitioned, firstMonth);
				assertThat(w4.walBytesDelta()).isGreaterThan(0L);
				// Verify expired m01 rows are 100% gone in both flat and partitioned cells
				try (var st = c.createStatement();
					 var rs = st.executeQuery("SELECT COUNT(*) FROM " + schema + ".delivery_orders WHERE business_date < '2026-08-01'")) {
					rs.next();
					assertThat(rs.getLong(1)).isEqualTo(0L);
				}
				if (!partitioned && !covering) {
					flatW4Wal = w4.walBytesDelta();
				}
				if (partitioned && covering) {
					partW4Wal = w4.walBytesDelta();
				}
			}
		}
		// At tiny smoke scale (N=120), 5x catalog DDL DETACH+DROP emits constant ~137 KiB WAL while 120-row DELETE emits ~47 KiB;
		// Tier-1 S3 (100k orders/month) crossover hypothesis remains UNVERIFIED (stopped due to cloud cost).
		assertThat(partW4Wal).isGreaterThan(0L);
		assertThat(flatW4Wal).isGreaterThan(0L);
	}

	@Test
	void verifyExp06ForceRlsIsolationAndV5Patch4PoolResetUnderAutoCommitFalse() throws Exception {
		LocalDate day = LocalDate.of(2026, 12, 17);
		GeneratedDataset ds = ZipfSettlementDatasetGenerator.generate(day, 160, 4, 0.05, 606L);
		UUID tenantA = ds.tenantIdsOrderedByVolumeDesc().get(0);
		UUID tenantB = ds.tenantIdsOrderedByVolumeDesc().get(1);
		long expectedTenantAOrders = ds.orders().stream().filter(o -> o.tenantId().equals(tenantA)).count();

		for (RlsMode mode : RlsMode.values()) {
			String schema = "exp06_" + mode.name().toLowerCase();
			try (Connection adm = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
				adm.setAutoCommit(true);
				exp06.provisionAndLoadRlsSchema(adm, schema, mode, ds);
			}

			// 1-RTT SECURITY INVOKER wrapper returns exact tenantA count across all 4 modes
			try (Connection app = DriverManager.getConnection(POSTGRES.getJdbcUrl(), "was_batch_app", "was_batch_app_pw")) {
				assertThat(exp06.run1RttOrderCount(app, schema, tenantA, day)).isEqualTo(expectedTenantAOrders);
			}

			LeakAuditResult audit = exp06.runSixLeakScenarios(
				POSTGRES.getJdbcUrl(), "was_batch_app", "was_batch_app_pw", schema, mode, tenantA, tenantB, day
			);
			assertThat(audit.nonOwnerRoleVerified()).isTrue();

			switch (mode) {
				case T1_WHERE_ONLY_NO_RLS -> {
					assertThat(audit.passesMandatoryFiveScenarios()).isFalse();
					assertThat(audit.scenario1OmittedWhereLeakedRows()).isGreaterThan(0L);
				}
				case T2_FORCE_RLS_DEFENSE_IN_DEPTH -> {
					assertThat(audit.passesMandatoryFiveScenarios()).isTrue();
					assertThat(audit.scenario6PoolContaminationResetOffLeakedRows()).isEqualTo(0L);
					assertThat(audit.scenario6PoolContaminationResetOnLeakedRows()).isEqualTo(0L);
				}
				case T3_FORCE_RLS_POLICY_ONLY -> {
					assertThat(audit.passesMandatoryFiveScenarios()).isTrue();
					// Without pool reset, residual session GUC leaks tenantA rows to next borrower!
					assertThat(audit.scenario6PoolContaminationResetOffLeakedRows()).isEqualTo(expectedTenantAOrders);
					// With V5 Patch #4 (ROLLBACK -> RESET -> COMMIT), survives HikariCP rollback with 0 leaked rows!
					assertThat(audit.scenario6PoolContaminationResetOnLeakedRows()).isEqualTo(0L);
				}
				case T4_FORCE_RLS_FAIL_OPEN_POLICY_ONLY -> {
					assertThat(audit.passesMandatoryFiveScenarios()).isFalse();
					assertThat(audit.scenario2UnsetGucLeakedRows()).isEqualTo(160L);
					// Fail-open even leaks after RESET because IS NULL evaluates TRUE!
					assertThat(audit.scenario6PoolContaminationResetOnLeakedRows()).isEqualTo(expectedTenantAOrders);
				}
			}
		}
		assertThat(exp06.readPolicyOnlySqlPreview()).containsKey("policyOnlySqlBytes");
	}
}
