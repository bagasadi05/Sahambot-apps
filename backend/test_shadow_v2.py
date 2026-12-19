"""Unit & integration tests for Additive Shadow v2 Logger (Rule v1.2 + Hybrid 70/30)."""

from __future__ import annotations

import gzip
import json
import os
import tempfile
import unittest
from datetime import datetime, timedelta
from pathlib import Path
from unittest import mock

from fastapi.testclient import TestClient

from test_ml_shadow import _synthetic_shadow_bundle


def _make_weekday_bars(
    n: int = 110,
    start_px: float = 1000.0,
    drift: float = 0.002,
    amp: float = 0.012,
    volume: float = 2_500_000.0,
) -> list[dict]:
    """Generate monotonic weekday OHLCV bars (Mon-Fri) for realistic ISO weekly tests."""
    d = datetime(2026, 1, 5)  # Monday
    bars: list[dict] = []
    px = start_px
    i = 0
    while len(bars) < n:
        if d.weekday() < 5:
            step = drift + (amp if i % 4 == 0 else -amp * 0.45)
            px = max(50.0, px * (1.0 + step))
            bars.append(
                {
                    "timestamp": d.strftime("%Y-%m-%d"),
                    "open": round(px * 0.996, 2),
                    "high": round(px * (1.0 + amp * 1.1), 2),
                    "low": round(px * (1.0 - amp * 1.1), 2),
                    "close": round(px, 2),
                    "volume": volume + i * 15_000.0,
                }
            )
            i += 1
        d += timedelta(days=1)
    return bars


