-- ---
-- title: sql/stream_orders
-- description: 'pg-orm-boundary-lab V5 SQLFluff 린트 완료 단일 정본 원시 SQL 쿼리 (stream_orders.sql)'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-19'
-- ---
-- [왜] EXP-01/02/04/06의 데이터베이스 푸시다운 및 스트리밍 포털이 바이트 단위 동일 SQL을 공유해야 한다.
-- [동작] SQLFluff 규칙을 준수하는 파라미터화 PostgreSQL 18 쿼리(stream_orders.sql)를 제공한다.
-- [확인] ~/githubs/bin/sqlfluff lint 및 PostgreSQL 18 통합 테스트로 검증한다.
-- [한계] 동적 스키마 생성 DDL은 SsotSchemaProvisioner에서 관리한다.

SELECT
    o.tenant_id,
    o.business_date,
    o.order_id,
    o.gross_amount_krw,
    o.expected_fee_krw,
    o.order_status
FROM delivery_orders AS o
WHERE
    o.tenant_id = :tenantId
    AND o.business_date = :businessDate
ORDER BY o.order_id ASC
