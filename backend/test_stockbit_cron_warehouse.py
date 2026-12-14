"""Tests for persistent cron Stockbit session store, daily_live_scan Stockbit capture, and warehouse broker flow extraction."""

from __future__ import annotations

import base64
import json
import os
import stat
import tempfile
import time
import unittest
from pathlib import Path
from unittest import mock

import httpx


def _make_fake_jwt(exp_epoch: int, tag: str = "tok") -> str:
    hdr = base64.urlsafe_b64encode(json.dumps({"alg": "HS256", "typ": "JWT"}).encode()).decode().rstrip("=")
    body = base64.urlsafe_b64encode(json.dumps({"sub": tag, "exp": exp_epoch}).encode()).decode().rstrip("=")
    sig = base64.urlsafe_b64encode(f"sig-{tag}".encode()).decode().rstrip("=")
    return f"{hdr}.{body}.{sig}"


def _make_bars(days: int = 210, start_price: float = 1000.0, volume: float = 5_000_000.0) -> list[dict]:
    from datetime import date, datetime, timedelta, timezone

    dates: list[date] = []
    cur = datetime.now(timezone(timedelta(hours=7))).date()
    while len(dates) < days:
        if cur.weekday() < 5:
            dates.append(cur)
        cur -= timedelta(days=1)
    dates.reverse()

    bars = []
    px = start_price
    for d in dates:
        px = round(px * 1.001, 2)
        bars.append(
            {
                "timestamp": d.isoformat(),
                "open": round(px * 0.995, 2),
                "high": round(px * 1.01, 2),
                "low": round(px * 0.99, 2),
                "close": px,
                "volume": volume,
            }
        )
    return bars


class TestCronStockbitSessionPersistence(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self._tmp.name) / "alpha.db"
        self.now = int(time.time())

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_load_save_reload_across_restart_and_reset_on_new_env_secrets(self) -> None:
        from alpha.stockbit_cron_session import (
            get_cron_stockbit_session_status,
            load_cron_stockbit_tokens,
            resolve_cron_session_db_path,
            save_cron_stockbit_tokens,
        )

        acc1 = _make_fake_jwt(self.now + 3600, "acc1")
        ref1 = _make_fake_jwt(self.now + 7 * 86400, "ref1")
        acc2 = _make_fake_jwt(self.now + 86400, "acc2")
        ref2 = _make_fake_jwt(self.now + 14 * 86400, "ref2")
        acc_new = _make_fake_jwt(self.now + 20 * 86400, "acc_new")
        ref_new = _make_fake_jwt(self.now + 30 * 86400, "ref_new")

        # 1) Initial load reads from Fly env secrets (nothing on disk yet)
        with mock.patch.dict(
            os.environ,
            {
                "STOCKBIT_ACCESS_TOKEN": acc1,
                "STOCKBIT_REFRESH_TOKEN": ref1,
                "STOCKBIT_CRON_SESSION_SQLITE_PATH": "",
            },
            clear=False,
        ):
            a, r, key = load_cron_stockbit_tokens(db_path=self.db_path)
            self.assertEqual(a, acc1)
            self.assertEqual(r, ref1)
            self.assertIsNotNone(key)

            # 2) Persist rotated tokens after auto-refresh
            saved = save_cron_stockbit_tokens(
                key,
                access_token=acc2,
                refresh_token=ref2,
                expires_at="2027-01-01T00:00:00Z",
                db_path=self.db_path,
            )
            self.assertTrue(saved)

            # Dedicated session DB is sibling to alpha.db with chmod 0600
            sess_path = resolve_cron_session_db_path(self.db_path)
            self.assertEqual(sess_path.name, "stockbit_cron_session.db")
            self.assertTrue(sess_path.exists())
            mode = stat.S_IMODE(sess_path.stat().st_mode)
            self.assertEqual(mode, 0o600)

            # 3) Reload after simulated Fly.io auto-stop returns rotated (acc2, ref2), NOT stale env (acc1, ref1)
            a_reloaded, r_reloaded, key2 = load_cron_stockbit_tokens(db_path=self.db_path)
            self.assertEqual(key2, key)
            self.assertEqual(a_reloaded, acc2)
            self.assertEqual(r_reloaded, ref2)

            # Status helper returns safe metadata with zero raw token leakage
            st = get_cron_stockbit_session_status(db_path=self.db_path)
            self.assertTrue(st["configured"])
            self.assertTrue(st["hasRefreshToken"])
            self.assertTrue(st["persisted"])
            self.assertTrue(st["accessValid"])
            self.assertTrue(st["refreshValid"])
            serialized = json.dumps(st)
            for secret in (acc1, ref1, acc2, ref2):
                self.assertNotIn(secret, serialized)

        # 4) Updating Fly Secrets changes seed fingerprint -> immediately adopts new env tokens
        with mock.patch.dict(
            os.environ,
            {
                "STOCKBIT_ACCESS_TOKEN": acc_new,
                "STOCKBIT_REFRESH_TOKEN": ref_new,
                "STOCKBIT_CRON_SESSION_SQLITE_PATH": "",
            },
            clear=False,
        ):
            a3, r3, key3 = load_cron_stockbit_tokens(db_path=self.db_path)
            self.assertNotEqual(key3, key)
            self.assertEqual(a3, acc_new)
            self.assertEqual(r3, ref_new)