class TestShadowV2Engine(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self._tmp.name) / "alpha_shadow_v2.db"
        self.model_path = Path(self._tmp.name) / "shadow_test.json.gz"
        bundle = _synthetic_shadow_bundle()
        self.model_path.write_bytes(gzip.compress(json.dumps(bundle).encode("utf-8")))

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_calendar_weekly_sma10_handles_short_holiday_weeks(self) -> None:
        from alpha.shadow_v2 import calendar_weekly_sma10_bull

        # 12 ISO weeks, removing Wednesdays on even weeks to simulate BEI holidays
        all_bars = _make_weekday_bars(75, start_px=1000.0, drift=0.006, amp=0.005)
        holiday_bars = [
            b
            for idx, b in enumerate(all_bars)
            if not (datetime.strptime(b["timestamp"], "%Y-%m-%d").weekday() == 2 and idx % 2 == 0)
        ]
        self.assertTrue(calendar_weekly_sma10_bull(holiday_bars))

        down_bars = _make_weekday_bars(75, start_px=2000.0, drift=-0.008, amp=0.004)
        self.assertFalse(calendar_weekly_sma10_bull(down_bars))

    def test_rule_v1_2_missing_fundamental_neutral_vs_real_fundamental(self) -> None:
        from alpha.shadow_v2 import MISSING_FUNDAMENTAL_NEUTRAL_SCORE, compute_rule_v1_2_score

        bars = _make_weekday_bars(75, start_px=1000.0, drift=0.005, amp=0.006)
        feat = {
            "dist_sma20": 2.0,
            "dist_sma50": 5.0,
            "dist_sma200": 10.0,
            "sma20_vs_sma50": 3.0,
            "excess_ret_20d": 6.0,
            "stock_vs_sector_20d": 4.0,
            "sector_excess_20d": 2.0,
            "bandar_v2_score": 65.0,
            "bandar_v2_climax_penalty": 0.0,
            "atr14_pct": 1.8,
            "near_arb_5d_count": 0.0,
            "near_ara_5d_count": 0.0,
            "rsi14": 58.0,
            "avt20": 5_000_000_000.0,
        }
        res_missing = compute_rule_v1_2_score(feat, bars, "BULLISH", fundamental_score=None)
        res_avg = compute_rule_v1_2_score(feat, bars, "BULLISH", fundamental_score=50.0)
        res_strong = compute_rule_v1_2_score(feat, bars, "BULLISH", fundamental_score=85.0)

        self.assertFalse(res_missing["fundamental_available"])
        self.assertEqual(res_missing["pillar_scores"]["fundamental"], MISSING_FUNDAMENTAL_NEUTRAL_SCORE)
        self.assertTrue(res_avg["fundamental_available"])
        # Missing fundamental (48) must NEVER inflate above average fundamental (50)
        self.assertLess(res_missing["raw_score"], res_avg["raw_score"])
        self.assertGreater(res_strong["raw_score"], res_avg["raw_score"])

    def test_rule_v1_2_vol_geometry_and_soft_vs_hard_vetoes(self) -> None:
        from alpha.shadow_v2 import compute_rule_v1_2_score

        bars = _make_weekday_bars(75, start_px=1000.0, drift=0.005, amp=0.006)
        base_feat = {
            "dist_sma20": 3.0,
            "dist_sma50": 6.0,
            "dist_sma200": 12.0,
            "sma20_vs_sma50": 3.0,
            "excess_ret_20d": 8.0,
            "stock_vs_sector_20d": 5.0,
            "sector_excess_20d": 3.0,
            "bandar_v2_score": 68.0,
            "bandar_v2_climax_penalty": 0.0,
            "atr14_pct": 1.9,
            "near_arb_5d_count": 0.0,
            "near_ara_5d_count": 0.0,
            "rsi14": 60.0,
            "avt20": 4_000_000_000.0,
        }
        calm = compute_rule_v1_2_score(base_feat, bars, "BULLISH")
        wild = compute_rule_v1_2_score({**base_feat, "atr14_pct": 6.8}, bars, "BULLISH")
        self.assertGreater(calm["pillar_scores"]["vol_geom"], wild["pillar_scores"]["vol_geom"])
        self.assertGreater(calm["raw_score"], wild["raw_score"])

        # Soft flag: overextended (>10% above SMA20) + BEARISH regime reduces exposure, NOT raw_score
        ext_bear = compute_rule_v1_2_score({**base_feat, "dist_sma20": 13.5}, bars, "BEARISH")
        self.assertEqual(ext_bear["raw_score"], calm["raw_score"])
        self.assertEqual(ext_bear["hard_vetoes"], [])
        self.assertIn("IHSG_BEARISH", ext_bear["risk_flags"])
        self.assertIn("OVEREXTENDED_GT10PCT_SMA20", ext_bear["risk_flags"])
        self.assertLess(ext_bear["exposure_multiplier"], 0.25)
        self.assertLessEqual(ext_bear["veto_capped_score"], 59.0)

        # Hard veto: ARB distress sets exposure to 0.0 and decision AVOID
        arb_hit = compute_rule_v1_2_score({**base_feat, "near_arb_5d_count": 1.0}, bars, "BULLISH")
        self.assertIn("ARB_DISTRESS_5D", arb_hit["hard_vetoes"])
        self.assertEqual(arb_hit["exposure_multiplier"], 0.0)
        self.assertEqual(arb_hit["rule_decision"], "AVOID")

    def test_shadow_v2_strictly_point_in_time_zero_leakage(self) -> None:
        from alpha.ml_shadow import compute_stock_pit_features
        from alpha.shadow_v2 import compute_rule_v1_2_score

        bars = _make_weekday_bars(90, start_px=1500.0, drift=0.003)
        ihsg = _make_weekday_bars(90, start_px=7000.0, drift=0.001)
        as_of = bars[65]["timestamp"]

        pit_slice = bars[:66]
        feat_clean = compute_stock_pit_features("BBCA", as_of, pit_slice, ihsg[:66])
        assert feat_clean is not None
        res_clean = compute_rule_v1_2_score(feat_clean, pit_slice, "BULLISH")

        mutated_bars = list(pit_slice) + [
            {"timestamp": bars[70]["timestamp"], "open": 9000, "high": 9999, "low": 100, "close": 500, "volume": 9e8}
        ]
        feat_mut = compute_stock_pit_features("BBCA", as_of, mutated_bars, ihsg)
        assert feat_mut is not None
        res_mut = compute_rule_v1_2_score(
            feat_mut,
            [b for b in mutated_bars if b["timestamp"] <= as_of],
            "BULLISH",
        )
        self.assertEqual(res_clean, res_mut)

    def test_end_to_end_rule_and_hybrid_scoring_outcome_backfill_idempotency_and_isolation(self) -> None:
        from alpha.db import get_conn, init_db, tx
        from alpha.market_data import IHSG_TICKER, cache_prices
        from alpha.ml_shadow import get_ml_shadow_rankings, run_ml_shadow_scoring
        from alpha.shadow_v2 import (
            ENGINE_HYBRID,
            ENGINE_RULE_V1_2,
            HYBRID_ML_WEIGHT,
            HYBRID_RULE_WEIGHT,
            backfill_shadow_v2_outcomes,
            get_shadow_v2_rankings,
            get_shadow_v2_report,
            get_shadow_v2_ticker,
            run_shadow_v2_scoring,
        )

        init_db(self.db_path)
        ihsg_full = _make_weekday_bars(105, start_px=7000.0, drift=0.001, amp=0.006)
        specs = [
            ("BBCA", 5000.0, 0.005, 0.008, 82.0),
            ("TLKM", 3000.0, -0.004, 0.016, 42.0),
            ("ADRO", 2500.0, 0.003, 0.011, 70.0),
            ("ASII", 4500.0, 0.001, 0.010, None),
            ("ICBP", 9000.0, 0.002, 0.009, None),
            ("UNVR", 2200.0, -0.002, 0.014, None),
        ]
        tickers = [s[0] for s in specs]
        full_series = {
            tk: _make_weekday_bars(105, start_px=px, drift=dr, amp=amp)
            for tk, px, dr, amp, _ in specs
        }

        # Phase 1: cache first 80 bars (signal_date = bar[79])
        cache_prices(IHSG_TICKER, ihsg_full[:80], db_path=self.db_path)
        for tk in tickers:
            cache_prices(tk, full_series[tk][:80], db_path=self.db_path)
        sig_date = ihsg_full[79]["timestamp"]

        # Seed frozen v1 signal_log rows (3 with real fundamentals, 3 missing)
        with tx(self.db_path) as cx:
            for tk, _, _, _, fund_val in specs:
                pillars = {"tren": 70.0, "momentum": 60.0, "fundamental": fund_val}
                cx.execute(
                    """
                    INSERT INTO signal_log
                    (signal_date, ticker, source, engine_version, score_raw, score_final, decision, pillar_scores)
                    VALUES (?, ?, 'LIVE', 'v1', 68.0, 68.0, 'ACCUMULATE', ?)
                    """,
                    (sig_date, tk, json.dumps(pillars)),
                )

        # Run ML Shadow v2.1 first and snapshot its state for zero-interference assertion
        ml_res = run_ml_shadow_scoring(
            tickers,
            db_path=self.db_path,
            model_path=self.model_path,
            min_liquidity_idr=1_000_000.0,
        )
        self.assertEqual(ml_res["status"], "OK")
        self.assertEqual(ml_res["scored"], 6)
        ml_rankings_before = get_ml_shadow_rankings(db_path=self.db_path, limit=20)
        conn = get_conn(self.db_path)
        ml_count_before = int(conn.execute("SELECT COUNT(*) FROM ml_shadow_predictions").fetchone()[0])
        v1_snapshot_before = [
            dict(r)
            for r in conn.execute("SELECT * FROM signal_log ORDER BY ticker ASC").fetchall()
        ]

        # Run additive Shadow v2 (Rule v1.2 + Hybrid 70/30)
        s2_res = run_shadow_v2_scoring(
            tickers,
            db_path=self.db_path,
            min_liquidity_idr=1_000_000.0,
        )
        self.assertEqual(s2_res["status"], "OK")
        self.assertTrue(s2_res["shadow_only"])
        self.assertTrue(s2_res["frozen_v1_untouched"])
        self.assertEqual(s2_res["rule_v1_2_scored"], 6)
        self.assertEqual(s2_res["hybrid_scored"], 6)
        self.assertEqual(s2_res["with_fundamentals"], 3)
        self.assertTrue(s2_res["ml_available"])

        # Assert ZERO interference with ML Shadow v2.1 & frozen v1 signal_log
        self.assertEqual(
            int(conn.execute("SELECT COUNT(*) FROM ml_shadow_predictions").fetchone()[0]),
            ml_count_before,
        )
        self.assertEqual(get_ml_shadow_rankings(db_path=self.db_path, limit=20), ml_rankings_before)
        v1_snapshot_after = [
            dict(r)
            for r in conn.execute("SELECT * FROM signal_log ORDER BY ticker ASC").fetchall()
        ]
        self.assertEqual(v1_snapshot_before, v1_snapshot_after)

        # Verify exact Hybrid 70/30 math against stored ML & Rule v1.2 cs_rank_pct
        rule_rows = {
            r["ticker"]: r
            for r in conn.execute(
                "SELECT * FROM shadow_v2_predictions WHERE engine_version=? AND signal_date=?",
                (ENGINE_RULE_V1_2, sig_date),
            ).fetchall()
        }
        hyb_rows = {
            r["ticker"]: r
            for r in conn.execute(
                "SELECT * FROM shadow_v2_predictions WHERE engine_version=? AND signal_date=?",
                (ENGINE_HYBRID, sig_date),
            ).fetchall()
        }
        ml_rows = {
            r["ticker"]: r
            for r in conn.execute(
                "SELECT * FROM ml_shadow_predictions WHERE signal_date=?",
                (sig_date,),
            ).fetchall()
        }
        for tk in tickers:
            expected_hyb = round(
                HYBRID_ML_WEIGHT * float(ml_rows[tk]["cs_rank_pct"])
                + HYBRID_RULE_WEIGHT * float(rule_rows[tk]["cs_rank_pct"]),
                6,
            )
            self.assertAlmostEqual(float(hyb_rows[tk]["raw_score"]), expected_hyb, places=6)

        # Verify rankings & ticker queries
        rk_hyb = get_shadow_v2_rankings(engine=ENGINE_HYBRID, db_path=self.db_path, limit=10)
        self.assertEqual(rk_hyb["status"], "OK")
        self.assertEqual(rk_hyb["count"], 6)
        self.assertEqual(rk_hyb["rankings"][0]["outcomeStatus"], "PENDING")

        tk_bbca = get_shadow_v2_ticker("BBCA", db_path=self.db_path)
        self.assertEqual(tk_bbca["status"], "OK")
        self.assertTrue(tk_bbca["predictions"][ENGINE_RULE_V1_2]["fundamentalAvailable"])
        self.assertEqual(tk_bbca["predictions"][ENGINE_RULE_V1_2]["pillarScores"]["fundamental"], 82.0)

        tk_asii = get_shadow_v2_ticker("ASII", db_path=self.db_path)
        self.assertFalse(tk_asii["predictions"][ENGINE_RULE_V1_2]["fundamentalAvailable"])
        self.assertEqual(tk_asii["predictions"][ENGINE_RULE_V1_2]["pillarScores"]["fundamental"], 48.0)

        # Phase 2: advance bars by 25 days and verify Hold 20D + Close SL -10% outcome backfill
        cache_prices(IHSG_TICKER, ihsg_full, db_path=self.db_path)
        for tk in tickers:
            cache_prices(tk, full_series[tk], db_path=self.db_path)

        bf = backfill_shadow_v2_outcomes(db_path=self.db_path)
        self.assertEqual(bf["updated"], 12)

        tk_bbca_done = get_shadow_v2_ticker("BBCA", db_path=self.db_path)
        pred_r = tk_bbca_done["predictions"][ENGINE_RULE_V1_2]
        self.assertEqual(pred_r["outcomeStatus"], "DONE")
        self.assertIsNotNone(pred_r["hold20NetPct"])
        self.assertIsNotNone(pred_r["closeSl10Ret20d"])
        self.assertIsNotNone(pred_r["excess20d"])

        # Idempotency check: re-running scoring on the same signal_date MUST preserve DONE outcomes
        cache_prices(IHSG_TICKER, ihsg_full[:80], db_path=self.db_path)
        for tk in tickers:
            cache_prices(tk, full_series[tk][:80], db_path=self.db_path)
        # Re-upsert at sig_date directly by trimming prices in a fresh check:
        saved_hold20 = pred_r["hold20NetPct"]
        with tx(self.db_path) as cx:
            cx.execute("DELETE FROM prices WHERE date > ?", (sig_date,))
        run_shadow_v2_scoring(tickers, db_path=self.db_path, min_liquidity_idr=1_000_000.0)
        tk_after_rerun = get_shadow_v2_ticker("BBCA", db_path=self.db_path)
        self.assertEqual(tk_after_rerun["predictions"][ENGINE_RULE_V1_2]["outcomeStatus"], "DONE")
        self.assertEqual(tk_after_rerun["predictions"][ENGINE_RULE_V1_2]["hold20NetPct"], saved_hold20)

        # Report check: Spearman RankIC computed across 6 mature stocks & head-to-head table present
        rep = get_shadow_v2_report(db_path=self.db_path)
        self.assertEqual(rep["status"], "OK")
        self.assertTrue(rep["shadowOnly"])
        self.assertTrue(rep["frozenV1Untouched"])
        ev_rule = rep["engines"][ENGINE_RULE_V1_2]["liveEvaluation"]
        ev_hyb = rep["engines"][ENGINE_HYBRID]["liveEvaluation"]
        self.assertEqual(ev_rule["matureRows"], 6)
        self.assertEqual(ev_rule["matureDates"], 1)
        self.assertIsNotNone(ev_rule["meanRankIc"])
        self.assertEqual(ev_hyb["matureRows"], 6)
        self.assertFalse(ev_hyb["gateReady"])  # < 30
        self.assertIn("v1_frozen", rep["headToHeadLive"])
        self.assertIn("ml_shadow_v2_1", rep["headToHeadLive"])
        self.assertIn(ENGINE_RULE_V1_2, rep["headToHeadLive"])
        self.assertIn(ENGINE_HYBRID, rep["headToHeadLive"])

    def test_graceful_degradation_when_ml_shadow_absent(self) -> None:
        from alpha.db import init_db
        from alpha.market_data import IHSG_TICKER, cache_prices
        from alpha.shadow_v2 import run_shadow_v2_scoring

        init_db(self.db_path)
        cache_prices(IHSG_TICKER, _make_weekday_bars(80, start_px=7000.0), db_path=self.db_path)
        cache_prices("BBCA", _make_weekday_bars(80, start_px=5000.0), db_path=self.db_path)
        cache_prices("TLKM", _make_weekday_bars(80, start_px=3000.0), db_path=self.db_path)

        res = run_shadow_v2_scoring(
            ["BBCA", "TLKM"],
            db_path=self.db_path,
            min_liquidity_idr=1_000_000.0,
        )
        self.assertEqual(res["status"], "OK")
        self.assertEqual(res["rule_v1_2_scored"], 2)
        self.assertEqual(res["hybrid_scored"], 0)
        self.assertFalse(res["ml_available"])

    def test_shadow_v2_api_endpoints_auth_validation_and_cron(self) -> None:
        from main import create_app

        with mock.patch.dict(
            os.environ,
            {
                "SAHAMBOT_API_KEY": "user-key",
                "SAHAMBOT_ADMIN_API_KEY": "admin-key",
                "ALPHA_DB_PATH": str(self.db_path),
            },
        ):
            app = create_app()
            client = TestClient(app)

            # Unauthenticated -> 401
            self.assertEqual(client.get("/api/shadow-v2/report").status_code, 401)
            self.assertEqual(client.get("/api/shadow-v2/rankings").status_code, 401)
            self.assertEqual(client.get("/api/shadow-v2/ticker/BBCA").status_code, 401)

            # Valid user key -> 200
            r_rep = client.get("/api/shadow-v2/report", headers={"X-API-Key": "user-key"})
            self.assertEqual(r_rep.status_code, 200)
            self.assertTrue(r_rep.json()["shadowOnly"])
            self.assertTrue(r_rep.json()["frozenV1Untouched"])

            r_rk_h = client.get("/api/shadow-v2/rankings", headers={"X-API-Key": "user-key"})
            self.assertEqual(r_rk_h.status_code, 200)
            self.assertEqual(r_rk_h.json()["engineVersion"], "hybrid_70ml_30v1_2")

            r_rk_r = client.get(
                "/api/shadow-v2/rankings?engine=rule_v1_2",
                headers={"X-API-Key": "user-key"},
            )
            self.assertEqual(r_rk_r.status_code, 200)
            self.assertEqual(r_rk_r.json()["engineVersion"], "rule_v1_2")

            # Invalid engine -> 400
            r_bad = client.get(
                "/api/shadow-v2/rankings?engine=invalid_model",
                headers={"X-API-Key": "user-key"},
            )
            self.assertEqual(r_bad.status_code, 400)

            r_tk = client.get("/api/shadow-v2/ticker/BBCA", headers={"X-API-Key": "user-key"})
            self.assertEqual(r_tk.status_code, 200)
            self.assertEqual(r_tk.json()["ticker"], "BBCA")

            # Cron shadow-v2-run requires admin key
            self.assertEqual(
                client.post("/api/cron/shadow-v2-run", headers={"X-API-Key": "user-key"}).status_code,
                403,
            )
            with mock.patch(
                "alpha.shadow_v2.run_shadow_v2_scoring",
                return_value={
                    "status": "OK",
                    "rule_v1_2_scored": 95,
                    "hybrid_scored": 95,
                    "shadow_only": True,
                },
            ):
                r_cron = client.post("/api/cron/shadow-v2-run", headers={"X-Admin-Key": "admin-key"})
            self.assertEqual(r_cron.status_code, 200)
            self.assertEqual(r_cron.json()["job"], "shadow-v2-run")
            self.assertEqual(r_cron.json()["result"]["hybrid_scored"], 95)

    def test_daily_live_scan_triggers_shadow_v2_in_parallel(self) -> None:
        from alpha.daily_live_scan import run_daily_live_scan
        from alpha.db import init_db
        from alpha.market_data import IHSG_TICKER, cache_prices
        from providers import IDXMarketDataService

        init_db(self.db_path)
        cache_prices(IHSG_TICKER, _make_weekday_bars(210, start_px=7000.0), db_path=self.db_path)
        cache_prices("BBCA", _make_weekday_bars(210, start_px=5000.0, drift=0.003), db_path=self.db_path)
        cache_prices("TLKM", _make_weekday_bars(210, start_px=3000.0, drift=-0.001), db_path=self.db_path)

        svc = IDXMarketDataService()
        with mock.patch.object(svc, "get_fundamentals_with_fallback", return_value=None), mock.patch.dict(
            os.environ,
            {
                "ML_SHADOW_ENABLED": "true",
                "SHADOW_V2_ENABLED": "true",
                "ML_SHADOW_MODEL_PATH": str(self.model_path),
                "CATALYST_AUDIT_ENABLED": "false",
                "WAREHOUSE_IPOT_ENABLED": "false",
                "WAREHOUSE_MACRO_ENABLED": "false",
                "WAREHOUSE_NEWS_ENABLED": "false",
            },
        ):
            stats = run_daily_live_scan(
                ["BBCA", "TLKM"],
                svc,
                engine_version="v1",
                refresh_first=False,
                db_path=self.db_path,
            )

        self.assertEqual(stats["scanned"], 2)
        self.assertEqual(stats["ml_shadow"]["status"], "OK")
        self.assertEqual(stats["shadow_v2"]["status"], "OK")
        self.assertEqual(stats["shadow_v2"]["rule_v1_2_scored"], 2)
        self.assertEqual(stats["shadow_v2"]["hybrid_scored"], 2)


if __name__ == "__main__":
    unittest.main()
