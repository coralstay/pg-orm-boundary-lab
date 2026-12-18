// ---
// title: settlebook-was-batch/kernel/ReconciliationStatus
// description: '4자 대사 최종 일치·불일치 판정 열거형'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] DB 중심 저장소(settlebook)와 동일한 정산 대사 판정 상태를 타입 안전하게 고정해야 한다.
// [동작] MATCHED / MISMATCHED 2종 상태를 정의한다.
// [확인] WasMultiPartyReconciliationEngineTest로 검증한다.
// [한계] 수동 승인(OVERRIDDEN) 상태는 운영 회계 워크플로 도입 시 확장한다.

package com.settlebook.was.kernel;

public enum ReconciliationStatus {
	MATCHED,
	MISMATCHED
}
