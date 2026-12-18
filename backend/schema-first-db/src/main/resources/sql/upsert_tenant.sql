-- ---
-- title: schema-first-db/sql/upsert_tenant
-- description: '대조군 B(스키마 우선 DB) 테넌트 멱등 업서트 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 동일 테넌트를 멱등 시딩해야 한다.
-- [동작] INSERT ... ON CONFLICT (code) DO UPDATE를 실행한다.
-- [확인] SQLFluff 린트 및 SchemaFirstExperimentIntegrationTest로 검증한다.
-- [한계] exp_schema_first.tenants 전용이다.

INSERT INTO exp_schema_first.tenants (
    id,
    code,
    tenant_name,
    status,
    created_at
)
VALUES (
    :id,
    :code,
    :tenantName,
    :status,
    :createdAt
)
ON CONFLICT (code) DO UPDATE
    SET
        tenant_name = excluded.tenant_name,
        status = excluded.status
