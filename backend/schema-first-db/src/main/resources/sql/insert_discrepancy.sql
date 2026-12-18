-- ---
-- title: schema-first-db/sql/insert_discrepancy
-- description: '탐지된 4자 불일치 행을 JDBC batchUpdate로 일괄 적재하는 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] PostgreSQL 집합 CTE가 추출한 불일치 주문 내역을 JDBC batchUpdate로 일괄 적재한다.
-- [동작] exp_schema_first.reconciliation_discrepancies 테이블에 1건을 바인딩 삽입한다.
-- [확인] SQLFluff 린트 및 SchemaFirstExperimentIntegrationTest로 검증한다.
-- [한계] NamedParameterJdbcTemplate.batchUpdate와 결합해 사용한다.

INSERT INTO exp_schema_first.reconciliation_discrepancies (
    id,
    run_id,
    tenant_id,
    business_date,
    order_id,
    external_order_id,
    discrepancy_type,
    expected_krw,
    actual_krw,
    diff_krw,
    detail,
    created_at
)
VALUES (
    :id,
    :runId,
    :tenantId,
    :businessDate,
    :orderId,
    :externalOrderId,
    :discrepancyType,
    :expectedKrw,
    :actualKrw,
    :diffKrw,
    :detail,
    :createdAt
)
