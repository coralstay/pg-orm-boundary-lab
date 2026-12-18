-- ---
-- title: sql/query/select_discrepancies_by_run
-- description: '특정 대사 실행(run_id)의 주문별 4자 불일치 상세 목록 조회 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 불일치 발생 시 운영자가 주문별 원인 8종과 기대·실제·차액 원화 금액을 즉시 추적해야 한다.
-- [동작] reconciliation_discrepancies 테이블에서 run_id 일치 행을 external_order_id 오름차순으로 반환한다.
-- [확인] SQLFluff 린트 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
-- [한계] 단일 실행(run_id) 범위 조회 전용이다.

SELECT
    id,
    run_id,
    tenant_id,
    business_date,
    order_id,
    external_order_id,
    discrepancy_type,
    expected_krw,
    actual_krw,
    diff_krw,
    detail,
    created_at
FROM reconciliation_discrepancies
WHERE run_id = :runId
ORDER BY id ASC;
