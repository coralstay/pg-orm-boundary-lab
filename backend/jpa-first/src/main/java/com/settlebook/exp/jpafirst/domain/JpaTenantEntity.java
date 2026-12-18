// ---
// title: jpa-first/domain/JpaTenantEntity
// description: '대조군 A(JPA 중심) 프랜차이즈 테넌트 엔티티'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] JPA 중심 대조군에서 테넌트 마스터와 연관 주문·원장·전표의 참조 무결성을 엔티티 객체로 관리한다.
// [동작] exp_jpa_first.tenants 테이블에 매핑되며 Persistable<UUID>로 신규 삽입 시 불필요한 SELECT를 방지한다.
// [확인] JpaFirstExperimentIntegrationTest로 검증한다.
// [한계] 실험 대조군 전용 단순 마스터 엔티티다.

package com.settlebook.exp.jpafirst.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "tenants")
public class JpaTenantEntity implements Persistable<UUID> {

	@Id
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Column(name = "code", nullable = false, unique = true, length = 64)
	private String code;

	@Column(name = "tenant_name", nullable = false, length = 200)
	private String tenantName;

	@Column(name = "status", nullable = false, length = 32)
	private String status;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Transient
	private boolean isNew = true;

	protected JpaTenantEntity() {
	}

	public JpaTenantEntity(UUID id, String code, String tenantName, String status, Instant createdAt) {
		this.id = id;
		this.code = code;
		this.tenantName = tenantName;
		this.status = status;
		this.createdAt = createdAt;
		this.isNew = true;
	}

	@Override
	public UUID getId() {
		return id;
	}

	@Override
	public boolean isNew() {
		return isNew;
	}

	@PostLoad
	@PostPersist
	void markNotNew() {
		this.isNew = false;
	}

	public String getCode() {
		return code;
	}

	public String getTenantName() {
		return tenantName;
	}

	public String getStatus() {
		return status;
	}
}
