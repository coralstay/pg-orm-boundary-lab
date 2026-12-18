// ---
// title: settlebook-was-batch/batch/TenantCutoffPartitioner
// description: '활성 테넌트별로 Spring Batch 독립 파티션을 생성해 Java 25 가상 스레드 병렬 4자 대사를 분배하는 파티셔너'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 데이터베이스 부하를 피하면서 다수 프랜차이즈 고객사의 새벽 03:00 KST 마감 대사를 빠르게 끝내려면
//   테넌트 단위로 독립 파티션을 분할해 WAS 가상 스레드 워커에 병렬 분배해야 한다.
// [동작] RawSqlSettlementRepository.findActiveTenants()로 활성 테넌트 목록을 조회해
//   각 파티션 ExecutionContext에 tenantId와 tenantCode를 바인딩한다.
// [확인] DailyCutoffBatchJobIntegrationTest로 다중 테넌트 병렬 파티션 실행을 검증한다.
// [한계] 단일 초대형 테넌트 내부를 매장·플랫폼 단위로 추가 샤딩할 때는 복합 파티셔너로 확장한다.

package com.settlebook.was.batch;

import com.settlebook.was.sql.RawSqlSettlementRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.batch.core.partition.Partitioner;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.stereotype.Component;

@Component
public class TenantCutoffPartitioner implements Partitioner {

	public static final String CTX_TENANT_ID = "tenantId";
	public static final String CTX_TENANT_CODE = "tenantCode";

	private final RawSqlSettlementRepository repository;

	public TenantCutoffPartitioner(RawSqlSettlementRepository repository) {
		this.repository = repository;
	}

	@Override
	public Map<String, ExecutionContext> partition(int gridSize) {
		List<RawSqlSettlementRepository.TenantSummary> tenants = repository.findActiveTenants();
		Map<String, ExecutionContext> partitions = new LinkedHashMap<>();
		int idx = 0;
		for (RawSqlSettlementRepository.TenantSummary tenant : tenants) {
			ExecutionContext ctx = new ExecutionContext();
			ctx.putString(CTX_TENANT_ID, tenant.id().toString());
			ctx.putString(CTX_TENANT_CODE, tenant.code());
			partitions.put("tenant-partition-" + idx + "-" + tenant.code(), ctx);
			idx++;
		}
		return partitions;
	}
}
