"""Anti-leakage, Purged CV/CPCV, Calibration & Conformal unit tests for Fase 1 `research/` lab."""

from __future__ import annotations

import math
import random
import sys
import unittest
from datetime import datetime, timedelta
from pathlib import Path

_REPO_ROOT = Path(__file__).resolve().parent.parent
if str(_REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(_REPO_ROOT))


def _make_bars(n: int = 80, start_price: float = 1000.0, drift: float = 0.002) -> list[dict]:
    d0 = datetime(2026, 1, 2)
    bars = []
    px = start_price
    for i in range(n):
        d = (d0 + timedelta(days=i)).strftime("%Y-%m-%d")
        px = max(50.0, px * (1.0 + drift + (0.01 if i % 3 == 0 else -0.005)))
        bars.append(
            {
                "timestamp": d,
                "open": round(px * 0.995, 2),
                "high": round(px * 1.015, 2),
                "low": round(px * 0.985, 2),
                "close": round(px, 2),
                "volume": 1_000_000 + i * 10_000,
            }
        )
    return bars


class TestResearchAntiLeakageAndValidation(unittest.TestCase):
    def test_pit_features_have_zero_future_leakage(self) -> None:
        from research.features import build_pit_features

        bars = _make_bars(80, start_price=1000.0)
        ihsg = _make_bars(80, start_price=7000.0, drift=0.001)
        as_of = bars[50]["timestamp"]

        bf_hist = [
            {"trade_date": bars[49]["timestamp"], "foreign_net": 5e9, "total_value": 50e9, "top3_concentration": 0.15, "foreign_broker_net": 4e9, "retail_broker_net": -2e9},
            {"trade_date": bars[50]["timestamp"], "foreign_net": 8e9, "total_value": 60e9, "top3_concentration": 0.20, "foreign_broker_net": 6e9, "retail_broker_net": -3e9},
        ]
        macro_hist = {
            "USDIDR": [{"trade_date": bars[50]["timestamp"], "close": 16100.0, "ret_5d": 0.4}],
            "EIDO": [{"trade_date": bars[50]["timestamp"], "close": 21.5, "ret_5d": 1.2}],
            "VIX": [{"trade_date": bars[50]["timestamp"], "close": 15.2, "ret_5d": -2.0}],
        }
        news_hist = [{"trade_date": bars[50]["timestamp"], "news_count": 2, "sentiment_score": 0.55}]

        f_clean = build_pit_features(
            "BBCA",
            as_of,
            bars[:51],
            ihsg[:51],
            broker_flow_history=bf_hist,
            macro_history=macro_hist,
            news_history=news_hist,
        )
        self.assertIsNotNone(f_clean)

        # Now append extreme future crashes/spikes strictly AFTER as_of
        bars_mutated = list(bars[:51]) + [
            {"timestamp": bars[55]["timestamp"], "open": 5000, "high": 9000, "low": 100, "close": 8500, "volume": 999_000_000}
        ]
        ihsg_mutated = list(ihsg[:51]) + [
            {"timestamp": bars[55]["timestamp"], "open": 3000, "high": 3100, "low": 2000, "close": 2100, "volume": 999_000_000}
        ]
        bf_mutated = bf_hist + [
            {"trade_date": bars[55]["timestamp"], "foreign_net": -9e12, "total_value": 1e13, "top3_concentration": -0.99, "foreign_broker_net": -9e12, "retail_broker_net": 9e12}
        ]
        macro_mutated = {
            "USDIDR": macro_hist["USDIDR"] + [{"trade_date": bars[55]["timestamp"], "close": 25000.0, "ret_5d": 45.0}],
            "EIDO": macro_hist["EIDO"] + [{"trade_date": bars[55]["timestamp"], "close": 5.0, "ret_5d": -70.0}],
            "VIX": macro_hist["VIX"] + [{"trade_date": bars[55]["timestamp"], "close": 85.0, "ret_5d": 300.0}],
        }
        news_mutated = news_hist + [{"trade_date": bars[55]["timestamp"], "news_count": 50, "sentiment_score": -1.0}]

        f_future_contaminated = build_pit_features(
            "BBCA",
            as_of,
            bars_mutated,
            ihsg_mutated,
            broker_flow_history=bf_mutated,
            macro_history=macro_mutated,
            news_history=news_mutated,
        )
        self.assertEqual(f_clean, f_future_contaminated)

    def test_cross_sectional_ranks_isolated_per_date(self) -> None:
        from research.features import add_cross_sectional_ranks

        rows = [
            {"trade_date": "2026-12-09", "ticker": "A", "ret_20d": 10.0, "v1_score_raw": 80.0},
            {"trade_date": "2026-12-09", "ticker": "B", "ret_20d": 5.0, "v1_score_raw": 60.0},
            {"trade_date": "2026-12-09", "ticker": "C", "ret_20d": 1.0, "v1_score_raw": 40.0},
            {"trade_date": "2026-12-10", "ticker": "A", "ret_20d": -50.0, "v1_score_raw": 20.0},
            {"trade_date": "2026-12-10", "ticker": "B", "ret_20d": -10.0, "v1_score_raw": 30.0},
        ]
        out = add_cross_sectional_ranks(rows, rank_features=("ret_20d", "v1_score_raw"))
        self.assertEqual(out[0]["cs_rank_ret_20d"], 1.0)
        self.assertEqual(out[1]["cs_rank_ret_20d"], 0.5)
        self.assertEqual(out[2]["cs_rank_ret_20d"], 0.0)
        # Date 2026-12-10 is ranked purely within itself
        self.assertEqual(out[3]["cs_rank_ret_20d"], 0.0)
        self.assertEqual(out[4]["cs_rank_ret_20d"], 1.0)

    def test_purged_kfold_and_cpcv_enforce_purge_and_embargo_gaps(self) -> None:
        from research.validation import combinatorial_purged_cv_splits, purged_kfold_splits

        d0 = datetime(2025, 1, 1)
        dates = [(d0 + timedelta(days=i * 3)).strftime("%Y-%m-%d") for i in range(120)]
        purge_days = 28
        embargo_days = 7

        splits = purged_kfold_splits(dates, n_splits=5, purge_calendar_days=purge_days, embargo_calendar_days=embargo_days)
        self.assertEqual(len(splits), 5)
        for tr_idx, va_idx in splits:
            self.assertTrue(len(va_idx) > 0)
            va_dts = [datetime.strptime(dates[i], "%Y-%m-%d") for i in va_idx]
            v_min, v_max = min(va_dts), max(va_dts)
            for ti in tr_idx:
                dt = datetime.strptime(dates[ti], "%Y-%m-%d")
                self.assertFalse(v_min <= dt <= v_max)
                if dt < v_min:
                    self.assertGreater((v_min - dt).days, purge_days)
                if dt > v_max:
                    self.assertGreater((dt - v_max).days, embargo_days)

        cpcv = combinatorial_purged_cv_splits(dates, n_groups=6, n_test_groups=2, purge_calendar_days=28, embargo_calendar_days=7)
        self.assertEqual(len(cpcv), 15)  # C(6, 2) = 15 paths

    def test_isotonic_calibration_conformal_bounds_dsr_pbo_and_gate(self) -> None:
        from research.validation import (
            apply_isotonic_calibrator,
            brier_score,
            conformal_residual_quantiles,
            deflated_sharpe_ratio,
            evaluate_promotion_gate,
            expected_calibration_error,
            fit_isotonic_calibrator,
            probability_of_backtest_overfitting,
        )

        rng = random.Random(42)
        # Genuinely overconfident raw scores (shifted high) vs true win probabilities (0.20..0.65)
        raw_scores = []
        y_true = []
        for _ in range(600):
            s = rng.random()
            p_true = 0.20 + 0.45 * s
            y = 1 if rng.random() < p_true else 0
            overconf = min(0.98, 0.35 + 0.63 * s)
            raw_scores.append(overconf)
            y_true.append(y)

        cal = fit_isotonic_calibrator(raw_scores[:360], y_true[:360])
        # Monotonicity check
        ys = cal["y_probs"]
        self.assertTrue(all(ys[i] <= ys[i + 1] for i in range(len(ys) - 1)))

        eval_raw = raw_scores[360:]
        eval_y = y_true[360:]
        eval_cal = [apply_isotonic_calibrator(cal, s) for s in eval_raw]
        self.assertLess(brier_score(eval_cal, eval_y), brier_score(eval_raw, eval_y))
        self.assertLess(expected_calibration_error(eval_cal, eval_y), expected_calibration_error(eval_raw, eval_y))

        # Conformal 80% coverage test on synthetic Gaussian returns
        cal_actuals = [rng.gauss(1.0, 4.0) for _ in range(250)]
        q = conformal_residual_quantiles([0.0] * len(cal_actuals), cal_actuals, alpha=0.20, window=200)
        test_actuals = [rng.gauss(1.0, 4.0) for _ in range(300)]
        cov = sum(1 for a in test_actuals if q["q_low"] <= a <= q["q_high"]) / len(test_actuals)
        self.assertTrue(0.70 <= cov <= 0.90, f"Unexpected empirical coverage: {cov}")

        # DSR & PBO sanity
        strong_rets = [2.0 + rng.gauss(0.0, 1.5) for _ in range(80)]
        self.assertGreater(deflated_sharpe_ratio(strong_rets, n_trials=5), 0.95)
        self.assertEqual(
            probability_of_backtest_overfitting(
                [[0.1, 0.9], [0.2, 0.8], [0.1, 0.7]],
                [[0.2, 0.8], [0.1, 0.9], [0.2, 0.7]],
            ),
            0.0,
        )
        self.assertEqual(
            probability_of_backtest_overfitting(
                [[0.1, 0.9], [0.2, 0.8]],
                [[0.9, 0.1], [0.8, 0.2]],
            ),
            1.0,
        )

        gate_ok = evaluate_promotion_gate(
            oos_mean_ic=0.075,
            ml_brier=0.195,
            baseline_brier=0.235,
            ml_expectancy_pct=1.15,
            baseline_expectancy_pct=0.20,
            n_oos_trades=45,
            pbo=0.15,
        )
        self.assertTrue(gate_ok["passed"])

        gate_fail = evaluate_promotion_gate(
            oos_mean_ic=0.02,
            ml_brier=0.24,
            baseline_brier=0.23,
            ml_expectancy_pct=0.10,
            baseline_expectancy_pct=0.20,
            n_oos_trades=12,
            pbo=0.45,
        )
        self.assertFalse(gate_fail["passed"])


if __name__ == "__main__":
    unittest.main()
