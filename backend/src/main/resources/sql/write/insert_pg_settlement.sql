-- ---
-- title: sql/write/insert_pg_settlement
-- description: '결제 대행사(PG) 정산 원천 행 멱등 적재 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 표본 시더 및 테스트 픽스처가 동일 PG 정산 ID에 대해 중복 오류 없이 멱등 적재해야 한다.
-- [동작] pg_settlements 테이블에 INSERT ... ON CONFLICT (id) DO NOTHING을 수행한다.
-- [확인] SQLFluff 린트 및 SqlExplainOffloadContractTest로 검증한다.
-- [한계] 정산 입금 원천 적재 전용이다.

INSERT INTO pg_settlements (
    id,
    tenant_id,
    business_date,
    order_id,
    pg_provider,
    payout_krw,
    settled_at
) VALUES (
    :id,
    :tenantId,
    :businessDate,
    :orderId,
    :pgProvider,
    :payoutKrw,
    :settledAt
)
ON CONFLICT (id) DO NOTHING;
