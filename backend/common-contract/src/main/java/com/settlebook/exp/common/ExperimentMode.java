// ---
// title: common-contract/ExperimentMode
// description: '통제 변인 대조 실험의 유일한 독립 변인(JPA 중심 vs 스키마 우선 데이터베이스 중심) 열거형'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 동일 하드웨어·동일 데이터셋·동일 Spring Batch 6.1 위에서 오직 JPA 중심과 스키마 우선 DB 중심 두 독립 변인만 비교해야 한다.
// [동작] 두 실험 모드(JPA_FIRST, SCHEMA_FIRST_DB)의 코드명과 전용 격리 PostgreSQL 스키마명을 불변 정본으로 선언한다.
// [확인] CommonContractTest 및 양 모듈 통합 테스트로 검증한다.
// [한계] 신규 영속성 대조군 추가 시 이 열거형과 독립 서브모듈을 함께 확장한다.

package com.settlebook.exp.common;

public enum ExperimentMode {
	JPA_FIRST("jpa-first", "exp_jpa_first"),
	SCHEMA_FIRST_DB("schema-first-db", "exp_schema_first");

	private final String code;
	private final String schemaName;

	ExperimentMode(String code, String schemaName) {
		this.code = code;
		this.schemaName = schemaName;
	}

	public String code() {
		return code;
	}

	public String schemaName() {
		return schemaName;
	}
}
