-- ---
-- title: sql/extract/stream_orders_keyset
-- description: '주문 테이블 단일 키셋 인덱스 스캔 스트리밍 추출 원시 SQL(0 JOIN / 0 GROUP BY / 0 SORT)'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] DB 조인·정렬 부하를 없애고 자바 WAS 대사 엔진으로 주문 원천 행을 일정 청크 단위로 스트리밍 추출한다.
-- [동작] 복합 색인(tenant_id, business_date, id)을 이용해 id > :lastId 조건으로 최대 :pageSize 행을 추출한다.
-- [확인] SqlExplainOffloadContractTest(EXPLAIN FORMAT JSON)와 SQLFluff 린트로 검증한다.
-- [한계] 단일 테넌트·단일 영업일 키셋 추출 전용이며 다중 테이블 조인을 금지한다.

SELECT
    id,
    tenant_id,
    business_date,
    external_order_id,
    platform_code,
    order_status,
    net_payment_krw
FROM delivery_orders
WHERE
    tenant_id = :tenantId
    AND business_date = :businessDate
    AND id > :lastId
ORDER BY id ASC
LIMIT :pageSize;
