-- ---
-- title: sql/extract/stream_vouchers_keyset
-- description: '외부 회계 전표 테이블 단일 키셋 인덱스 스캔 스트리밍 추출 원시 SQL(0 JOIN / 0 GROUP BY / 0 SORT)'
-- authors: [coralstay]
-- license: Apache-2.0
-- status: draft
-- created_date: '2026-12-18'
-- updated_date: '2026-12-18'
-- ---
-- [왜] DB 조인 없이 자바 WAS에서 전표 전송 상태(SENT/FAILED)와 금액을 판별하기 위해 원천 행만 추출한다.
-- [동작] 복합 색인(tenant_id, business_date, id)을 이용해 id > :lastId 조건으로 최대 :pageSize 행을 추출한다.
-- [확인] SqlExplainOffloadContractTest(EXPLAIN FORMAT JSON)와 SQLFluff 린트로 검증한다.
-- [한계] 단일 테넌트·단일 영업일 키셋 추출 전용이며 외부 ERP 원격 상태는 포함하지 않는다.

SELECT
    id,
    tenant_id,
    business_date,
    order_id,
    voucher_status,
    amount_krw
FROM erp_vouchers
WHERE
    tenant_id = :tenantId
    AND business_date = :businessDate
    AND id > :lastId
ORDER BY id ASC
LIMIT :pageSize;
