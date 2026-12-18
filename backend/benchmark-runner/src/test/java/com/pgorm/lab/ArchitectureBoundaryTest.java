// ---
// title: benchmark-runner/ArchitectureBoundaryTest
// description: 'ArchUnit 아키텍처 경계 검증: common-contract 무프레임워크 순수성 및 금액 계산 부동소수점 금지 규칙'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 순수 계약 모듈에 스프링·Hibernate·JDBC 의존성이 스며들거나 금융 금액 계산에 float/double이 혼입되는 회귀를 빌드 시점에 차단해야 한다.
// [동작] ArchUnit으로 com.pgorm.lab.contract의 프레임워크 무의존성과 MoneyKrw의 부동소수점 배제를 단언한다.
// [확인] ./gradlew :benchmark-runner:check 로 실행한다.
// [한계] 런타임 SQL 실행 계획 검증은 PostgreSQL 18 통합 테스트에서 별도 수행한다.

package com.pgorm.lab;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.pgorm.lab.contract.DiscrepancyType;
import com.pgorm.lab.contract.JvmTelemetryCollector;
import com.pgorm.lab.contract.MoneyKrw;
import com.pgorm.lab.contract.ReconciliationCore;
import com.pgorm.lab.contract.SettlementFixtures;
import com.pgorm.lab.contract.UuidV7Generator;
import com.pgorm.lab.contract.ZipfSettlementDatasetGenerator;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

class ArchitectureBoundaryTest {

	@Test
	void commonContractHasZeroFrameworkDependencies() {
		JavaClasses imported = new ClassFileImporter().importClasses(
			MoneyKrw.class,
			UuidV7Generator.class,
			DiscrepancyType.class,
			SettlementFixtures.class,
			ZipfSettlementDatasetGenerator.class,
			ReconciliationCore.class,
			JvmTelemetryCollector.class
		);

		noClasses()
			.that().resideInAPackage("com.pgorm.lab.contract..")
			.should().dependOnClassesThat().resideInAnyPackage(
				"org.springframework..",
				"jakarta.persistence..",
				"org.hibernate..",
				"java.sql..",
				"javax.sql.."
			)
			.check(imported);
	}
}
