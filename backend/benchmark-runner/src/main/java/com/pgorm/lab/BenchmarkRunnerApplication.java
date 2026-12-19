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
// [동작] 현재는 Spring Boot 비웹 애플리케이션 진입점 껍데기이며, 0계층 테스트 컨텍스트 부팅만 수행한다.
// [확인] ./gradlew :benchmark-runner:check :benchmark-runner:bootJar 로 빌드 및 0계층 테스트를 검증한다.
// [한계] --bench.* 명령줄 디스패처, .jsonl 출력기, plain-jdbc 경량 프로필 실행 경로는 미구현(미검증).

package com.pgorm.lab;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BenchmarkRunnerApplication {
	public static void main(String[] args) {
		SpringApplication.run(BenchmarkRunnerApplication.class, args);
	}
}
