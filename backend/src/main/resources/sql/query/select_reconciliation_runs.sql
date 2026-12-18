-- ---
-- title: sql/query/select_reconciliation_runs
-- description: '최근 03:00 KST WAS 대사 실행 결과 요약 목록 조회 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] Cloud Run Service 제어판 REST API가 최신 대사 결과·전략·DB 쿼리 수·WAS 연산 시간을 조회해야 한다.
-- [동작] reconciliation_runs 테이블에서 executed_at DESC 정렬로 상위 :limitCount 행을 반환한다.
-- [확인] SQLFluff 린트 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
-- [한계] 최대 200건 상한이 Repository 계층에서 강제된다.

SELECT
    id,
    tenant_id,
    business_date,
    cutoff_version,
    strategy_name,
    status,
    order_count,
    platform_total_krw,
    ledger_total_krw,
    voucher_total_krw,
    pg_total_krw,
    discrepancy_krw,
    discrepancy_count,
    db_query_count,
    was_compute_ms,
    executed_at
FROM reconciliation_runs
ORDER BY business_date DESC, executed_at DESC
LIMIT :limitCount;
