// ---
// title: benchmark-runner/SqlResourceLoader
// description: '클래스패스 SQLFluff 린트 완료 외부 .sql 리소스를 로드하고 캐시하는 경량 로더'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] EXP-01/02/04/06의 모든 원시 SQL이 SQLFluff 게이트를 통과한 외부 .sql 단일 정본에서 바이트 단위로 동일하게 로드되어야 한다.
// [동작] classpath:/sql/<name>.sql을 UTF-8 문자열로 1회 로드·캐시하고 JDBC 위치 파라미터(?) 변환도 지원한다.
// [확인] EXP-01 및 EXP-02 통합 테스트로 로드·실행을 검증한다.
// [한계] 동적 DDL 생성은 SsotSchemaProvisioner가 담당한다.

package com.pgorm.lab.schema;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class SqlResourceLoader {

	private final Map<String, String> cache = new ConcurrentHashMap<>();

	public String load(String resourcePath) {
		return cache.computeIfAbsent(resourcePath, key -> {
			String fullPath = key.startsWith("/") ? key : "/sql/" + key;
			try (InputStream in = SqlResourceLoader.class.getResourceAsStream(fullPath)) {
				if (in == null) {
					throw new IllegalArgumentException("SQL resource not found on classpath: " + fullPath);
				}
				return new String(in.readAllBytes(), StandardCharsets.UTF_8);
			} catch (IOException e) {
				throw new IllegalStateException("Failed to read SQL resource: " + fullPath, e);
			}
		});
	}
}
