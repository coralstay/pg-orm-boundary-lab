// ---
// title: settlebook-was-batch/reconcile/SettlementDataPort
// description: 'reconcile 도메인 계층이 원시 SQL 저장소에 역의존하지 않도록 분리하는 헥사고날 출력 포트 인터페이스'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] reconcile 패키지가 sql 패키지에 직접 의존하면 reconcile <-> sql 순환 의존성이 발생한다.
//   의존성 역전 원칙(DIP)으로 순수 대사 엔진을 JDBC·SQL 세부 구현으로부터 격리해야 한다.
// [동작] 4종 키셋 스트리밍 추출과 대사 결과 멱등 저장 계약을 포트로 선언하며 RawSqlSettlementRepository가 구현한다.
// [확인] ArchitectureBoundaryTest의 패키지 순환 금지 규칙 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 조회 전용 제어판 쿼리(findRecentRuns 등)는 웹 계층이 RawSqlSettlementRepository를 직접 사용한다.

package com.settlebook.was.reconcile;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

public interface SettlementDataPort {

	List<OrderRow> streamAllOrdersKeyset(UUID tenantId, LocalDate businessDate, int pageSize, AtomicInteger queryCounter);

	List<LedgerRow> streamAllLedgersKeyset(UUID tenantId, LocalDate businessDate, int pageSize, AtomicInteger queryCounter);

	List<VoucherRow> streamAllVouchersKeyset(UUID tenantId, LocalDate businessDate, int pageSize, AtomicInteger queryCounter);

	List<PgSettlementRow> streamAllPgSettlementsKeyset(
		UUID tenantId,
		LocalDate businessDate,
		int pageSize,
		AtomicInteger queryCounter
	);

	UUID saveReconciliationOutcome(
		UUID tenantId,
		LocalDate businessDate,
		String cutoffVersion,
		MultiPartyReconciliationResult result,
		int dbQueryCount,
		long wasComputeMs,
		Instant executedAt
	);
}
