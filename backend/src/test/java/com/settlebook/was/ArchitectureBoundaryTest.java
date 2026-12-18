// ---
// title: settlebook-was-batch/test/ArchitectureBoundaryTest
// description: 'JPA·jOOQ 0건, 부동소수점 0건, 모듈 단방향 의존성, OpenFeature 격리를 ArchUnit으로 강제하는 아키텍처 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] WAS 연산 오프로딩 전용 저장소에 JPA·Hibernate·jOOQ가 우발적으로 재유입되거나
//   정산 금액에 부동소수점이 섞이면 DB-SSOT 저장소와의 경계와 정밀도 계약이 무너진다.
// [동작] ArchUnit으로 JPA/jOOQ 금지, kernel/reconcile float·double 금지, 필드 주입 금지,
//   패키지 순환 금지, feature 패키지 영속성 격리 규칙을 자동 검증한다.
// [확인] ./gradlew test 실행 시 JUnit 6으로 자동 검증된다.
// [한계] SQL 문장 자체의 JOIN·GROUP BY 금지는 SqlExplainOffloadContractTest가 PostgreSQL 실행 계획으로 검증한다.

package com.settlebook.was;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.library.GeneralCodingRules;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ArchitectureBoundaryTest {

	private static JavaClasses productionClasses;

	@BeforeAll
	static void loadClasses() {
		productionClasses = new ClassFileImporter()
			.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
			.importPackages("com.settlebook.was");
	}

	@Test
	void zeroJpaHibernateOrJooqAllowedInWasBatchRepository() {
		noClasses()
			.that().resideInAPackage("com.settlebook.was..")
			.should().dependOnClassesThat().resideInAnyPackage(
				"jakarta.persistence..",
				"org.hibernate..",
				"org.springframework.data.jpa..",
				"org.jooq.."
			)
			.because("settlebook-was-batch is strictly Raw SQL (.sql + SQLFluff) + Spring JDBC with zero JPA and zero jOOQ")
			.check(productionClasses);
	}

	@Test
	void noFloatingPointTypesInKernelOrReconcilePackages() {
		fields()
			.that().areDeclaredInClassesThat().resideInAnyPackage(
				"com.settlebook.was.kernel..",
				"com.settlebook.was.reconcile.."
			)
			.should().notHaveRawType(float.class)
			.andShould().notHaveRawType(double.class)
			.andShould().notHaveRawType(Float.class)
			.andShould().notHaveRawType(Double.class)
			.because("Monetary reconciliation calculations must use exact KRW integer arithmetic")
			.check(productionClasses);
	}

	@Test
	void kernelPackageMustBePureAndFrameworkFree() {
		noClasses()
			.that().resideInAPackage("com.settlebook.was.kernel..")
			.should().dependOnClassesThat().resideInAnyPackage(
				"org.springframework..",
				"com.settlebook.was.sql..",
				"com.settlebook.was.batch..",
				"com.settlebook.was.web.."
			)
			.check(productionClasses);
	}

	@Test
	void featurePackageMustNotDependOnSqlBatchOrWeb() {
		noClasses()
			.that().resideInAPackage("com.settlebook.was.feature..")
			.should().dependOnClassesThat().resideInAnyPackage(
				"com.settlebook.was.sql..",
				"com.settlebook.was.batch..",
				"com.settlebook.was.web.."
			)
			.check(productionClasses);
	}

	@Test
	void noFieldInjectionOrStandardStreamsOrPackageCycles() {
		fields()
			.that().areDeclaredInClassesThat().resideInAPackage("com.settlebook.was..")
			.should().notBeAnnotatedWith(Autowired.class)
			.check(productionClasses);

		GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS
			.check(productionClasses);

		slices()
			.matching("com.settlebook.was.(*)..")
			.should().beFreeOfCycles()
			.check(productionClasses);
	}
}
