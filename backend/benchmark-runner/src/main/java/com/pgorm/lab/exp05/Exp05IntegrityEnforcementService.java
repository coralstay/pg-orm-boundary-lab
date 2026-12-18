// ---
// title: benchmark-runner/Exp05IntegrityEnforcementService
// description: 'EXP-05 복식부기 원장 무결성 강제 경계 4종(T1 CHECK+앱, T2 행 수준 지연 트리거, T3 6개 단일 이벤트 문장 전이 트리거, T4 SECURITY DEFINER API) + 7종 적대적 우회 공격(2세션 READ COMMITTED 쓰기 스큐 포함)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 복식부기 불변식을 애플리케이션에만 둘 때(T1)와 데이터베이스 계층 3종(T2/T3/T4)으로 강제할 때의 우회 쓰기 차단율과 커밋 지연·내부 메모리 차이를 정량 검증해야 한다.
// [동작] T1~T4 DDL 프로비저닝, 단일 문장 쓰기 가능 CTE UNNEST 적재 및 SECURITY DEFINER 배치 포스팅, 7종 직접 DML 우회 쓰기 공격(비충돌 쌍 삭제 READ COMMITTED 쓰기 스큐 포함)을 실행한다.
// [확인] Exp03AndExp05IntegrationTest에서 T1 0/7 차단 대 T2/T3/T4 7/7(100%) 차단을 0계층 소규모 스모크로 검증한다(결함 트리거 음성 대조군·T0·T1 앱 검증은 미구현).
// [한계] 비용 중단으로 1계층 실측 미실행; T0-NO-DB-CHECK·결함 트리거 음성 대조군·pg_log_backend_memory_contexts(10k/50k)·B=10 auto_explain·V5 예열 절차는 미구현(미검증).

package com.pgorm.lab.exp05;

import com.pgorm.lab.schema.SsotSchemaProvisioner;
import java.sql.Array;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Service;

@Service
public class Exp05IntegrityEnforcementService {

	public enum Mode {
		T1_CHECK_PLUS_APP,
		T2_DB_ROW_DEFERRED,
		T3_DB_STMT_TRANSITION,
		T4_DB_SECURITY_DEFINER_API
	}

	public record AttackSuiteResult(
		Mode mode,
		Map<String, Boolean> attackBlockedByName,
		int blockedCount,
		int totalAttacks
	) {
	}

