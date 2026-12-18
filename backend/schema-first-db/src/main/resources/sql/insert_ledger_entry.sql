-- ---
-- title: schema-first-db/sql/insert_ledger_entry
-- description: '대조군 B(스키마 우선 DB) 파티셔닝된 ledger_entries 배치 삽입 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 지연 대차균형 제약 트리거가 붙은 파티셔닝 원장 헤더 테이블에 배치 적재한다.
-- [동작] ledger_entries에 ON CONFLICT DO NOTHING으로 삽입한다.
-- [확인] SQLFluff 린트 및 SchemaFirstExperimentIntegrationTest로 검증한다.
-- [한계] 같은 트랜잭션에서 차변/대변 라인 2건을 함께 삽입해야 커밋 시 지연 트리거를 통과한다.

INSERT INTO exp_schema_first.ledger_entries (
    id,
    tenant_id,
    business_date,
    order_id,
    entry_type,
    net_ledger_krw,
    total_debit_krw,
    total_credit_krw,
    posted_at
)
VALUES (
    :id,
    :tenantId,
    :businessDate,
    :orderId,
    :entryType,
    :netLedgerKrw,
    :totalDebitKrw,
    :totalCreditKrw,
    :postedAt
)
ON CONFLICT DO NOTHING
