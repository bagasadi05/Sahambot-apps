"""Unit tests for Alpha Engine v2.0 Phase 1 (zero-lookahead, WAL, outcomes, thresholds, API)."""

from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path

from fastapi.testclient import TestClient

from alpha.backfiller import backfill_outcomes, insert_signal_row, replay_history, slice_bars_up_to
from alpha.db import close_thread_conns, get_conn, init_db
from alpha.engine_adapter import SahamBotEngine, SignalContext, SignalResult
from alpha.market_data import IHSG_TICKER, cache_prices
from alpha.reports import (
    get_score_validity_report,
    get_veto_postmortem_report,
    get_weight_calibration_report,
)
from main import create_app
from providers import IDXMarketDataService


def _make_bars(n: int = 340, start_price: float = 1000.0, daily_step: float = 1.5) -> list[dict]:
    from datetime import date, timedelta

    bars = []
    d = date(2025, 1, 1)
    px = start_price
    while len(bars) < n:
        if d.weekday() < 5:
            px = max(100.0, px + daily_step)
            bars.append(
                {
                    "timestamp": d.strftime("%Y-%m-%d"),
                    "open": round(px - 2.0, 2),
                    "high": round(px + 10.0, 2),
                    "low": round(px - 10.0, 2),
                    "close": round(px, 2),
                    "volume": 5_000_000,
                }
            )
        d += timedelta(days=1)
    return bars


