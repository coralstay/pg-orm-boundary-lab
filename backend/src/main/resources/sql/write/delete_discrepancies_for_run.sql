-- ---
-- title: sql/write/delete_discrepancies_for_run
-- description: '동일 대사 실행(run_id) 재실행 전 기존 불일치 상세 행 정리 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 멱등 재실행 시 이전 불일치 목록과 신규 불일치 목록이 중복 적재되지 않도록 단일 트랜잭션에서 교체한다.
-- [동작] reconciliation_discrepancies 테이블에서 run_id 일치 행을 삭제한다.
-- [확인] SQLFluff 린트 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
-- [한계] RawSqlSettlementRepository.saveReconciliationOutcome @Transactional 내부에서만 호출한다.

DELETE FROM reconciliation_discrepancies
WHERE run_id = :runId;
