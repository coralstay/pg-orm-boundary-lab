// ---
// title: settlebook-was-batch/sql/DemoDatasetSeeder
// description: '라이브 Cloud Run Service/Job 검증을 위해 2개 테넌트(일치/불일치) 4자 대사 표본을 원시 SQL로 멱등 시딩하는 시더'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 신규 전용 GCP 프로젝트 배포 직후 03:00 KST 마감 배치 실행 시 실제 4자 대사(일치 + 불일치 탐지)가
//   종단 간 동작함을 검증할 멱등 표본 데이터가 필요하다.
// [동작] ON CONFLICT DO NOTHING 원시 SQL로 CHICKEN_KING(100% 4자 일치 25건 + 취소 역분개 3건)과
//   BURGER_LAB(일치 10건 + 원장 누락 1건 + 미전송 전표 1건 + PG 차액 1건)을 멱등 적재한다.
// [확인] DailyCutoffBatchJobIntegrationTest 및 Cloud Run Job 라이브 실행 로그로 검증한다.
// [한계] 상용 고객사 전환 시 SETTLEBOOK_WAS_SEED_DEMO=false로 비활성화한다.

package com.settlebook.was.sql;

import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DemoDatasetSeeder {

	public static final UUID TENANT_MATCHED_ID = UUID.nameUUIDFromBytes("was-demo-chicken-king".getBytes(StandardCharsets.UTF_8));
	public static final UUID TENANT_MISMATCH_ID = UUID.nameUUIDFromBytes("was-demo-burger-lab".getBytes(StandardCharsets.UTF_8));

	private final JdbcClient jdbcClient;
	private final SqlResourceLoader sqlLoader;

	public DemoDatasetSeeder(JdbcClient jdbcClient, SqlResourceLoader sqlLoader) {
		this.jdbcClient = jdbcClient;
		this.sqlLoader = sqlLoader;
	}

	@Transactional
	public void seedForBusinessDate(LocalDate businessDate) {
		Instant now = Instant.now();
		upsertTenant(TENANT_MATCHED_ID, "CHICKEN_KING", "치킨킹 프랜차이즈 (4자 일치 표본)", now);
		upsertTenant(TENANT_MISMATCH_ID, "BURGER_LAB", "버거랩 프랜차이즈 (불일치 탐지 표본)", now);

		// Tenant 1: 25 clean completed orders + 3 cancelled orders with exact reversals => 100% MATCHED
		for (int i = 1; i <= 25; i++) {
			String extId = "CK-" + businessDate + "-" + String.format("%04d", i);
			UUID orderId = stableUuid("ord:" + extId);
			long amt = 18_000L + (i * 500L);
			insertOrder(orderId, TENANT_MATCHED_ID, businessDate, extId, i % 2 == 0 ? "BAEMIN" : "COUPANG_EATS", "COMPLETED", amt, now);
			insertLedger(stableUuid("ldg:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "ORIGINAL", amt, now);
			insertVoucher(stableUuid("vch:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "SENT", amt, now);
			insertPg(stableUuid("pg:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "TOSS_PG", amt, now);
		}
		for (int i = 1; i <= 3; i++) {
			String extId = "CK-CANCEL-" + businessDate + "-" + i;
			UUID orderId = stableUuid("ord:" + extId);
			long amt = 22_000L;
			insertOrder(orderId, TENANT_MATCHED_ID, businessDate, extId, "BAEMIN", "CANCELLED", amt, now);
			insertLedger(stableUuid("ldg-orig:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "ORIGINAL", amt, now);
			insertLedger(stableUuid("ldg-rev:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "REVERSAL", -amt, now);
			insertVoucher(stableUuid("vch-orig:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "SENT", amt, now);
			insertVoucher(stableUuid("vch-rev:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "SENT", -amt, now);
			insertPg(stableUuid("pg-orig:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "TOSS_PG", amt, now);
			insertPg(stableUuid("pg-rev:" + extId), TENANT_MATCHED_ID, businessDate, orderId, "TOSS_PG", -amt, now);
		}

		// Tenant 2: 10 clean orders + 3 intentional discrepancies (missing ledger, unsent voucher, PG -1,500 KRW)
		for (int i = 1; i <= 10; i++) {
			String extId = "BL-" + businessDate + "-" + String.format("%04d", i);
			UUID orderId = stableUuid("ord:" + extId);
			long amt = 15_000L;
			insertOrder(orderId, TENANT_MISMATCH_ID, businessDate, extId, "BAEMIN", "COMPLETED", amt, now);
			insertLedger(stableUuid("ldg:" + extId), TENANT_MISMATCH_ID, businessDate, orderId, "ORIGINAL", amt, now);
			insertVoucher(stableUuid("vch:" + extId), TENANT_MISMATCH_ID, businessDate, orderId, "SENT", amt, now);
			insertPg(stableUuid("pg:" + extId), TENANT_MISMATCH_ID, businessDate, orderId, "NICE_PG", amt, now);
		}
		// Discrepancy 1: missing ledger
		String disc1 = "BL-DISC-NO-LEDGER-" + businessDate;
		UUID d1Id = stableUuid("ord:" + disc1);
		insertOrder(d1Id, TENANT_MISMATCH_ID, businessDate, disc1, "BAEMIN", "COMPLETED", 20_000L, now);
		insertVoucher(stableUuid("vch:" + disc1), TENANT_MISMATCH_ID, businessDate, d1Id, "SENT", 20_000L, now);
		insertPg(stableUuid("pg:" + disc1), TENANT_MISMATCH_ID, businessDate, d1Id, "NICE_PG", 20_000L, now);

		// Discrepancy 2: unsent voucher (FAILED)
		String disc2 = "BL-DISC-UNSENT-VCH-" + businessDate;
		UUID d2Id = stableUuid("ord:" + disc2);
		insertOrder(d2Id, TENANT_MISMATCH_ID, businessDate, disc2, "COUPANG_EATS", "COMPLETED", 30_000L, now);
		insertLedger(stableUuid("ldg:" + disc2), TENANT_MISMATCH_ID, businessDate, d2Id, "ORIGINAL", 30_000L, now);
		insertVoucher(stableUuid("vch:" + disc2), TENANT_MISMATCH_ID, businessDate, d2Id, "FAILED", 30_000L, null);
		insertPg(stableUuid("pg:" + disc2), TENANT_MISMATCH_ID, businessDate, d2Id, "NICE_PG", 30_000L, now);

		// Discrepancy 3: PG short payout by 1,500 KRW
		String disc3 = "BL-DISC-PG-SHORT-" + businessDate;
		UUID d3Id = stableUuid("ord:" + disc3);
		insertOrder(d3Id, TENANT_MISMATCH_ID, businessDate, disc3, "BAEMIN", "COMPLETED", 25_000L, now);
		insertLedger(stableUuid("ldg:" + disc3), TENANT_MISMATCH_ID, businessDate, d3Id, "ORIGINAL", 25_000L, now);
		insertVoucher(stableUuid("vch:" + disc3), TENANT_MISMATCH_ID, businessDate, d3Id, "SENT", 25_000L, now);
		insertPg(stableUuid("pg:" + disc3), TENANT_MISMATCH_ID, businessDate, d3Id, "NICE_PG", 23_500L, now);
	}

	private void upsertTenant(UUID id, String code, String tenantName, Instant createdAt) {
		jdbcClient.sql(sqlLoader.load("sql/write/upsert_tenant.sql"))
			.param("id", id)
			.param("code", code)
			.param("tenantName", tenantName)
			.param("status", "ACTIVE")
			.param("createdAt", Timestamp.from(createdAt))
			.update();
	}

	private void insertOrder(UUID id, UUID tenantId, LocalDate businessDate, String extId, String platform, String status, long amt, Instant createdAt) {
		jdbcClient.sql(sqlLoader.load("sql/write/insert_order.sql"))
			.param("id", id)
			.param("tenantId", tenantId)
			.param("businessDate", Date.valueOf(businessDate))
			.param("externalOrderId", extId)
			.param("platformCode", platform)
			.param("orderStatus", status)
			.param("netPaymentKrw", amt)
			.param("createdAt", Timestamp.from(createdAt))
			.update();
	}

	private void insertLedger(UUID id, UUID tenantId, LocalDate businessDate, UUID orderId, String entryType, long amt, Instant postedAt) {
		jdbcClient.sql(sqlLoader.load("sql/write/insert_ledger.sql"))
			.param("id", id)
			.param("tenantId", tenantId)
			.param("businessDate", Date.valueOf(businessDate))
			.param("orderId", orderId)
			.param("entryType", entryType)
			.param("netLedgerKrw", amt)
			.param("postedAt", Timestamp.from(postedAt))
			.update();
	}

	private void insertVoucher(UUID id, UUID tenantId, LocalDate businessDate, UUID orderId, String status, long amt, Instant sentAt) {
		jdbcClient.sql(sqlLoader.load("sql/write/insert_voucher.sql"))
			.param("id", id)
			.param("tenantId", tenantId)
			.param("businessDate", Date.valueOf(businessDate))
			.param("orderId", orderId)
			.param("voucherStatus", status)
			.param("amountKrw", amt)
			.param("sentAt", sentAt == null ? null : Timestamp.from(sentAt))
			.update();
	}

	private void insertPg(UUID id, UUID tenantId, LocalDate businessDate, UUID orderId, String provider, long amt, Instant settledAt) {
		jdbcClient.sql(sqlLoader.load("sql/write/insert_pg_settlement.sql"))
			.param("id", id)
			.param("tenantId", tenantId)
			.param("businessDate", Date.valueOf(businessDate))
			.param("orderId", orderId)
			.param("pgProvider", provider)
			.param("payoutKrw", amt)
			.param("settledAt", Timestamp.from(settledAt))
			.update();
	}

	private static UUID stableUuid(String seed) {
		return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
	}
}
