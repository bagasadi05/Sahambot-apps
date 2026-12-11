"""Unit & integration tests for Fase 2 Zero-Dependency ML Shadow Mode."""

from __future__ import annotations

import gzip
import json
import math
import os
import tempfile
import unittest
from datetime import datetime, timedelta
from pathlib import Path
from unittest import mock

from fastapi.testclient import TestClient


def _make_bars(n: int = 110, start_px: float = 1000.0, drift: float = 0.002) -> list[dict]:
    d0 = datetime(2026, 1, 2)
    bars = []
    px = start_px
    for i in range(n):
        d = (d0 + timedelta(days=i)).strftime("%Y-%m-%d")
        px = max(50.0, px * (1.0 + drift + (0.012 if i % 4 == 0 else -0.005)))
        bars.append(
            {
                "timestamp": d,
                "open": round(px * 0.995, 2),
                "high": round(px * 1.018, 2),
                "low": round(px * 0.982, 2),
                "close": round(px, 2),
                "volume": 2_000_000 + i * 25_000,
            }
        )
    return bars


def _synthetic_shadow_bundle() -> dict:
    from alpha.ml_shadow import SHADOW_FEATURE_COLUMNS

    # Two simple valid LightGBM-format decision trees over feature 0 (ret_1d) and feature 9 (dist_sma200)
    tree1 = {
        "tree_structure": {
            "split_feature": 0,
            "threshold": 0.5,
            "default_left": True,
            "missing_type": "NaN",
            "internal_value": 0.10,
            "left_child": {"leaf_value": -0.25},
            "right_child": {"leaf_value": 0.45},
        }
    }
    tree2 = {
        "tree_structure": {
            "split_feature": 9,
            "threshold": 0.0,
            "default_left": False,
            "missing_type": "None",
            "internal_value": 0.05,
            "left_child": {"leaf_value": -0.15},
            "right_child": {"leaf_value": 0.35},
        }
    }
    return {
        "model_version": "shadow_test_v2",
        "feature_columns": list(SHADOW_FEATURE_COLUMNS),
        "ranker_model": {
            "objective": "lambdarank",
            "num_trees": 2,
            "tree_info": [tree1, tree2],
        },
        "calibrator": {
            "x_knots": [0.0, 0.5, 1.0],
            "y_probs": [0.30, 0.50, 0.68],
        },
        "conformal_80pct_return_band": {
            "q_low": -7.5,
            "q_high": 9.2,
            "n_cal": 250.0,
            "target_coverage": 0.8,
        },
        "training_summary": {
            "n_rows": 10000,
            "oos_rank_ic": {"mean_ic": 0.042},
        },
    }


