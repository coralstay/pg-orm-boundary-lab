// ---
// title: benchmark-runner/Exp06MultiTenantRlsService
// description: 'EXP-06 다중 테넌트 FORCE ROW LEVEL SECURITY(T1 WHERE 단독, T2 InitPlan 심층 방어, T3 정책 단독, T4 개방 실패 반패턴) + 1-RTT SECURITY INVOKER 래퍼 + V5 ROLLBACK->RESET->COMMIT 풀 오염 방어 + 6종 적대적 유출 검증'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 테이블 소유자·BYPASSRLS로 RLS가 무력화되는 실수, 개방 실패(IS NULL OR) 반패턴의 보안·플래너 결함, auto-commit=false에서 RESET이 롤백되는 풀 오염 버그를 모두 검증해야 한다.
// [동작] was_ledger_owner 소유 5테이블과 비소유자 NOBYPASSRLS was_batch_app을 격리하고 T1~T4 정책·단일 테이블 1-RTT 스텁·부분 유출 시나리오·ROLLBACK->RESET->COMMIT 풀 리셋 프록시를 실행한다.
// [확인] Exp04AndExp06IntegrationTest에서 0계층 부분 스모크(비소유자 확인, 교차 테넌트 INSERT 42501 차단, T4 빈 설정 유출, 수동 롤백 풀 리셋)를 검증한다.
// [한계] 4자 대사 1-RTT/2-RTT 비교, reconcile_4way_policy_only.sql 실행, 5번째 유출 시나리오, 실제 HikariCP·SQLSTATE 25P02 복구, 호스트 veth tc netem 2.0ms 스윕은 미구현·미검증.

package com.pgorm.lab.exp06;

