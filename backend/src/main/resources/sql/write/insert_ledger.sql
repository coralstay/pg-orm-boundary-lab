-- ---
-- title: sql/write/insert_ledger
-- description: '원장 분개 원천 행 멱등 적재 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 표본 시더 및 테스트 픽스처가 동일 원장 ID에 대해 중복 오류 없이 멱등 적재해야 한다.
-- [동작] ledger_entries 테이블에 INSERT ... ON CONFLICT (id) DO NOTHING을 수행한다.
-- [확인] SQLFluff 린트 및 SqlExplainOffloadContractTest로 검증한다.
-- [한계] 불변 원장 원칙에 따라 갱신 없이 삽입 전용으로 동작한다.

INSERT INTO ledger_entries (
    id,
    tenant_id,
    business_date,
    order_id,
    entry_type,
    net_ledger_krw,
    posted_at
) VALUES (
    :id,
    :tenantId,
    :businessDate,
    :orderId,
    :entryType,
    :netLedgerKrw,
    :postedAt
)
ON CONFLICT (id) DO NOTHING;
