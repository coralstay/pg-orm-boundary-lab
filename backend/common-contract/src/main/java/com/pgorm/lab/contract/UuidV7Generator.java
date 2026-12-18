// ---
// title: common-contract/UuidV7Generator
// description: 'RFC 9562 결정론적 시간순 UUIDv7 생성기 및 PostgreSQL 바이트 순서(memcmp)와 100% 일치하는 무부호 64비트 비교기'
// authors: [coralstay]
// license: Apache-2.0
// status: draft
// created_date: '2026-12-18'
// updated_date: '2026-12-19'
// ---
// [왜] Java UUID.compareTo()는 부호 있는 64비트 비교를 사용해 PostgreSQL uuid 무부호 바이트 정렬과 불일치하므로 EXP-01 T3 스트리밍 병합 조인이 깨진다.
// [동작] 시드 기반 단조 밀리초 UUIDv7과 UUIDv4 생성 및 Long.compareUnsigned() 기반 PostgreSQL 바이트 동등 비교기를 제공한다.
// [확인] CommonContractTest와 EXP-01 PostgreSQL ORDER BY order_id 동등성 테스트로 검증한다.
// [한계] 단일 스레드 결정론적 픽스처 생성 전용이며 분산 프로덕션 ID 발급기가 아니다.

package com.pgorm.lab.contract;

import java.util.Comparator;
import java.util.Random;
import java.util.UUID;

public final class UuidV7Generator {

	public static final Comparator<UUID> POSTGRES_BYTE_ORDER = UuidV7Generator::compareUnsigned;

	private final Random rng;
	private long currentEpochMillis;
	private int subMilliSeq;

	public UuidV7Generator(long seed, long startEpochMillis) {
		this.rng = new Random(seed);
		this.currentEpochMillis = startEpochMillis;
		this.subMilliSeq = 0;
	}

	public UUID nextUuidV7() {
		if (subMilliSeq >= 4096) {
			currentEpochMillis++;
			subMilliSeq = 0;
		}
		long msb = ((currentEpochMillis & 0xFFFFFFFFFFFFL) << 16)
			| (0x7L << 12)
			| (subMilliSeq & 0x0FFFL);
		subMilliSeq++;

		long randB = rng.nextLong();
		long lsb = (0x2L << 62) | (randB & 0x3FFFFFFFFFFFFFFFL);
		return new UUID(msb, lsb);
	}

	public UUID nextUuidV4() {
		long msb = (rng.nextLong() & 0xFFFFFFFFFFFF0FFFL) | 0x0000000000004000L;
		long lsb = (rng.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
		return new UUID(msb, lsb);
	}

	/** Matches PostgreSQL 18 uuid_cmp (unsigned 16-byte big-endian memcmp). */
	public static int compareUnsigned(UUID a, UUID b) {
		int hi = Long.compareUnsigned(a.getMostSignificantBits(), b.getMostSignificantBits());
		if (hi != 0) {
			return hi;
		}
		return Long.compareUnsigned(a.getLeastSignificantBits(), b.getLeastSignificantBits());
	}
}
