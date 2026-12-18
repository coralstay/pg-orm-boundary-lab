-- ---
-- title: sql/stream_ledger_lines
-- description: 'pg-orm-boundary-lab V5 SQLFluff 린트 완료 단일 정본 원시 SQL 쿼리 (stream_ledger_lines.sql)'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-19'
-- ---
-- [왜] EXP-01/02/04/06의 데이터베이스 푸시다운 및 스트리밍 포털이 바이트 단위 동일 SQL을 공유해야 한다.
-- [동작] SQLFluff 규칙을 준수하는 파라미터화 PostgreSQL 18 쿼리(stream_ledger_lines.sql)를 제공한다.
-- [확인] ~/githubs/bin/sqlfluff lint 및 PostgreSQL 18 통합 테스트로 검증한다.
-- [한계] 동적 스키마 생성 DDL은 SsotSchemaProvisioner에서 관리한다.

SELECT
    ll.tenant_id,
    ll.business_date,
    ll.order_id,
    ll.ledger_entry_id,
    ll.line_no,
    ll.account_code,
    ll.side,
    ll.amount_krw
FROM ledger_lines AS ll
WHERE
    ll.tenant_id = :tenantId
    AND ll.business_date = :businessDate
ORDER BY ll.order_id ASC, ll.ledger_entry_id ASC, ll.line_no ASC
