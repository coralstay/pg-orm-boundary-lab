// ---
// title: jpa-first/engine/JpaObjectGraphReconciliationService
// description: '순수 Spring Data JPA + Hibernate 7 객체 그래프 로딩·더티 체킹·애그리거트 영속성 전이로 4자 정산 대사를 수행하고 계측하는 서비스'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-18'
// ---
// [왜] 원시 SQL이나 jOOQ 없이 Spring Data JPA와 Hibernate 7의 정석 기능(Persistable 배치 삽입, 영속성 컨텍스트,
//   엔티티 컬렉션 로딩, 애그리거트 더티 체킹, Hibernate Statistics)만으로 4자 정산 대사를 구현했을 때의
//   실제 시간·SQL 왕복 수·JVM 힙/GC 특성을 정밀 계측해야 한다.
// [동작] 1) 동일 DeterministicDatasetSpec을 JPA saveAll + flush/clear로 시딩(시간 계측),
//   2) Hibernate Statistics 초기화 후 테넌트별 엔티티 컬렉션을 로드해 자바 객체 그래프로 4자 대사·8종 불일치 판정,
//   3) JpaReconciliationRunEntity 더티 체킹 저장, 4) public.experiment_benchmark_runs에 계측 스냅샷 영속화.
// [확인] JpaFirstExperimentIntegrationTest 및 양 모듈 1원 동등성 테스트로 검증한다.
// [한계] 데이터베이스 공유 버퍼 블록(shared_blks)은 Hibernate 계층에서 직접 수집하지 않으므로 0으로 표기하고
//   대신 Hibernate Statistics prepareStatementCount와 JVM 힙/GC를 핵심 계측치로 기록한다.

package com.settlebook.exp.jpafirst.engine;