class TestMlShadowEngine(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self._tmp.name) / "alpha_shadow.db"
        self.model_path = Path(self._tmp.name) / "shadow_test.json.gz"
        bundle = _synthetic_shadow_bundle()
        self.model_path.write_bytes(gzip.compress(json.dumps(bundle).encode("utf-8")))

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_pure_python_tree_evaluator_nan_and_saabas_attribution_sum(self) -> None:
        from alpha.ml_shadow import SHADOW_FEATURE_COLUMNS, format_top_drivers, predict_lgb_dump

        bundle = _synthetic_shadow_bundle()
        dump = bundle["ranker_model"]

        # Case 1: ret_1d = 1.2 (>0.5 -> +0.45), dist_sma200 = 5.0 (>0.0 -> +0.35) => total = 0.80
        vec = [None] * len(SHADOW_FEATURE_COLUMNS)
        vec[0] = 1.2
        vec[9] = 5.0
        pred, contribs = predict_lgb_dump(dump, vec, return_contribs=True)
        self.assertAlmostEqual(pred, 0.80, places=6)
        assert contribs is not None
        # Saabas attribution identity: sum(root internal_values) + sum(contribs) == pred
        root_sum = 0.10 + 0.05
        self.assertAlmostEqual(root_sum + sum(contribs), pred, places=6)

        drivers = format_top_drivers(SHADOW_FEATURE_COLUMNS, contribs, {"ret_1d": 1.2, "dist_sma200": 5.0}, top_n=3)
        self.assertEqual(len(drivers), 2)
        self.assertEqual(drivers[0]["feature"], "ret_1d")
        self.assertEqual(drivers[0]["direction"], "POSITIVE")

        # Case 2: missing_type="NaN" with default_left=True -> -0.25; missing_type="None" treats NaN as 0.0 <= 0.0 -> -0.15
        vec_nan = [None] * len(SHADOW_FEATURE_COLUMNS)
        pred_nan, _ = predict_lgb_dump(dump, vec_nan)
        self.assertAlmostEqual(pred_nan, -0.40, places=6)

    def test_pit_features_strictly_zero_leakage(self) -> None:
        from alpha.ml_shadow import compute_stock_pit_features

        bars = _make_bars(90, start_px=1500.0)
        ihsg = _make_bars(90, start_px=7000.0, drift=0.001)
        as_of = bars[65]["timestamp"]

        f_clean = compute_stock_pit_features("BBCA", as_of, bars[:66], ihsg[:66])
        self.assertIsNotNone(f_clean)

        bars_future = list(bars[:66]) + [
            {"timestamp": bars[70]["timestamp"], "open": 9000, "high": 9999, "low": 100, "close": 500, "volume": 9e8}
        ]
        ihsg_future = list(ihsg[:66]) + [
            {"timestamp": ihsg[70]["timestamp"], "open": 2000, "high": 2100, "low": 1500, "close": 1600, "volume": 9e8}
        ]
        f_mutated = compute_stock_pit_features("BBCA", as_of, bars_future, ihsg_future)
        self.assertEqual(f_clean, f_mutated)

    def test_end_to_end_shadow_scoring_backfill_and_report(self) -> None:
        from alpha.db import init_db
        from alpha.market_data import IHSG_TICKER, cache_prices
        from alpha.ml_shadow import (
            backfill_ml_shadow_outcomes,
            get_ml_shadow_rankings,
            get_ml_shadow_report,
            get_ml_shadow_ticker,
            run_ml_shadow_scoring,
        )

        init_db(self.db_path)
        ihsg_full = _make_bars(105, start_px=7000.0, drift=0.001)
        bbca_full = _make_bars(105, start_px=5000.0, drift=0.004)
        tlkm_full = _make_bars(105, start_px=3000.0, drift=-0.003)
        adro_full = _make_bars(105, start_px=2000.0, drift=0.001)

        # Phase 1: cache only first 80 bars (so signal_date = bar[79])
        cache_prices(IHSG_TICKER, ihsg_full[:80], db_path=self.db_path)
        cache_prices("BBCA", bbca_full[:80], db_path=self.db_path)
        cache_prices("TLKM", tlkm_full[:80], db_path=self.db_path)
        cache_prices("ADRO", adro_full[:80], db_path=self.db_path)

        res = run_ml_shadow_scoring(
            ["BBCA", "TLKM", "ADRO"],
            db_path=self.db_path,
            model_path=self.model_path,
            min_liquidity_idr=1_000_000.0,
        )
        self.assertEqual(res["status"], "OK")
        self.assertTrue(res["shadow_only"])
        self.assertEqual(res["scored"], 3)

        rk = get_ml_shadow_rankings(db_path=self.db_path, limit=10)
        self.assertEqual(rk["status"], "OK")
        self.assertEqual(rk["count"], 3)
        self.assertEqual(rk["rankings"][0]["outcomeStatus"], "PENDING")
        self.assertTrue(len(rk["rankings"][0]["topDrivers"]) >= 1)

        # Phase 2: advance bars by 25 days and verify outcome backfill + close-based SL10
        cache_prices(IHSG_TICKER, ihsg_full, db_path=self.db_path)
        cache_prices("BBCA", bbca_full, db_path=self.db_path)
        cache_prices("TLKM", tlkm_full, db_path=self.db_path)
        cache_prices("ADRO", adro_full, db_path=self.db_path)

        bf = backfill_ml_shadow_outcomes(db_path=self.db_path)
        self.assertEqual(bf["updated"], 3)

        t_bbca = get_ml_shadow_ticker("BBCA", db_path=self.db_path)
        self.assertEqual(t_bbca["status"], "OK")
        self.assertEqual(t_bbca["prediction"]["outcomeStatus"], "DONE")
        self.assertIsNotNone(t_bbca["prediction"]["closeSl10Ret20d"])

        rep = get_ml_shadow_report(db_path=self.db_path, model_path=self.model_path)
        self.assertEqual(rep["status"], "OK")
        self.assertTrue(rep["shadowOnly"])
        self.assertTrue(rep["frozenV1Untouched"])
        self.assertEqual(rep["liveEvaluation"]["matureRows"], 3)
        self.assertFalse(rep["liveEvaluation"]["gateReady"])  # 3 < 30

    def test_ml_shadow_api_endpoints_auth_and_routes(self) -> None:
        from main import create_app

        with mock.patch.dict(
            os.environ,
            {
                "SAHAMBOT_API_KEY": "user-key",
                "SAHAMBOT_ADMIN_API_KEY": "admin-key",
                "ALPHA_DB_PATH": str(self.db_path),
                "ML_SHADOW_MODEL_PATH": str(self.model_path),
            },
        ):
            app = create_app()
            client = TestClient(app)

            # Unauthenticated -> 401
            self.assertEqual(client.get("/api/ml-shadow/report").status_code, 401)
            # Valid user key -> 200
            r_rep = client.get("/api/ml-shadow/report", headers={"X-API-Key": "user-key"})
            self.assertEqual(r_rep.status_code, 200)
            self.assertTrue(r_rep.json()["shadowOnly"])
            self.assertTrue(r_rep.json()["modelLoaded"])

            r_rk = client.get("/api/ml-shadow/rankings", headers={"X-API-Key": "user-key"})
            self.assertEqual(r_rk.status_code, 200)

            r_tk = client.get("/api/ml-shadow/ticker/BBCA", headers={"X-API-Key": "user-key"})
            self.assertEqual(r_tk.status_code, 200)
            self.assertEqual(r_tk.json()["ticker"], "BBCA")

            # Cron ml-shadow-run requires admin key
            self.assertEqual(
                client.post("/api/cron/ml-shadow-run", headers={"X-API-Key": "user-key"}).status_code,
                403,
            )
            with mock.patch(
                "alpha.ml_shadow.run_ml_shadow_scoring",
                return_value={"status": "OK", "scored": 120, "shadow_only": True},
            ):
                r_cron = client.post("/api/cron/ml-shadow-run", headers={"X-Admin-Key": "admin-key"})
            self.assertEqual(r_cron.status_code, 200)
            self.assertEqual(r_cron.json()["result"]["scored"], 120)


if __name__ == "__main__":
    unittest.main()