class TestStockbitWarehouseExtraction(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self._tmp.name) / "alpha_wh.db"

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_extract_live_stockbit_bandar_schema_and_indonesian_types(self) -> None:
        from alpha.db import get_conn, init_db, tx
        from alpha.market_data import cache_prices
        from alpha.warehouse import _extract_stockbit_broker_lists, capture_daily_warehouse
        from stockbit_parsers import parse_market_detectors, parse_orderbook

        # Real Stockbit Exodus marketdetectors + orderbook shape
        raw_bandar = {
            "data": {
                "from": "2026-12-11",
                "to": "2026-12-11",
                "bandar_detector": {
                    "broker_accdist": "Big Acc",
                    "top1": {"accdist": "Big Acc"},
                    "top3": {"accdist": "Acc"},
                    "top5": {"accdist": "Normal Acc"},
                    "total_buyer": 35,
                    "total_seller": 42,
                    "average": "9525",
                },
                "broker_summary": {
                    "brokers_buy": [
                        {"netbs_broker_code": "RX", "blot": "50000", "bval": "47600000000", "netbs_buy_avg_price": "9520", "type": "Asing"},
                        {"netbs_broker_code": "BK", "blot": "30000", "bval": "28500000000", "netbs_buy_avg_price": "9500", "type": "Asing"},
                        {"netbs_broker_code": "ZZ", "blot": "10000", "bval": "9500000000", "netbs_buy_avg_price": "9500", "type": "Asing"},
                    ],
                    "brokers_sell": [
                        {"netbs_broker_code": "YP", "slot": "40000", "sval": "38000000000", "netbs_sell_avg_price": "9500", "type": "Lokal"},
                        {"netbs_broker_code": "PD", "slot": "20000", "sval": "19000000000", "netbs_sell_avg_price": "9500", "type": "Lokal"},
                        {"netbs_broker_code": "CC", "slot": "10000", "sval": "9500000000", "netbs_sell_avg_price": "9500", "type": "Pemerintah"},
                    ],
                },
            }
        }
        raw_ob = {
            "data": {
                "lastprice": "9550",
                "ara": "11400",
                "arb": "8875",
                "fbuy": "92000000000",
                "fsell": "18000000000",
                "fnet": "74000000000",
                "bid": [],
                "offer": [],
            }
        }
        enrichment_payload = {
            "ticker": "BBCA",
            "available": True,
            "bandar": parse_market_detectors(raw_bandar),
            "orderbook": parse_orderbook(raw_ob),
            "keystats": None,
        }

        buyers, sellers, tv = _extract_stockbit_broker_lists(
            enrichment_payload,
            fallback_total_value=300_000_000_000.0,
        )
        self.assertEqual(len(buyers), 3)
        self.assertEqual(len(sellers), 3)
        self.assertEqual(buyers[2]["kind"], "foreign")  # Indonesian "Asing" -> "foreign" even for non-hardcoded code ZZ
        self.assertEqual(sellers[0]["kind"], "local")
        self.assertEqual(sellers[2]["kind"], "bumn")
        self.assertEqual(tv, 300_000_000_000.0)

        # End-to-end capture_daily_warehouse populates BOTH daily_foreign_flow AND daily_broker_flow from broker_snapshot
        init_db(self.db_path)
        cache_prices(
            "BBCA",
            [
                {"timestamp": "2026-12-10", "open": 9500, "high": 9550, "low": 9450, "close": 9500, "volume": 20_000_000},
                {"timestamp": "2026-12-11", "open": 9500, "high": 9600, "low": 9475, "close": 9550, "volume": 30_000_000},
            ],
            db_path=self.db_path,
        )
        with tx(self.db_path) as cx:
            cx.execute(
                "INSERT INTO signal_log (signal_date, ticker, source, engine_version, decision) VALUES ('2026-12-11','BBCA','LIVE','v1','BUY')"
            )
            sig_id = cx.execute("SELECT last_insert_rowid()").fetchone()[0]
            cx.execute(
                "INSERT INTO broker_snapshot (signal_id, ticker, signal_date, snapshot_json) VALUES (?,?,?,?)",
                (sig_id, "BBCA", "2026-12-11", json.dumps(enrichment_payload)),
            )

        stats = capture_daily_warehouse(
            ["BBCA"],
            db_path=self.db_path,
            capture_ipot=False,
            capture_macro=False,
            capture_news=False,
        )
        self.assertEqual(stats["foreign_flow_saved"], 1)
        self.assertEqual(stats["broker_flow_saved"], 1)

        conn = get_conn(self.db_path)
        ff = conn.execute("SELECT * FROM daily_foreign_flow WHERE ticker='BBCA' AND trade_date='2026-12-11'").fetchone()
        self.assertIsNotNone(ff)
        self.assertEqual(ff["source"], "stockbit")
        self.assertEqual(ff["foreign_net"], 74_000_000_000.0)

        bf = conn.execute("SELECT * FROM daily_broker_flow WHERE ticker='BBCA' AND trade_date='2026-12-11'").fetchone()
        self.assertIsNotNone(bf)
        self.assertEqual(bf["source"], "stockbit")
        self.assertAlmostEqual(bf["total_value"], 9550.0 * 30_000_000.0)
        self.assertGreater(bf["top3_net_val"], 0.0)
        self.assertIsNotNone(bf["top3_concentration"])
        self.assertGreater(bf["foreign_broker_net"], 0.0)
        self.assertLess(bf["retail_broker_net"], 0.0)
        self.assertIsNotNone(bf["foreign_net_ratio"])
        raw_meta = json.loads(bf["raw_json"])
        self.assertEqual(raw_meta["brokerAccDist"], "Big Acc")

    def test_bandar_net_foreign_fallback_when_orderbook_missing(self) -> None:
        from alpha.db import get_conn, init_db, tx
        from alpha.market_data import cache_prices
        from alpha.warehouse import capture_daily_warehouse

        init_db(self.db_path)
        cache_prices(
            "TLKM",
            [
                {"timestamp": "2026-12-10", "open": 2500, "high": 2550, "low": 2480, "close": 2500, "volume": 10_000_000},
                {"timestamp": "2026-12-11", "open": 2510, "high": 2560, "low": 2500, "close": 2550, "volume": 12_000_000},
            ],
            db_path=self.db_path,
        )
        snap_payload = {
            "ticker": "TLKM",
            "available": True,
            "bandar": {
                "brokersBuy": [{"code": "AK", "value": 15_000_000_000.0, "avgPrice": 2540.0, "type": "Asing"}],
                "brokersSell": [{"code": "YP", "value": 9_000_000_000.0, "avgPrice": 2530.0, "type": "Lokal"}],
                "netForeignValue": 12_500_000_000.0,
                "brokerAccDist": "Acc",
            },
            "orderbook": None,
        }
        with tx(self.db_path) as cx:
            cx.execute(
                "INSERT INTO signal_log (signal_date, ticker, source, engine_version, decision) VALUES ('2026-12-11','TLKM','LIVE','v1','WAIT')"
            )
            sig_id = cx.execute("SELECT last_insert_rowid()").fetchone()[0]
            cx.execute(
                "INSERT INTO broker_snapshot (signal_id, ticker, signal_date, snapshot_json) VALUES (?,?,?,?)",
                (sig_id, "TLKM", "2026-12-11", json.dumps(snap_payload)),
            )

        stats = capture_daily_warehouse(["TLKM"], db_path=self.db_path)
        self.assertEqual(stats["foreign_flow_saved"], 1)
        self.assertEqual(stats["broker_flow_saved"], 1)
        conn = get_conn(self.db_path)
        ff = conn.execute("SELECT foreign_net FROM daily_foreign_flow WHERE ticker='TLKM'").fetchone()
        self.assertEqual(ff["foreign_net"], 12_500_000_000.0)


