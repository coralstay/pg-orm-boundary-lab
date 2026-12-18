-- ---
-- title: schema-first-db/sql/insert_voucher
-- description: '대조군 B(스키마 우선 DB) erp_vouchers 배치 삽입 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 동일 결정론적 전표 데이터셋을 JDBC batchUpdate로 일괄 적재한다.
-- [동작] erp_vouchers에 ON CONFLICT (id) DO NOTHING으로 삽입한다.
-- [확인] SQLFluff 린트 및 SchemaFirstExperimentIntegrationTest로 검증한다.
-- [한계] 시딩 전용이다.

INSERT INTO exp_schema_first.erp_vouchers (
    id,
    tenant_id,
    business_date,
    order_id,
    voucher_status,
    amount_krw,
    sent_at
)
VALUES (
    :id,
    :tenantId,
    :businessDate,
    :orderId,
    :voucherStatus,
    :amountKrw,
    :sentAt
)
ON CONFLICT (id) DO NOTHING