class TestAlphaEnginePhase1(unittest.TestCase):
    def setUp(self):
        self.tmpdir = tempfile.TemporaryDirectory()
        self.db_path = Path(self.tmpdir.name) / "alpha_test.db"
        init_db(self.db_path)

    def tearDown(self):
        close_thread_conns()
        self.tmpdir.cleanup()

    def test_sqlite_wal_and_immutable_unique_constraint(self):
        conn = get_conn(self.db_path)
        mode = conn.execute("PRAGMA journal_mode").fetchone()[0]
        timeout = conn.execute("PRAGMA busy_timeout").fetchone()[0]
        self.assertEqual(mode.lower(), "wal")
        self.assertEqual(int(timeout), 30000)

        res1 = SignalResult(
            score_raw=78.0, score_final=78.0, confidence=82.0, decision="BUY",
            regime_stock="BULL", regime_ihsg="BULLISH", entry_ref=1000.0,
            stop_loss=950.0, tp1=1100.0, tp2=1180.0, net_rr=2.0,
            pillar_scores={"tren": 80.0, "momentum": 75.0, "bandarmologi": 75.0, "fundamental": None, "net_rr": 85.0},
            active_pillars=["tren", "momentum", "bandarmologi", "net_rr"],
        )
        res2 = SignalResult(
            score_raw=30.0, score_final=30.0, confidence=40.0, decision="AVOID",
            regime_stock="BEAR", regime_ihsg="BEARISH", entry_ref=1000.0,
        )
        # First insert succeeds; duplicate (signal_date, ticker, source) is ignored (immutable)
        self.assertTrue(insert_signal_row("2026-01-15", "SMRA", res1, source="BACKFILL", db_path=self.db_path))
        self.assertFalse(insert_signal_row("2026-01-15", "SMRA", res2, source="BACKFILL", db_path=self.db_path))
        # Different source ('LIVE') on same date/ticker is isolated and allowed
        self.assertTrue(insert_signal_row("2026-01-15", "SMRA", res2, source="LIVE", db_path=self.db_path))

        row = conn.execute(
            "SELECT decision, score_final FROM signal_log WHERE ticker='SMRA' AND source='BACKFILL'"
        ).fetchone()
        self.assertEqual(row["decision"], "BUY")
        self.assertEqual(row["score_final"], 78.0)

    def test_zero_lookahead_bias_slice_then_compute(self):
        svc = IDXMarketDataService()
        engine = SahamBotEngine(svc)
        bars_a = _make_bars(320, start_price=1000.0, daily_step=1.2)
        ihsg_a = _make_bars(320, start_price=6500.0, daily_step=2.0)

        # Clone and wildly corrupt ALL future bars after index 260
        bars_b = [dict(b) for b in bars_a]
        ihsg_b = [dict(b) for b in ihsg_a]
        for i in range(261, len(bars_b)):
            bars_b[i]["close"] *= 5.0
            bars_b[i]["high"] *= 6.0
            bars_b[i]["low"] *= 0.2
            ihsg_b[i]["close"] *= 0.3

        as_of = bars_a[260]["timestamp"]
        slice_a = slice_bars_up_to(bars_a, as_of)
        slice_b = slice_bars_up_to(bars_b, as_of)
        ihsg_slice_a = slice_bars_up_to(ihsg_a, as_of)
        ihsg_slice_b = slice_bars_up_to(ihsg_b, as_of)

        ctx_a = SignalContext("SMRA", as_of, slice_a, ihsg_slice_a, avg_value_traded_20d=5e9, fund=None)
        ctx_b = SignalContext("SMRA", as_of, slice_b, ihsg_slice_b, avg_value_traded_20d=5e9, fund=None)
        r_a = engine.evaluate(ctx_a)
        r_b = engine.evaluate(ctx_b)

        self.assertEqual(r_a.score_raw, r_b.score_raw)
        self.assertEqual(r_a.score_final, r_b.score_final)
        self.assertEqual(r_a.decision, r_b.decision)
        self.assertEqual(r_a.pillar_scores, r_b.pillar_scores)
        self.assertEqual(r_a.vetos_active, r_b.vetos_active)
        self.assertIsNone(r_a.pillar_scores["fundamental"])

    def test_backfill_outcomes_conservative_sl_first_and_excess_20d(self):
        bars = _make_bars(330, start_price=1000.0, daily_step=0.0)
        ihsg = _make_bars(330, start_price=7000.0, daily_step=0.0)
        sig_idx = 250
        as_of = bars[sig_idx]["timestamp"]
        # Day +1 hits BOTH SL (950) and TP1 (1100) on the same bar -> must record sl_first=1
        bars[sig_idx + 1]["low"] = 940.0
        bars[sig_idx + 1]["high"] = 1120.0
        # Day +20 close = 1100 (+10%), IHSG day +20 close = 7140 (+2%) => excess_20d = +8.0%
        bars[sig_idx + 20]["close"] = 1100.0
        ihsg[sig_idx + 20]["close"] = 7140.0

        cache_prices("TLKM", bars, db_path=self.db_path)
        cache_prices(IHSG_TICKER, ihsg, db_path=self.db_path)

        res = SignalResult(
            score_raw=76.0, score_final=76.0, confidence=80.0, decision="BUY",
            regime_stock="BULL", regime_ihsg="BULLISH", entry_ref=1000.0,
            stop_loss=950.0, tp1=1100.0, tp2=1200.0, net_rr=2.0,
        )
        insert_signal_row(as_of, "TLKM", res, source="BACKFILL", db_path=self.db_path)

        st = backfill_outcomes(db_path=self.db_path)
        self.assertEqual(st["updated"], 1)
        row = get_conn(self.db_path).execute("SELECT * FROM signal_log WHERE ticker='TLKM'").fetchone()
        self.assertEqual(row["sl_hit"], 1)
        self.assertEqual(row["tp1_hit"], 1)
        self.assertEqual(row["sl_first"], 1)
        self.assertAlmostEqual(row["outcome_20d"], 10.0, places=2)
        self.assertAlmostEqual(row["ihsg_ret_20d"], 2.0, places=2)
        self.assertAlmostEqual(row["excess_20d"], 8.0, places=2)
        self.assertEqual(row["outcome_status"], "DONE")

    def test_thresholds_reject_small_samples_and_fastapi_reports(self):
        # With 0 mature signals, calibration rejects (< 150)
        cal = get_weight_calibration_report(db_path=self.db_path, log_proposal=False)
        self.assertEqual(cal["status"], "INSUFFICIENT_DATA")
        self.assertEqual(cal["butuh"], 150)

        # Replay 1 synthetic ticker end-to-end
        bars = _make_bars(320, start_price=1000.0, daily_step=1.0)
        ihsg = _make_bars(320, start_price=7000.0, daily_step=1.0)
        cache_prices("SMRA", bars, db_path=self.db_path)
        cache_prices(IHSG_TICKER, ihsg, db_path=self.db_path)

        svc = IDXMarketDataService()
        engine = SahamBotEngine(svc)
        st = replay_history(["SMRA"], engine, months=12, step_bars=5, min_bars=250, db_path=self.db_path)
        self.assertEqual(st["ticker_ok"], 1)
        self.assertGreater(st["signals_inserted"], 0)
        backfill_outcomes(db_path=self.db_path)

        sv = get_score_validity_report(db_path=self.db_path)
        self.assertEqual(sv["status"], "OK")
        self.assertGreater(sv["total_signals"], 0)

        vp = get_veto_postmortem_report(db_path=self.db_path, n_bootstrap=50)
        self.assertEqual(vp["status"], "OK")

        # Verify FastAPI endpoints mounted and auth-protected
        app = create_app(api_key="alpha-key")
        client = TestClient(app)
        self.assertEqual(client.get("/report/score-validity").status_code, 401)
        self.assertEqual(
            client.get("/report/score-validity", headers={"X-API-Key": "alpha-key"}).status_code,
            200,
        )


