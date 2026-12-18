-- ---
-- title: schema-first-db/sql/select_active_tenants
-- description: '활성 테넌트 목록을 코드 오름차순으로 조회하는 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 대조군 B(스키마 우선 DB)가 대조군 A와 동일한 활성 테넌트 순서로 03:00 KST 마감 대사를 실행해야 한다.
-- [동작] exp_schema_first.tenants 테이블에서 status='ACTIVE' 행을 code 오름차순으로 조회한다.
-- [확인] SQLFluff 린트 및 SchemaFirstExperimentIntegrationTest로 검증한다.
-- [한계] 활성 테넌트 목록 조회 전용이다.

SELECT
    id,
    code,
    tenant_name
FROM exp_schema_first.tenants
WHERE status = 'ACTIVE'
ORDER BY code ASC