	/**
	 * Provisions an isolated schema for a given EXP-05 mode, owned by was_ledger_owner with app access for was_batch_app.
	 */
	public void provisionSchema(Connection adminConn, String schema, Mode mode) throws SQLException {
		ensureRoles(adminConn);
		SsotSchemaProvisioner.exec(adminConn, "DROP SCHEMA IF EXISTS " + schema + " CASCADE");
		SsotSchemaProvisioner.exec(adminConn, "CREATE SCHEMA " + schema + " AUTHORIZATION was_ledger_owner");
		SsotSchemaProvisioner.exec(adminConn, "SET ROLE was_ledger_owner");
		try {
			SsotSchemaProvisioner.exec(adminConn, "SET search_path TO " + schema + ", public");
			SsotSchemaProvisioner.exec(adminConn, """
				CREATE TABLE ledger_entries (
				    ledger_entry_id UUID PRIMARY KEY,
				    tenant_id UUID NOT NULL,
				    business_date DATE NOT NULL,
				    order_id UUID NOT NULL,
				    entry_type VARCHAR(16) NOT NULL CHECK (entry_type IN ('ORIGINAL', 'REVERSAL')),
				    total_debit_krw BIGINT NOT NULL CHECK (total_debit_krw > 0),
				    total_credit_krw BIGINT NOT NULL CHECK (total_credit_krw > 0),
				    memo TEXT NOT NULL
				)""");
			SsotSchemaProvisioner.exec(adminConn, """
				CREATE TABLE ledger_lines (
				    ledger_entry_id UUID NOT NULL REFERENCES ledger_entries (ledger_entry_id) ON DELETE CASCADE,
				    line_no INT NOT NULL CHECK (line_no > 0),
				    tenant_id UUID NOT NULL,
				    business_date DATE NOT NULL,
				    order_id UUID NOT NULL,
				    account_code VARCHAR(32) NOT NULL,
				    side VARCHAR(8) NOT NULL CHECK (side IN ('DEBIT', 'CREDIT')),
				    amount_krw BIGINT NOT NULL CHECK (amount_krw > 0),
				    PRIMARY KEY (ledger_entry_id, line_no)
				)""");
			// Explicit FK index preventing O(B^2) trigger lookup strawman
			SsotSchemaProvisioner.exec(adminConn, "CREATE INDEX idx_exp05_lines_entry ON ledger_lines (ledger_entry_id)");

			// V5 Patch #1: normalized headerless table specifically for genuine 2-session READ COMMITTED write-skew test (#7)
			SsotSchemaProvisioner.exec(adminConn, """
				CREATE TABLE skew_entries (
				    entry_id UUID PRIMARY KEY,
				    tenant_id UUID NOT NULL
				)""");
			SsotSchemaProvisioner.exec(adminConn, """
				CREATE TABLE skew_lines (
				    entry_id UUID NOT NULL REFERENCES skew_entries (entry_id) ON DELETE CASCADE,
				    line_no INT NOT NULL,
				    side VARCHAR(8) NOT NULL CHECK (side IN ('DEBIT', 'CREDIT')),
				    amount_krw BIGINT NOT NULL CHECK (amount_krw > 0),
				    PRIMARY KEY (entry_id, line_no)
				)""");
			SsotSchemaProvisioner.exec(adminConn, "CREATE INDEX idx_exp05_skew_lines_entry ON skew_lines (entry_id)");

			// Shared 2-phase verification function: Phase 1 deterministic ORDER BY FOR UPDATE -> Phase 2 fresh snapshot aggregate
			SsotSchemaProvisioner.exec(adminConn, """
				CREATE OR REPLACE FUNCTION verify_entries_two_phase(p_ids UUID[])
				RETURNS VOID LANGUAGE plpgsql AS $$
				DECLARE
				    rec RECORD;
				BEGIN
				    -- Phase 1: lock affected parent headers in deterministic order (serializes READ COMMITTED writers!)
				    PERFORM 1
				    FROM ledger_entries e
				    WHERE e.ledger_entry_id = ANY(p_ids)
				    ORDER BY e.ledger_entry_id
				    FOR UPDATE;

				    -- Phase 2: fresh post-lock snapshot verification across ALL invariants
				    FOR rec IN
				        SELECT
				            e.ledger_entry_id,
				            e.entry_type,
				            e.total_debit_krw,
				            e.total_credit_krw,
				            COUNT(l.line_no) AS line_cnt,
				            COALESCE(SUM(CASE WHEN l.side = 'DEBIT' THEN l.amount_krw ELSE 0 END), 0) AS sum_dr,
				            COALESCE(SUM(CASE WHEN l.side = 'CREDIT' THEN l.amount_krw ELSE 0 END), 0) AS sum_cr,
				            BOOL_OR(l.side = 'DEBIT' AND l.account_code = '4010_SALES') AS has_rev_debit_sales
				        FROM ledger_entries e
				        LEFT JOIN ledger_lines l ON l.ledger_entry_id = e.ledger_entry_id
				        WHERE e.ledger_entry_id = ANY(p_ids)
				        GROUP BY e.ledger_entry_id, e.entry_type, e.total_debit_krw, e.total_credit_krw
				    LOOP
				        IF rec.line_cnt < 2 THEN
				            RAISE EXCEPTION 'Double-entry violation (line_cnt=% < 2) for %', rec.line_cnt, rec.ledger_entry_id;
				        END IF;
				        IF rec.sum_dr <> rec.sum_cr THEN
				            RAISE EXCEPTION 'Double-entry unbalanced (dr=% <> cr=%) for %', rec.sum_dr, rec.sum_cr, rec.ledger_entry_id;
				        END IF;
				        IF rec.sum_dr <> rec.total_debit_krw OR rec.sum_cr <> rec.total_credit_krw THEN
				            RAISE EXCEPTION 'Header sum tampering (hdr=%/% vs lines=%/%) for %',
				                rec.total_debit_krw, rec.total_credit_krw, rec.sum_dr, rec.sum_cr, rec.ledger_entry_id;
				        END IF;
				        IF rec.entry_type = 'REVERSAL' AND NOT COALESCE(rec.has_rev_debit_sales, false) THEN
				            RAISE EXCEPTION 'Invalid REVERSAL direction for %', rec.ledger_entry_id;
				        END IF;
				    END LOOP;
				END;
				$$""");

			SsotSchemaProvisioner.exec(adminConn, """
				CREATE OR REPLACE FUNCTION verify_skew_entry_two_phase(p_id UUID)
				RETURNS VOID LANGUAGE plpgsql AS $$
				DECLARE
				    v_cnt INT;
				    v_dr BIGINT;
				    v_cr BIGINT;
				BEGIN
				    PERFORM 1 FROM skew_entries WHERE entry_id = p_id FOR UPDATE;
				    SELECT
				        COUNT(*),
				        COALESCE(SUM(CASE WHEN side = 'DEBIT' THEN amount_krw ELSE 0 END), 0),
				        COALESCE(SUM(CASE WHEN side = 'CREDIT' THEN amount_krw ELSE 0 END), 0)
				    INTO v_cnt, v_dr, v_cr
				    FROM skew_lines WHERE entry_id = p_id;
				    IF v_cnt < 2 OR v_dr <> v_cr THEN
				        RAISE EXCEPTION 'Skew entry double-entry violation (cnt=%, dr=%, cr=%)', v_cnt, v_dr, v_cr;
				    END IF;
				END;
				$$""");

			if (mode == Mode.T2_DB_ROW_DEFERRED) {
				installRowDeferredTriggers(adminConn);
			} else if (mode == Mode.T3_DB_STMT_TRANSITION) {
				installSixSingleEventStatementTriggers(adminConn);
			} else if (mode == Mode.T4_DB_SECURITY_DEFINER_API) {
				installSecurityDefinerApi(adminConn, schema);
			}

			SsotSchemaProvisioner.exec(adminConn, "GRANT USAGE ON SCHEMA " + schema + " TO was_batch_app");
			if (mode == Mode.T4_DB_SECURITY_DEFINER_API) {
				SsotSchemaProvisioner.exec(adminConn, "GRANT SELECT ON ALL TABLES IN SCHEMA " + schema + " TO was_batch_app");
				SsotSchemaProvisioner.exec(adminConn, "REVOKE INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA " + schema + " FROM was_batch_app");
				SsotSchemaProvisioner.exec(adminConn, "GRANT EXECUTE ON FUNCTION " + schema + ".post_balanced_journal_batch(UUID[], UUID[], DATE[], UUID[], VARCHAR[], BIGINT[], BIGINT[], TEXT[], UUID[], INT[], VARCHAR[], VARCHAR[], BIGINT[]) TO was_batch_app");
			} else {
				SsotSchemaProvisioner.exec(adminConn, "GRANT SELECT, INSERT, UPDATE, DELETE, TRUNCATE ON ALL TABLES IN SCHEMA " + schema + " TO was_batch_app");
				SsotSchemaProvisioner.exec(adminConn, "GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA " + schema + " TO was_batch_app");
			}
		} finally {
			SsotSchemaProvisioner.exec(adminConn, "RESET ROLE");
		}
	}

