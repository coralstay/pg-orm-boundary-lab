#!/usr/bin/env python3
# ---
# title: analysis/test_analyze_experiment
# description: 'V5 단일 공식 통계 추론 엔진(윌리엄스 방격·파일럿 게이트·전수 2^12 순열·TOST·Holm-Bonferroni·BH FDR·2x2 직교 대비) 단위 테스트'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-19'
# ---
# [왜] 실험 판정 통계 엔진의 다중 비교 보정·순열 p값 하한·윌리엄스 균형 성질이 수학적으로 정확함을 자동 회귀 테스트로 보증해야 한다.
# [동작] k in {2,3,4,6} 윌리엄스 1차 이월 균형, 파일럿 잔차 게이트, 전수 2^12=4,096 부호 반전 순열(우월성·비열등성·TOST), Holm-Bonferroni, BH FDR, EXP-04 2x2 대비, EXP-05 선형 대비를 검증한다.
# [확인] python3 -m unittest discover -s analysis -p "test_*.py" -v 로 실행한다.
# [한계] 실제 벤치마크 JSONL 데이터 분포 검증은 1계층 실행 후 사후 분석 단계에서 수행한다.
"""V5 통계 분석 엔진 단위 테스트."""

from __future__ import annotations

import json
import math
import tempfile
import unittest
from collections import Counter
from pathlib import Path

import analyze_experiment as ae


class AnalyzeExperimentTest(unittest.TestCase):
    def test_williams_square_first_order_carryover_balance(self) -> None:
        for k in (2, 3, 4, 6):
            names = [f"T{i}" for i in range(1, k + 1)]
            blocks = ae.build_balanced_blocks(names, target_blocks=12)
            self.assertEqual(len(blocks), 12)
            # Every position has every treatment equally often
            for pos in range(k):
                pos_counts = Counter(row[pos] for row in blocks)
                self.assertEqual(set(pos_counts.values()), {12 // k})
            # Every ordered adjacent pair (a -> b, a != b) appears equally often
            pair_counts: Counter[tuple[str, str]] = Counter()
            for row in blocks:
                for a, b in zip(row, row[1:]):
                    pair_counts[(a, b)] += 1
            self.assertEqual(len(pair_counts), k * (k - 1))
            self.assertEqual(len(set(pair_counts.values())), 1)

    def test_pilot_stability_gate_passes_low_noise_and_escalates_high_noise(self) -> None:
        low_noise = [
            [10.00 + 0.01 * b, 9.70 + 0.01 * b, 9.40 + 0.01 * b]
            for b in range(6)
        ]
        res_ok = ae.evaluate_pilot_stability(low_noise)
        self.assertTrue(res_ok.primary_gate_passed)
        self.assertEqual(res_ok.recommended_blocks, 12)

        high_noise = [
            [10.00, 9.70, 9.40],
            [10.12, 9.60, 9.52],
            [9.90, 9.82, 9.31],
            [10.08, 9.65, 9.55],
            [9.95, 9.79, 9.28],
            [10.10, 9.61, 9.49],
        ]
        res_bad = ae.evaluate_pilot_stability(high_noise)
        self.assertFalse(res_bad.primary_gate_passed)
        self.assertEqual(res_bad.recommended_blocks, 24)

    def test_exact_2_to_12_sign_flip_permutation_and_non_inferiority(self) -> None:
        deltas = [-0.30] * 12  # ~26% reduction
        p_sup = ae.exact_sign_flip_permutation_p(deltas, alternative="less", null_margin=math.log(0.80))
        self.assertAlmostEqual(p_sup, 1.0 / 4096.0, places=12)

        # Non-inferiority H0: delta >= ln(1.15) vs H1: delta < ln(1.15)
        ni_deltas = [0.04, 0.05, 0.03, 0.06, 0.04, 0.05, 0.04, 0.05, 0.03, 0.04, 0.05, 0.04]
        p_ni = ae.exact_sign_flip_permutation_p(ni_deltas, alternative="less", null_margin=math.log(1.15))
        self.assertAlmostEqual(p_ni, 1.0 / 4096.0, places=12)

    def test_exact_tost_equivalence_using_single_official_permutation_engine(self) -> None:
        bound = math.log(1.08)
        near_zero = [0.005, -0.004, 0.003, -0.002, 0.006, -0.003, 0.002, -0.005, 0.004, -0.001, 0.003, -0.004]
        p_tost, p_low, p_high = ae.exact_tost_permutation_p(near_zero, -bound, bound)
        self.assertLess(p_tost, 0.001)
        self.assertAlmostEqual(p_tost, max(p_low, p_high), places=12)

        outside = [0.12] * 12
        p_tost_fail, _, _ = ae.exact_tost_permutation_p(outside, -bound, bound)
        self.assertGreater(p_tost_fail, 0.5)

    def test_step_down_holm_bonferroni_and_bh_fdr(self) -> None:
        hb = ae.holm_bonferroni_adjust([0.001, 0.020, 0.040], alpha=0.05)
        self.assertAlmostEqual(hb[0]["adjusted_p"], 0.003, places=9)
        self.assertAlmostEqual(hb[1]["adjusted_p"], 0.040, places=9)
        self.assertAlmostEqual(hb[2]["adjusted_p"], 0.040, places=9)
        self.assertTrue(all(item["rejected"] for item in hb))

        bh = ae.benjamini_hochberg_adjust([0.005, 0.030, 0.200], q_level=0.05)
        self.assertAlmostEqual(bh[0]["q_value"], 0.015, places=9)
        self.assertAlmostEqual(bh[1]["q_value"], 0.045, places=9)
        self.assertTrue(bh[0]["rejected"] and bh[1]["rejected"])
        self.assertFalse(bh[2]["rejected"])

    def test_exp04_2x2_orthogonal_log_contrasts_and_exp05_linear_contrast(self) -> None:
        # Pure multiplicative effects: A=0.5x, B=0.6x, synergy AB=0.8x
        c = ae.factorial_2x2_log_contrasts([100.0] * 4, [60.0] * 4, [50.0] * 4, [24.0] * 4)
        self.assertAlmostEqual(c["C_AB"][0], math.log(0.8), places=9)

        d_b = ae.exp05_incremental_overhead_contrast([100.0] * 4, [200.0] * 4, [125.0] * 4, max_retained_fraction=0.40)
        self.assertAlmostEqual(d_b[0], -15.0, places=9)

    def test_analyze_jsonl_paired_end_to_end(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / "run.jsonl"
            rows = []
            for b in range(1, 13):
                rows.append(json.dumps({"phase": "WARMUP", "block": b, "treatment": "T1", "reconcile_compute_us": 999999}))
                rows.append(json.dumps({"phase": "MEASURE", "block": b, "treatment": "T1", "reconcile_compute_us": 50000 + b * 10}))
                rows.append(json.dumps({"phase": "MEASURE", "block": b, "treatment": "T3", "reconcile_compute_us": 100000 + b * 20}))
            p.write_text("\n".join(rows), encoding="utf-8")
            res = ae.analyze_jsonl_paired(p, "reconcile_compute_us", "T1", "T3", alternative="less", null_margin=math.log(0.80))
            self.assertEqual(res["n_blocks"], 12)
            self.assertAlmostEqual(res["official_permutation_p"], 1.0 / 4096.0, places=12)
            self.assertLess(res["descriptive_ratio_estimate"], 0.55)


if __name__ == "__main__":
    unittest.main()
