-- ---
-- title: schema-first-db/sql/delete_discrepancies_for_run
-- description: '동일 실행 재수행 전 기존 불일치 상세 행을 정리하는 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 재실행 시 기존 불일치 상세 행을 단일 DELETE로 정리해 JPA orphanRemoval 단건 삭제와 대조한다.
-- [동작] run_id 일치 행을 일괄 삭제한다.
-- [확인] SQLFluff 린트 및 SchemaFirstExperimentIntegrationTest로 검증한다.
-- [한계] 단일 트랜잭션 내부에서 insert_discrepancy.sql과 함께 호출한다.

DELETE FROM exp_schema_first.reconciliation_discrepancies
WHERE run_id = :runId
