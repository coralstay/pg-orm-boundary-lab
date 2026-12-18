-- ---
-- title: schema-first-db/sql/insert_ledger_line
-- description: '대조군 B(스키마 우선 DB) 지연 대차균형 트리거 검증 대상 ledger_lines 배치 삽입 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 차변/대변 라인을 삽입해 PostgreSQL 지연 제약 트리거(verify_double_entry_balance)의 엔진 수준 검증을 통과시킨다.
-- [동작] ledger_lines 파티션 테이블에 ON CONFLICT DO NOTHING으로 삽입한다.
-- [확인] SQLFluff 린트 및 SchemaFirstExperimentIntegrationTest(불균형 차단 테스트 포함)로 검증한다.
-- [한계] 시딩 전용이다.

INSERT INTO exp_schema_first.ledger_lines (
    id,
    business_date,
    ledger_entry_id,
    line_no,
    entry_side,
    account_code,
    amount_krw
)
VALUES (
    :id,
    :businessDate,
    :ledgerEntryId,
    :lineNo,
    :entrySide,
    :accountCode,
    :amountKrw
)
ON CONFLICT DO NOTHING