class TestAlphaEngineAuditRegressions(unittest.TestCase):
    def setUp(self):
        self.tmpdir = tempfile.TemporaryDirectory()
        self.db_path = Path(self.tmpdir.name) / "alpha_reg.db"
        init_db(self.db_path)

    def tearDown(self):
        close_thread_conns()
        self.tmpdir.cleanup()

    def test_daily_live_scan_send_alert_webhook_defined_before_main(self):
        import os
        from alpha import daily_live_scan

        self.assertTrue(callable(daily_live_scan.send_alert_webhook))
        src = Path(daily_live_scan.__file__).read_text(encoding="utf-8")
        def_pos = src.find("def send_alert_webhook(")
        main_pos = src.find('if __name__ == "__main__":')
        self.assertGreater(def_pos, 0)
        self.assertGreater(main_pos, def_pos)

        old_url = os.environ.pop("ALERT_WEBHOOK_URL", None)
        try:
            self.assertFalse(daily_live_scan.send_alert_webhook("test"))
        finally:
            if old_url is not None:
                os.environ["ALERT_WEBHOOK_URL"] = old_url

    def test_exit_replay_tick_down_boundaries_and_gap_down_sl_fill(self):
        from alpha.exit_replay import (
            ROUNDTRIP_COST_PCT,
            bei_tick_size_down,
            simulate_exit_detailed,
        )

        # Tier boundary tick-downs must step into the lower tick tier (never invalid BEI fractions)
        self.assertEqual(5000.0 - bei_tick_size_down(5000.0), 4990.0)
        self.assertEqual(2000.0 - bei_tick_size_down(2000.0), 1995.0)
        self.assertEqual(500.0 - bei_tick_size_down(500.0), 498.0)
        self.assertEqual(200.0 - bei_tick_size_down(200.0), 199.0)

        # Overnight gap-down below SL fills at bar open (900), NOT at SL (950)
        gap_bar = [
            {
                "timestamp": "2026-02-02",
                "open": 900.0,
                "high": 920.0,
                "low": 890.0,
                "close": 910.0,
            }
        ]
        detail = simulate_exit_detailed(
            variant="exit_v0",
            entry=1000.0,
            sl_init=950.0,
            tp1=1100.0,
            atr14=30.0,
            future_bars=gap_bar,
            apply_entry_slippage=False,
        )
        self.assertTrue(detail["closed"])
        self.assertEqual(detail["close_reason"], "STOP_LOSS")
        self.assertEqual(detail["exit_price"], 900.0)
        # Exit 900 minus 1 tick down (5 -> 895) => -10.5% gross - 0.45% fee = -10.95%
        expected_net = ((895.0 / 1000.0) - 1.0) * 100.0 - ROUNDTRIP_COST_PCT
        self.assertAlmostEqual(detail["net_return_pct"], expected_net, places=4)

    def test_reports_ridge_calibration_zeros_negatively_correlated_pillar(self):
        from datetime import date, timedelta
        from alpha.db import tx

        start = date(2025, 1, 1)
        with tx(self.db_path) as conn:
            for i in range(160):
                d = (start + timedelta(days=i)).strftime("%Y-%m-%d")
                # Strong positive correlation for 'tren', strong negative correlation for 'momentum'
                x_pos = float(20 + (i % 80))
                x_neg = float(100 - (i % 80))
                x_noise1 = float(40 + ((i * 7) % 30))
                x_noise2 = float(40 + ((i * 13) % 30))
                excess = (x_pos - 60.0) * 0.25 + ((i % 5) - 2) * 0.1
                pillars = {
                    "tren": x_pos,
                    "momentum": x_neg,
                    "bandarmologi": x_noise1,
                    "fundamental": None,
                    "net_rr": x_noise2,
                }
                conn.execute(
                    """
                    INSERT INTO signal_log (
                        signal_date, ticker, source, engine_version,
                        regime_stock, regime_ihsg,
                        score_raw, score_final, confidence, decision,
                        vetos_active, veto_primary,
                        pillar_scores, active_pillars,
                        entry_ref, stop_loss, tp1, tp2, net_rr,
                        outcome_20d, excess_20d, outcome_status
                    ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """,
                    (
                        d, f"T{i % 20:03d}", "BACKFILL", "v1",
                        "BULL", "BULLISH",
                        70.0, 70.0, 75.0, "BUY",
                        "[]", None,
                        json.dumps(pillars), json.dumps(["tren", "momentum", "bandarmologi", "net_rr"]),
                        1000.0, 950.0, 1100.0, 1180.0, 2.0,
                        excess + 1.0, excess, "DONE",
                    ),
                )

        rep = get_weight_calibration_report(db_path=self.db_path, log_proposal=False, source="BACKFILL")
        self.assertEqual(rep["status"], "OK")
        self.assertLess(rep["ridge_coefs_standardized"]["momentum"], 0.0)
        self.assertEqual(rep["ridge_share"]["momentum"], 0.0)
        self.assertGreater(rep["ridge_share"]["tren"], 0.5)
        self.assertAlmostEqual(sum(rep["bobot_usulan_blend"].values()), 1.0, places=3)

    def test_eval_live_v1_falsy_zero_expectancy_and_buy_first_dedupe(self):
        from datetime import date, timedelta
        from unittest.mock import patch
        from alpha.db import tx
        from alpha.eval_live_v1 import run_live_evaluation

        # 1) BUY-first dedupe: WAIT on Day 0 must NOT suppress BUY on Day 5 for same ticker
        bars = _make_bars(80, start_price=1000.0, daily_step=1.0)
        cache_prices("BBCA", bars, db_path=self.db_path)
        d0 = bars[10]["timestamp"]
        d5 = bars[15]["timestamp"]
        with tx(self.db_path) as conn:
            for dt_str, dec in ((d0, "WAIT"), (d5, "BUY")):
                conn.execute(
                    """
                    INSERT INTO signal_log (
                        signal_date, ticker, source, engine_version,
                        regime_stock, regime_ihsg,
                        score_raw, score_final, confidence, decision,
                        vetos_active, veto_primary, pillar_scores, active_pillars,
                        entry_ref, stop_loss, tp1, tp2, net_rr,
                        outcome_20d, excess_20d, outcome_status
                    ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """,
                    (
                        dt_str, "BBCA", "LIVE", "v1",
                        "BULL", "BULLISH",
                        75.0, 75.0, 80.0, dec,
                        "[]", None, json.dumps({"tren": 75.0}), json.dumps(["tren"]),
                        1000.0, 950.0, 1100.0, 1180.0, 2.0,
                        4.0, 2.0, "DONE",
                    ),
                )

        res_dedupe = run_live_evaluation(db_path=self.db_path, engine_version="v1", dry_run=True)
        # eff_mature keeps only Day 0 (1 row), while BUY-first dedupe retains Day 5 BUY (1 trade)!
        self.assertEqual(res_dedupe["counts"]["effective_live_mature"], 1)
        self.assertEqual(res_dedupe["counts"]["effective_buy_accum_mature"], 1)

        # 2) Falsy-zero 0.0% expectancy in both windows (> -0.4% benchmark) must pass prod_ready!
        db2 = Path(self.tmpdir.name) / "alpha_zero_exp.db"
        init_db(db2)
        cache_prices("TLKM", bars, db_path=db2)
        with tx(db2) as conn:
            base_d = date(2025, 2, 1)
            for i in range(152):
                # Distinct ticker per signal so all 152 survive 14-day per-ticker dedupe
                tk = f"S{i:03d}"
                cache_prices(tk, bars, db_path=db2)
                conn.execute(
                    """
                    INSERT INTO signal_log (
                        signal_date, ticker, source, engine_version,
                        regime_stock, regime_ihsg,
                        score_raw, score_final, confidence, decision,
                        vetos_active, veto_primary, pillar_scores, active_pillars,
                        entry_ref, stop_loss, tp1, tp2, net_rr,
                        outcome_20d, excess_20d, outcome_status
                    ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """,
                    (
                        bars[10]["timestamp"], tk, "LIVE", "v1",
                        "BULL", "BULLISH",
                        80.0, 80.0, 80.0, "BUY",
                        "[]", None, json.dumps({"tren": 80.0}), json.dumps(["tren"]),
                        1000.0, 950.0, 1100.0, 1180.0, 2.0,
                        1.0, 0.5, "DONE",
                    ),
                )

        with patch("alpha.eval_live_v1._simulate_exit_variant", return_value=(0.0, 5)):
            res_zero = run_live_evaluation(db_path=db2, engine_version="v1", dry_run=True)

        t2 = res_zero["target_2_decision_edge"]
        self.assertEqual(t2["window_1"]["net_expectancy_%"], 0.0)
        self.assertEqual(t2["window_2"]["net_expectancy_%"], 0.0)
        self.assertTrue(t2["production_edge_confirmed"])

    def test_warehouse_corporate_catalysts_keeps_newest_10_events(self):
        from alpha.warehouse import capture_daily_warehouse

        class _StubMarketService:
            def get_corporate_actions(self, ticker: str):
                # Deliberately unsorted / oldest-first 15 dividends (2012..2026)
                return {
                    "dividends": [
                        {"type": "DIVIDEND", "exDate": f"{yr}-04-15", "amountIdr": 100.0 + yr}
                        for yr in range(2012, 2027)
                    ],
                    "splits": [],
                }

        st = capture_daily_warehouse(
            ["BBCA"],
            market_service=_StubMarketService(),
            capture_catalysts=True,
            db_path=self.db_path,
        )
        self.assertEqual(st["catalysts_saved"], 10)
        rows = get_conn(self.db_path).execute(
            "SELECT event_date FROM corporate_catalyst_archive WHERE ticker='BBCA' ORDER BY event_date DESC"
        ).fetchall()
        dates = [r["event_date"] for r in rows]
        self.assertEqual(len(dates), 10)
        self.assertEqual(dates[0], "2026-04-15")
        self.assertEqual(dates[-1], "2017-04-15")
        self.assertNotIn("2012-04-15", dates)

    def test_wave2_engine_adapter_regime_veto_priority_and_tp1_guard(self):
        from alpha.engine_adapter import compute_ihsg_regime_pit, select_primary_veto

        # 1) IHSG regime aligned with frozen providers.py:1402:
        #    last_c < sma50 AND last_c < sma200, but sma50 > sma200 => NEUTRAL (not BEARISH)
        closes_neutral = [6500.0] * 150 + [7500.0] * 45 + [6400.0] * 5
        bars_neutral = [{"timestamp": f"2025-01-{i+1:03d}", "close": c} for i, c in enumerate(closes_neutral)]
        sma50 = sum(closes_neutral[-50:]) / 50.0
        sma200 = sum(closes_neutral[-200:]) / 200.0
        self.assertLess(closes_neutral[-1], sma50)
        self.assertLess(closes_neutral[-1], sma200)
        self.assertGreater(sma50, sma200)
        _, reg_neutral = compute_ihsg_regime_pit(bars_neutral)
        self.assertEqual(reg_neutral, "NEUTRAL")

        # When last_c < sma50 < sma200 => BEARISH
        closes_bear = [7500.0] * 150 + [6500.0] * 45 + [6000.0] * 5
        bars_bear = [{"timestamp": f"2025-01-{i+1:03d}", "close": c} for i, c in enumerate(closes_bear)]
        _, reg_bear = compute_ihsg_regime_pit(bars_bear)
        self.assertEqual(reg_bear, "BEARISH")

        # 2) Veto severity priority instead of alphabetical order
        self.assertEqual(
            select_primary_veto(["FALLING_KNIFE", "ILLIQUID", "IHSG_BEARISH", "DEAD_CAT_BOUNCE"]),
            "IHSG_BEARISH",
        )
        self.assertEqual(select_primary_veto(["FALLING_KNIFE", "ILLIQUID"]), "ILLIQUID")
        self.assertEqual(select_primary_veto(["DEAD_CAT_BOUNCE", "FALLING_KNIFE"]), "FALLING_KNIFE")
        self.assertEqual(select_primary_veto(["PASSED_TP1", "DEAD_CAT_BOUNCE"]), "DEAD_CAT_BOUNCE")

        # 3) SahamBotEngine guards tp1 <= entry_ref & sl >= entry_ref and sets severity-ordered veto_primary
        class _FakeSvc:
            def _analyze_stock(self, **kwargs):
                return {
                    "powerScore": {
                        "pct": 45,
                        "vetoReasons": [
                            "Falling Knife: harga < SMA50 < SMA200",
                            "Likuiditas rendah",
                            "Regime IHSG BEARISH",
                        ],
                    },
                    "levels": {
                        "sl1xAtr": 1050.0,  # invalid: >= entry_ref (1000)
                        "tp1": 980.0,       # invalid: <= entry_ref (1000)
                        "tp2": 990.0,       # invalid: <= entry_ref (1000)
                        "netRiskRewardRatio": 0.5,
                    },
                    "pillarScores": {
                        "trendMtf": 40,
                        "momentum": 45,
                        "bandarmologi": 50,
                        "fundamental": None,
                        "riskReward": 30,
                    },
                    "cek": {"verdict": "AVOID"},
                }

        engine = SahamBotEngine(_FakeSvc())
        stock_bars = _make_bars(210, start_price=1000.0, daily_step=0.0)
        ctx = SignalContext("TEST", stock_bars[-1]["timestamp"], stock_bars, bars_bear, 1e9, fund=None)
        res = engine.evaluate(ctx)
        self.assertEqual(res.veto_primary, "IHSG_BEARISH")
        self.assertEqual(res.vetos_active, ["IHSG_BEARISH", "ILLIQUID", "FALLING_KNIFE"])
        self.assertIsNone(res.tp1)
        self.assertIsNone(res.tp2)
        self.assertIsNone(res.stop_loss)

    def test_wave2_backfiller_guards_date_alignment_and_partial_skip(self):
        # 1) min_bars_for_outcome < 20 must NOT crash on future[19]
        short_bars = _make_bars(25, start_price=1000.0, daily_step=0.0)
        short_ihsg = _make_bars(25, start_price=7000.0, daily_step=0.0)
        cache_prices("SHRT", short_bars, db_path=self.db_path)
        cache_prices(IHSG_TICKER, short_ihsg, db_path=self.db_path)
        res = SignalResult(
            score_raw=75.0, score_final=75.0, confidence=75.0, decision="BUY",
            regime_stock="BULL", regime_ihsg="BULLISH", entry_ref=1000.0,
            stop_loss=950.0, tp1=1100.0, tp2=1200.0, net_rr=2.0,
        )
        # Signal at bar index 14 => only 10 future bars
        insert_signal_row(short_bars[14]["timestamp"], "SHRT", res, source="BACKFILL", db_path=self.db_path)
        st_short = backfill_outcomes(db_path=self.db_path, min_bars_for_outcome=5)
        self.assertEqual(st_short["updated"], 0)
        self.assertEqual(st_short["skipped"], 1)

        # 2) IHSG 20d return aligns to exact future[19]["timestamp"] when stock misses trading dates
        db_align = Path(self.tmpdir.name) / "alpha_align.db"
        init_db(db_align)
        ihsg_40 = _make_bars(40, start_price=7000.0, daily_step=0.0)
        # Stock skips 3 days (indices 12, 13, 14) -> future[19] lands on ihsg_40[33] instead of ihsg_40[30]
        stock_37 = [dict(b, close=1000.0, open=1000.0, high=1005.0, low=995.0) for i, b in enumerate(ihsg_40) if i not in {12, 13, 14}]
        # Set distinct IHSG closes on index 30 (+1%) vs index 33 (+5%)
        ihsg_40[30]["close"] = 7070.0
        ihsg_40[33]["close"] = 7350.0
        # Stock future[19] is stock_37[10 + 20] = stock_37[30], whose timestamp == ihsg_40[33]["timestamp"]
        stock_37[30]["close"] = 1100.0  # +10%
        self.assertEqual(stock_37[30]["timestamp"], ihsg_40[33]["timestamp"])

        cache_prices("SUSP", stock_37, db_path=db_align)
        cache_prices(IHSG_TICKER, ihsg_40, db_path=db_align)
        insert_signal_row(stock_37[10]["timestamp"], "SUSP", res, source="BACKFILL", db_path=db_align)

        st_p1 = backfill_outcomes(db_path=db_align)
        self.assertEqual(st_p1["updated"], 1)
        self.assertEqual(st_p1["partial"], 1)
        row = get_conn(db_align).execute("SELECT * FROM signal_log WHERE ticker='SUSP'").fetchone()
        self.assertEqual(row["outcome_status"], "PARTIAL")
        self.assertAlmostEqual(row["ihsg_ret_20d"], 5.0, places=2)
        self.assertAlmostEqual(row["excess_20d"], 5.0, places=2)

        # 3) Second run with < 60 future bars must skip unchanged PARTIAL row (not rewrite)
        st_p2 = backfill_outcomes(db_path=db_align)
        self.assertEqual(st_p2["updated"], 0)
        self.assertEqual(st_p2["skipped"], 1)

    def test_wave2_monte_carlo_kelly_default_sl_guard_and_dedupe(self):
        import inspect
        from alpha.db import tx
        from alpha.monte_carlo_sizing import _run_mc_on_returns, run_monte_carlo_sizing

        # 1) No mutable default argument for risk_levels
        sig = inspect.signature(_run_mc_on_returns)
        self.assertIsNone(sig.parameters["risk_levels"].default)

        # 2) Kelly divides by avg_loss_r: wins=[+4R], losses=[-2R] => p=0.5, b=2, avg_loss_r=2 => kelly=(0.5 - 0.25)/2 = 0.125
        mc = _run_mc_on_returns([4.0, -2.0], n_paths=50, trades_per_path=10, seed=42)
        self.assertAlmostEqual(mc["kelly_fraction_raw"], 0.125, places=3)

        # 3) Invalid sl >= entry skipped & 14-day per-ticker dedupe applied before resampling
        bars = _make_bars(80, start_price=1000.0, daily_step=2.0)
        cache_prices("BBCA", bars, db_path=self.db_path)
        cache_prices("TLKM", bars, db_path=self.db_path)
        with tx(self.db_path) as conn:
            # 2 BBCA signals within 5 days -> deduped to 1; 1 TLKM signal with invalid sl >= entry -> skipped
            rows_to_insert = [
                (bars[10]["timestamp"], "BBCA", 1000.0, 950.0, 1100.0),
                (bars[13]["timestamp"], "BBCA", 1000.0, 950.0, 1100.0),  # within 14 days -> deduped
                (bars[10]["timestamp"], "TLKM", 1000.0, 1020.0, 1100.0), # invalid sl >= entry -> skipped
            ]
            for dt_s, tk, ent, sl, tp in rows_to_insert:
                conn.execute(
                    """
                    INSERT INTO signal_log (
                        signal_date, ticker, source, engine_version,
                        regime_stock, regime_ihsg,
                        score_raw, score_final, confidence, decision,
                        vetos_active, veto_primary, pillar_scores, active_pillars,
                        entry_ref, stop_loss, tp1, tp2, net_rr,
                        outcome_20d, excess_20d, outcome_status
                    ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """,
                    (
                        dt_s, tk, "BACKFILL", "v1",
                        "BULL", "BULLISH",
                        78.0, 78.0, 80.0, "BUY",
                        "[]", None, json.dumps({"tren": 78.0}), json.dumps(["tren"]),
                        ent, sl, tp, 1200.0, 2.0,
                        5.0, 2.0, "DONE",
                    ),
                )

        out = run_monte_carlo_sizing(db_path=self.db_path)
        self.assertEqual(out["raw_signal_count"], 3)
        self.assertEqual(out["deduped_signal_count"], 2)
        self.assertEqual(out["skipped_invalid_sl"], 1)
        self.assertEqual(out["v1_buy_accum_exit_v0"]["n_source_trades"], 1)



    def test_eval_live_v1_frozen_hash_mismatch_raises_and_amend_reason_allows_update(self):
        from unittest.mock import patch
        from alpha.eval_live_v1 import register_frozen_eval_hash, run_live_evaluation

        # 1) Initial registration succeeds and is idempotent
        rec1 = register_frozen_eval_hash(db_path=self.db_path)
        rec2 = register_frozen_eval_hash(db_path=self.db_path)
        self.assertEqual(rec1["sha256"], rec2["sha256"])

        # 2) Official eval succeeds when hash matches
        res_ok = run_live_evaluation(db_path=self.db_path, engine_version="v1", dry_run=False)
        self.assertEqual(res_ok["verdict"], "INSUFFICIENT_MATURE_SAMPLE")

        # 3) Modified script hash must raise RuntimeError in both register and run_live_evaluation
        tampered_hash = "deadbeef" * 8
        with patch("alpha.eval_live_v1.script_sha256", return_value=tampered_hash):
            with self.assertRaises(RuntimeError):
                register_frozen_eval_hash(db_path=self.db_path)
            with self.assertRaises(RuntimeError):
                run_live_evaluation(db_path=self.db_path, engine_version="v1", dry_run=False)
            with self.assertRaises(RuntimeError):
                run_live_evaluation(db_path=self.db_path, engine_version="v1", dry_run=True)

            # 4) Explicit amend_reason records the amendment and allows subsequent evaluation
            amended = register_frozen_eval_hash(
                db_path=self.db_path,
                amend_reason="v21.0 frozen hash enforcement",
            )
            self.assertEqual(amended["sha256"], tampered_hash)
            self.assertEqual(amended["previous_sha256"], rec1["sha256"])
            self.assertEqual(amended["amend_reason"], "v21.0 frozen hash enforcement")

            res_after_amend = run_live_evaluation(db_path=self.db_path, engine_version="v1", dry_run=False)
            self.assertEqual(res_after_amend["script_sha256"], tampered_hash)

if __name__ == "__main__":
    unittest.main()