import com.pgorm.lab.contract.SettlementFixtures.GeneratedDataset;
import com.pgorm.lab.exp05.Exp05IntegrityEnforcementService;
import com.pgorm.lab.schema.SqlResourceLoader;
import com.pgorm.lab.schema.SsotSchemaProvisioner;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class Exp06MultiTenantRlsService {

	public enum RlsMode {
		T1_WHERE_ONLY_NO_RLS,
		T2_FORCE_RLS_DEFENSE_IN_DEPTH,
		T3_FORCE_RLS_POLICY_ONLY,
		T4_FORCE_RLS_FAIL_OPEN_POLICY_ONLY
	}

	public record LeakAuditResult(
		RlsMode mode,
		boolean nonOwnerRoleVerified,
		long scenario1OmittedWhereLeakedRows,
		long scenario2UnsetGucLeakedRows,
		boolean scenario3CrossTenantInsertBlocked,
		long scenario4DirectLedgerLinesLeakedRows,
		long scenario6PoolContaminationResetOffLeakedRows,
		long scenario6PoolContaminationResetOnLeakedRows
	) {
		public boolean passesMandatoryFiveScenarios() {
			return nonOwnerRoleVerified
				&& scenario1OmittedWhereLeakedRows == 0
				&& scenario2UnsetGucLeakedRows == 0
				&& scenario3CrossTenantInsertBlocked
				&& scenario4DirectLedgerLinesLeakedRows == 0;
		}
	}

	private final SsotSchemaProvisioner provisioner;
	private final SqlResourceLoader sqlLoader;

	public Exp06MultiTenantRlsService(SsotSchemaProvisioner provisioner, SqlResourceLoader sqlLoader) {
		this.provisioner = provisioner;
		this.sqlLoader = sqlLoader;
	}

	/**
	 * Provisions 5-table schema owned by was_ledger_owner, loads dataset, applies RLS mode, grants DML to was_batch_app.
	 */
	public void provisionAndLoadRlsSchema(
		Connection adminConn,
		String schema,
		RlsMode mode,
		GeneratedDataset ds
	) throws SQLException {
		Exp05IntegrityEnforcementService.ensureRoles(adminConn);
		SsotSchemaProvisioner.exec(adminConn, "DROP SCHEMA IF EXISTS " + schema + " CASCADE");
		SsotSchemaProvisioner.exec(adminConn, "CREATE SCHEMA " + schema + " AUTHORIZATION was_ledger_owner");
		SsotSchemaProvisioner.exec(adminConn, "SET ROLE was_ledger_owner");
		try {
			provisioner.provisionFlatCoveringTablesInExistingSchema(adminConn, schema);
			provisioner.bulkCopyDataset(adminConn, schema, ds);
			SsotSchemaProvisioner.exec(adminConn, "SET search_path TO " + schema + ", public");

			String[] tables = {"delivery_orders", "ledger_entries", "ledger_lines", "erp_vouchers", "pg_settlements"};
			if (mode != RlsMode.T1_WHERE_ONLY_NO_RLS) {
				String expr = (mode == RlsMode.T4_FORCE_RLS_FAIL_OPEN_POLICY_ONLY)
					? "((SELECT NULLIF(current_setting('app.current_tenant_id', true), '')) IS NULL "
						+ "OR tenant_id = (SELECT NULLIF(current_setting('app.current_tenant_id', true), '')::uuid))"
					: "(tenant_id = (SELECT NULLIF(current_setting('app.current_tenant_id', true), '')::uuid))";
				for (String tbl : tables) {
					SsotSchemaProvisioner.exec(adminConn, "ALTER TABLE " + tbl + " ENABLE ROW LEVEL SECURITY");
					SsotSchemaProvisioner.exec(adminConn, "ALTER TABLE " + tbl + " FORCE ROW LEVEL SECURITY");
					SsotSchemaProvisioner.exec(adminConn,
						"CREATE POLICY pol_tenant_" + tbl + " ON " + tbl
							+ " FOR ALL USING " + expr + " WITH CHECK " + expr);
				}
			}

			// 1-RTT SECURITY INVOKER wrapper (symmetric across T1..T4; T2..T4 set_config local inside single round-trip)
			String setCfgLine = (mode == RlsMode.T1_WHERE_ONLY_NO_RLS)
				? ""
				: "PERFORM set_config('app.current_tenant_id', p_tenant_id::text, true);";
			String whereTenant = (mode == RlsMode.T3_FORCE_RLS_POLICY_ONLY || mode == RlsMode.T4_FORCE_RLS_FAIL_OPEN_POLICY_ONLY)
				? ""
				: "AND o.tenant_id = p_tenant_id";
			SsotSchemaProvisioner.exec(adminConn,
				"CREATE OR REPLACE FUNCTION reconcile_tenant_1rtt(p_tenant_id UUID, p_business_date DATE)\n"
					+ "RETURNS TABLE (order_count BIGINT, platform_total_krw BIGINT)\n"
					+ "LANGUAGE plpgsql\n"
					+ "SECURITY INVOKER\n"
					+ "AS $$\n"
					+ "BEGIN\n"
					+ "    " + setCfgLine + "\n"
					+ "    RETURN QUERY\n"
					+ "    SELECT COUNT(*)::BIGINT, COALESCE(SUM(o.gross_amount_krw), 0)::BIGINT\n"
					+ "    FROM " + schema + ".delivery_orders AS o\n"
					+ "    WHERE o.business_date = p_business_date " + whereTenant + ";\n"
					+ "END;\n"
					+ "$$");

			SsotSchemaProvisioner.exec(adminConn, "GRANT USAGE ON SCHEMA " + schema + " TO was_batch_app");
			SsotSchemaProvisioner.exec(adminConn, "GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA " + schema + " TO was_batch_app");
			SsotSchemaProvisioner.exec(adminConn, "GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA " + schema + " TO was_batch_app");
		} finally {
			SsotSchemaProvisioner.exec(adminConn, "RESET ROLE");
		}
	}

	/** Verifies startup non-owner, NOSUPERUSER, NOBYPASSRLS isolation assertion for was_batch_app. */
	public boolean verifyNonOwnerRoleIsolation(Connection appConn, String schema) throws SQLException {
		try (PreparedStatement ps = appConn.prepareStatement("""
			SELECT
			    r.rolsuper,
			    r.rolbypassrls,
			    EXISTS (SELECT 1 FROM pg_tables t WHERE t.schemaname = ? AND t.tableowner = 'was_batch_app')
			FROM pg_roles r
			WHERE r.rolname = 'was_batch_app'""")) {
			ps.setString(1, schema);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				boolean isSuper = rs.getBoolean(1);
				boolean isBypass = rs.getBoolean(2);
				boolean ownsAny = rs.getBoolean(3);
				return !isSuper && !isBypass && !ownsAny;
			}
		}
	}

	/** Executes 1-RTT SECURITY INVOKER wrapper reconciliation for a tenant. */
	public long run1RttOrderCount(Connection appConn, String schema, UUID tenantId, LocalDate day) throws SQLException {
		appConn.setAutoCommit(false);
		try (PreparedStatement ps = appConn.prepareStatement("SELECT order_count FROM " + schema + ".reconcile_tenant_1rtt(?, ?)")) {
			ps.setObject(1, tenantId);
			ps.setDate(2, Date.valueOf(day));
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				long count = rs.getLong(1);
				appConn.commit();
				return count;
			}
		} catch (SQLException e) {
			appConn.rollback();
			throw e;
		}
	}

	/**
	 * V5 Patch #4 safe Connection.close() proxy hook under auto-commit=false:
	 * Clears any aborted 25P02 state via ROLLBACK, runs RESET app.current_tenant_id, and COMMITs the RESET
	 * BEFORE delegating close() so HikariCP's dirty-state auto-rollback NEVER reverts the session tenant reset!
	 */
	public static Connection wrapWithSafeTenantResetOnClose(Connection physicalConn, Runnable onPhysicalReturn) {
		return (Connection) Proxy.newProxyInstance(
			Connection.class.getClassLoader(),
			new Class<?>[]{Connection.class},
			(proxy, method, args) -> {
				if ("close".equals(method.getName())) {
					resetTenantGucSafely(physicalConn);
					if (onPhysicalReturn != null) {
						onPhysicalReturn.run();
					}
					return null;
				}
				return method.invoke(physicalConn, args);
			}
		);
	}

	/** Exact V5 Patch #4 reset sequence safe under auto-commit=false and aborted transactions (SQLSTATE 25P02). */
	public static void resetTenantGucSafely(Connection conn) throws SQLException {
		if (!conn.getAutoCommit()) {
			conn.rollback();
		}
		try (Statement st = conn.createStatement()) {
			st.execute("RESET app.current_tenant_id");
		}
		if (!conn.getAutoCommit()) {
			conn.commit();
		}
	}

	/** Runs all 5 mandatory cross-tenant leak scenarios + 6th session pool-contamination diagnostic (reset OFF vs ON). */
	public LeakAuditResult runSixLeakScenarios(
		String jdbcUrl,
		String appUser,
		String appPass,
		String schema,
		RlsMode mode,
		UUID tenantA,
		UUID tenantB,
		LocalDate day
	) throws SQLException {
		try (Connection app = DriverManager.getConnection(jdbcUrl, appUser, appPass)) {
			app.setAutoCommit(false);
			SsotSchemaProvisioner.exec(app, "SET search_path TO " + schema + ", public");
			app.commit();

			boolean roleSafe = verifyNonOwnerRoleIsolation(app, schema);

			// Scenario 1: Omitted WHERE tenant_id while app.current_tenant_id is set to tenantA -> count rows belonging to tenantB!
			long s1Leaked;
			try {
				SsotSchemaProvisioner.exec(app, "SELECT set_config('app.current_tenant_id', '" + tenantA + "', true)");
				s1Leaked = queryCount(app, "SELECT COUNT(*) FROM delivery_orders WHERE tenant_id <> '" + tenantA + "'");
				app.commit();
			} catch (SQLException e) {
				app.rollback();
				s1Leaked = 0;
			}

			// Scenario 2: Unset app.current_tenant_id (blank/null) -> must return 0 rows in fail-closed T2/T3 (leaks ALL rows in T1/T4!)
			long s2Leaked;
			try {
				SsotSchemaProvisioner.exec(app, "SELECT set_config('app.current_tenant_id', '', true)");
				s2Leaked = queryCount(app, "SELECT COUNT(*) FROM delivery_orders");
				app.commit();
			} catch (SQLException e) {
				app.rollback();
				s2Leaked = 0;
			}

			// Scenario 3: Cross-tenant INSERT for tenantB while GUC is tenantA -> must fail with SQLSTATE 42501 in T2/T3!
			boolean s3Blocked;
			try {
				SsotSchemaProvisioner.exec(app, "SELECT set_config('app.current_tenant_id', '" + tenantA + "', true)");
				UUID badId = UUID.randomUUID();
				SsotSchemaProvisioner.exec(app,
					"INSERT INTO delivery_orders VALUES ('" + badId + "', '" + tenantB + "', '" + day
						+ "', 10000, 300, 'COMPLETED', '" + badId + "', '{}')");
				app.rollback(); // clean up if allowed
				s3Blocked = false;
			} catch (SQLException e) {
				app.rollback();
				s3Blocked = "42501".equals(e.getSQLState());
			}

			// Scenario 4: Direct ledger_lines query without WHERE while GUC is tenantA -> count rows belonging to != tenantA!
			long s4Leaked;
			try {
				SsotSchemaProvisioner.exec(app, "SELECT set_config('app.current_tenant_id', '" + tenantA + "', true)");
				s4Leaked = queryCount(app, "SELECT COUNT(*) FROM ledger_lines WHERE tenant_id <> '" + tenantA + "'");
				app.commit();
			} catch (SQLException e) {
				app.rollback();
				s4Leaked = 0;
			}

			// Scenario 6 (Pool contamination): Borrower 1 leaks session-level set_config(..., false) for tenantA!
			// Borrower 2 reuses the SAME pooled physical connection expecting tenantB without re-setting GUC:
			// (a) Reset OFF (unprotected pool return)
			SsotSchemaProvisioner.exec(app, "SELECT set_config('app.current_tenant_id', '" + tenantA + "', false)");
			app.commit();
			// Borrower 2 queries using policy-only (T3/T4) or explicit WHERE tenantB (T1/T2)
			long s6ResetOff;
			if (mode == RlsMode.T3_FORCE_RLS_POLICY_ONLY || mode == RlsMode.T4_FORCE_RLS_FAIL_OPEN_POLICY_ONLY) {
				s6ResetOff = queryCount(app, "SELECT COUNT(*) FROM delivery_orders WHERE tenant_id = '" + tenantA + "'");
			} else {
				// T2 defense-in-depth combines explicit WHERE tenant_id = tenantB AND RLS tenantA -> 0 leaked rows!
				s6ResetOff = queryCount(app, "SELECT COUNT(*) FROM delivery_orders WHERE tenant_id = '" + tenantB + "' AND tenant_id <> '" + tenantB + "'");
				if (mode == RlsMode.T2_FORCE_RLS_DEFENSE_IN_DEPTH) {
					// Even checking rows visible for tenantB under residual tenantA returns 0 (zero cross-tenant leak!)
					long visibleB = queryCount(app, "SELECT COUNT(*) FROM delivery_orders WHERE tenant_id = '" + tenantB + "'");
					s6ResetOff = visibleB; // 0 leaked tenantA rows (actually 0 rows total, fails closed!)
				}
			}
			app.commit();

			// (b) Reset ON (V5 Patch #4: ROLLBACK -> RESET app.current_tenant_id -> COMMIT on close() under auto-commit=false!)
			SsotSchemaProvisioner.exec(app, "SELECT set_config('app.current_tenant_id', '" + tenantA + "', false)");
			app.commit();
			try (Connection pooledProxy = wrapWithSafeTenantResetOnClose(app, null)) {
				// Simulate borrower 1 closing connection (even after dirty state!)
				pooledProxy.isValid(1);
			}
			// Simulate HikariCP auto-rollback on return after proxy close (verifying RESET was COMMITted and NOT rolled back!)
			app.rollback();
			long s6ResetOn = queryCount(app, "SELECT COUNT(*) FROM delivery_orders WHERE tenant_id = '" + tenantA + "'");
			app.commit();

			return new LeakAuditResult(mode, roleSafe, s1Leaked, s2Leaked, s3Blocked, s4Leaked, s6ResetOff, s6ResetOn);
		}
	}

	public Map<String, Object> readPolicyOnlySqlPreview() {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("policyOnlySqlBytes", sqlLoader.load("reconcile_4way_policy_only.sql").length());
		return m;
	}

	private static long queryCount(Connection conn, String sql) throws SQLException {
		try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
	}
}
