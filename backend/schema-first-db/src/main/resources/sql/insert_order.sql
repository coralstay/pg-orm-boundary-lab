-- ---
-- title: schema-first-db/sql/insert_order
-- description: '대조군 B(스키마 우선 DB) 파티셔닝된 delivery_orders 배치 삽입 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] JDBC batchUpdate로 대량 주문을 파티션 테이블에 멱등 적재한다.
-- [동작] delivery_orders에 ON CONFLICT DO NOTHING으로 삽입한다.
-- [확인] SQLFluff 린트 및 SchemaFirstExperimentIntegrationTest로 검증한다.
-- [한계] 시딩 전용이다.

INSERT INTO exp_schema_first.delivery_orders (
    id,
    tenant_id,
    business_date,
    external_order_id,
    platform_code,
    order_status,
    net_payment_krw,
    created_at
)
VALUES (
    :id,
    :tenantId,
    :businessDate,
    :externalOrderId,
    :platformCode,
    :orderStatus,
    :netPaymentKrw,
    :createdAt
)
ON CONFLICT DO NOTHING
