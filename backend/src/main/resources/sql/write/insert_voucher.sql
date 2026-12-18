-- ---
-- title: sql/write/insert_voucher
-- description: '외부 회계 전표 원천 행 멱등 적재 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 표본 시더 및 테스트 픽스처가 동일 전표 ID에 대해 중복 오류 없이 멱등 적재해야 한다.
-- [동작] erp_vouchers 테이블에 INSERT ... ON CONFLICT (id) DO NOTHING을 수행한다.
-- [확인] SQLFluff 린트 및 SqlExplainOffloadContractTest로 검증한다.
-- [한계] 표본 적재 전용이며 실시간 상태 전이는 별도 쓰기 경로에서 처리한다.

INSERT INTO erp_vouchers (
    id,
    tenant_id,
    business_date,
    order_id,
    voucher_status,
    amount_krw,
    sent_at
) VALUES (
    :id,
    :tenantId,
    :businessDate,
    :orderId,
    :voucherStatus,
    :amountKrw,
    :sentAt
)
ON CONFLICT (id) DO NOTHING;
