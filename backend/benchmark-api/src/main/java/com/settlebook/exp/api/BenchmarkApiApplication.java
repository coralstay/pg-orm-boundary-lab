// ---
// title: benchmark-api/BenchmarkApiApplication
// description: 'jpa-first 대 schema-first-db 실측 벤치마크 비교 REST API 서버 진입점'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] Cloud Workflows가 순차 실행한 두 대조 배치의 실측 결과를 HTTPS 엔드포인트로 즉시 대조·검증하고
//   주간 벤치마크 리포트 자동화(GitHub Actions)가 기계 수집할 수 있어야 한다.
// [동작] 내장 웹 서버로 BenchmarkComparisonController와 /actuator/health를 서빙한다.
// [확인] BenchmarkApiControllerTest 및 Cloud Run Service HTTPS 프로브로 검증한다.
// [한계] 읽기 전용 비교 API이며 데이터 변경 및 배치 실행 트리거는 Cloud Workflows/Scheduler가 담당한다.

package com.settlebook.exp.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BenchmarkApiApplication {

	public static void main(String[] args) {
		SpringApplication.run(BenchmarkApiApplication.class, args);
	}
}
