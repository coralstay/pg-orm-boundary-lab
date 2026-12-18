-- ---
-- title: sql/extract/select_active_tenants
-- description: '활성 테넌트 목록을 코드 오름차순으로 조회하는 파티셔닝 추출 쿼리'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 03:00 KST 스프링 배치 파티셔너가 테넌트별 병렬 파티션을 생성하기 위해 활성 테넌트 목록만 단순 조회한다.
-- [동작] tenants 테이블에서 status='ACTIVE' 행을 code 오름차순으로 반환한다.
-- [확인] SQLFluff 린트 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
-- [한계] 테넌트 수가 수만 건 이상으로 늘면 테넌트 목록에도 키셋 페이징을 적용한다.

SELECT
    id,
    code,
    tenant_name
FROM tenants
WHERE status = 'ACTIVE'
ORDER BY id ASC;
