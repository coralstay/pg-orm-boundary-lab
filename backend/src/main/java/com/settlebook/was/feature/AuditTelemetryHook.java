// ---
// title: settlebook-was-batch/feature/AuditTelemetryHook
// description: 'CNCF OpenFeature 4단계 평가 생명주기를 SLF4J·Micrometer 감사 지표로 연결하는 Hook'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 배치·대사 로직에 플래그 로그를 섞지 않고 OpenFeature 공식 Hook 4단계에서 일괄 기록한다.
// [동작] after/error/finallyAfter 단계에서 SLF4J 로그·선택적 Micrometer 카운터·유한 감사 링 버퍼를 갱신한다.
// [확인] OpenFeatureOopTest로 검증한다.
// [한계] 장기 영구 감사 이력은 Cloud Logging·Prometheus 스크래핑에 위임한다.

package com.settlebook.was.feature;

import dev.openfeature.sdk.EvaluationContext;
import dev.openfeature.sdk.FlagEvaluationDetails;
import dev.openfeature.sdk.Hook;
import dev.openfeature.sdk.HookContext;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AuditTelemetryHook implements Hook<Object> {

	public record AuditRecord(String flagKey, Object value, String variant, String reason, String targetingKey) {
	}

	private static final Logger log = LoggerFactory.getLogger(AuditTelemetryHook.class);
	private static final int MAX_RECORDS = 256;

	private final MeterRegistry meterRegistry;
	private final ConcurrentLinkedDeque<AuditRecord> records = new ConcurrentLinkedDeque<>();
	private final AtomicLong afterCount = new AtomicLong();
	private final AtomicLong errorCount = new AtomicLong();
	private final AtomicLong finallyCount = new AtomicLong();

	public AuditTelemetryHook() {
		this(null);
	}

	public AuditTelemetryHook(MeterRegistry meterRegistry) {
		this.meterRegistry = meterRegistry;
	}

	@Override
	public Optional<EvaluationContext> before(HookContext<Object> ctx, Map<String, Object> hints) {
		return Optional.empty();
	}

	@Override
	public void after(HookContext<Object> ctx, FlagEvaluationDetails<Object> details, Map<String, Object> hints) {
		String reason = details.getReason() == null ? "UNKNOWN" : details.getReason();
		String variant = details.getVariant() == null ? "none" : details.getVariant();
		String targetingKey = ctx.getCtx() == null ? null : ctx.getCtx().getTargetingKey();
		records.addLast(new AuditRecord(details.getFlagKey(), details.getValue(), variant, reason, targetingKey));
		while (records.size() > MAX_RECORDS) {
			records.pollFirst();
		}
		afterCount.incrementAndGet();
		if (meterRegistry != null) {
			meterRegistry.counter(
				"settlebook_was_feature_flag_evaluations_total",
				"flag", details.getFlagKey(),
				"variant", variant,
				"reason", reason
			).increment();
		}
		log.debug("OpenFeature evaluated flag={} variant={} reason={}", details.getFlagKey(), variant, reason);
	}

	@Override
	public void error(HookContext<Object> ctx, Exception error, Map<String, Object> hints) {
		errorCount.incrementAndGet();
		log.warn("OpenFeature error flag={} msg={}", ctx.getFlagKey(), error.getMessage());
	}

	@Override
	public void finallyAfter(HookContext<Object> ctx, FlagEvaluationDetails<Object> details, Map<String, Object> hints) {
		finallyCount.incrementAndGet();
	}

	public List<AuditRecord> recentRecords() {
		return List.copyOf(records);
	}

	public long afterCount() {
		return afterCount.get();
	}

	public long errorCount() {
		return errorCount.get();
	}

	public long finallyCount() {
		return finallyCount.get();
	}
}