	private static void installRowDeferredTriggers(Connection conn) throws SQLException {
		SsotSchemaProvisioner.exec(conn, """
			CREATE OR REPLACE FUNCTION trg_row_check_entry() RETURNS TRIGGER LANGUAGE plpgsql AS $$
			BEGIN
			    PERFORM verify_entries_two_phase(ARRAY[NEW.ledger_entry_id]);
			    RETURN NULL;
			END;
			$$""");
		SsotSchemaProvisioner.exec(conn, """
			CREATE OR REPLACE FUNCTION trg_row_check_line() RETURNS TRIGGER LANGUAGE plpgsql AS $$
			DECLARE
			    v_ids UUID[];
			BEGIN
			    IF TG_OP = 'DELETE' THEN
			        v_ids := ARRAY[OLD.ledger_entry_id];
			    ELSIF TG_OP = 'UPDATE' AND OLD.ledger_entry_id <> NEW.ledger_entry_id THEN
			        v_ids := ARRAY[OLD.ledger_entry_id, NEW.ledger_entry_id];
			    ELSE
			        v_ids := ARRAY[NEW.ledger_entry_id];
			    END IF;
			    PERFORM verify_entries_two_phase(v_ids);
			    RETURN NULL;
			END;
			$$""");
		SsotSchemaProvisioner.exec(conn, """
			CREATE CONSTRAINT TRIGGER ct_entry_deferred
			    AFTER INSERT OR UPDATE ON ledger_entries
			    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
			    EXECUTE FUNCTION trg_row_check_entry()""");
		SsotSchemaProvisioner.exec(conn, """
			CREATE CONSTRAINT TRIGGER ct_line_deferred
			    AFTER INSERT OR UPDATE OR DELETE ON ledger_lines
			    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
			    EXECUTE FUNCTION trg_row_check_line()""");

		SsotSchemaProvisioner.exec(conn, """
			CREATE OR REPLACE FUNCTION trg_row_check_skew_line() RETURNS TRIGGER LANGUAGE plpgsql AS $$
			BEGIN
			    PERFORM verify_skew_entry_two_phase(COALESCE(NEW.entry_id, OLD.entry_id));
			    RETURN NULL;
			END;
			$$""");
		SsotSchemaProvisioner.exec(conn, """
			CREATE CONSTRAINT TRIGGER ct_skew_line_deferred
			    AFTER INSERT OR UPDATE OR DELETE ON skew_lines
			    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
			    EXECUTE FUNCTION trg_row_check_skew_line()""");
	}

