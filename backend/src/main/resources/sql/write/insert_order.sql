-- ---
-- title: sql/write/insert_order
-- description: '배달 주문 원천 행 멱등 적재 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 표본 시더 및 테스트 픽스처가 동일 주문 ID에 대해 중복 오류 없이 멱등 적재해야 한다.
-- [동작] delivery_orders 테이블에 INSERT ... ON CONFLICT (id) DO NOTHING을 수행한다.
-- [확인] SQLFluff 린트 및 SqlExplainOffloadContractTest로 검증한다.
-- [한계] 기존 주문 금액 변경은 지원하지 않는 원천 적재 전용 쿼리다.

INSERT INTO delivery_orders (
    id,
    tenant_id,
    business_date,
    external_order_id,
    platform_code,
    order_status,
    net_payment_krw,
    created_at
) VALUES (
    :id,
    :tenantId,
    :businessDate,
    :externalOrderId,
    :platformCode,
    :orderStatus,
    :netPaymentKrw,
    :createdAt
)
ON CONFLICT (tenant_id, platform_code, external_order_id) DO NOTHING;
