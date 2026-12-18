#!/usr/bin/env python3
# ---
# title: analysis/analyze_experiment
# description: 'V5 단일 공식 통계 추론 엔진: 윌리엄스 균형 라틴 방격 생성, 파일럿 풀링 잔차 표준편차 게이트, 전수 2^F 부호 반전 순열 검정(우월성·비열등성·TOST), 단계적 Holm-Bonferroni, Benjamini-Hochberg FDR, 2x2 직교 대비'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-19'
# ---
# [왜] 6개 직교 영속성 경계 실험(EXP-01~EXP-06)에서 이중 검정·Bonferroni 오용·의사 반복을 원천 차단하고 단일 공식 비모수 추론 엔진으로 모든 가설을 재현 가능하게 판정해야 한다.
# [동작] 외부 의존성 없는 표준 Python으로 윌리엄스 균형 교차 배치 생성, 파일럿 2원 분산 분석 잔차 게이트, 전수 2^F 부호 반전 순열 검정(우월성·비열등성·양측 동등성 TOST), 단계적 Holm-Bonferroni, Benjamini-Hochberg FDR, 기술용 짝지은 Student-t 신뢰구간과 Cliff's delta를 계산한다.
# [확인] python3 -m unittest discover -s analysis -p "test_*.py" -v 단위 테스트로 수학적 불변식과 경계값을 검증한다.
# [한계] 전수 부호 반전 순열은 F <= 16 블록(최대 65,536 조합)에서 정확 전수 계산하고, F > 16에서는 결정론적 시드 기반 100,000회 몬테카를로 순열로 자동 전환한다.
"""pg-orm-boundary-lab V5 통계 분석 및 실험 설계 생성 엔진."""

from __future__ import annotations

import argparse
import itertools
import json
import math
import random
import statistics
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Iterable, Sequence

# Exact two-sided Student-t critical values for alpha=0.05 (95% CI) and alpha=0.10 (90% CI)
_T_CRIT_95 = {
    1: 12.7062, 2: 4.3027, 3: 3.1824, 4: 2.7764, 5: 2.5706,
    6: 2.4469, 7: 2.3646, 8: 2.3060, 9: 2.2622, 10: 2.2281,
    11: 2.2010, 12: 2.1788, 13: 2.1604, 14: 2.1448, 15: 2.1314,
    16: 2.1199, 17: 2.1098, 18: 2.1009, 19: 2.0930, 20: 2.0860,
    21: 2.0796, 22: 2.0739, 23: 2.0687, 24: 2.0639, 25: 2.0595,
    30: 2.0423, 40: 2.0211, 60: 2.0003,
}

_T_CRIT_90 = {
    1: 6.3138, 2: 2.9200, 3: 2.3534, 4: 2.1318, 5: 2.0150,
    6: 1.9432, 7: 1.8946, 8: 1.8595, 9: 1.8331, 10: 1.8125,
    11: 1.7959, 12: 1.7823, 13: 1.7709, 14: 1.7613, 15: 1.7531,
    16: 1.7459, 17: 1.7396, 18: 1.7341, 19: 1.7291, 20: 1.7247,
    21: 1.7207, 22: 1.7171, 23: 1.7139, 24: 1.7109, 25: 1.7081,
    30: 1.6973, 40: 1.6839, 60: 1.6706,
}


def t_critical(df: int, confidence: float = 0.95) -> float:
    """Return two-sided Student-t critical value for given degrees of freedom."""
    if df < 1:
        raise ValueError(f"df must be >= 1, got {df}")
    table = _T_CRIT_95 if abs(confidence - 0.95) < 1e-6 else _T_CRIT_90
    if df in table:
        return table[df]
    keys = sorted(table.keys())
    if df > keys[-1]:
        return 1.9600 if abs(confidence - 0.95) < 1e-6 else 1.6449
    for lo, hi in zip(keys, keys[1:]):
        if lo < df < hi:
            w = (df - lo) / (hi - lo)
            return table[lo] * (1.0 - w) + table[hi] * w
    return table[keys[-1]]