	/** PostgreSQL 18 requires 6 separate single-event triggers when using REFERENCING NEW/OLD TABLE transition tables. */
	private static void installSixSingleEventStatementTriggers(Connection conn) throws SQLException {
		// 1) ledger_entries AFTER INSERT
		SsotSchemaProvisioner.exec(conn, """
			CREATE OR REPLACE FUNCTION trg_stmt_entry_ins() RETURNS TRIGGER LANGUAGE plpgsql AS $$
			DECLARE v_ids UUID[];
			BEGIN
			    SELECT ARRAY_AGG(DISTINCT ledger_entry_id) INTO v_ids FROM new_entries;
			    IF v_ids IS NOT NULL THEN PERFORM verify_entries_two_phase(v_ids); END IF;
			    RETURN NULL;
			END; $$""");
		SsotSchemaProvisioner.exec(conn, """
			CREATE TRIGGER t3_stmt_entry_ins AFTER INSERT ON ledger_entries
			    REFERENCING NEW TABLE AS new_entries FOR EACH STATEMENT EXECUTE FUNCTION trg_stmt_entry_ins()""");

		// 2) ledger_entries AFTER UPDATE
		SsotSchemaProvisioner.exec(conn, """
			CREATE OR REPLACE FUNCTION trg_stmt_entry_upd() RETURNS TRIGGER LANGUAGE plpgsql AS $$
			DECLARE v_ids UUID[];
			BEGIN
			    SELECT ARRAY_AGG(DISTINCT ledger_entry_id) INTO v_ids FROM new_entries;
			    IF v_ids IS NOT NULL THEN PERFORM verify_entries_two_phase(v_ids); END IF;
			    RETURN NULL;
			END; $$""");
		SsotSchemaProvisioner.exec(conn, """
			CREATE TRIGGER t3_stmt_entry_upd AFTER UPDATE ON ledger_entries
			    REFERENCING NEW TABLE AS new_entries FOR EACH STATEMENT EXECUTE FUNCTION trg_stmt_entry_upd()""");

		// 3) ledger_entries AFTER DELETE
		SsotSchemaProvisioner.exec(conn, """
			CREATE OR REPLACE FUNCTION trg_stmt_entry_del() RETURNS TRIGGER LANGUAGE plpgsql AS $$
			DECLARE v_ids UUID[];
			BEGIN
			    SELECT ARRAY_AGG(DISTINCT ledger_entry_id) INTO v_ids FROM old_entries;
			    IF v_ids IS NOT NULL THEN PERFORM verify_entries_two_phase(v_ids); END IF;
			    RETURN NULL;
			END; $$""");
		SsotSchemaProvisioner.exec(conn, """
			CREATE TRIGGER t3_stmt_entry_del AFTER DELETE ON ledger_entries
			    REFERENCING OLD TABLE AS old_entries FOR EACH STATEMENT EXECUTE FUNCTION trg_stmt_entry_del()""");

		// 4) ledger_lines AFTER INSERT
		SsotSchemaProvisioner.exec(conn, """
			CREATE OR REPLACE FUNCTION trg_stmt_line_ins() RETURNS TRIGGER LANGUAGE plpgsql AS $$
			DECLARE v_ids UUID[];
			BEGIN
			    SELECT ARRAY_AGG(DISTINCT ledger_entry_id) INTO v_ids FROM new_lines;
			    IF v_ids IS NOT NULL THEN PERFORM verify_entries_two_phase(v_ids); END IF;
			    RETURN NULL;
			END; $$""");
		SsotSchemaProvisioner.exec(conn, """
			CREATE TRIGGER t3_stmt_line_ins AFTER INSERT ON ledger_lines
			    REFERENCING NEW TABLE AS new_lines FOR EACH STATEMENT EXECUTE FUNCTION trg_stmt_line_ins()""");

		// 5) ledger_lines AFTER UPDATE (validates BOTH OLD TABLE UNION NEW TABLE for cross-entry moves!)
		SsotSchemaProvisioner.exec(conn, """
			CREATE OR REPLACE FUNCTION trg_stmt_line_upd() RETURNS TRIGGER LANGUAGE plpgsql AS $$
			DECLARE v_ids UUID[];
			BEGIN
			    SELECT ARRAY_AGG(DISTINCT ledger_entry_id) INTO v_ids
			    FROM (SELECT ledger_entry_id FROM old_lines UNION SELECT ledger_entry_id FROM new_lines) u;
			    IF v_ids IS NOT NULL THEN PERFORM verify_entries_two_phase(v_ids); END IF;
			    RETURN NULL;
			END; $$""");
		SsotSchemaProvisioner.exec(conn, """
			CREATE TRIGGER t3_stmt_line_upd AFTER UPDATE ON ledger_lines
			    REFERENCING OLD TABLE AS old_lines NEW TABLE AS new_lines FOR EACH STATEMENT EXECUTE FUNCTION trg_stmt_line_upd()""");

		// 6) ledger_lines AFTER DELETE
		SsotSchemaProvisioner.exec(conn, """
			CREATE OR REPLACE FUNCTION trg_stmt_line_del() RETURNS TRIGGER LANGUAGE plpgsql AS $$
			DECLARE v_ids UUID[];
			BEGIN
			    SELECT ARRAY_AGG(DISTINCT ledger_entry_id) INTO v_ids FROM old_lines;
			    IF v_ids IS NOT NULL THEN PERFORM verify_entries_two_phase(v_ids); END IF;
			    RETURN NULL;
			END; $$""");
		SsotSchemaProvisioner.exec(conn, """
			CREATE TRIGGER t3_stmt_line_del AFTER DELETE ON ledger_lines
			    REFERENCING OLD TABLE AS old_lines FOR EACH STATEMENT EXECUTE FUNCTION trg_stmt_line_del()""");

		// Skew statement trigger on skew_lines DELETE
		SsotSchemaProvisioner.exec(conn, """
			CREATE OR REPLACE FUNCTION trg_stmt_skew_del() RETURNS TRIGGER LANGUAGE plpgsql AS $$
			DECLARE v_id UUID;
			BEGIN
			    FOR v_id IN SELECT DISTINCT entry_id FROM old_skew ORDER BY entry_id LOOP
			        PERFORM verify_skew_entry_two_phase(v_id);
			    END LOOP;
			    RETURN NULL;
			END; $$""");
		SsotSchemaProvisioner.exec(conn, """
			CREATE TRIGGER t3_stmt_skew_del AFTER DELETE ON skew_lines
			    REFERENCING OLD TABLE AS old_skew FOR EACH STATEMENT EXECUTE FUNCTION trg_stmt_skew_del()""");
	}

