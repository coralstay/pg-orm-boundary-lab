// ---
// title: benchmark-runner/BigintOrderPreAllocatedEntity
// description: 'EXP-03 8바이트 BIGINT 기본 키 절제용 사전 할당 기본 키 엔티티'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] UUID 키 너비 교란 없이 동일한 8바이트 BIGINT 기본 키 전략(사전할당 vs SEQUENCE pooled-lo vs IDENTITY) 단독 효과를 분리해야 한다.
// [동작] delivery_orders_bigint_prealloc 테이블에 애플리케이션 사전 할당 BIGINT 키로 삽입한다.
// [확인] Exp03AndExp05IntegrationTest에서 검증한다.
// [한계] 단일 테이블 PK 절제 전용 엔티티이다.

package com.pgorm.lab.exp03;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "delivery_orders_bigint_prealloc")
public class BigintOrderPreAllocatedEntity {
	@Id
	@Column(name = "id", nullable = false)
	private Long id;

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "business_date", nullable = false)
	private LocalDate businessDate;

	@Column(name = "gross_amount_krw", nullable = false)
	private long grossAmountKrw;

	protected BigintOrderPreAllocatedEntity() {
	}

	public BigintOrderPreAllocatedEntity(Long id, UUID tenantId, LocalDate businessDate, long grossAmountKrw) {
		this.id = id;
		this.tenantId = tenantId;
		this.businessDate = businessDate;
		this.grossAmountKrw = grossAmountKrw;
	}
}
