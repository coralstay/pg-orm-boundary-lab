// ---
// title: schema-first-db/SchemaFirstBatchApplication
// description: '대조군 B(스키마 우선 DB 중심) Cloud Run Job 진입점(WebApplicationType.NONE)'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] Cloud Workflows가 settlebook-batch-schema-first-db Cloud Run Job을 기동할 때 웹 서버 없이 배치만 1회 실행 후 종료해야 한다.
// [동작] SpringApplication을 WebApplicationType.NONE으로 실행하고 SpringApplication.exit(ctx) 종료 코드를 반환한다.
// [확인] SchemaFirstExperimentIntegrationTest 및 Cloud Run Job 라이브 실행으로 검증한다.
// [한계] 웹 제어판 API는 benchmark-api 모듈이 독립 서빙한다.

package com.settlebook.exp.schemafirst;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
public class SchemaFirstBatchApplication {

	public static void main(String[] args) {
		SpringApplication app = new SpringApplication(SchemaFirstBatchApplication.class);
		app.setWebApplicationType(WebApplicationType.NONE);
		ConfigurableApplicationContext ctx = app.run(args);
		int exitCode = SpringApplication.exit(ctx);
		System.exit(exitCode);
	}
}
