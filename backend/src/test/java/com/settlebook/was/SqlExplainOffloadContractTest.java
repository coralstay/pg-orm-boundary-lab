// ---
// title: settlebook-was-batch/test/SqlExplainOffloadContractTest
// description: 'PostgreSQL 18 EXPLAIN (FORMAT JSON)으로 4개 키셋 추출 SQL에 DB JOIN·GROUP BY·SORT 연산이 0건임을 증명하는 계약 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] WAS 연산 오프로딩 저장소의 핵심 약속은 "DB에서 4자 조인·집계·디스크 정렬을 수행하지 않고
//   단일 테이블 키셋 인덱스 스캔만 수행한다"는 것이다. 실행 계획 계약 테스트로 이를 수학적으로 증명해야 한다.
// [동작] PostgreSQL 18에 1,200건 데이터를 시딩하고 ANALYZE 후 4개 stream_*_keyset.sql에 EXPLAIN (FORMAT JSON)을 실행해
//   Hash Join/Merge Join/Nested Loop/HashAggregate/GroupAggregate/Sort 노드 0건과 Index Scan 사용을 단언한다.
// [확인] ./gradlew test 실행 시 Testcontainers PostgreSQL 18로 자동 검증된다.
// [한계] 데이터가 극소량(수십 행)이면 플래너가 Seq Scan을 고를 수 있어 1,200행 이상으로 통계(ANALYZE)를 확보한다.

package com.settlebook.was;

import static org.assertj.core.api.Assertions.assertThat;

import com.settlebook.was.sql.RawSqlSettlementRepository;
import com.settlebook.was.sql.SqlResourceLoader;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "settlebook.was.seed-demo-on-startup=false")
@Import(TestcontainersConfiguration.class)
class SqlExplainOffloadContractTest {

	private static final Set<String> FORBIDDEN_DB_COMPUTE_NODES = Set.of(
		"Hash Join",
		"Merge Join",
		"Nested Loop",
		"HashAggregate",
		"GroupAggregate",
		"Sort",
		"Incremental Sort",
		"Materialize",
		"WindowAgg"
	);

	private static final UUID BENCH_TENANT = UUID.nameUUIDFromBytes("explain-contract-tenant".getBytes(StandardCharsets.UTF_8));
	private static final LocalDate BENCH_DATE = LocalDate.of(2026, 12, 16);

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private NamedParameterJdbcTemplate namedJdbc;