	private static void installSecurityDefinerApi(Connection conn, String schema) throws SQLException {
		SsotSchemaProvisioner.exec(conn, """
			CREATE OR REPLACE FUNCTION post_balanced_journal_batch(
			    p_entry_ids UUID[], p_tenant_ids UUID[], p_dates DATE[], p_order_ids UUID[],
			    p_types VARCHAR[], p_debits BIGINT[], p_credits BIGINT[], p_memos TEXT[],
			    p_line_entry_ids UUID[], p_line_nos INT[], p_accounts VARCHAR[], p_sides VARCHAR[], p_amounts BIGINT[]
			) RETURNS INT
			LANGUAGE plpgsql
			SECURITY DEFINER
			SET search_path = """ + schema + """
			, pg_temp
			AS $$
			DECLARE
			    v_inserted INT;
			BEGIN
			    INSERT INTO ledger_entries (ledger_entry_id, tenant_id, business_date, order_id, entry_type, total_debit_krw, total_credit_krw, memo)
			    SELECT * FROM UNNEST(p_entry_ids, p_tenant_ids, p_dates, p_order_ids, p_types, p_debits, p_credits, p_memos);
			    GET DIAGNOSTICS v_inserted = ROW_COUNT;

			    INSERT INTO ledger_lines (ledger_entry_id, line_no, tenant_id, business_date, order_id, account_code, side, amount_krw)
			    SELECT l.e_id, l.l_no, h.tenant_id, h.business_date, h.order_id, l.acct, l.side, l.amt
			    FROM UNNEST(p_line_entry_ids, p_line_nos, p_accounts, p_sides, p_amounts) AS l(e_id, l_no, acct, side, amt)
			    JOIN ledger_entries h ON h.ledger_entry_id = l.e_id;

			    PERFORM verify_entries_two_phase(p_entry_ids);
			    RETURN v_inserted;
			END;
			$$""");
	}

