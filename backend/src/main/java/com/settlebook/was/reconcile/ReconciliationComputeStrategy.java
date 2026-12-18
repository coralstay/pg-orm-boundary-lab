// ---
// title: settlebook-was-batch/reconcile/ReconciliationComputeStrategy
// description: 'CNCF OpenFeature FeatureStrategyRouter로 동적 선택되는 자바 WAS 4자 대사 연산 전략 인터페이스'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 데이터베이스 부하를 없애고 자바 웹 애플리케이션 서버에서 4자 대사를 수행할 때,
//   데이터 규모에 따라 해시 조인(hash-memory)과 정렬-병합(sort-merge) 전략을 OpenFeature 플래그로 무중단 전환해야 한다.
// [동작] 4개 단일 테이블 스트림(주문·원장·전표·PG)을 받아 순수 자바 메모리 연산으로 MultiPartyReconciliationResult를 계산한다.
// [확인] WasMultiPartyReconciliationEngineTest 및 OpenFeatureOopTest로 검증한다.
// [한계] 초대용량(수천만 행) 외부 디스크 스필은 동일 인터페이스의 ExternalSpillMergeStrategy로 확장한다.

package com.settlebook.was.reconcile;

import java.util.List;

public interface ReconciliationComputeStrategy {

	String strategyName();

	MultiPartyReconciliationResult reconcile(
		List<OrderRow> orders,
		List<LedgerRow> ledgers,
		List<VoucherRow> vouchers,
		List<PgSettlementRow> pgSettlements,
		boolean includePgFourthParty
	);
}