def generate_williams_square(treatments: Sequence[str]) -> list[list[str]]:
    """Generate a first-order carryover-balanced Williams design for k treatments.

    - Even k (2, 4, 6, ...): produces k balanced sequences (every treatment precedes every other once).
    - Odd k (3, 5, ...): produces 2*k balanced sequences (forward + reversed rows; every ordered pair appears twice).
    """
    k = len(treatments)
    if k < 2:
        raise ValueError("Williams design requires at least 2 treatments")
    base: list[int] = [0]
    for i in range(1, k):
        if i % 2 == 1:
            base.append((i + 1) // 2)
        else:
            base.append(k - (i // 2))
    rows: list[list[int]] = [[(idx + shift) % k for idx in base] for shift in range(k)]
    if k % 2 == 1:
        rows = rows + [list(reversed(r)) for r in rows]
    return [[treatments[idx] for idx in row] for row in rows]


def build_balanced_blocks(treatments: Sequence[str], target_blocks: int = 12) -> list[list[str]]:
    """Tile complete Williams squares to reach target_blocks (must be an exact multiple)."""
    unit = generate_williams_square(treatments)
    if target_blocks % len(unit) != 0:
        raise ValueError(
            f"target_blocks={target_blocks} must be an exact multiple of Williams unit size {len(unit)} "
            f"for k={len(treatments)}"
        )
    reps = target_blocks // len(unit)
    return [list(row) for _ in range(reps) for row in unit]


@dataclass(frozen=True)
class PilotStabilityResult:
    n_blocks: int
    n_treatments: int
    df_residual: int
    residual_sd: float
    sd_diff_pooled: float
    sd_interaction_pooled: float
    primary_gate_passed: bool
    interaction_gate_passed: bool
    recommended_blocks: int


def evaluate_pilot_stability(
    log_matrix: Sequence[Sequence[float]],
    primary_threshold: float = 0.025,
    interaction_threshold: float = 0.035,
) -> PilotStabilityResult:
    """Two-way block x treatment ANOVA residual SD gate on log-transformed pilot metrics.

    log_matrix has shape [n_blocks][n_treatments].
    """
    n_blocks = len(log_matrix)
    if n_blocks < 2:
        raise ValueError("Pilot requires at least 2 blocks")
    n_treatments = len(log_matrix[0])
    if n_treatments < 2 or any(len(row) != n_treatments for row in log_matrix):
        raise ValueError("Pilot matrix must be rectangular with >= 2 treatments")

    grand_mean = sum(sum(r) for r in log_matrix) / (n_blocks * n_treatments)
    block_means = [sum(r) / n_treatments for r in log_matrix]
    treat_means = [
        sum(log_matrix[b][t] for b in range(n_blocks)) / n_blocks
        for t in range(n_treatments)
    ]

    sse = 0.0
    for b in range(n_blocks):
        for t in range(n_treatments):
            resid = log_matrix[b][t] - block_means[b] - treat_means[t] + grand_mean
            sse += resid * resid

    df_resid = (n_blocks - 1) * (n_treatments - 1)
    s_e = math.sqrt(sse / df_resid)
    sd_diff = math.sqrt(2.0) * s_e
    sd_inter = 2.0 * s_e
    primary_ok = sd_diff <= primary_threshold
    inter_ok = sd_inter <= interaction_threshold
    recommended_f = 12 if (primary_ok and inter_ok) else 24
    return PilotStabilityResult(
        n_blocks=n_blocks,
        n_treatments=n_treatments,
        df_residual=df_resid,
        residual_sd=s_e,
        sd_diff_pooled=sd_diff,
        sd_interaction_pooled=sd_inter,
        primary_gate_passed=primary_ok,
        interaction_gate_passed=inter_ok,
        recommended_blocks=recommended_f,
    )


def exact_sign_flip_permutation_p(
    deltas: Sequence[float],
    alternative: str = "less",
    null_margin: float = 0.0,
    seed: int = 20261218,
) -> float:
    """Exact paired sign-flip permutation p-value testing H0 against alternative.

    Shifts each paired block contrast by null_margin: shifted_i = deltas[i] - null_margin.
    - alternative='less': H0: E[delta] >= null_margin, H1: E[delta] < null_margin
    - alternative='greater': H0: E[delta] <= null_margin, H1: E[delta] > null_margin
    - alternative='two-sided': H0: E[delta] == null_margin, H1: E[delta] != null_margin
    """
    n = len(deltas)
    if n == 0:
        raise ValueError("deltas must be non-empty")
    if alternative not in {"less", "greater", "two-sided"}:
        raise ValueError(f"Unsupported alternative: {alternative}")

    shifted = [d - null_margin for d in deltas]
    obs = sum(shifted)
    eps = 1e-12

    def _matches(val: float) -> bool:
        if alternative == "less":
            return val <= obs + eps
        if alternative == "greater":
            return val >= obs - eps
        return abs(val) >= abs(obs) - eps

    if n <= 16:
        total = 1 << n
        extreme = 0
        for signs in itertools.product((-1.0, 1.0), repeat=n):
            perm_sum = sum(s * x for s, x in zip(signs, shifted))
            if _matches(perm_sum):
                extreme += 1
        return extreme / total

    rng = random.Random(seed)
    n_mc = 100_000
    extreme = 1  # Phipson-Smyth +1 continuity safeguard for Monte Carlo
    for _ in range(n_mc):
        perm_sum = sum((x if rng.random() < 0.5 else -x) for x in shifted)
        if _matches(perm_sum):
            extreme += 1
    return extreme / (n_mc + 1)


def exact_tost_permutation_p(
    deltas: Sequence[float],
    lower_bound: float,
    upper_bound: float,
) -> tuple[float, float, float]:
    """V5 single official Two One-Sided Tests equivalence p-value using exact sign-flip permutation.

    Tests H0: E[delta] <= lower_bound OR E[delta] >= upper_bound
    against H1: lower_bound < E[delta] < upper_bound.
    Returns (p_tost = max(p_low, p_high), p_low, p_high).
    """
    if lower_bound >= upper_bound:
        raise ValueError("lower_bound must be strictly less than upper_bound")
    p_low = exact_sign_flip_permutation_p(deltas, alternative="greater", null_margin=lower_bound)
    p_high = exact_sign_flip_permutation_p(deltas, alternative="less", null_margin=upper_bound)
    return max(p_low, p_high), p_low, p_high


def descriptive_paired_t_ci(deltas: Sequence[float], confidence: float = 0.95) -> tuple[float, float, float]:
    """Descriptive paired Student-t confidence interval (mean, lo, hi). Not used as competing gate."""
    n = len(deltas)
    if n < 2:
        raise ValueError("Need >= 2 paired observations for Student-t CI")
    mean = statistics.fmean(deltas)
    sd = statistics.stdev(deltas)
    se = sd / math.sqrt(n)
    crit = t_critical(n - 1, confidence=confidence)
    return mean, mean - crit * se, mean + crit * se


def cliffs_delta(xs: Sequence[float], ys: Sequence[float]) -> float:
    """Compute non-parametric Cliff's delta effect size in [-1, 1]."""
    if not xs or not ys:
        raise ValueError("Both samples must be non-empty")
    gt = 0
    lt = 0
    for x in xs:
        for y in ys:
            if x > y:
                gt += 1
            elif x < y:
                lt += 1
    return (gt - lt) / (len(xs) * len(ys))


def holm_bonferroni_adjust(raw_p_values: Sequence[float], alpha: float = 0.05) -> list[dict[str, float | bool]]:
    """Exact step-down Holm-Bonferroni FWER adjustment."""
    m = len(raw_p_values)
    if m == 0:
        return []
    indexed = sorted(enumerate(raw_p_values), key=lambda pair: pair[1])
    adj = [0.0] * m
    running_max = 0.0
    for rank, (orig_idx, p) in enumerate(indexed):
        step_p = min(1.0, p * (m - rank))
        running_max = max(running_max, step_p)
        adj[orig_idx] = running_max
    return [
        {
            "raw_p": float(raw_p_values[i]),
            "adjusted_p": float(adj[i]),
            "rejected": bool(adj[i] < alpha),
        }
        for i in range(m)
    ]


def benjamini_hochberg_adjust(raw_p_values: Sequence[float], q_level: float = 0.05) -> list[dict[str, float | bool]]:
    """Benjamini-Hochberg FDR q-value adjustment for exploratory slices."""
    m = len(raw_p_values)
    if m == 0:
        return []
    indexed = sorted(enumerate(raw_p_values), key=lambda pair: pair[1], reverse=True)
    q_vals = [0.0] * m
    running_min = 1.0
    for rev_pos, (orig_idx, p) in enumerate(indexed):
        rank = m - rev_pos
        val = min(1.0, p * m / rank)
        running_min = min(running_min, val)
        q_vals[orig_idx] = running_min
    return [
        {
            "raw_p": float(raw_p_values[i]),
            "q_value": float(q_vals[i]),
            "rejected": bool(q_vals[i] < q_level),
        }
        for i in range(m)
    ]


def factorial_2x2_log_contrasts(
    y00: Sequence[float],
    y01: Sequence[float],
    y10: Sequence[float],
    y11: Sequence[float],
) -> dict[str, list[float]]:
    """Compute block-level orthogonal 2x2 log contrasts C_A, C_B, C_AB for EXP-04.

    - C_A,b  = 0.5 * ((ln y10 + ln y11) - (ln y00 + ln y01))  [Partitioning main effect]
    - C_B,b  = 0.5 * ((ln y01 + ln y11) - (ln y00 + ln y10))  [Covering index main effect]
    - C_AB,b = (ln y11 - ln y10) - (ln y01 - ln y00)          [Multiplicative synergy interaction]
    """
    n = len(y00)
    if not (len(y01) == len(y10) == len(y11) == n) or n == 0:
        raise ValueError("All 4 factorial cell sequences must have equal non-zero length")
    c_a: list[float] = []
    c_b: list[float] = []
    c_ab: list[float] = []
    for a0b0, a0b1, a1b0, a1b1 in zip(y00, y01, y10, y11):
        l00, l01, l10, l11 = math.log(a0b0), math.log(a0b1), math.log(a1b0), math.log(a1b1)
        c_a.append(0.5 * ((l10 + l11) - (l00 + l01)))
        c_b.append(0.5 * ((l01 + l11) - (l00 + l10)))
        c_ab.append((l11 - l10) - (l01 - l00))
    return {"C_A": c_a, "C_B": c_b, "C_AB": c_ab}


def exp05_incremental_overhead_contrast(
    t1_baseline: Sequence[float],
    t2_row_deferred: Sequence[float],
    tx_candidate: Sequence[float],
    max_retained_fraction: float = 0.40,
) -> list[float]:
    """Compute EXP-05 block-level linear incremental commit overhead contrast D_b.

    D_b = (Tx_b - T1_b) - max_retained_fraction * (T2_b - T1_b).
    D_b < 0 indicates candidate cuts incremental commit overhead by > (1 - max_retained_fraction).
    """
    n = len(t1_baseline)
    if not (len(t2_row_deferred) == len(tx_candidate) == n) or n == 0:
        raise ValueError("All EXP-05 series must have equal non-zero length")
    return [
        (tx - t1) - max_retained_fraction * (t2 - t1)
        for t1, t2, tx in zip(t1_baseline, t2_row_deferred, tx_candidate)
    ]


@dataclass(frozen=True)
class SummaryStats:
    n: int
    median: float
    p95: float
    p99: float
    iqr: float
    mean: float


def summarize_distribution(values: Iterable[float]) -> SummaryStats:
    """Compute distribution summary (median, p95, p99, IQR, mean)."""
    xs = sorted(float(v) for v in values)
    n = len(xs)
    if n == 0:
        raise ValueError("values must be non-empty")

    def _pct(p: float) -> float:
        if n == 1:
            return xs[0]
        pos = p * (n - 1)
        lo = math.floor(pos)
        hi = math.ceil(pos)
        if lo == hi:
            return xs[lo]
        return xs[lo] * (hi - pos) + xs[hi] * (pos - lo)

    return SummaryStats(
        n=n,
        median=_pct(0.50),
        p95=_pct(0.95),
        p99=_pct(0.99),
        iqr=_pct(0.75) - _pct(0.25),
        mean=statistics.fmean(xs),
    )


def analyze_jsonl_paired(
    jsonl_path: Path,
    metric_key: str,
    treatment_a: str,
    treatment_b: str,
    alternative: str = "less",
    null_margin: float = 0.0,
    log_scale: bool = True,
) -> dict[str, object]:
    """Analyze a paired block .jsonl benchmark run using V5 single official permutation test."""
    by_block: dict[int, dict[str, float]] = {}
    for line in jsonl_path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line:
            continue
        row = json.loads(line)
        if row.get("phase") != "MEASURE":
            continue
        blk = int(row["block"])
        trt = str(row["treatment"])
        if trt in {treatment_a, treatment_b}:
            by_block.setdefault(blk, {})[trt] = float(row[metric_key])

    blocks = sorted(b for b, vals in by_block.items() if treatment_a in vals and treatment_b in vals)
    if not blocks:
        raise ValueError(f"No complete paired MEASURE blocks for {treatment_a} vs {treatment_b}")
    xs = [by_block[b][treatment_a] for b in blocks]
    ys = [by_block[b][treatment_b] for b in blocks]
    deltas = [
        (math.log(x) - math.log(y)) if log_scale else (x - y)
        for x, y in zip(xs, ys)
    ]
    p_val = exact_sign_flip_permutation_p(deltas, alternative=alternative, null_margin=null_margin)
    mean, lo, hi = descriptive_paired_t_ci(deltas, confidence=0.95)
    return {
        "n_blocks": len(blocks),
        "metric": metric_key,
        "contrast": f"{treatment_a} vs {treatment_b}",
        "log_scale": log_scale,
        "alternative": alternative,
        "null_margin": null_margin,
        "official_permutation_p": p_val,
        "descriptive_mean_delta": mean,
        "descriptive_95pct_t_ci": [lo, hi],
        "descriptive_ratio_estimate": math.exp(mean) if log_scale else None,
        "cliffs_delta": cliffs_delta(xs, ys),
        "summary_a": asdict(summarize_distribution(xs)),
        "summary_b": asdict(summarize_distribution(ys)),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="pg-orm-boundary-lab V5 Statistical Engine")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_w = sub.add_parser("williams", help="Generate Williams balanced block schedule")
    p_w.add_argument("--treatments", required=True, help="Comma-separated treatment names")
    p_w.add_argument("--blocks", type=int, default=12)

    p_a = sub.add_parser("paired", help="Run V5 exact sign-flip permutation analysis on JSONL")
    p_a.add_argument("--jsonl", type=Path, required=True)
    p_a.add_argument("--metric", required=True)
    p_a.add_argument("--a", required=True)
    p_a.add_argument("--b", required=True)
    p_a.add_argument("--alternative", choices=["less", "greater", "two-sided"], default="less")
    p_a.add_argument("--null-margin", type=float, default=0.0)
    p_a.add_argument("--linear", action="store_true")

    args = parser.parse_args()
    if args.cmd == "williams":
        names = [t.strip() for t in args.treatments.split(",") if t.strip()]
        print(json.dumps(build_balanced_blocks(names, args.blocks), ensure_ascii=False, indent=2))
        return 0
    if args.cmd == "paired":
        out = analyze_jsonl_paired(
            args.jsonl,
            metric_key=args.metric,
            treatment_a=args.a,
            treatment_b=args.b,
            alternative=args.alternative,
            null_margin=args.null_margin,
            log_scale=not args.linear,
        )
        print(json.dumps(out, ensure_ascii=False, indent=2))
        return 0
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