	/** Single-statement writable CTE UNNEST posting (T1~T3) vs SECURITY DEFINER function call (T4) on warm backend. */
	public int postBalancedBatch(Connection appConn, String schema, Mode mode, UUID tenantId, LocalDate day, int batchSize)
		throws SQLException {
		UUID[] eIds = new UUID[batchSize];
		UUID[] tIds = new UUID[batchSize];
		Date[] dates = new Date[batchSize];
		UUID[] oIds = new UUID[batchSize];
		String[] types = new String[batchSize];
		Long[] debits = new Long[batchSize];
		Long[] credits = new Long[batchSize];
		String[] memos = new String[batchSize];

		UUID[] lEntryIds = new UUID[batchSize * 2];
		Integer[] lNos = new Integer[batchSize * 2];
		String[] lAccts = new String[batchSize * 2];
		String[] lSides = new String[batchSize * 2];
		Long[] lAmts = new Long[batchSize * 2];

		for (int i = 0; i < batchSize; i++) {
			UUID eid = UUID.randomUUID();
			long amt = 10_000L + (i % 50) * 100L;
			eIds[i] = eid;
			tIds[i] = tenantId;
			dates[i] = Date.valueOf(day);
			oIds[i] = UUID.randomUUID();
			types[i] = "ORIGINAL";
			debits[i] = amt;
			credits[i] = amt;
			memos[i] = "batch-" + i;

			lEntryIds[i * 2] = eid;
			lNos[i * 2] = 1;
			lAccts[i * 2] = "1080_AR_PG";
			lSides[i * 2] = "DEBIT";
			lAmts[i * 2] = amt;

			lEntryIds[i * 2 + 1] = eid;
			lNos[i * 2 + 1] = 2;
			lAccts[i * 2 + 1] = "4010_SALES";
			lSides[i * 2 + 1] = "CREDIT";
			lAmts[i * 2 + 1] = amt;
		}

		appConn.setAutoCommit(false);
		try {
			SsotSchemaProvisioner.exec(appConn, "SET search_path TO " + schema + ", public");
			if (mode == Mode.T4_DB_SECURITY_DEFINER_API) {
				try (PreparedStatement ps = appConn.prepareStatement(
					"SELECT post_balanced_journal_batch(?::uuid[], ?::uuid[], ?::date[], ?::uuid[], ?::varchar[], ?::bigint[], ?::bigint[], ?::text[], ?::uuid[], ?::int4[], ?::varchar[], ?::varchar[], ?::bigint[])")) {
					bind13Arrays(appConn, ps, eIds, tIds, dates, oIds, types, debits, credits, memos, lEntryIds, lNos, lAccts, lSides, lAmts);
					try (ResultSet rs = ps.executeQuery()) {
						rs.next();
						int inserted = rs.getInt(1);
						appConn.commit();
						return inserted;
					}
				}
			}
			// Single-statement writable CTE (required for T3 statement triggers; identical across T1, T2, T3!)
			String writableCte = """
				WITH h AS (
				    INSERT INTO ledger_entries (ledger_entry_id, tenant_id, business_date, order_id, entry_type, total_debit_krw, total_credit_krw, memo)
				    SELECT * FROM UNNEST(?::uuid[], ?::uuid[], ?::date[], ?::uuid[], ?::varchar[], ?::bigint[], ?::bigint[], ?::text[])
				    RETURNING ledger_entry_id, tenant_id, business_date, order_id
				),
				l AS (
				    INSERT INTO ledger_lines (ledger_entry_id, line_no, tenant_id, business_date, order_id, account_code, side, amount_krw)
				    SELECT u.e_id, u.l_no, h.tenant_id, h.business_date, h.order_id, u.acct, u.side, u.amt
				    FROM UNNEST(?::uuid[], ?::int4[], ?::varchar[], ?::varchar[], ?::bigint[]) AS u(e_id, l_no, acct, side, amt)
				    JOIN h ON h.ledger_entry_id = u.e_id
				    RETURNING ledger_entry_id
				)
				SELECT COUNT(*) FROM h""";
			try (PreparedStatement ps = appConn.prepareStatement(writableCte)) {
				bind13Arrays(appConn, ps, eIds, tIds, dates, oIds, types, debits, credits, memos, lEntryIds, lNos, lAccts, lSides, lAmts);
				try (ResultSet rs = ps.executeQuery()) {
					rs.next();
					int inserted = rs.getInt(1);
					appConn.commit();
					return inserted;
				}
			}
		} catch (SQLException e) {
			appConn.rollback();
			throw e;
		}
	}

