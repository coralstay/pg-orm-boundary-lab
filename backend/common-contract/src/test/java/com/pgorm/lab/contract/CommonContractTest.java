// ---
// title: common-contract/CommonContractTest
// description: '순수 계약 모듈(MoneyKrw, UUIDv7 무부호 바이트 비교, Zipf 편중 생성기, 8종 불일치 판정, JVM 풀별 피크 계측) 단위 테스트'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] 6개 실험 전체의 기준 계약인 금액 연산·UUID 바이트 정렬·8종 불일치·계측기 불변식을 스프링/DB 없이 즉시 검증해야 한다.
// [동작] 오버플로 차단, 무부호 UUID 비교와 부호 UUID 비교 차이, Zipf 단조 감소, 8종 불일치 전수 발생, 풀별 피크 맵을 단위 테스트한다.
// [확인] ./gradlew :common-contract:check 로 실행한다.
// [한계] 실제 PostgreSQL 18 ORDER BY 및 SQL 동등성은 benchmark-runner 통합 테스트에서 검증한다.

package com.pgorm.lab.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pgorm.lab.contract.SettlementFixtures.DiscrepancyRecord;
import com.pgorm.lab.contract.SettlementFixtures.GeneratedDataset;
import com.pgorm.lab.contract.SettlementFixtures.ReconciliationResult;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CommonContractTest {

	@Test
	void moneyKrwRejectsOverflowAndComputesExactFees() {
		assertThat(MoneyKrw.add(10_000L, 500L)).isEqualTo(10_500L);
		assertThat(MoneyKrw.feeBps(20_000L, 300)).isEqualTo(600L);
		assertThat(MoneyKrw.vat10Pct(600L)).isEqualTo(60L);
		assertThatThrownBy(() -> MoneyKrw.add(Long.MAX_VALUE, 1L)).isInstanceOf(ArithmeticException.class);
	}

	@Test
	void unsignedUuidComparatorMatchesPostgresByteOrderWhereJavaCompareToFails() {
		UUID lowUnsigned = UUID.fromString("7fffffff-ffff-7fff-8000-000000000001");
		UUID highUnsigned = UUID.fromString("80000000-0000-7000-8000-000000000001");
		// Java's signed compareTo mistakenly puts 0x8000... BEFORE 0x7fff...
		assertThat(highUnsigned.compareTo(lowUnsigned)).isLessThan(0);
		// PostgreSQL unsigned memcmp puts 0x7fff... BEFORE 0x8000...
		assertThat(UuidV7Generator.compareUnsigned(lowUnsigned, highUnsigned)).isLessThan(0);
	}

	@Test
	void zipfDatasetGeneratorProducesDeterministicSkewAndAllEightDiscrepancyTypes() {
		LocalDate day = LocalDate.of(2026, 12, 17);
		GeneratedDataset ds1 = ZipfSettlementDatasetGenerator.generate(day, 500, 10, 0.10, 42L);
		GeneratedDataset ds2 = ZipfSettlementDatasetGenerator.generate(day, 500, 10, 0.10, 42L);
		assertThat(ds1.orders()).hasSize(500);
		assertThat(ds1.orders()).isEqualTo(ds2.orders());

		int[] alloc = ZipfSettlementDatasetGenerator.allocateZipfOrders(1000, 10);
		assertThat(alloc[0]).isGreaterThan(alloc[1]).isGreaterThan(alloc[9]);

		Set<DiscrepancyType> seenTypes = EnumSet.noneOf(DiscrepancyType.class);
		for (UUID tenant : ds1.tenantIdsOrderedByVolumeDesc()) {
			ReconciliationResult res = ReconciliationCore.reconcileHashJoin(
				tenant,
				day,
				ds1.orders().stream().filter(r -> r.tenantId().equals(tenant)).toList(),
				ds1.ledgerEntries().stream().filter(r -> r.tenantId().equals(tenant)).toList(),
				ds1.ledgerLines().stream().filter(r -> r.tenantId().equals(tenant)).toList(),
				ds1.vouchers().stream().filter(r -> r.tenantId().equals(tenant)).toList(),
				ds1.pgSettlements().stream().filter(r -> r.tenantId().equals(tenant)).toList()
			);
			for (DiscrepancyRecord d : res.discrepancies()) {
				seenTypes.add(d.discrepancyType());
			}
		}
		assertThat(seenTypes).containsExactlyInAnyOrder(DiscrepancyType.values());
	}

	@Test
	void jvmTelemetryReportsPerPoolPeaksWithoutSumming() {
		JvmTelemetryCollector collector = JvmTelemetryCollector.startCurrentThread();
		byte[] scratch = new byte[64 * 1024];
		assertThat(scratch.length).isEqualTo(65_536);
		JvmTelemetryCollector.IntervalSnapshot snap = collector.stop();
		assertThat(snap.wallMicros()).isGreaterThan(0L);
		assertThat(snap.perPoolPeakUsedBytes()).isNotEmpty();
	}
}
