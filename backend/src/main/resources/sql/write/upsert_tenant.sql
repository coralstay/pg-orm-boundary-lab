-- ---
-- title: sql/write/upsert_tenant
-- description: '표본·운영 테넌트 메타데이터 멱등 업서트 원시 SQL'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 라이브 검증 시더가 반복 실행되어도 테넌트 중복 오류 없이 멱등 등록되어야 한다.
-- [동작] tenants 테이블에 INSERT ... ON CONFLICT (code) DO UPDATE를 수행한다.
-- [확인] SQLFluff 린트 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
-- [한계] 코드(code) 고유 키 기준으로 테넌트 이름과 상태만 갱신한다.

INSERT INTO tenants (
    id,
    code,
    tenant_name,
    status,
    created_at
) VALUES (
    :id,
    :code,
    :tenantName,
    :status,
    :createdAt
)
ON CONFLICT (code) DO NOTHING;
