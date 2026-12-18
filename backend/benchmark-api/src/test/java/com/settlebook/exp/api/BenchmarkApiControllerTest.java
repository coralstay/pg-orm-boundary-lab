// ---
// title: benchmark-api/test/BenchmarkApiControllerTest
// description: '비교 조회 REST API(/api/v1/experiment/summary) 계약을 검증하는 MockMvc 슬라이스 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 컨테이너 기동 없이도 비교 API의 실험 명세 응답 계약을 빠르게 회귀 검증해야 한다.
// [동작] @WebMvcTest로 BenchmarkComparisonController의 /api/v1/experiment/summary 응답을 검증한다.
// [확인] ./gradlew :benchmark-api:test로 검증한다.
// [한계] 실제 DB 비교 행 조회는 Cloud Run Service 라이브 HTTPS 프로브로 확인한다.

package com.settlebook.exp.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(BenchmarkComparisonController.class)
class BenchmarkApiControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private JdbcClient jdbcClient;

	@Test
	void summaryReturnsControlledExperimentSpecification() throws Exception {
		mockMvc.perform(get("/api/v1/experiment/summary"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.independentVariable.controlA").exists())
			.andExpect(jsonPath("$.independentVariable.controlB").exists());
	}
}
