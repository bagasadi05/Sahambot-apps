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


if __name__ == "__main__":
    unittest.main()
