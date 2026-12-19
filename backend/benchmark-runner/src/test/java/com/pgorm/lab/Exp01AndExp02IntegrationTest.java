// ---
// title: benchmark-runner/Exp01AndExp02IntegrationTest
// description: 'EXP-01(T1/T2/T3 동등성·delivery_orders 1테이블 EXPLAIN 스모크) 및 EXP-02(계층 A A0~A4, 계층 B B1~B2) 0계층 PostgreSQL 18 통합 스모크 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] EXP-01 3종과 EXP-02 7종 전원이 N=400·T=8 코퍼스에서 8종 불일치(ORPHAN_RECORD·T+1~T+3 포함)를 1원·1건까지 정확 일치시킴을 0계층에서 확인해야 한다.
// [동작] PostgreSQL 18에 Zipf(s=1.2) 코퍼스(N=400, T=8)를 COPY 적재·VACUUM FREEZE 후 EXP-01 T1~T3, delivery_orders(T3) 1테이블 EXPLAIN JSON, EXP-02 A0~A4 및 B1~B2 출력을 비교한다.
// [확인] ./gradlew :benchmark-runner:test --tests "*Exp01AndExp02IntegrationTest" 로 0계층 기능 스모크를 검증한다.
// [한계] 비용 중단으로 1계층 미실행; EXP-01 나머지 4테이블·T1/T2 EXPLAIN, EXP-02 7처리군 EXPLAIN·캐시 적중률, 다중 청크(N>2000) 포털 재인출은 미검증.

package com.pgorm.lab;

import static org.assertj.core.api.Assertions.assertThat;

import com.pgorm.lab.contract.DiscrepancyType;
import com.pgorm.lab.contract.ReconciliationCore;
import com.pgorm.lab.contract.SettlementFixtures.GeneratedDataset;
import com.pgorm.lab.contract.SettlementFixtures.ReconciliationResult;
import com.pgorm.lab.contract.ZipfSettlementDatasetGenerator;
import com.pgorm.lab.exp01.Exp01ComputePlacementService;
import com.pgorm.lab.exp02.Exp02DataAccessAbstractionService;
import com.pgorm.lab.schema.SsotSchemaProvisioner;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class Exp01AndExp02IntegrationTest extends Postgres18TestBase {

	@Autowired private DataSource dataSource;
	@Autowired private SsotSchemaProvisioner provisioner;
	@Autowired private Exp01ComputePlacementService exp01;
	@Autowired private Exp02DataAccessAbstractionService exp02;

	private LocalDate bizDate;
	private GeneratedDataset dataset;

	@BeforeEach
	void seedPublicSchema() throws Exception {
		bizDate = LocalDate.of(2026, 12, 17);
		dataset = ZipfSettlementDatasetGenerator.generate(bizDate, 400, 8, 0.12, 20261218L);
		try (Connection conn = dataSource.getConnection()) {
			conn.setAutoCommit(true);
			provisioner.provisionFlatCoveringSchema(conn, "public");
			provisioner.bulkCopyDataset(conn, "public", dataset);
		}
		provisioner.vacuumFreezeAnalyze(dataSource, "public");
	}

	@Test
	void verifyPostgres18WalCompressionLz4AndExp01ZeroSortEightPortalParity() throws Exception {
		try (Connection conn = dataSource.getConnection();
			 Statement st = conn.createStatement();
			 ResultSet rs = st.executeQuery("SHOW wal_compression")) {
			rs.next();
			assertThat(rs.getString(1)).isEqualTo("lz4");
		}

		Set<DiscrepancyType> seen = EnumSet.noneOf(DiscrepancyType.class);
		for (UUID tenant : dataset.tenantIdsOrderedByVolumeDesc()) {
			ReconciliationResult t1 = exp01.runT1DbPushdown(tenant, bizDate);
			ReconciliationResult t2 = exp01.runT2AppHashJoin(tenant, bizDate);
			ReconciliationResult t3 = exp01.runT3AppStreamingMergeJoin(tenant, bizDate);

			ReconciliationCore.assertExactParity("EXP01-T1", t1, "EXP01-T2", t2);
			ReconciliationCore.assertExactParity("EXP01-T1", t1, "EXP01-T3", t3);
			t1.discrepancies().forEach(d -> seen.add(d.discrepancyType()));
		}
		assertThat(seen).containsExactlyInAnyOrder(DiscrepancyType.values());

		// Verify 0 PostgreSQL Sort nodes & Index Only Scan on top Zipf tenant stream portal
		UUID topTenant = dataset.tenantIdsOrderedByVolumeDesc().getFirst();
		String planOrders = exp01.explainStreamPortalPlan(
			"SELECT order_id, gross_amount_krw, expected_fee_krw FROM delivery_orders "
				+ "WHERE tenant_id = ? AND business_date = ? ORDER BY order_id ASC",
			topTenant, bizDate);
		assertThat(planOrders).contains("Index Only Scan").doesNotContain("\"Node Type\": \"Sort\"");
	}

	@Test
	void verifyExp02StratumAAndStratumBExactParityAcrossAllSevenTreatments() {
		for (UUID tenant : dataset.tenantIdsOrderedByVolumeDesc()) {
			ReconciliationResult baseline = exp01.runT1DbPushdown(tenant, bizDate);
			ReconciliationResult a0 = exp02.runA0NaiveAntipattern(tenant, bizDate);
			ReconciliationResult a1 = exp02.runA1ReadOnlyFullEntity(tenant, bizDate);
			ReconciliationResult a2 = exp02.runA2ReadOnlyNarrowEntity(tenant, bizDate);
			ReconciliationResult a3 = exp02.runA3SpringDataRecordDtoStream(tenant, bizDate);
			ReconciliationResult a4 = exp02.runA4JdbcClientStream(tenant, bizDate);
			ReconciliationResult b1 = exp02.runB1HibernateNativeAddScalarDto(tenant, bizDate);
			ReconciliationResult b2 = exp02.runB2JdbcClientSql(tenant, bizDate);

			ReconciliationCore.assertExactParity("T1", baseline, "A0", a0);
			ReconciliationCore.assertExactParity("T1", baseline, "A1", a1);
			ReconciliationCore.assertExactParity("T1", baseline, "A2", a2);
			ReconciliationCore.assertExactParity("T1", baseline, "A3", a3);
			ReconciliationCore.assertExactParity("T1", baseline, "A4", a4);
			ReconciliationCore.assertExactParity("T1", baseline, "B1", b1);
			ReconciliationCore.assertExactParity("T1", baseline, "B2", b2);
		}
	}
}