class TestStockbitIncludeKeystatsAndLiveScanFlow(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self._tmp.name) / "alpha_scan.db"
        self.now = int(time.time())

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_get_enrichment_include_keystats_false_skips_keystats_http_call(self) -> None:
        from stockbit_provider import StockbitProvider

        valid_tok = _make_fake_jwt(self.now + 7200, "valid_ks")
        paths_called: list[str] = []

        def _handler(req: httpx.Request) -> httpx.Response:
            paths_called.append(req.url.path)
            if "/marketdetectors/" in req.url.path:
                return httpx.Response(200, json={"data": {"broker_summary": {"brokers_buy": [], "brokers_sell": []}}})
            if "/orderbook/" in req.url.path:
                return httpx.Response(200, json={"data": {"lastprice": "5000", "fnet": "1000000"}})
            if "/keystats/" in req.url.path:
                return httpx.Response(200, json={"data": {}})
            return httpx.Response(404)

        client = httpx.Client(transport=httpx.MockTransport(_handler))
        sb = StockbitProvider(http_client=client, min_interval_sec=0.0)
        try:
            res = sb.get_enrichment("BBCA", header_token=valid_tok, include_keystats=False)
        finally:
            sb.close()
            client.close()

        self.assertTrue(res["available"])
        self.assertIsNone(res["keystats"])
        self.assertTrue(any("/marketdetectors/" in p for p in paths_called))
        self.assertTrue(any("/orderbook/" in p for p in paths_called))
        self.assertFalse(any("/keystats/" in p for p in paths_called))

    def test_daily_live_scan_persists_refreshed_tokens_strips_secrets_and_populates_warehouse(self) -> None:
        from alpha.daily_live_scan import get_live_scan_status, run_daily_live_scan
        from alpha.db import get_conn, init_db
        from alpha.market_data import IHSG_TICKER, cache_prices
        from alpha.stockbit_cron_session import load_cron_stockbit_tokens

        init_db(self.db_path)
        ihsg_bars = _make_bars(260, start_price=7000.0, volume=1e9)
        cache_prices(IHSG_TICKER, ihsg_bars, db_path=self.db_path)
        cache_prices("BBCA", _make_bars(260, start_price=9000.0, volume=20_000_000.0), db_path=self.db_path)
        cache_prices("TLKM", _make_bars(260, start_price=3000.0, volume=10_000_000.0), db_path=self.db_path)

        expired_acc = _make_fake_jwt(self.now - 600, "exp_acc")
        ref1 = _make_fake_jwt(self.now + 7 * 86400, "ref1")
        fresh_acc = _make_fake_jwt(self.now + 86400, "fresh_acc")
        fresh_ref = _make_fake_jwt(self.now + 14 * 86400, "fresh_ref")

        seen_calls: list[tuple[str, str | None, str | None, bool]] = []

        class _FakeStockbitProvider:
            def get_enrichment(
                self,
                ticker: str,
                header_token: str | None = None,
                refresh_token: str | None = None,
                device_id: str | None = None,
                include_keystats: bool = True,
            ) -> dict:
                seen_calls.append((ticker, header_token, refresh_token, include_keystats))
                out = {
                    "ticker": ticker,
                    "available": True,
                    "reason": None,
                    "status": {"circuitState": "CLOSED", "valid": True, "configured": True},
                    "bandar": {
                        "brokersBuy": [{"code": "RX", "value": 25_000_000_000.0, "avgPrice": 9100.0, "type": "Asing"}],
                        "brokersSell": [{"code": "YP", "value": 10_000_000_000.0, "avgPrice": 9080.0, "type": "Lokal"}],
                        "netForeignValue": 15_000_000_000.0,
                        "brokerAccDist": "Big Acc",
                    },
                    "orderbook": {
                        "foreignBuy": 30_000_000_000.0,
                        "foreignSell": 15_000_000_000.0,
                        "netForeign": 15_000_000_000.0,
                    },
                    "keystats": None,
                }
                if header_token == expired_acc:
                    out["refreshedTokens"] = {
                        "accessToken": fresh_acc,
                        "refreshToken": fresh_ref,
                        "expiresAt": "2027-01-01T00:00:00Z",
                    }
                return out

        class _FakeMarketService:
            def get_fundamentals_with_fallback(self, ticker: str) -> dict:
                return {"provider": "mock", "roe": 18.0, "pe": 14.0}

            def get_corporate_actions(self, ticker: str) -> dict:
                return {"dividends": [], "splits": []}

        from alpha.engine_adapter import SignalResult

        class _FakeEngine:
            def __init__(self, svc) -> None:
                pass

            def evaluate(self, ctx) -> SignalResult:
                return SignalResult(
                    decision="BUY",
                    score_raw=80.0,
                    score_final=80.0,
                    confidence=85.0,
                    regime_stock="BULLISH",
                    regime_ihsg="BULLISH",
                    vetos_active=[],
                    veto_primary=None,
                    pillar_scores={"tech": 80.0},
                    active_pillars=["tech"],
                    entry_ref=9500.0,
                    stop_loss=8800.0,
                    tp1=10500.0,
                    tp2=11200.0,
                    net_rr=2.0,
                )

        with (
            mock.patch.dict(
                os.environ,
                {
                    "STOCKBIT_ACCESS_TOKEN": expired_acc,
                    "STOCKBIT_REFRESH_TOKEN": ref1,
                    "STOCKBIT_CRON_SESSION_SQLITE_PATH": "",
                    "ML_SHADOW_ENABLED": "false",
                },
                clear=False,
            ),
            mock.patch("alpha.daily_live_scan.SahamBotEngine", _FakeEngine),
            mock.patch("alpha.market_data.fetch_ohlcv", return_value=None),
        ):
            stats = run_daily_live_scan(
                ["TLKM", "BBCA"],
                _FakeMarketService(),
                refresh_first=False,
                stockbit_provider=_FakeStockbitProvider(),
                db_path=self.db_path,
            )

            # BBCA has higher avt20 -> processed first; first call refreshes token; second call uses fresh tokens!
            self.assertEqual(stats["errors"], [])
            self.assertEqual(len(seen_calls), 2)
            self.assertEqual(seen_calls[0][0], "BBCA")
            self.assertEqual(seen_calls[0][1], expired_acc)
            self.assertFalse(seen_calls[0][3])  # include_keystats=False
            self.assertEqual(seen_calls[1][0], "TLKM")
            self.assertEqual(seen_calls[1][1], fresh_acc)
            self.assertEqual(seen_calls[1][2], fresh_ref)

            self.assertTrue(stats["stockbit_token_refreshed"])
            self.assertEqual(stats["broker_snapshots_saved"], 2)
            self.assertEqual(stats["warehouse"]["foreign_flow"], 2)
            self.assertEqual(stats["warehouse"]["broker_flow"], 2)

            # Verify rotated tokens survived into SQLite cron session store
            loaded_acc, loaded_ref, _ = load_cron_stockbit_tokens(db_path=self.db_path)
            self.assertEqual(loaded_acc, fresh_acc)
            self.assertEqual(loaded_ref, fresh_ref)

            # Verify raw refreshedTokens were NEVER leaked into alpha.db broker_snapshot!
            conn = get_conn(self.db_path)
            rows = conn.execute("SELECT snapshot_json FROM broker_snapshot").fetchall()
            self.assertEqual(len(rows), 2)
            for row in rows:
                self.assertNotIn("refreshedTokens", row["snapshot_json"])
                self.assertNotIn(fresh_acc, row["snapshot_json"])
                self.assertNotIn(fresh_ref, row["snapshot_json"])

            # Re-run skips already-captured snapshots (0 extra Stockbit calls!)
            seen_calls.clear()
            stats2 = run_daily_live_scan(
                ["TLKM", "BBCA"],
                _FakeMarketService(),
                refresh_first=False,
                stockbit_provider=_FakeStockbitProvider(),
                db_path=self.db_path,
            )
            self.assertEqual(len(seen_calls), 0)
            self.assertEqual(stats2["stockbit_skipped_existing"], 2)

            # get_live_scan_status exposes non-secret stockbitCronSession
            live_status = get_live_scan_status(db_path=self.db_path)
            self.assertIn("stockbitCronSession", live_status)
            self.assertTrue(live_status["stockbitCronSession"]["persisted"])
            self.assertNotIn(fresh_acc, json.dumps(live_status))

    def test_daily_live_scan_short_circuits_on_terminal_stockbit_circuit(self) -> None:
        from alpha.daily_live_scan import run_daily_live_scan
        from alpha.db import init_db
        from alpha.engine_adapter import SignalResult
        from alpha.market_data import IHSG_TICKER, cache_prices

        db2 = Path(self._tmp.name) / "alpha_cb.db"
        init_db(db2)
        cache_prices(IHSG_TICKER, _make_bars(210, start_price=7000.0, volume=1e9), db_path=db2)
        cache_prices("BBCA", _make_bars(210, start_price=9000.0, volume=20_000_000.0), db_path=db2)
        cache_prices("TLKM", _make_bars(210, start_price=3000.0, volume=10_000_000.0), db_path=db2)
        cache_prices("ASII", _make_bars(210, start_price=5000.0, volume=15_000_000.0), db_path=db2)

        calls: list[str] = []

        class _BrokenStockbit:
            def get_enrichment(self, ticker: str, **kwargs) -> dict:
                calls.append(ticker)
                return {
                    "ticker": ticker,
                    "available": False,
                    "reason": "TOKEN_EXPIRED",
                    "status": {"circuitState": "TOKEN_EXPIRED", "valid": False, "configured": True},
                }

        class _FakeMarketService:
            def get_fundamentals_with_fallback(self, ticker: str) -> dict:
                return {"provider": "mock", "roe": 15.0}

            def get_corporate_actions(self, ticker: str) -> dict:
                return {"dividends": [], "splits": []}

        class _FakeEngine:
            def __init__(self, svc) -> None:
                pass

            def evaluate(self, ctx) -> SignalResult:
                return SignalResult(
                    decision="WAIT",
                    score_raw=50.0,
                    score_final=50.0,
                    confidence=60.0,
                    regime_stock="SIDEWAYS",
                    regime_ihsg="SIDEWAYS",
                    vetos_active=[],
                    veto_primary=None,
                    pillar_scores={},
                    active_pillars=[],
                    entry_ref=5000.0,
                    stop_loss=4500.0,
                    tp1=5500.0,
                    tp2=6000.0,
                    net_rr=1.0,
                )

        with (
            mock.patch.dict(
                os.environ,
                {
                    "STOCKBIT_ACCESS_TOKEN": "",
                    "STOCKBIT_REFRESH_TOKEN": "",
                    "ML_SHADOW_ENABLED": "false",
                },
                clear=False,
            ),
            mock.patch("alpha.daily_live_scan.SahamBotEngine", _FakeEngine),
        ):
            stats = run_daily_live_scan(
                ["BBCA", "TLKM", "ASII"],
                _FakeMarketService(),
                refresh_first=False,
                stockbit_provider=_BrokenStockbit(),
                db_path=db2,
            )

        # All 3 signals were scanned & saved, while Stockbit stopped immediately on the 1st TOKEN_EXPIRED!
        self.assertEqual(stats["scanned"], 3)
        self.assertEqual(len(calls), 1)
        self.assertEqual(stats["stockbit_stop_reason"], "TOKEN_EXPIRED")


if __name__ == "__main__":
    unittest.main()
