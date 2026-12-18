-- ---
-- title: sql/write/insert_discrepancy
-- description: '자바 WAS가 탐지한 주문별 4자 불일치 항목 JDBC batchUpdate 적재 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 자바 WAS 대사 결과를 단건 루프 대신 JDBC batchUpdate로 한 번에 효율 적재해야 한다.
-- [동작] reconciliation_discrepancies 테이블에 불일치 1건을 바인딩 파라미터로 삽입한다.
-- [확인] SQLFluff 린트 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
-- [한계] 대량 불일치 발생 시 NamedParameterJdbcTemplate.batchUpdate로 일괄 실행된다.

INSERT INTO reconciliation_discrepancies (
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
) VALUES (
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
);
