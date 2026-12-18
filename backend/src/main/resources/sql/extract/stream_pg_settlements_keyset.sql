-- ---
-- title: sql/extract/stream_pg_settlements_keyset
-- description: '결제 대행사(PG) 정산 테이블 단일 키셋 인덱스 스캔 스트리밍 추출 원시 SQL(0 JOIN / 0 GROUP BY / 0 SORT)'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] 4자 대사 활성화 시 DB 조인 없이 자바 WAS 메모리로 PG 입금 원천 행만 스트리밍 추출한다.
-- [동작] 복합 색인(tenant_id, business_date, id)을 이용해 id > :lastId 조건으로 최대 :pageSize 행을 추출한다.
-- [확인] SqlExplainOffloadContractTest(EXPLAIN FORMAT JSON)와 SQLFluff 린트로 검증한다.
-- [한계] OpenFeature four_party_pg_reconciliation 플래그가 꺼지면 이 쿼리는 호출되지 않는다.

SELECT
    id,
    tenant_id,
    business_date,
    order_id,
    pg_provider,
    payout_krw
FROM pg_settlements
WHERE
    tenant_id = :tenantId
    AND business_date = :businessDate
    AND id > :lastId
ORDER BY id ASC
LIMIT :pageSize;
