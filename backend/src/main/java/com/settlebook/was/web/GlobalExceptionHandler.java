// ---
// title: settlebook-was-batch/web/GlobalExceptionHandler
// description: 'REST API 오류를 IETF RFC 9457 ProblemDetail 규격으로 일관 직렬화하는 전역 예외 핸들러'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 잘못된 날짜 형식이나 피처 비활성화 예외가 비표준 오류 본문으로 노출되지 않도록 RFC 9457 Problem Details로 통일한다.
// [동작] IllegalArgumentException·DateTimeParseException을 400 Bad Request ProblemDetail로 매핑한다.
// [확인] DailyCutoffBatchJobIntegrationTest로 검증한다.
// [한계] ResponseEntityExceptionHandler 기본 매핑과 결합해 표준 4xx 상태를 보존한다.

package com.settlebook.was.web;

import java.net.URI;
import java.time.format.DateTimeParseException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	@ExceptionHandler({IllegalArgumentException.class, DateTimeParseException.class})
	public ProblemDetail handleBadRequest(RuntimeException ex) {
		ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
		detail.setType(URI.create("https://settlebook.dev/problems/invalid-request"));
		detail.setTitle("Invalid Request");
		return detail;
	}
}