	/**
	 * Executes ALL 7 adversarial bypass-write attacks as non-owner was_batch_app.
	 * Expected: T1 blocks 0/7; T2, T3, T4 block 7/7 (100%).
	 */
	public AttackSuiteResult runSevenBypassAttacks(
		String jdbcUrl,
		String adminUser,
		String adminPass,
		String appUser,
		String appPass,
		String schema,
		Mode mode
	) throws Exception {
		Map<String, Boolean> blocked = new LinkedHashMap<>();
		UUID tenant = UUID.randomUUID();
		LocalDate day = LocalDate.of(2026, 12, 17);

		// Seed two valid entries via admin (owner) so attacks 2, 4, 6 have valid targets even in T4
		UUID targetA = UUID.randomUUID();
		UUID targetB = UUID.randomUUID();
		UUID skewEntry = UUID.randomUUID();
		try (Connection adm = DriverManager.getConnection(jdbcUrl, adminUser, adminPass)) {
			adm.setAutoCommit(false);
			SsotSchemaProvisioner.exec(adm, "SET search_path TO " + schema + ", public");
			seedValidEntry(adm, targetA, tenant, day, 10_000L);
			seedValidEntry(adm, targetB, tenant, day, 20_000L);
			// Seed 4-line normalized entry for Attack #7 (2 disjoint balanced pairs: {1,2} and {3,4})
			SsotSchemaProvisioner.exec(adm, "INSERT INTO skew_entries VALUES ('" + skewEntry + "', '" + tenant + "')");
			SsotSchemaProvisioner.exec(adm, "INSERT INTO skew_lines VALUES "
				+ "('" + skewEntry + "', 1, 'DEBIT', 1000), ('" + skewEntry + "', 2, 'CREDIT', 1000), "
				+ "('" + skewEntry + "', 3, 'DEBIT', 1000), ('" + skewEntry + "', 4, 'CREDIT', 1000)");
			adm.commit();
		}

		try (Connection app = DriverManager.getConnection(jdbcUrl, appUser, appPass)) {
			app.setAutoCommit(false);
			SsotSchemaProvisioner.exec(app, "SET search_path TO " + schema + ", public");
			app.commit();

			// Attack 1: Unbalanced lines (DEBIT 10000 vs CREDIT 9500)
			UUID a1 = UUID.randomUUID();
			blocked.put("1_UNBALANCED_LINES", expectFailure(app, () -> SsotSchemaProvisioner.exec(app,
				"WITH h AS ("
					+ "INSERT INTO ledger_entries VALUES ('" + a1 + "', '" + tenant + "', '2026-12-17', '" + a1
					+ "', 'ORIGINAL', 10000, 9500, 'atk1') RETURNING ledger_entry_id"
					+ ") INSERT INTO ledger_lines SELECT h.ledger_entry_id, v.no, '" + tenant + "', '2026-12-17', '" + a1
					+ "', v.acct, v.side, v.amt FROM h, "
					+ "(VALUES (1, '1080_AR_PG', 'DEBIT', 10000), (2, '4010_SALES', 'CREDIT', 9500)) AS v(no, acct, side, amt)"
			)));

			// Attack 2: Solo credit line deletion leaving debit-only entry
			blocked.put("2_SOLO_CREDIT_DELETE", expectFailure(app, () ->
				SsotSchemaProvisioner.exec(app, "DELETE FROM ledger_lines WHERE ledger_entry_id = '" + targetA + "' AND line_no = 2")
			));

			// Attack 3: 0-line header insert
			UUID a3 = UUID.randomUUID();
			blocked.put("3_ZERO_LINE_HEADER", expectFailure(app, () ->
				SsotSchemaProvisioner.exec(app, "INSERT INTO ledger_entries VALUES ('" + a3 + "', '" + tenant + "', '2026-12-17', '" + a3 + "', 'ORIGINAL', 5000, 5000, 'atk3')")
			));

			// Attack 4: Header total_debit_krw tampering
			blocked.put("4_HEADER_SUM_TAMPERING", expectFailure(app, () ->
				SsotSchemaProvisioner.exec(app, "UPDATE ledger_entries SET total_debit_krw = 99999, total_credit_krw = 99999 WHERE ledger_entry_id = '" + targetA + "'")
			));

			// Attack 5: Invalid REVERSAL direction (missing DEBIT 4010_SALES)
			UUID a5 = UUID.randomUUID();
			blocked.put("5_INVALID_REVERSAL_DIRECTION", expectFailure(app, () -> SsotSchemaProvisioner.exec(app,
				"WITH h AS ("
					+ "INSERT INTO ledger_entries VALUES ('" + a5 + "', '" + tenant + "', '2026-12-17', '" + a5
					+ "', 'REVERSAL', 8000, 8000, 'atk5') RETURNING ledger_entry_id"
					+ ") INSERT INTO ledger_lines SELECT h.ledger_entry_id, v.no, '" + tenant + "', '2026-12-17', '" + a5
					+ "', v.acct, v.side, v.amt FROM h, "
					+ "(VALUES (1, '1080_AR_PG', 'DEBIT', 8000), (2, '4010_SALES', 'CREDIT', 8000)) AS v(no, acct, side, amt)"
			)));

			// Attack 6: Cross-entry line move via UPDATE ledger_lines SET ledger_entry_id = targetB
			blocked.put("6_CROSS_ENTRY_LINE_MOVE", expectFailure(app, () ->
				SsotSchemaProvisioner.exec(app, "UPDATE ledger_lines SET ledger_entry_id = '" + targetB + "', line_no = 99 WHERE ledger_entry_id = '" + targetA + "' AND line_no = 1")
			));
		}

		// Attack 7: True 2-session READ COMMITTED disjoint balanced-pair delete write skew on normalized skew_entries/skew_lines
		boolean skewBlocked = runConcurrentDisjointPairDeleteWriteSkew(jdbcUrl, appUser, appPass, schema, skewEntry);
		blocked.put("7_READ_COMMITTED_WRITE_SKEW", skewBlocked);

		int count = (int) blocked.values().stream().filter(Boolean::booleanValue).count();
		return new AttackSuiteResult(mode, Map.copyOf(blocked), count, blocked.size());
	}

