// ---
// title: benchmark-runner/Exp03AndExp05IntegrationTest
// description: 'EXP-03(6종 대량 적재 체크섬·8바이트 BIGINT PK CONTINUE IDENTITY 절제) 및 EXP-05(T1~T4 복식부기 강제·7종 적대적 우회 쓰기·2세션 READ COMMITTED 쓰기 스큐) PostgreSQL 18 통합 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 대량 적재 6종 프로토콜의 100% 체크섬 동등성과 복식부기 7종 적대적 우회 차단율(T1 0/7 대 T2/T3/T4 7/7)을 실제 PostgreSQL 18 엔진에서 검증해야 한다.
// [동작] T1~T5a+no-rewrite 적재 체크섬, 8B BIGINT PK 2회 반복 TRUNCATE CONTINUE IDENTITY 안전성, EXP-05 T1~T4 정상 배치 포스팅 및 7종 적대적 공격 차단을 검증한다.
// [확인] ./gradlew :benchmark-runner:test --tests "*Exp03AndExp05IntegrationTest" 로 검증한다.
// [한계] 600,000행 규모 및 B=10,000/50,000 1패스 순열 검정은 1계층 Linux VM에서 실행한다.

package com.pgorm.lab;

import static org.assertj.core.api.Assertions.assertThat;

import com.pgorm.lab.contract.SettlementFixtures.GeneratedDataset;
import com.pgorm.lab.contract.ZipfSettlementDatasetGenerator;
import com.pgorm.lab.exp03.Exp03BulkIngestionService;
import com.pgorm.lab.exp03.Exp03BulkIngestionService.IngestionChecksum;
import com.pgorm.lab.exp05.Exp05IntegrityEnforcementService;
import com.pgorm.lab.exp05.Exp05IntegrityEnforcementService.AttackSuiteResult;
import com.pgorm.lab.exp05.Exp05IntegrityEnforcementService.Mode;
import com.pgorm.lab.schema.SsotSchemaProvisioner;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class Exp03AndExp05IntegrationTest extends Postgres18TestBase {

	@Autowired private DataSource dataSource;
	@Autowired private SsotSchemaProvisioner provisioner;
	@Autowired private Exp03BulkIngestionService exp03;
	@Autowired private Exp05IntegrityEnforcementService exp05;

	@Test
	void verifyExp03AllSixBulkWriteProtocolsAndBigintPkContinueIdentity() throws Exception {
		LocalDate day = LocalDate.of(2026, 12, 17);
		GeneratedDataset ds = ZipfSettlementDatasetGenerator.generate(day, 300, 6, 0.05, 99L);

		resetFlatPublic();
		exp03.runT1JpaSessionPersistChunked(ds);
		IngestionChecksum expected = exp03.readChecksums();
		assertThat(expected.orderRows()).isEqualTo(300L);

		resetFlatPublic();
		exp03.runT2Hibernate7StatelessBatch(ds);
		assertThat(exp03.readChecksums()).isEqualTo(expected);

		resetFlatPublic();
		try (Connection c = dataSource.getConnection()) {
			exp03.runT3JdbcPreparedBatch(c, ds);
		}
		assertThat(exp03.readChecksums()).isEqualTo(expected);

		resetFlatPublic();
		exp03.runT3AblationNoRewrite(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), ds);
		assertThat(exp03.readChecksums()).isEqualTo(expected);

		resetFlatPublic();
		try (Connection c = dataSource.getConnection()) {
			exp03.runT4PgUnnestSingleStmt(c, ds, Exp03BulkIngestionService.CHUNK_SIZE);
		}
		assertThat(exp03.readChecksums()).isEqualTo(expected);

		resetFlatPublic();
		try (Connection c = dataSource.getConnection()) {
			exp03.runT5aPgCopyCsvFromJava(c, ds);
		}
		assertThat(exp03.readChecksums()).isEqualTo(expected);

		// Verify 8-byte BIGINT PK ablation across 2 consecutive rounds using TRUNCATE ... CONTINUE IDENTITY (0 duplicate key 23505)
		try (Connection c = dataSource.getConnection()) {
			c.setAutoCommit(true);
			exp03.provisionBigintPkTables(c);
		}
		for (int round = 0; round < 2; round++) {
			try (Connection c = dataSource.getConnection()) {
				c.setAutoCommit(true);
				exp03.truncateBigintPkTablesContinueIdentity(c);
			}
			assertThat(exp03.runBigintPkPreAllocated(ds.orders())).isEqualTo(300L);
			assertThat(exp03.runBigintPkSequencePooledLo(ds.orders())).isEqualTo(300L);
			assertThat(exp03.runBigintPkIdentity(ds.orders())).isEqualTo(300L);
		}
	}

	@Test
	void verifyExp05AllFourIntegrityModesAndSevenAdversarialBypassAttacks() throws Exception {
		UUID tenant = UUID.randomUUID();
		LocalDate day = LocalDate.of(2026, 12, 17);

		for (Mode mode : Mode.values()) {
			String schema = "exp05_" + mode.name().toLowerCase();
			try (Connection adm = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
				adm.setAutoCommit(true);
				exp05.provisionSchema(adm, schema, mode);
			}

			// Valid balanced batch posting succeeds on warm was_batch_app connection for ALL 4 modes
			try (Connection app = DriverManager.getConnection(POSTGRES.getJdbcUrl(), "was_batch_app", "was_batch_app_pw")) {
				// Warmup + measure on same backend (V5 Patch #1)
				assertThat(exp05.postBalancedBatch(app, schema, mode, tenant, day, 20)).isEqualTo(20);
				assertThat(exp05.postBalancedBatch(app, schema, mode, tenant, day, 50)).isEqualTo(50);
			}

			// 7 adversarial bypass-write attacks as non-owner was_batch_app
			AttackSuiteResult res = exp05.runSevenBypassAttacks(
				POSTGRES.getJdbcUrl(),
				POSTGRES.getUsername(),
				POSTGRES.getPassword(),
				"was_batch_app",
				"was_batch_app_pw",
				schema,
				mode
			);
			if (mode == Mode.T1_CHECK_PLUS_APP) {
				assertThat(res.blockedCount())
					.as("T1 app-only enforcement must be bypassable on direct SQL writes: %s", res.attackBlockedByName())
					.isEqualTo(0);
			} else {
				assertThat(res.blockedCount())
					.as("DB-enforced mode %s must block 7/7 attacks: %s", mode, res.attackBlockedByName())
					.isEqualTo(7);
			}
		}
	}

	private void resetFlatPublic() throws Exception {
		try (Connection c = dataSource.getConnection()) {
			c.setAutoCommit(true);
			provisioner.provisionFlatCoveringSchema(c, "public");
		}
	}
}
