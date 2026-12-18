// ---
// title: benchmark-runner/BigintOrderSequenceEntity
// description: 'EXP-03 8바이트 BIGINT 기본 키 절제용 SEQUENCE pooled-lo(allocationSize=1024) 엔티티'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] Hibernate 7 관용 SEQUENCE pooled-lo(INCREMENT BY 1024)가 JDBC 배치 삽입을 유지하면서 IDENTITY 대비 얼마나 빠른지 실증해야 한다.
// [동작] seq_orders_bigint_pooled(INCREMENT BY 1024)를 사용해 1,024행당 1회 시퀀스 호출로 배치 삽입한다.
// [확인] Exp03AndExp05IntegrationTest에서 TRUNCATE ... CONTINUE IDENTITY 안전성과 함께 검증한다.
// [한계] RESTART IDENTITY를 쓰면 PooledLoOptimizer 메모리 캐시와 충돌(23505)하므로 반드시 CONTINUE IDENTITY를 강제한다.

package com.pgorm.lab.exp03;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "delivery_orders_bigint_seq")
public class BigintOrderSequenceEntity {
	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "orders_bigint_seq_gen")
	@SequenceGenerator(
		name = "orders_bigint_seq_gen",
		sequenceName = "seq_orders_bigint_pooled",
		allocationSize = 1024
	)
	@Column(name = "id", nullable = false)
	private Long id;

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "business_date", nullable = false)
	private LocalDate businessDate;

	@Column(name = "gross_amount_krw", nullable = false)
	private long grossAmountKrw;

	protected BigintOrderSequenceEntity() {
	}

	public BigintOrderSequenceEntity(UUID tenantId, LocalDate businessDate, long grossAmountKrw) {
		this.tenantId = tenantId;
		this.businessDate = businessDate;
		this.grossAmountKrw = grossAmountKrw;
	}
}