import com.settlebook.exp.common.BenchmarkMetrics;
import com.settlebook.exp.common.DeterministicDatasetSpec;
import com.settlebook.exp.common.DiscrepancyType;
import com.settlebook.exp.common.ExperimentMode;
import com.settlebook.exp.jpafirst.domain.BenchmarkRunEntity;
import com.settlebook.exp.jpafirst.domain.JpaDiscrepancyEntity;
import com.settlebook.exp.jpafirst.domain.JpaLedgerEntryEntity;
import com.settlebook.exp.jpafirst.domain.JpaOrderEntity;
import com.settlebook.exp.jpafirst.domain.JpaPgSettlementEntity;
import com.settlebook.exp.jpafirst.domain.JpaReconciliationRunEntity;
import com.settlebook.exp.jpafirst.domain.JpaTenantEntity;
import com.settlebook.exp.jpafirst.domain.JpaVoucherEntity;
import com.settlebook.exp.jpafirst.repo.BenchmarkRunJpaRepository;
import com.settlebook.exp.jpafirst.repo.JpaLedgerEntryRepository;
import com.settlebook.exp.jpafirst.repo.JpaOrderRepository;
import com.settlebook.exp.jpafirst.repo.JpaPgSettlementRepository;
import com.settlebook.exp.jpafirst.repo.JpaReconciliationRunRepository;
import com.settlebook.exp.jpafirst.repo.JpaTenantRepository;
import com.settlebook.exp.jpafirst.repo.JpaVoucherRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JpaObjectGraphReconciliationService {

	private static final Logger log = LoggerFactory.getLogger(JpaObjectGraphReconciliationService.class);

	private final JpaTenantRepository tenantRepo;
	private final JpaOrderRepository orderRepo;
	private final JpaLedgerEntryRepository ledgerRepo;
	private final JpaVoucherRepository voucherRepo;
	private final JpaPgSettlementRepository pgRepo;
	private final JpaReconciliationRunRepository runRepo;
	private final BenchmarkRunJpaRepository benchmarkRepo;
	private final EntityManager entityManager;
	private final EntityManagerFactory entityManagerFactory;

	public JpaObjectGraphReconciliationService(
		JpaTenantRepository tenantRepo,
		JpaOrderRepository orderRepo,
		JpaLedgerEntryRepository ledgerRepo,
		JpaVoucherRepository voucherRepo,
		JpaPgSettlementRepository pgRepo,
		JpaReconciliationRunRepository runRepo,
		BenchmarkRunJpaRepository benchmarkRepo,
		EntityManager entityManager,
		EntityManagerFactory entityManagerFactory
	) {
		this.tenantRepo = tenantRepo;
		this.orderRepo = orderRepo;
		this.ledgerRepo = ledgerRepo;
		this.voucherRepo = voucherRepo;
		this.pgRepo = pgRepo;
		this.runRepo = runRepo;
		this.benchmarkRepo = benchmarkRepo;
		this.entityManager = entityManager;
		this.entityManagerFactory = entityManagerFactory;
	}

	@Transactional
	public long seedDatasetViaJpa(DeterministicDatasetSpec.DatasetBundle bundle) {
		long startNs = System.nanoTime();
		LocalDate date = bundle.businessDate();
		Instant now = Instant.now();

		for (DeterministicDatasetSpec.TenantFixture t : bundle.tenants()) {
			if (!tenantRepo.existsById(t.id())) {
				tenantRepo.save(new JpaTenantEntity(t.id(), t.code(), t.tenantName(), "ACTIVE", now));
			}
		}
		tenantRepo.flush();

		if (orderRepo.countByBusinessDate(date) != bundle.orders().size()) {
			pgRepo.deleteByBusinessDate(date);
			voucherRepo.deleteByBusinessDate(date);
			ledgerRepo.deleteByBusinessDate(date);
			orderRepo.deleteByBusinessDate(date);
			entityManager.flush();
			entityManager.clear();

			List<JpaOrderEntity> orders = bundle.orders().stream()
				.map(o -> new JpaOrderEntity(
					o.id(), o.tenantId(), o.businessDate(), o.externalOrderId(),
					o.platformCode(), o.orderStatus(), o.netPaymentKrw(), now
				))
				.toList();
			orderRepo.saveAll(orders);
			orderRepo.flush();
			entityManager.clear();

			List<JpaLedgerEntryEntity> ledgers = new ArrayList<>(bundle.ledgers().size());
			for (DeterministicDatasetSpec.LedgerEntryFixture l : bundle.ledgers()) {
				JpaLedgerEntryEntity entry = new JpaLedgerEntryEntity(
					l.id(), l.tenantId(), l.businessDate(), l.orderId(),
					l.entryType(), l.netLedgerKrw(), l.debitKrw(), l.creditKrw(), now
				);
				entry.addBalancedPair(
					DeterministicDatasetSpec.stableUuid("line-d:" + l.id()),
					DeterministicDatasetSpec.stableUuid("line-c:" + l.id()),
					l.debitKrw()
				);
				ledgers.add(entry);
			}
			ledgerRepo.saveAll(ledgers);
			ledgerRepo.flush();
			entityManager.clear();

			List<JpaVoucherEntity> vouchers = bundle.vouchers().stream()
				.map(v -> new JpaVoucherEntity(
					v.id(), v.tenantId(), v.businessDate(), v.orderId(),
					v.voucherStatus(), v.amountKrw(), "SENT".equalsIgnoreCase(v.voucherStatus()) ? now : null
				))
				.toList();
			voucherRepo.saveAll(vouchers);
			voucherRepo.flush();
			entityManager.clear();

			List<JpaPgSettlementEntity> pgs = bundle.pgSettlements().stream()
				.map(p -> new JpaPgSettlementEntity(
					p.id(), p.tenantId(), p.businessDate(), p.orderId(),
					p.pgProvider(), p.payoutKrw(), now
				))
				.toList();
			pgRepo.saveAll(pgs);
			pgRepo.flush();
			entityManager.clear();
		}

		return (System.nanoTime() - startNs) / 1_000_000L;
	}

	@Transactional
	public BenchmarkMetrics.BenchmarkRunSnapshot executeReconciliationAndRecordMetrics(
		String experimentRunId,
		LocalDate businessDate,
		int ordersPerTenant,
		long seedDurationMs
	) {
		entityManager.clear();
		Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		stats.clear();

		BenchmarkMetrics.JvmResourceSnapshot jvmBefore = BenchmarkMetrics.captureJvmSnapshot();
		long startNs = System.nanoTime();

		List<JpaTenantEntity> tenants = tenantRepo.findByStatusOrderByCodeAsc("ACTIVE");
		int totalOrders = 0;
		int totalDiscrepancies = 0;
		long sumPlatform = 0L;
		long sumLedger = 0L;
		long sumVoucher = 0L;
		long sumPg = 0L;
		Instant executedAt = Instant.now();

		for (JpaTenantEntity tenant : tenants) {
			UUID tenantId = tenant.getId();
			List<JpaOrderEntity> orders = orderRepo.findByTenantIdAndBusinessDate(tenantId, businessDate);
			List<JpaLedgerEntryEntity> ledgers = ledgerRepo.findByTenantIdAndBusinessDate(tenantId, businessDate);
			List<JpaVoucherEntity> vouchers = voucherRepo.findByTenantIdAndBusinessDate(tenantId, businessDate);
			List<JpaPgSettlementEntity> pgs = pgRepo.findByTenantIdAndBusinessDate(tenantId, businessDate);

			Map<UUID, Long> ledgerByOrder = new HashMap<>();
			for (JpaLedgerEntryEntity l : ledgers) {
				ledgerByOrder.merge(l.getOrderId(), l.getNetLedgerKrw(), Math::addExact);
			}
			Map<UUID, Long> sentVoucherByOrder = new HashMap<>();
			Map<UUID, Boolean> unsentVoucherByOrder = new HashMap<>();
			for (JpaVoucherEntity v : vouchers) {
				if (v.isSent()) {
					sentVoucherByOrder.merge(v.getOrderId(), v.getAmountKrw(), Math::addExact);
				} else {
					unsentVoucherByOrder.put(v.getOrderId(), Boolean.TRUE);
				}
			}
			Map<UUID, Long> pgByOrder = new HashMap<>();
			for (JpaPgSettlementEntity p : pgs) {
				pgByOrder.merge(p.getOrderId(), p.getPayoutKrw(), Math::addExact);
			}

			JpaReconciliationRunEntity runEntity = runRepo.findByTenantIdAndBusinessDate(tenantId, businessDate)
				.orElseGet(() -> new JpaReconciliationRunEntity(UUID.randomUUID(), tenantId, businessDate));

			long tPlatform = 0L;
			long tLedger = 0L;
			long tVoucher = 0L;
			long tPg = 0L;
			List<JpaDiscrepancyEntity> discs = new ArrayList<>();

			for (JpaOrderEntity order : orders) {
				long expected = order.effectiveNetPaymentKrw();
				tPlatform = Math.addExact(tPlatform, expected);

				Long lVal = ledgerByOrder.get(order.getId());
				if (lVal == null) {
					discs.add(disc(runEntity, tenantId, businessDate, order, DiscrepancyType.MISSING_LEDGER, expected, 0L, -expected, "원장 행 누락(JPA 객체 대사)"));
				} else {
					tLedger = Math.addExact(tLedger, lVal);
					if (lVal != expected) {
						discs.add(disc(runEntity, tenantId, businessDate, order, DiscrepancyType.LEDGER_AMOUNT_MISMATCH, expected, lVal, lVal - expected, "원장 금액 불일치"));
					}
				}

				boolean hasUnsent = Boolean.TRUE.equals(unsentVoucherByOrder.get(order.getId()));
				Long vVal = sentVoucherByOrder.get(order.getId());
				if (hasUnsent) {
					discs.add(disc(runEntity, tenantId, businessDate, order, DiscrepancyType.UNSENT_VOUCHER, expected, vVal == null ? 0L : vVal, (vVal == null ? 0L : vVal) - expected, "미전송 전표 존재(JPA 객체 대사)"));
				} else if (vVal == null) {
					discs.add(disc(runEntity, tenantId, businessDate, order, DiscrepancyType.MISSING_VOUCHER, expected, 0L, -expected, "전표 행 누락"));
				} else {
					tVoucher = Math.addExact(tVoucher, vVal);
					if (vVal != expected) {
						discs.add(disc(runEntity, tenantId, businessDate, order, DiscrepancyType.VOUCHER_AMOUNT_MISMATCH, expected, vVal, vVal - expected, "전표 금액 불일치"));
					}
				}

				Long pVal = pgByOrder.get(order.getId());
				if (pVal == null) {
					discs.add(disc(runEntity, tenantId, businessDate, order, DiscrepancyType.MISSING_PG_PAYOUT, expected, 0L, -expected, "PG 입금 행 누락"));
				} else {
					tPg = Math.addExact(tPg, pVal);
					if (pVal != expected) {
						discs.add(disc(runEntity, tenantId, businessDate, order, DiscrepancyType.PG_AMOUNT_MISMATCH, expected, pVal, pVal - expected, "PG 입금액 불일치(JPA 객체 대사)"));
					}
				}
			}

			long maxDiff = Math.max(
				Math.abs(tPlatform - tLedger),
				Math.max(Math.abs(tPlatform - tVoucher), Math.abs(tPlatform - tPg))
			);
			String status = discs.isEmpty() && maxDiff == 0L ? "MATCHED" : "MISMATCHED";
			runEntity.updateOutcome(status, orders.size(), tPlatform, tLedger, tVoucher, tPg, maxDiff, executedAt, discs);
			runRepo.saveAndFlush(runEntity);

			totalOrders += orders.size();
			totalDiscrepancies += discs.size();
			sumPlatform = Math.addExact(sumPlatform, tPlatform);
			sumLedger = Math.addExact(sumLedger, tLedger);
			sumVoucher = Math.addExact(sumVoucher, tVoucher);
			sumPg = Math.addExact(sumPg, tPg);
		}

		long reconcileDurationMs = (System.nanoTime() - startNs) / 1_000_000L;
		long sqlCount = stats.getPrepareStatementCount();
		long entitiesLoaded = stats.getEntityLoadCount();
		BenchmarkMetrics.JvmResourceSnapshot jvmAfter = BenchmarkMetrics.captureJvmSnapshot();

		BenchmarkMetrics.BenchmarkRunSnapshot snapshot = new BenchmarkMetrics.BenchmarkRunSnapshot(
			UUID.randomUUID(),
			experimentRunId,
			ExperimentMode.JPA_FIRST,
			businessDate,
			ordersPerTenant,
			totalOrders,
			totalDiscrepancies,
			sumPlatform,
			sumLedger,
			sumVoucher,
			sumPg,
			seedDurationMs,
			reconcileDurationMs,
			seedDurationMs + reconcileDurationMs,
			sqlCount,
			0L,
			0L,
			jvmAfter.heapUsedMb(),
			jvmAfter.heapPeakMb(),
			Math.max(0L, jvmAfter.gcCount() - jvmBefore.gcCount()),
			Math.max(0L, jvmAfter.gcTimeMs() - jvmBefore.gcTimeMs()),
			"Hibernate 7 pure JPA object-graph reconciliation; entityLoads=" + entitiesLoaded + ", batchSize=50",
			executedAt
		);
		benchmarkRepo.saveAndFlush(BenchmarkRunEntity.from(snapshot));
		log.info(
			"JPA-FIRST benchmark finished runId={} date={} orders={} discrepancies={} seedMs={} reconcileMs={} sqlStatements={} entityLoads={} heapPeakMb={}",
			experimentRunId, businessDate, totalOrders, totalDiscrepancies,
			seedDurationMs, reconcileDurationMs, sqlCount, entitiesLoaded, jvmAfter.heapPeakMb()
		);
		return snapshot;
	}

	private static JpaDiscrepancyEntity disc(
		JpaReconciliationRunEntity run,
		UUID tenantId,
		LocalDate businessDate,
		JpaOrderEntity order,
		DiscrepancyType type,
		long expected,
		long actual,
		long diff,
		String detail
	) {
		return new JpaDiscrepancyEntity(
			UUID.randomUUID(), run, tenantId, businessDate,
			order.getId(), order.getExternalOrderId(), type.name(),
			expected, actual, diff, detail, Instant.now()
		);
	}
}