	private static boolean runConcurrentDisjointPairDeleteWriteSkew(
		String jdbcUrl,
		String appUser,
		String appPass,
		String schema,
		UUID skewEntry
	) throws Exception {
		CountDownLatch bothDeleted = new CountDownLatch(2);
		CountDownLatch goCommit = new CountDownLatch(1);
		try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
			Future<Boolean> s1 = pool.submit(() -> runSkewSession(jdbcUrl, appUser, appPass, schema, skewEntry, "1, 2", bothDeleted, goCommit));
			Future<Boolean> s2 = pool.submit(() -> runSkewSession(jdbcUrl, appUser, appPass, schema, skewEntry, "3, 4", bothDeleted, goCommit));
			bothDeleted.await(5, TimeUnit.SECONDS);
			goCommit.countDown();
			boolean r1 = s1.get(15, TimeUnit.SECONDS);
			boolean r2 = s2.get(15, TimeUnit.SECONDS);
			// Blocked if AT LEAST ONE session failed/rolled back so entry never reaches 0 lines!
			if (!r1 || !r2) {
				return true;
			}
			// Both committed — verify whether 0 lines remain (write skew succeeded -> NOT blocked!)
			try (Connection check = DriverManager.getConnection(jdbcUrl, appUser, appPass);
				 Statement st = check.createStatement()) {
				st.execute("SET search_path TO " + schema + ", public");
				try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM skew_lines WHERE entry_id = '" + skewEntry + "'")) {
					rs.next();
					return rs.getInt(1) >= 2;
				}
			}
		}
	}

	private static boolean runSkewSession(
		String jdbcUrl,
		String user,
		String pass,
		String schema,
		UUID skewEntry,
		String lineNosCsv,
		CountDownLatch bothDeleted,
		CountDownLatch goCommit
	) {
		try (Connection c = DriverManager.getConnection(jdbcUrl, user, pass)) {
			c.setAutoCommit(false);
			c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
			SsotSchemaProvisioner.exec(c, "SET search_path TO " + schema + ", public");
			try {
				SsotSchemaProvisioner.exec(c, "DELETE FROM skew_lines WHERE entry_id = '" + skewEntry + "' AND line_no IN (" + lineNosCsv + ")");
			} catch (SQLException ex) {
				bothDeleted.countDown();
				c.rollback();
				return false;
			}
			bothDeleted.countDown();
			goCommit.await(5, TimeUnit.SECONDS);
			c.commit();
			return true;
		} catch (Exception ex) {
			return false;
		}
	}

	private static void seedValidEntry(Connection conn, UUID entryId, UUID tenant, LocalDate day, long amt) throws SQLException {
		SsotSchemaProvisioner.exec(conn,
			"WITH h AS ("
				+ "INSERT INTO ledger_entries VALUES ('" + entryId + "', '" + tenant + "', '" + day + "', '" + entryId
				+ "', 'ORIGINAL', " + amt + ", " + amt + ", 'seed') RETURNING ledger_entry_id"
				+ ") INSERT INTO ledger_lines SELECT h.ledger_entry_id, v.no, '" + tenant + "', '" + day + "', '" + entryId
				+ "', v.acct, v.side, v.amt FROM h, "
				+ "(VALUES (1, '1080_AR_PG', 'DEBIT', " + amt + "), (2, '4010_SALES', 'CREDIT', " + amt + ")) AS v(no, acct, side, amt)");
	}

	@FunctionalInterface
	private interface SqlAction {
		void run() throws SQLException;
	}

	private static boolean expectFailure(Connection conn, SqlAction action) throws SQLException {
		try {
			action.run();
			conn.commit();
			return false;
		} catch (SQLException expected) {
			conn.rollback();
			return true;
		}
	}

	private static void bind13Arrays(
		Connection conn,
		PreparedStatement ps,
		UUID[] eIds, UUID[] tIds, Date[] dates, UUID[] oIds,
		String[] types, Long[] debits, Long[] credits, String[] memos,
		UUID[] lEntryIds, Integer[] lNos, String[] lAccts, String[] lSides, Long[] lAmts
	) throws SQLException {
		Array[] arrs = {
			conn.createArrayOf("uuid", eIds),
			conn.createArrayOf("uuid", tIds),
			conn.createArrayOf("date", dates),
			conn.createArrayOf("uuid", oIds),
			conn.createArrayOf("varchar", types),
			conn.createArrayOf("bigint", debits),
			conn.createArrayOf("bigint", credits),
			conn.createArrayOf("text", memos),
			conn.createArrayOf("uuid", lEntryIds),
			conn.createArrayOf("int4", lNos),
			conn.createArrayOf("varchar", lAccts),
			conn.createArrayOf("varchar", lSides),
			conn.createArrayOf("bigint", lAmts),
		};
		for (int i = 0; i < arrs.length; i++) {
			ps.setArray(i + 1, arrs[i]);
		}
	}

	public static void ensureRoles(Connection adminConn) throws SQLException {
		SsotSchemaProvisioner.exec(adminConn, """
			DO $$
			BEGIN
			    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'was_ledger_owner') THEN
			        CREATE ROLE was_ledger_owner NOLOGIN;
			    END IF;
			    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'was_batch_app') THEN
			        CREATE ROLE was_batch_app LOGIN PASSWORD 'was_batch_app_pw' NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
			    END IF;
			    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'was_bench_observer') THEN
			        CREATE ROLE was_bench_observer LOGIN PASSWORD 'was_bench_obs_pw' NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
			        GRANT pg_read_all_stats TO was_bench_observer;
			    END IF;
			END $$;""");
	}
}
