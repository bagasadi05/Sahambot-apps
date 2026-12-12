"""Unit & integration tests for v23.9 backend upgrades: FCA detector, Top-15 per-ticker RSS, Stockbit renewal telemetry, FCM ML Shadow briefs, and Pydantic v2 validators."""

from __future__ import annotations

import base64
import json
import os
import tempfile
import time
import unittest
from pathlib import Path
from unittest import mock

import httpx


def _jwt_with_exp(exp_epoch: int, sub: str = "sb") -> str:
    h = base64.urlsafe_b64encode(json.dumps({"alg": "HS256"}).encode()).decode().rstrip("=")
    b = base64.urlsafe_b64encode(json.dumps({"sub": sub, "exp": exp_epoch}).encode()).decode().rstrip("=")
    return f"{h}.{b}.sig"


class TestV239BackendUpgrades(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self._tmp.name) / "alpha_v239.db"

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_fca_detector_orderbook_news_and_override_preserves_ara_arb(self) -> None:
        from alpha.db import get_conn, init_db, tx
        from alpha.fca_detector import capture_daily_fca_flags, detect_fca_from_orderbook
        from alpha.warehouse import get_warehouse_status, init_warehouse_tables

        # 1) +-10% orderbook band on Rp1000 stock -> FCA detected; +25% main board -> NOT FCA
        is_fca_yes, flags_yes = detect_fca_from_orderbook(1000.0, 1100.0, 900.0)
        self.assertTrue(is_fca_yes)
        self.assertIn("BOARD_FCA_ORDERBOOK_10PCT", flags_yes)

        is_fca_no, _ = detect_fca_from_orderbook(1000.0, 1250.0, 930.0)
        self.assertFalse(is_fca_no)

        init_db(self.db_path)
        init_warehouse_tables(self.db_path)
        with tx(self.db_path) as cx:
            # Pre-existing ARB hit row for FREN must be preserved when FCA updates it!
            cx.execute(
                """
                INSERT INTO daily_microstructure_flags
                (trade_date, ticker, board, is_fca, notations_json, ara_limit_pct, arb_limit_pct, is_ara_hit, is_arb_hit)
                VALUES ('2026-12-11', 'FREN', 'MAIN', 0, '[]', 25.0, 7.0, 0, 1)
                """
            )
            cx.execute(
                "INSERT INTO signal_log (signal_date, ticker, source, engine_version, decision) VALUES ('2026-12-11','FREN','LIVE','v1','WAIT')"
            )
            sig_id = cx.execute("SELECT last_insert_rowid()").fetchone()[0]
            cx.execute(
                "INSERT INTO broker_snapshot (signal_id, ticker, signal_date, snapshot_json) VALUES (?,?,?,?)",
                (sig_id, "FREN", "2026-12-11", json.dumps({"orderbook": {"ara": 550.0, "arb": 450.0}})),
            )
            # News FCA detection for WIKA
            cx.execute(
                """
                INSERT INTO daily_news_sentiment
                (trade_date, ticker, news_count, sentiment_score, pos_count, neg_count, event_tags_json, headlines_json, source)
                VALUES ('2026-12-11','WIKA',1,-0.8,0,1,'["REGULATORY_RISK"]','[{"title":"BEI masukkan WIKA ke Papan Pemantauan Khusus (FCA)"}]','rss_lexicon_v1')
                """
            )

        with mock.patch.dict(os.environ, {"IDX_FCA_TICKERS_OVERRIDE": "ZINC"}, clear=False):
            res = capture_daily_fca_flags(
                ["FREN", "WIKA", "ZINC", "BBCA"],
                trade_dates={"FREN": "2026-12-11", "WIKA": "2026-12-11", "ZINC": "2026-12-11", "BBCA": "2026-12-11"},
                prev_closes={"FREN": 500.0, "WIKA": 300.0, "ZINC": 100.0, "BBCA": 9500.0},
                default_trade_date="2026-12-11",
                db_path=self.db_path,
            )

        self.assertEqual(res["fca_count"], 3)
        self.assertEqual(set(res["fca_tickers"]), {"FREN", "WIKA", "ZINC"})

        conn = get_conn(self.db_path)
        fren_row = conn.execute("SELECT board, is_fca, is_arb_hit FROM daily_microstructure_flags WHERE ticker='FREN'").fetchone()
        self.assertEqual(fren_row["board"], "FCA")
        self.assertEqual(fren_row["is_fca"], 1)
        self.assertEqual(fren_row["is_arb_hit"], 1)  # Preserved!

        wh = get_warehouse_status(db_path=self.db_path)
        self.assertEqual(wh["fca_flagged_count"], 3)
        self.assertIn("stockbit_cron_session", wh)

    def test_priority_per_ticker_google_news_capture(self) -> None:
        from alpha.db import get_conn
        from alpha.macro_news import capture_daily_news_sentiment

        sample_abmm_rss = """<?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0"><channel>
          <item>
            <title>ABMM Cetak Laba Bersih Naik 22% dan Siap Tebar Dividen</title>
            <description>Emiten ABMM mencatatkan kinerja solid.</description>
            <pubDate>Fri, 11 Dec 2026 10:00:00 +0700</pubDate>
          </item>
          <item>
            <title>Berita Umum Tanpa Menyebut Emiten Target</title>
            <description>Artikel random tanpa kode saham.</description>
            <pubDate>Fri, 11 Dec 2026 11:00:00 +0700</pubDate>
          </item>
        </channel></rss>"""

        def _handler(req: httpx.Request) -> httpx.Response:
            if "ABMM" in str(req.url):
                return httpx.Response(200, text=sample_abmm_rss)
            return httpx.Response(200, text="<rss><channel></channel></rss>")

        with httpx.Client(transport=httpx.MockTransport(_handler)) as client:
            stats = capture_daily_news_sentiment(
                ["ABMM", "BBCA"],
                db_path=self.db_path,
                feeds=(("empty_feed", "https://example.com/rss"),),
                priority_tickers=["ABMM"],
                client=client,
            )

        self.assertEqual(stats["priority_tickers_matched"], 1)
        conn = get_conn(self.db_path)
        row = conn.execute("SELECT news_count, sentiment_score, event_tags_json FROM daily_news_sentiment WHERE ticker='ABMM'").fetchone()
        self.assertIsNotNone(row)
        self.assertEqual(row["news_count"], 1)  # Unrelated headline filtered out!
        self.assertGreater(row["sentiment_score"], 0.5)
        self.assertIn("DIVIDEND", row["event_tags_json"])

    def test_stockbit_renewal_soon_threshold_and_fcm_ml_shadow_suffix(self) -> None:
        from alpha.db import init_db, tx
        from alpha.ml_shadow import init_ml_shadow_tables
        from alpha.stockbit_cron_session import get_cron_stockbit_session_status
        from routers.fcm import _compose_ml_shadow_brief_suffix, _maybe_send_stockbit_renewal_push
        import routers.fcm as fcm_mod

        now = int(time.time())
        soon_refresh = _jwt_with_exp(now + 12 * 3600, "ref_soon")
        healthy_refresh = _jwt_with_exp(now + 5 * 86400, "ref_ok")
        acc = _jwt_with_exp(now + 18 * 3600, "acc_ok")

        with mock.patch.dict(
            os.environ,
            {
                "STOCKBIT_ACCESS_TOKEN": acc,
                "STOCKBIT_REFRESH_TOKEN": soon_refresh,
                "ALPHA_DB_PATH": str(self.db_path),
            },
            clear=False,
        ):
            st_soon = get_cron_stockbit_session_status(db_path=self.db_path)
            self.assertTrue(st_soon["needsRenewalSoon"])
            self.assertLessEqual(st_soon["refreshRemainingHours"], 13.0)

            sent_alerts: list[dict] = []

            class _FakeFcm:
                def is_configured(self) -> bool:
                    return True

                def send_to_all(self, *, title: str, body: str, data: dict) -> dict:
                    sent_alerts.append({"title": title, "body": body, "data": data})
                    return {"sent": 1}

            fcm_mod._TOKEN_EXPIRY_ALERT_DAY = None
            _maybe_send_stockbit_renewal_push(_FakeFcm(), "2026-12-12T08:30:00+07:00")
            # Second call same WIB day is deduped!
            _maybe_send_stockbit_renewal_push(_FakeFcm(), "2026-12-12T17:30:00+07:00")
            self.assertEqual(len(sent_alerts), 1)
            self.assertIn("Refresh token Stockbit", sent_alerts[0]["body"])

        with mock.patch.dict(
            os.environ,
            {"STOCKBIT_ACCESS_TOKEN": acc, "STOCKBIT_REFRESH_TOKEN": healthy_refresh},
            clear=False,
        ):
            st_ok = get_cron_stockbit_session_status(db_path=self.db_path)
            self.assertFalse(st_ok["needsRenewalSoon"])

        # Verify ML Shadow Top-3 brief suffix
        init_db(self.db_path)
        init_ml_shadow_tables(self.db_path)
        with tx(self.db_path) as cx:
            cx.execute(
                """
                INSERT INTO ml_shadow_predictions (
                    signal_date, ticker, model_version, model_sha256, raw_rank_score, cs_rank_pct,
                    calibrated_beat_prob, conformal_p10_pct, conformal_p90_pct, shadow_tier,
                    exposure_multiplier, regime_ihsg, entry_ref, close_sl10_ref, top_drivers_json,
                    v1_decision, v1_score_final, outcome_status
                ) VALUES (
                    '2026-12-11', 'ABMM', 'shadow_mono_lgb_v2.1', 'sha', 0.9, 1.0,
                    0.54, -11.2, 17.3, 'TOP_ALPHA_DEFENSIVE',
                    0.25, 'BEARISH', 3850.0, 3465.0, '[]', 'WAIT', 58.0, 'PENDING'
                )
                """
            )
        with mock.patch.dict(os.environ, {"ALPHA_DB_PATH": str(self.db_path)}, clear=False):
            suffix = _compose_ml_shadow_brief_suffix(limit=3)
        self.assertIn("ML Top: ABMM(100%)", suffix)

    def test_pydantic_v2_tracker_validator(self) -> None:
        from pydantic import ValidationError
        from schemas import TrackerRecordRequest

        req = TrackerRecordRequest(ticker="BBCA", vetoReasons=["VETO_1", "VETO_2"])
        self.assertEqual(req.vetoReasons, ["VETO_1", "VETO_2"])
        with self.assertRaises(ValidationError):
            TrackerRecordRequest(ticker="BBCA", vetoReasons=[f"V{i}" for i in range(40)])


if __name__ == "__main__":
    unittest.main()
