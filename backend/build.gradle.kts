plugins {
	id("org.springframework.boot") version "4.2.0" apply false
	id("io.spring.dependency-management") version "1.1.7" apply false
}

subprojects {
	apply(plugin = "java")
	apply(plugin = "jacoco")

	group = "com.settlebook.exp"
	version = "0.2.0"

	extensions.configure<JavaPluginExtension> {
		toolchain {
			languageVersion.set(JavaLanguageVersion.of(25))
		}
	}

	repositories {
		maven {
			name = "GoogleMavenCentralMirror"
			url = uri("https://maven-central.storage-download.googleapis.com/maven2")
		}
		mavenCentral()
	}

	tasks.withType<Test> {
		useJUnitPlatform()
		finalizedBy(tasks.named("jacocoTestReport"))
	}

	extensions.configure<JacocoPluginExtension> {
		toolVersion = "0.8.16"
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
}
