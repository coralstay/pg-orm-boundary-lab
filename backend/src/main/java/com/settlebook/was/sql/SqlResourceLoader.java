// ---
// title: settlebook-was-batch/sql/SqlResourceLoader
// description: '클래스패스 /sql/**/*.sql 외부 원시 SQL 파일을 불변 캐시로 적재하는 단일 로더'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 원시 SQL을 자바 문자열로 흩뿌리면 SQLFluff 정적 린트와 EXPLAIN 오프로딩 계약 검증이 불가능해진다.
//   모든 SQL을 src/main/resources/sql/**/*.sql 파일로 분리하고 이 로더로만 적재해 단일 정본을 유지한다.
// [동작] 요청된 리소스 경로를 UTF-8로 1회 읽어 ConcurrentHashMap에 캐싱해 반환한다.
// [확인] SqlExplainOffloadContractTest 및 DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] 실행 중 핫리로드는 지원하지 않으며 쿼리 변경은 SQLFluff·EXPLAIN 테스트 통과 후 재배포한다.

package com.settlebook.was.sql;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class SqlResourceLoader {

	private final Map<String, String> cache = new ConcurrentHashMap<>();

	public String load(String resourcePath) {
		return cache.computeIfAbsent(resourcePath, SqlResourceLoader::readClasspathSql);
	}

	private static String readClasspathSql(String path) {
		ClassPathResource resource = new ClassPathResource(path);
		if (!resource.exists()) {
			throw new IllegalStateException("Required SQL resource missing on classpath: " + path);
		}
		try (var in = resource.getInputStream()) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException ex) {
			throw new UncheckedIOException("Failed to read SQL resource: " + path, ex);
		}
	}
}
