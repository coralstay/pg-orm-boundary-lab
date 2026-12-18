plugins {
	java
	jacoco
	id("org.springframework.boot") version "4.2.0"
	id("io.spring.dependency-management") version "1.1.7"
}

group = "com.settlebook.was"
version = "0.1.0"

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(25)
	}
}

repositories {
	maven {
		name = "GoogleMavenCentralMirror"
		url = uri("https://maven-central.storage-download.googleapis.com/maven2")
	}
	mavenCentral()
}

dependencies {
	// WAS-Compute Stack: Spring Batch + Raw SQL (Spring JDBC) + Flyway + CNCF OpenFeature
	// Intentionally ZERO JPA (spring-boot-starter-data-jpa) and ZERO jOOQ (spring-boot-starter-jooq)
	implementation("org.springframework.boot:spring-boot-starter-actuator")
	implementation("org.springframework.boot:spring-boot-starter-batch")
	implementation("org.springframework.boot:spring-boot-starter-flyway")
	implementation("org.springframework.boot:spring-boot-starter-jdbc")
	implementation("org.springframework.boot:spring-boot-starter-validation")
	implementation("org.springframework.boot:spring-boot-starter-webmvc")
	implementation("org.flywaydb:flyway-database-postgresql")
	implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.1")
	implementation("dev.openfeature:sdk:1.23.0")
	runtimeOnly("io.micrometer:micrometer-registry-prometheus")
	runtimeOnly("org.postgresql:postgresql")

	testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
	testImplementation("org.springframework.boot:spring-boot-starter-batch-test")
	testImplementation("org.springframework.boot:spring-boot-starter-jdbc-test")
	testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
	testImplementation("org.springframework.boot:spring-boot-testcontainers")
	testImplementation("org.testcontainers:testcontainers-junit-jupiter")
	testImplementation("org.testcontainers:testcontainers-postgresql")
	testImplementation("com.tngtech.archunit:archunit-junit5:1.5.1")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.named<Jar>("jar") {
	enabled = false
}

tasks.withType<Test> {
	useJUnitPlatform()
	finalizedBy(tasks.jacocoTestReport)
}

jacoco {
	toolVersion = "0.8.16"
}

val jacocoExcludes = listOf(
	"com/settlebook/was/SettlebookWasBatchApplication*"
)

tasks.jacocoTestReport {
	dependsOn(tasks.test)
	classDirectories.setFrom(
		sourceSets["main"].output.asFileTree.matching {
			exclude(jacocoExcludes)
		}
	)
	reports {
		xml.required.set(true)
		html.required.set(true)
	}
}

tasks.jacocoTestCoverageVerification {
	dependsOn(tasks.test)
	classDirectories.setFrom(
		sourceSets["main"].output.asFileTree.matching {
			exclude(jacocoExcludes)
		}
	)
	violationRules {
		rule {
			limit {
				counter = "LINE"
				value = "COVEREDRATIO"
				minimum = "0.80".toBigDecimal()
			}
		}
		rule {
			element = "PACKAGE"
			includes = listOf(
				"com.settlebook.was.kernel",
				"com.settlebook.was.reconcile"
			)
			limit {
				counter = "LINE"
				value = "COVEREDRATIO"
				minimum = "0.85".toBigDecimal()
			}
		}
	}
}

tasks.named("check") {
	dependsOn(tasks.jacocoTestCoverageVerification)
}

afterEvaluate {
	configurations.matching { it.name.contains("Classpath") }.configureEach {
		resolutionStrategy.eachDependency {
			if (requested.group == "org.junit.platform" && requested.name == "junit-platform-launcher") {
				useVersion("6.1.3")
				because("Align junit-platform-launcher with Spring Boot 4.2 JUnit 6.1.3")
			}
		}
	}
}
