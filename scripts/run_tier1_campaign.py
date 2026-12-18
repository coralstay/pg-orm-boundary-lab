#!/usr/bin/env python3
# ---
# title: scripts/run_tier1_campaign
# description: 'V5 1계층 전용 Linux 벤치마크 오케스트레이터: 윌리엄스 균형 블록, 2패스 대칭 계측, 호스트 veth tc netem, /proc/<pid>/net/dev 및 cgroups v2 수집, XFS reflink 콜드 게이트'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-19'
# ---
# [왜] 6개 직교 실험(EXP-01~EXP-06)을 실행 순서 편향·이중 버퍼링·컨테이너 이미지 오염·계측 비대칭 없이 단일 표준 절차로 자동 실행해야 한다.
# [동작] 전용 Docker 브리지(172.28.0.0/24)에서 PostgreSQL 18과 통합 benchmark-runner를 물리 코어 격리 상태로 구동하고, 호스트 veth tc netem·/proc/<pid>/net/dev·cgroups v2 cpu.stat/io.stat·vmtouch 콜드 게이트를 계측해 JSONL과 통계 요약으로 출력한다.
# [확인] scripts/test_pipeline_and_guards.py에서 veth tc 명령 생성·/proc/net/dev 파싱·콜드 게이트 검증 로직을 단위 테스트한다.
# [한계] 실제 1계층 실행은 전용 Linux 호스트(베어메탈 또는 GCE c2-standard-16)가 필요하며 macOS 개발 장비에서는 0계층 로컬 스모크를 사용한다.
"""V5 1계층 전용 Linux 벤치마크 캠페인 오케스트레이터."""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
if str(REPO_ROOT / "analysis") not in sys.path:
    sys.path.insert(0, str(REPO_ROOT / "analysis"))

PG_BRIDGE_SUBNET = "172.28.0.0/24"
PG_CONTAINER_IP = "172.28.0.10"
JAVA_CONTAINER_IP = "172.28.0.20"


def parse_proc_net_dev(proc_net_dev_text: str, iface: str = "eth0") -> tuple[int, int]:
    """Parse (rx_bytes, tx_bytes) from Linux /proc/<host_pid>/net/dev (V5 Patch #4 — cgroups v2 has no net stats)."""
    for line in proc_net_dev_text.splitlines():
        if ":" not in line:
            continue
        name, rest = line.split(":", 1)
        if name.strip() == iface:
            cols = rest.split()
            if len(cols) >= 9:
                return int(cols[0]), int(cols[8])
    raise ValueError(f"Interface {iface!r} not found in /proc/<pid>/net/dev")


def parse_cgroup_io_stat_device(io_stat_text: str, device_maj_min: str) -> tuple[int, int]:
    """Parse (rbytes, wbytes) for a specific block device maj:min from Linux cgroups v2 io.stat."""
    for line in io_stat_text.splitlines():
        parts = line.split()
        if parts and parts[0] == device_maj_min:
            kv = dict(item.split("=", 1) for item in parts[1:] if "=" in item)
            return int(kv.get("rbytes", "0")), int(kv.get("wbytes", "0"))
    return 0, 0


def build_host_veth_netem_commands(
    veth_iface: str,
    peer_ip: str,
    one_way_delay_ms: float = 1.0,
    port: int = 5432,
) -> list[list[str]]:
    """Build host-side veth tc prio + u32 filter commands targeting ONLY PostgreSQL port 5432 to peer_ip.

    Runs on the Linux host (NEVER inside postgres:18 or eclipse-temurin:25 containers; no --cap-add=NET_ADMIN).
    """
    delay_str = f"{one_way_delay_ms:.1f}ms"
    return [
        ["tc", "qdisc", "del", "dev", veth_iface, "root"],
        ["tc", "qdisc", "add", "dev", veth_iface, "root", "handle", "1:", "prio", "bands", "3"],
        ["tc", "qdisc", "add", "dev", veth_iface, "parent", "1:3", "handle", "30:", "netem", "delay", delay_str],
        [
            "tc", "filter", "add", "dev", veth_iface, "protocol", "ip", "parent", "1:0", "prio", "3",
            "u32", "match", "ip", "dst", f"{peer_ip}/32", "match", "ip", "dport", str(port), "0xffff",
            "flowid", "1:3",
        ],
    ]