	@Autowired
	private SqlResourceLoader sqlLoader;

	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void seedEnoughRowsForPlannerIndexChoice() {
		Integer existing = jdbcTemplate.queryForObject(
			"SELECT count(*) FROM delivery_orders WHERE tenant_id = ? AND business_date = ?",
			Integer.class,
			BENCH_TENANT,
			Date.valueOf(BENCH_DATE)
		);
		if (existing != null && existing >= 1200) {
			return;
		}
		Instant now = Instant.now();
		namedJdbc.update(
			sqlLoader.load("sql/write/upsert_tenant.sql"),
			new MapSqlParameterSource()
				.addValue("id", BENCH_TENANT)
				.addValue("code", "EXPLAIN_BENCH")
				.addValue("tenantName", "EXPLAIN Contract Benchmark Tenant")
				.addValue("status", "ACTIVE")
				.addValue("createdAt", Timestamp.from(now))
		);

		int rows = 1200;
		MapSqlParameterSource[] orderBatch = new MapSqlParameterSource[rows];
		MapSqlParameterSource[] ledgerBatch = new MapSqlParameterSource[rows];
		MapSqlParameterSource[] voucherBatch = new MapSqlParameterSource[rows];
		MapSqlParameterSource[] pgBatch = new MapSqlParameterSource[rows];
		for (int i = 0; i < rows; i++) {
			String extId = "EXPLAIN-" + i;
			UUID orderId = UUID.nameUUIDFromBytes(("exp-ord-" + i).getBytes(StandardCharsets.UTF_8));
			long amt = 10_000L + (i * 100L);
			orderBatch[i] = new MapSqlParameterSource()
				.addValue("id", orderId)
				.addValue("tenantId", BENCH_TENANT)
				.addValue("businessDate", Date.valueOf(BENCH_DATE))
				.addValue("externalOrderId", extId)
				.addValue("platformCode", "BAEMIN")
				.addValue("orderStatus", "COMPLETED")
				.addValue("netPaymentKrw", amt)
				.addValue("createdAt", Timestamp.from(now));
			ledgerBatch[i] = new MapSqlParameterSource()
				.addValue("id", UUID.nameUUIDFromBytes(("exp-ldg-" + i).getBytes(StandardCharsets.UTF_8)))
				.addValue("tenantId", BENCH_TENANT)
				.addValue("businessDate", Date.valueOf(BENCH_DATE))
				.addValue("orderId", orderId)
				.addValue("entryType", "ORIGINAL")
				.addValue("netLedgerKrw", amt)
				.addValue("postedAt", Timestamp.from(now));
			voucherBatch[i] = new MapSqlParameterSource()
				.addValue("id", UUID.nameUUIDFromBytes(("exp-vch-" + i).getBytes(StandardCharsets.UTF_8)))
				.addValue("tenantId", BENCH_TENANT)
				.addValue("businessDate", Date.valueOf(BENCH_DATE))
				.addValue("orderId", orderId)
				.addValue("voucherStatus", "SENT")
				.addValue("amountKrw", amt)
				.addValue("sentAt", Timestamp.from(now));
			pgBatch[i] = new MapSqlParameterSource()
				.addValue("id", UUID.nameUUIDFromBytes(("exp-pg-" + i).getBytes(StandardCharsets.UTF_8)))
				.addValue("tenantId", BENCH_TENANT)
				.addValue("businessDate", Date.valueOf(BENCH_DATE))
				.addValue("orderId", orderId)
				.addValue("pgProvider", "TOSS_PG")
				.addValue("payoutKrw", amt)
				.addValue("settledAt", Timestamp.from(now));
		}
		namedJdbc.batchUpdate(sqlLoader.load("sql/write/insert_order.sql"), orderBatch);
		namedJdbc.batchUpdate(sqlLoader.load("sql/write/insert_ledger.sql"), ledgerBatch);
		namedJdbc.batchUpdate(sqlLoader.load("sql/write/insert_voucher.sql"), voucherBatch);
		namedJdbc.batchUpdate(sqlLoader.load("sql/write/insert_pg_settlement.sql"), pgBatch);

		jdbcTemplate.execute("ANALYZE delivery_orders");
		jdbcTemplate.execute("ANALYZE ledger_entries");
		jdbcTemplate.execute("ANALYZE erp_vouchers");
		jdbcTemplate.execute("ANALYZE pg_settlements");
	}

	@Test
	void allFourKeysetExtractQueriesExecuteWithoutAnyDbJoinAggregationOrSort() {
		List<String> extractSqlPaths = List.of(
			RawSqlSettlementRepository.SQL_STREAM_ORDERS,
			RawSqlSettlementRepository.SQL_STREAM_LEDGERS,
			RawSqlSettlementRepository.SQL_STREAM_VOUCHERS,
			RawSqlSettlementRepository.SQL_STREAM_PG
		);

		for (String sqlPath : extractSqlPaths) {
			String rawSql = sqlLoader.load(sqlPath);
			String explainSql = "EXPLAIN (FORMAT JSON) " + rawSql;
			MapSqlParameterSource params = new MapSqlParameterSource()
				.addValue("tenantId", BENCH_TENANT)
				.addValue("businessDate", Date.valueOf(BENCH_DATE))
				.addValue("lastId", RawSqlSettlementRepository.ZERO_UUID)
				.addValue("pageSize", 200);

			String planJson = namedJdbc.queryForObject(explainSql, params, String.class);
			assertThat(planJson).as("EXPLAIN plan for %s", sqlPath).isNotBlank();

			JsonNode root = objectMapper.readTree(planJson);
			List<String> nodeTypes = new ArrayList<>();
			collectNodeTypes(root.get(0).get("Plan"), nodeTypes);

			assertThat(nodeTypes)
				.as("Forbidden DB compute nodes in %s (plan nodes=%s)", sqlPath, nodeTypes)
				.doesNotContainAnyElementsOf(FORBIDDEN_DB_COMPUTE_NODES);
			assertThat(nodeTypes)
				.as("Keyset extract %s must use Index Scan or Index Only Scan (plan nodes=%s)", sqlPath, nodeTypes)
				.anyMatch(t -> t.contains("Index"));
		}
	}

	private static void collectNodeTypes(JsonNode planNode, List<String> collector) {
		if (planNode == null) {
			return;
		}
		JsonNode nodeType = planNode.get("Node Type");
		if (nodeType != null && nodeType.isString()) {
			collector.add(nodeType.asString());
		}
		JsonNode children = planNode.get("Plans");
		if (children != null && children.isArray()) {
			for (JsonNode child : children) {
				collectNodeTypes(child, collector);
			}
		}
	}
}
