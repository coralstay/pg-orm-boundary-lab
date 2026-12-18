// ---
// title: benchmark-runner/BenchmarkRunnerApplication
// description: '통합 6축 영속성·데이터베이스 경계 벤치마크 실행기 Spring Boot 진입점'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 6개 직교 실험(EXP-01~EXP-06)을 단일 실행 가능 JAR로 통합해 부팅·프로필·계측 일관성을 유지해야 한다.
// [동작] Spring Boot 비웹 애플리케이션으로 기동하며 plain-jdbc 및 spring-jpa 프로필을 지원한다.
// [확인] ./gradlew :benchmark-runner:check :benchmark-runner:bootJar 로 검증한다.
// [한계] 1계층 캠페인 오케스트레이션은 외부 Python 오케스트레이터가 신규 JVM 포크로 호출한다.

package com.pgorm.lab;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BenchmarkRunnerApplication {
	public static void main(String[] args) {
		SpringApplication.run(BenchmarkRunnerApplication.class, args);
	}
}
