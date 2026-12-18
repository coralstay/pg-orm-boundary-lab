// ---
// title: settlebook-was-batch/SettlebookWasBatchApplication
// description: 'Java 25 + Spring Boot 4.2 + Spring Batch + Raw SQL + CNCF OpenFeature 이중 모드(web/batch) 애플리케이션 진입점'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 단일 불변 컨테이너 이미지로 Cloud Run Service(web 제어판·API)와
//   Cloud Run Job(매일 03:00 KST 마감 배치 실행 후 종료)을 모두 실행해야 한다.
// [동작] SETTLEBOOK_WAS_MODE=batch이면 WebApplicationType.NONE으로 Spring Batch 잡을 실행하고 종료 코드를 반환하며,
//   기본값(web)이면 내장 웹 서버로 상태·대사·수동 트리거·벤치마크 API를 서빙한다.
// [확인] DailyCutoffBatchJobIntegrationTest 및 Cloud Run Service/Job 실배포 프로브로 검증한다.
// [한계] 배치 단발 실행 시 종료 코드는 SpringApplication.exit(ctx)를 통해 Cloud Run Job 재시도 정책으로 전달된다.

package com.settlebook.was;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
@ConfigurationPropertiesScan
public class SettlebookWasBatchApplication {

	public static void main(String[] args) {
		String mode = System.getenv("SETTLEBOOK_WAS_MODE");
		boolean batchMode = "batch".equalsIgnoreCase(mode);
		SpringApplication app = new SpringApplication(SettlebookWasBatchApplication.class);
		if (batchMode) {
			app.setWebApplicationType(WebApplicationType.NONE);
			ConfigurableApplicationContext ctx = app.run(args);
			int exitCode = SpringApplication.exit(ctx);
			System.exit(exitCode);
		}
		app.run(args);
	}
}
