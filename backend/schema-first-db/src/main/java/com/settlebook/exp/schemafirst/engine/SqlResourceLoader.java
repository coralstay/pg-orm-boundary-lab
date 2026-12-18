// ---
// title: schema-first-db/engine/SqlResourceLoader
// description: '클래스패스의 SQLFluff 검증 완료 원시 .sql 파일을 UTF-8로 적재·캐시하는 로더'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 자바 문자열 인라인 SQL을 배제하고 외부 .sql 정본 파일만 실행해 SQLFluff 린트와 100% 일치시켜야 한다.
// [동작] 지정 경로의 클래스패스 .sql 파일을 읽어 ConcurrentHashMap에 캐시해 반환한다.
// [확인] SchemaFirstExperimentIntegrationTest로 검증한다.
// [한계] 읽기 전용 클래스패스 리소스 전용이다.

package com.settlebook.exp.schemafirst.engine;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class SqlResourceLoader {

	private final Map<String, String> cache = new ConcurrentHashMap<>();

	public String load(String classpathLocation) {
		return cache.computeIfAbsent(classpathLocation, loc -> {
			ClassPathResource resource = new ClassPathResource(loc);
			try (InputStream in = resource.getInputStream()) {
				return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
			} catch (IOException ex) {
				throw new IllegalStateException("Failed to load raw SQL resource: " + loc, ex);
			}
		});
	}
}