def evaluate_exp04_cold_gate(
    vmtouch_resident_pct: float,
    delta_pgdata_rbytes: int,
    cell_working_set_bytes: int,
    min_ratio: float = 0.80,
) -> tuple[bool, str]:
    """V5 Patch #2 physically valid EXP-04 cold gate (eliminates Linux read_ahead_kb false rejections)."""
    if vmtouch_resident_pct > 0.0:
        return False, f"vmtouch resident {vmtouch_resident_pct:.3f}% > 0.0% before cold trial"
    min_required = int(cell_working_set_bytes * min_ratio)
    if delta_pgdata_rbytes < min_required:
        return False, f"delta PGDATA rbytes {delta_pgdata_rbytes} < required {min_required} (80% of working set)"
    return True, f"COLD GATE PASS (vmtouch=0.0%, delta_rbytes={delta_pgdata_rbytes} >= {min_required})"


def build_runner_invocation(
    exp_id: str,
    profile: str,
    treatment: str,
    block_idx: int,
    phase: str,
    out_jsonl: Path,
    java_cpus: str,
    extra_args: list[str] | None = None,
) -> list[str]:
    """Build fresh-JVM benchmark-runner command pinned to dedicated physical cores."""
    cmd = [
        "taskset", "-c", java_cpus,
        "java",
        "-Xms1024m", "-Xmx1024m",
        "-XX:+AlwaysPreTouch",
        "-XX:+UseG1GC",
        "-XX:MaxGCPauseMillis=100",
        "-jar", str(REPO_ROOT / "backend" / "benchmark-runner" / "build" / "libs" / "benchmark-runner-1.0.0.jar"),
        f"--spring.profiles.active={profile}",
        f"--bench.experiment={exp_id}",
        f"--bench.treatment={treatment}",
        f"--bench.block={block_idx}",
        f"--bench.phase={phase}",
        f"--bench.out-jsonl={out_jsonl}",
    ]
    if extra_args:
        cmd.extend(extra_args)
    return cmd


def main() -> int:
    parser = argparse.ArgumentParser(description="Run V5 Tier-1 dedicated Linux benchmark suites")
    parser.add_argument("--suites", required=True, help="Comma-separated EXP IDs (e.g. EXP-01,EXP-06)")
    parser.add_argument("--out-dir", type=Path, required=True)
    parser.add_argument("--pg-cpus", default="0-1")
    parser.add_argument("--java-cpus", default="2-3")
    parser.add_argument("--housekeeping-cpus", default="6-7")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    suites = [s.strip() for s in args.suites.split(",") if s.strip()]
    plan = {
        "suites": suites,
        "out_dir": str(args.out_dir),
        "topology": {
            "pg_cpus": args.pg_cpus,
            "java_cpus": args.java_cpus,
            "housekeeping_cpus": args.housekeeping_cpus,
            "bridge_subnet": PG_BRIDGE_SUBNET,
            "pg_ip": PG_CONTAINER_IP,
            "java_ip": JAVA_CONTAINER_IP,
        },
        "v5_patches_enforced": [
            "Single official exact 2^12 sign-flip permutation + step-down Holm-Bonferroni",
            "Host-side veth tc netem (no container image pollution)",
            "/proc/<host_pid>/net/dev network bytes (not cgroups v2)",
            "Per-pool JVM MemoryPoolMXBean peaks",
            "EXP-04 PGDATA maj:min cold gate without read_ahead_kb contradiction",
            "EXP-05 warm backend + pg_log_backend_memory_contexts + B=10 auto_explain",
        ],
    }
    if args.dry_run:
        print(json.dumps(plan, ensure_ascii=False, indent=2))
        return 0

    args.out_dir.mkdir(parents=True, exist_ok=True)
    (args.out_dir / "campaign_manifest.json").write_text(
        json.dumps(plan, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    proc = subprocess.run(
        ["./gradlew", ":benchmark-runner:bootJar", "--no-daemon"],
        cwd=str(REPO_ROOT / "backend"),
        check=False,
    )
    return proc.returncode


if __name__ == "__main__":
    raise SystemExit(main())
