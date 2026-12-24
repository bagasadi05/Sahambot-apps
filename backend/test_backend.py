"""FastAPI TestClient unit tests for SahamBot IDX Backend Proxy."""

from __future__ import annotations

import base64
import json
import math
import os
import tempfile
import time
import unittest
from unittest import mock
from datetime import datetime, timedelta
from typing import Any

import httpx
from fastapi.testclient import TestClient

from cache import SQLiteTTLCache, TTLCache
from fcm import DeviceTokenStore, FcmPushClient, UNCONFIGURED_MESSAGE
from gemini_ai import (
    DEFAULT_GEMINI_MODEL,
    DEFAULT_MAX_OUTPUT_TOKENS,
    FALLBACK_GEMINI_MODEL,
    GeminiRestClient,
    UNCONFIGURED_GEMINI_MESSAGE,
)
from main import SERVICE_NAME, SERVICE_VERSION, _SlidingWindowRateLimiter, create_app
from providers import (
    IDX_UNIVERSE,
    YAHOO_USER_AGENT,
    EodhdProvider,
    GoApiProvider,
    IDXMarketDataService,
    SectorsProvider,
    SignalTrackerStore,
    YahooFinanceProvider,
    _idx_arb_limit_pct,
    _round_idx_tick,
    syariah_universe_count,
)



def _with_peer_host(asgi_app: Any, peer_host: str) -> Any:
    """Wrap an ASGI app to simulate a specific TCP peer IP (request.client.host) in TestClient."""
    async def _wrapped(scope, receive, send):
        if scope.get("type") in {"http", "websocket"}:
            scope = dict(scope)
            scope["client"] = (peer_host, 50000)
        await asgi_app(scope, receive, send)
    return _wrapped


def _generate_synthetic_bars(
    days: int = 240, start_price: float = 9000.0, drift: float = 4.0
) -> list[dict[str, Any]]:
    """Generate deterministic OHLCV bars for offline unit testing."""
    base = datetime(2025, 12, 1)
    bars: list[dict[str, Any]] = []
    price = start_price
    for i in range(days):
        dt = base + timedelta(days=i)
        if dt.weekday() >= 5:
            continue
        wave = math.sin(i / 7.0) * 65.0
        o = round(price, 2)
        c = round(max(100.0, price + drift + wave * 0.2), 2)
        h = round(max(o, c) + 45.0, 2)
        l = round(max(50.0, min(o, c) - 40.0), 2)
        v = 12_000_000 + (i % 5) * 1_500_000
        bars.append(
            {
                "timestamp": dt.strftime("%Y-%m-%d"),
                "open": o,
                "high": h,
                "low": l,
                "close": c,
                "volume": v,
            }
        )
        price = c
    return bars


class _StubYahooProvider(YahooFinanceProvider):
    """Offline stub mimicking YahooFinanceProvider responses."""

    def __init__(self, cache: TTLCache) -> None:
        super().__init__(cache=cache)
        self.calls: list[str] = []

    def fetch_ohlcv(self, ticker: str, period: str = "1y", interval: str = "1d", ttl: float = 120.0):
        self.calls.append(f"ohlcv:{ticker}")
        if ticker == "^JKSE":
            return _generate_synthetic_bars(240, start_price=7100.0, drift=3.0)
        return _generate_synthetic_bars(240, start_price=9200.0, drift=5.0)

    def fetch_fundamentals(self, ticker: str, ttl: float = 1800.0):
        self.calls.append(f"fund:{ticker}")
        return {
            "provider": "yahoo_finance",
            "currency": "IDR",
            "per": 13.8,
            "forwardPer": 12.4,
            "pbv": 2.45,
            "roePct": 18.6,
            "derRatio": 0.42,
            "dividendYieldPct": 3.4,
            "npmPct": 24.5,
            "fcfYieldPct": 5.1,
            "marketCapIdr": 1_150_000_000_000_000.0,
            "quarterly": [
                {
                    "period": "2026-09-30",
                    "revenueGrowthPct": 9.2,
                    "netIncomeGrowthPct": 11.4,
                    "npmPct": 24.5,
                }
            ],
            "multiYear": [
                {
                    "year": 2025,
                    "revenueIdr": 110_000_000_000_000.0,
                    "netIncomeIdr": 27_000_000_000_000.0,
                    "epsIdr": 219.0,
                    "roePct": 18.6,
                    "per": 13.8,
                    "pbv": 2.45,
                    "derRatio": 0.42,
                    "npmPct": 24.5,
                    "dividendYieldPct": 3.4,
                    "fcfIdr": 29_000_000_000_000.0,
                },
                {
                    "year": 2024,
                    "revenueIdr": 100_000_000_000_000.0,
                    "netIncomeIdr": 24_200_000_000_000.0,
                    "epsIdr": 196.0,
                    "roePct": 17.9,
                    "per": 14.1,
                    "pbv": 2.38,
                    "derRatio": 0.45,
                    "npmPct": 24.2,
                    "dividendYieldPct": 3.1,
                    "fcfIdr": 25_000_000_000_000.0,
                },
            ],
        }

    def fetch_corporate_actions(self, ticker: str, ttl: float = 3600.0):
        self.calls.append(f"ca:{ticker}")
        return {
            "ticker": ticker,
            "provider": "yahoo_finance",
            "asOf": "2026-12-01T13:00:00+07:00",
            "dividends": [
                {
                    "type": "DIVIDEND",
                    "exDate": "2026-04-12",
                    "amountIdr": 227.5,
                    "currency": "IDR",
                    "description": "Cash dividend Rp 227.50/share",
                }
            ],
            "splits": [
                {
                    "type": "STOCK_SPLIT",
                    "exDate": "2021-10-13",
                    "ratio": "5:1",
                    "description": "Stock split 5:1",
                }
            ],
            "rightsIssues": [],
        }


class _FailingGoApiProvider(GoApiProvider):
    def fetch_ohlcv(self, ticker: str, period: str = "1y", interval: str = "1d", ttl: float = 60.0):
        raise RuntimeError("Simulated GoAPI 503 outage")


class _FailingSectorsProvider(SectorsProvider):
    def fetch_fundamentals(self, ticker: str, ttl: float = 1800.0):
        raise RuntimeError("Simulated Sectors.app timeout")

    def fetch_corporate_actions(self, ticker: str, ttl: float = 3600.0):
        raise RuntimeError("Simulated Sectors.app timeout")


class _WorkingSectorsProvider(SectorsProvider):
    def fetch_fundamentals(self, ticker: str, ttl: float = 1800.0):
        return {
            "provider": "sectors",
            "currency": "IDR",
            "per": 11.5,
            "forwardPer": 10.8,
            "pbv": 1.9,
            "roePct": 21.0,
            "derRatio": 0.35,
            "dividendYieldPct": 4.2,
            "npmPct": 26.0,
            "fcfYieldPct": 6.0,
            "marketCapIdr": 500_000_000_000_000.0,
            "quarterly": [],
            "multiYear": [
                {
                    "year": 2025,
                    "revenueIdr": 80_000_000_000_000.0,
                    "netIncomeIdr": 20_800_000_000_000.0,
                    "epsIdr": 320.0,
                    "roePct": 21.0,
                    "per": 11.5,
                    "pbv": 1.9,
                    "derRatio": 0.35,
                    "npmPct": 26.0,
                    "dividendYieldPct": 4.2,
                    "fcfIdr": 18_000_000_000_000.0,
                }
            ],
        }


class TestCacheLayer(unittest.TestCase):
    def test_memory_ttl_cache(self) -> None:
        cache = TTLCache(default_ttl=0.05, max_entries=2)
        cache.set("a", {"x": 1})
        cache.set("b", {"x": 2})
        self.assertEqual(cache.get("a"), {"x": 1})
        # LRU eviction: "b" is oldest now
        cache.set("c", {"x": 3})
        self.assertIsNone(cache.get("b"))
        self.assertEqual(cache.get("c"), {"x": 3})
        time.sleep(0.07)
        self.assertIsNone(cache.get("a"))
        self.assertEqual(cache.stats()["backend"], "memory")

    def test_sqlite_ttl_cache_persistence(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "test_cache.db")
            c1 = SQLiteTTLCache(db_path=db_path, default_ttl=10.0)
            c1.set("k1", {"ticker": "BBCA", "price": 9800})
            c1.set("k_short", {"v": 1}, ttl=0.05)
            c1.close()

            time.sleep(0.07)
            c2 = SQLiteTTLCache(db_path=db_path, default_ttl=10.0)
            self.assertEqual(c2.get("k1"), {"ticker": "BBCA", "price": 9800})
            self.assertIsNone(c2.get("k_short"))
            self.assertEqual(c2.stats()["backend"], "sqlite")
            c2.close()


class TestSahamBotBackendEndpoints(unittest.TestCase):
    def setUp(self) -> None:
        os.environ.pop("SAHAMBOT_API_KEY", None)
        os.environ.pop("FIREBASE_SERVICE_ACCOUNT_JSON", None)
        os.environ.pop("FIREBASE_SERVICE_ACCOUNT_PATH", None)
        os.environ.pop("GEMINI_API_KEY", None)
        os.environ.pop("GEMINI_MODEL", None)
        self.cache = TTLCache(default_ttl=300.0)
        self.yahoo = _StubYahooProvider(self.cache)
        self.service = IDXMarketDataService(
            cache=self.cache,
            goapi=GoApiProvider("", self.cache),
            sectors=SectorsProvider("", self.cache),
            eodhd=EodhdProvider("", self.cache),
            yahoo=self.yahoo,
            tracker=SignalTrackerStore(":memory:"),
        )
        self.fcm = FcmPushClient(token_store=DeviceTokenStore(backend="memory"))
        self.app = create_app(service=self.service, fcm_client=self.fcm, api_key="")
        self.client = TestClient(self.app)

    def tearDown(self) -> None:
        os.environ.pop("SAHAMBOT_API_KEY", None)
        os.environ.pop("SCREENER_SCAN_LIMIT", None)
        os.environ.pop("FIREBASE_SERVICE_ACCOUNT_JSON", None)
        os.environ.pop("FIREBASE_SERVICE_ACCOUNT_PATH", None)
        os.environ.pop("GEMINI_API_KEY", None)
        os.environ.pop("GEMINI_MODEL", None)

    def _assert_no_nan(self, payload: Any) -> None:
        # Strict JSON serialization with allow_nan=False verifies zero NaN/Infinity
        json.dumps(payload, allow_nan=False)

    def test_health_endpoints_and_dto_schema(self) -> None:
        res_public = self.client.get("/health")
        self.assertEqual(res_public.status_code, 200)
        data_public = res_public.json()
        self._assert_no_nan(data_public)
        self.assertEqual(
            set(data_public.keys()),
            {"status", "service", "version", "syariahCount", "serverTimeWib"},
        )
        self.assertEqual(data_public["status"], "ok")
        self.assertGreater(data_public["syariahCount"], 0)

        res_auth = self.client.get("/api/health")
        self.assertEqual(res_auth.status_code, 200)
        data_auth = res_auth.json()
        self._assert_no_nan(data_auth)
        self.assertEqual(
            set(data_auth.keys()),
            {
                "status",
                "service",
                "version",
                "syariahCount",
                "serverTimeWib",
                "registeredDevices",
                "prewarm",
                "fcmConfigured",
                "geminiConfigured",
                "geminiModel",
                "overlayFlags",
                "ohlcvBackup",
            },
        )
        self.assertEqual(data_auth["status"], "ok")
        self.assertGreater(data_auth["syariahCount"], 0)
        self.assertFalse(data_auth["fcmConfigured"])
        self.assertFalse(data_auth["geminiConfigured"])
        self.assertEqual(data_auth["geminiModel"], DEFAULT_GEMINI_MODEL)

    def test_api_key_authentication(self) -> None:
        os.environ["SAHAMBOT_API_KEY"] = "secret-sahambot-key"
        # /health remains open for container probes
        self.assertEqual(self.client.get("/health").status_code, 200)
        # /api/* requires valid X-API-Key
        self.assertEqual(self.client.get("/api/health").status_code, 401)
        self.assertEqual(
            self.client.get("/api/health", headers={"X-API-Key": "wrong"}).status_code,
            401,
        )
        self.assertEqual(
            self.client.get("/api/regime", headers={"X-API-Key": "secret-sahambot-key"}).status_code,
            200,
        )

    def test_regime_endpoint_schema(self) -> None:
        res = self.client.get("/api/regime")
        self.assertEqual(res.status_code, 200)
        data = res.json()
        self._assert_no_nan(data)
        self.assertEqual(
            set(data.keys()),
            {
                "status",
                "label",
                "exposureScale",
                "close",
                "sma50",
                "sma200",
                "gapPct",
                "vol20Pct",
                "asOf",
                "reason",
            },
        )
        self.assertIn(data["status"], {"BULLISH", "NEUTRAL", "BEARISH"})
        self.assertIsInstance(data["exposureScale"], float)

    def test_screener_endpoint_schema_and_filters(self) -> None:
        res = self.client.get("/api/screener", params={"syariah_only": "true", "q": "TLKM"})
        self.assertEqual(res.status_code, 200)
        data = res.json()
        self._assert_no_nan(data)
        self.assertEqual(set(data.keys()), {"updatedAt", "regime", "items"})
        self.assertEqual(len(data["items"]), 1)
        item = data["items"][0]
        self.assertEqual(item["ticker"], "TLKM")
        self.assertTrue(item["isSyariah"])
        self.assertEqual(
            set(item.keys()),
            {
                "ticker",
                "name",
                "sector",
                "board",
                "isSyariah",
                "price",
                "changePercent",
                "asOf",
                "isIntradayBar",
                "verdict",
                "powerScore",
                "rawPower",
                "vetoCapped",
                "vetoReasons",
                "entryPrice",
                "stopLoss",
                "takeProfit1",
                "rsIhsg20d",
                "netRiskReward",
                "candlePattern",
            },
        )

    def test_stock_detail_exact_dto_schema(self) -> None:
        res = self.client.get("/api/stocks/BBCA/detail", params={"period": "1y", "interval": "1d"})
        self.assertEqual(res.status_code, 200)
        data = res.json()
        self._assert_no_nan(data)

        expected_top = {
            "ticker",
            "name",
            "sector",
            "board",
            "isSyariah",
            "asOf",
            "isIntradayBar",
            "price",
            "changePercent",
            "powerScore",
            "pillarScores",
            "fiftyTwoWeekHigh",
            "fiftyTwoWeekLow",
            "distFrom52wHighPct",
            "cek",
            "levels",
            "fundamental",
            "multiTimeframe",
            "oscillators",
            "bandarmologi",
            "backtest",
            "candles",
        }
        self.assertEqual(set(data.keys()), expected_top)
        self.assertEqual(data["ticker"], "BBCA")
        self.assertEqual(
            set(data["pillarScores"].keys()),
            {"trendMtf", "momentum", "bandarmologi", "fundamental", "riskReward", "profileName", "dominantSignal"},
        )
        self.assertEqual(
            set(data["powerScore"].keys()),
            {"pct", "rawPower", "rating", "vetoCapped", "vetoReasons"},
        )
        self.assertEqual(
            set(data["cek"].keys()),
            {"verdict", "points", "bullPoints", "bearPoints", "warnings"},
        )
        self.assertEqual(
            set(data["levels"].keys()),
            {
                "swingSupport",
                "swingResistance",
                "poc60d",
                "entryPullbackMa20",
                "sl1xAtr",
                "tp1",
                "tp2",
                "bepAfterTp1",
                "trailingStopChandelier",
                "netRiskRewardRatio",
                "arbLimitPct",
                "arbGapRisk",
                "entryFillOdds",
            },
        )
        self.assertEqual(
            set(data["fundamental"].keys()),
            {
                "currency",
                "per",
                "forwardPer",
                "pbv",
                "roePct",
                "derRatio",
                "dividendYieldPct",
                "npmPct",
                "fcfYieldPct",
                "marketCapIdr",
                "scorePct",
                "forensicPenalty",
                "filingNote",
                "highlights",
                "bankRatios",
                "quarterly",
            },
        )
        self.assertGreater(len(data["candles"]), 50)
        self.assertEqual(
            set(data["candles"][-1].keys()),
            {
                "timestamp",
                "open",
                "high",
                "low",
                "close",
                "volume",
                "sma20",
                "sma50",
                "sma200",
                "rsi14",
                "macd",
                "macdSignal",
                "macdHist",
                "bbUpper",
                "bbMiddle",
                "bbLower",
                "vwap20",
                "stochK",
                "stochD",
                "adx14",
                "plusDi14",
                "minusDi14",
                "obv",
            },
        )

        # Invalid period / ticker validation -> 422
        self.assertEqual(self.client.get("/api/stocks/BBCA/detail?period=bad").status_code, 422)
        self.assertEqual(self.client.get("/api/stocks/!!/detail").status_code, 422)

    def test_tracker_record_evaluate_and_report(self) -> None:
        rec = self.client.post(
            "/api/tracker/record",
            json={
                "ticker": "TLKM",
                "verdict": "BUY",
                "powerScore": 82,
                "entryPrice": 9900.0,
                "stopLoss": 9400.0,
                "takeProfit1": 10000.0,
                "regime": "BULLISH",
            },
        )
        self.assertEqual(rec.status_code, 200)
        rec_data = rec.json()
        self.assertEqual(set(rec_data.keys()), {"status", "message", "updatedCount"})
        self.assertEqual(rec_data["status"], "ok")

        ev = self.client.post("/api/tracker/evaluate")
        self.assertEqual(ev.status_code, 200)
        self.assertEqual(ev.json()["status"], "ok")

        rep = self.client.get("/api/tracker/report")
        self.assertEqual(rep.status_code, 200)
        rep_data = rep.json()
        self._assert_no_nan(rep_data)
        self.assertEqual(
            set(rep_data.keys()),
            {
                "totalRecords",
                "pending",
                "open",
                "expiredUnfilled",
                "filledCount",
                "closedCount",
                "fillRatePct",
                "tp1HitCount",
                "slHitCount",
                "winRatePct",
                "slRatePct",
                "avgClosedReturnPct",
                "byRegime",
            },
        )
        self.assertEqual(rep_data["totalRecords"], 1)
        self.assertIn("BULLISH", rep_data["byRegime"])
        self.assertEqual(set(rep_data["byRegime"]["BULLISH"].keys()), {"total", "filled", "tp1", "sl"})

    def test_tracker_muse_signal_time_price_time_dedup_and_polling(self) -> None:
        sig_payload = {
            "ticker": "BBCA",
            "verdict": "WAIT",
            "powerScore": 74,
            "currentPrice": 9450.0,
            "entryPrice": 9300.0,
            "stopLoss": 9020.0,
            "takeProfit1": 9850.0,
            "regime": "RISK_ON",
            "signalTime": "2026-12-05T10:15:00+07:00",
            "priceTime": "2026-12-05",
        }
        r1 = self.client.post("/api/tracker/record", json=sig_payload)
        self.assertEqual(r1.status_code, 200)
        self.assertEqual(r1.json()["updatedCount"], 1)

        # Identical (ticker, verdict, priceTime) must be deduplicated cleanly
        r_dup = self.client.post("/api/tracker/record", json=sig_payload)
        self.assertEqual(r_dup.status_code, 200)
        self.assertEqual(r_dup.json()["updatedCount"], 0)

        # Verdict change (WAIT -> BUY) on same trading date MUST be recorded
        r_chg = self.client.post(
            "/api/tracker/record",
            json={
                **sig_payload,
                "verdict": "BUY",
                "signalTime": "2026-12-05T14:00:00+07:00",
            },
        )
        self.assertEqual(r_chg.status_code, 200)
        self.assertEqual(r_chg.json()["updatedCount"], 1)

        # Next trading date (new priceTime) MUST be recorded even with same verdict
        r_next = self.client.post(
            "/api/tracker/record",
            json={
                **sig_payload,
                "verdict": "BUY",
                "signalTime": "2026-12-08T09:30:00+07:00",
                "priceTime": "2026-12-08",
            },
        )
        self.assertEqual(r_next.status_code, 200)
        self.assertEqual(r_next.json()["updatedCount"], 1)

        # Summary /api/tracker/report remains pure summary without records array
        rep = self.client.get("/api/tracker/report")
        self.assertEqual(rep.status_code, 200)
        rep_data = rep.json()
        self.assertEqual(rep_data["totalRecords"], 3)
        self.assertNotIn("records", rep_data)

        # Dedicated /api/tracker/records returns newest-first records with exact 16 fields (12 base + 4 additive telemetry)
        recs_resp = self.client.get("/api/tracker/records", params={"limit": 10})
        self.assertEqual(recs_resp.status_code, 200)
        recs_data = recs_resp.json()
        self.assertEqual(set(recs_data.keys()), {"records"})
        self.assertEqual(len(recs_data["records"]), 3)
        newest = recs_data["records"][0]
        self.assertEqual(
            set(newest.keys()),
            {
                "id",
                "ticker",
                "verdict",
                "powerScore",
                "currentPrice",
                "entryPrice",
                "stopLoss",
                "takeProfit1",
                "regime",
                "status",
                "signalTime",
                "priceTime",
                "rawPower",
                "vetoReasons",
                "appRegime",
                "schemaVersion",
            },
        )
        self.assertEqual(newest["ticker"], "BBCA")
        self.assertEqual(newest["verdict"], "BUY")
        self.assertEqual(newest["currentPrice"], 9450.0)
        self.assertEqual(newest["signalTime"], "2026-12-08T09:30:00+07:00")
        self.assertEqual(newest["priceTime"], "2026-12-08")
        self.assertEqual(newest["appRegime"], "RISK_ON")
        self.assertEqual(newest["schemaVersion"], "1.1")

        # Polling with ?since=&status=&limit= filters cleanly
        rep_since = self.client.get(
            "/api/tracker/records",
            params={"since": "2026-12-05T13:00:00+07:00", "status": "PENDING", "limit": 50},
        )
        self.assertEqual(rep_since.status_code, 200)
        since_records = rep_since.json()["records"]
        self.assertEqual(len(since_records), 2)
        self.assertEqual([r["signalTime"] for r in since_records], [
            "2026-12-08T09:30:00+07:00",
            "2026-12-05T14:00:00+07:00",
        ])

        # Limit > 500 rejected cleanly with 422
        self.assertEqual(self.client.get("/api/tracker/records", params={"limit": 501}).status_code, 422)

    def test_tracker_record_additive_telemetry_roundtrip_and_legacy_nulls(self) -> None:
        # 1) Legacy row inserted directly via frozen SignalTrackerStore (pre-1.1 columns remain NULL)
        legacy_id = self.service.tracker.record(
            {
                "ticker": "ASII",
                "verdict": "WAIT",
                "powerScore": 59,
                "entryPrice": 4900.0,
                "stopLoss": 4700.0,
                "takeProfit1": 5200.0,
                "regime": "BEARISH",
            }
        )
        self.assertGreater(legacy_id, 0)

        # 2) Schema 1.1 record with additive telemetry fields
        reasons = [
            "Regime IHSG BEARISH: mode defensif, tahan beli agresif",
            "Harga di atas zona beli (>2% dari entry)",
        ]
        payload = {
            "ticker": "KLBF",
            "verdict": "WAIT",
            "powerScore": 59,
            "currentPrice": 1480.0,
            "entryPrice": 1440.0,
            "stopLoss": 1390.0,
            "takeProfit1": 1560.0,
            "regime": "BEARISH",
            "signalTime": "2026-12-07T18:00:00+07:00",
            "priceTime": "2026-12-07",
            "rawPower": 76,
            "vetoReasons": reasons,
            "appRegime": "BEARISH",
            "schemaVersion": "1.1",
        }
        post_resp = self.client.post("/api/tracker/record", json=payload)
        self.assertEqual(post_resp.status_code, 200)
        self.assertEqual(post_resp.json()["updatedCount"], 1)

        recs_resp = self.client.get("/api/tracker/records", params={"limit": 10})
        self.assertEqual(recs_resp.status_code, 200)
        records = recs_resp.json()["records"]
        self.assertEqual(len(records), 2)

        klbf = records[0]
        self.assertEqual(klbf["ticker"], "KLBF")
        self.assertEqual(klbf["verdict"], "WAIT")
        self.assertEqual(klbf["powerScore"], 59)
        self.assertEqual(klbf["rawPower"], 76)
        self.assertEqual(klbf["vetoReasons"], reasons)
        self.assertEqual(klbf["regime"], "BEARISH")
        self.assertEqual(klbf["appRegime"], "BEARISH")
        self.assertEqual(klbf["schemaVersion"], "1.1")

        legacy = records[1]
        self.assertEqual(legacy["ticker"], "ASII")
        self.assertEqual(legacy["powerScore"], 59)
        self.assertIsNone(legacy["rawPower"])
        self.assertIsNone(legacy["vetoReasons"])
        self.assertIsNone(legacy["appRegime"])
        self.assertIsNone(legacy["schemaVersion"])

    def test_v1_corporate_actions_and_multi_year_fundamentals(self) -> None:
        ca = self.client.get("/api/v1/corporate-actions/BBCA")
        self.assertEqual(ca.status_code, 200)
        ca_data = ca.json()
        self._assert_no_nan(ca_data)
        self.assertEqual(ca_data["ticker"], "BBCA")
        self.assertEqual(ca_data["provider"], "yahoo_finance")
        self.assertEqual(len(ca_data["dividends"]), 1)
        self.assertEqual(len(ca_data["splits"]), 1)

        my = self.client.get("/api/v1/fundamentals/multi-year/BBCA")
        self.assertEqual(my.status_code, 200)
        my_data = my.json()
        self._assert_no_nan(my_data)
        self.assertEqual(my_data["ticker"], "BBCA")
        self.assertEqual(my_data["provider"], "yahoo_finance")
        self.assertEqual(len(my_data["years"]), 2)
        self.assertEqual(my_data["years"][0]["year"], 2025)

    def test_provider_fallback_when_paid_providers_fail(self) -> None:
        cache = TTLCache(default_ttl=60.0)
        yahoo_stub = _StubYahooProvider(cache)
        svc = IDXMarketDataService(
            cache=cache,
            goapi=_FailingGoApiProvider("fake-goapi-key", cache),
            sectors=_FailingSectorsProvider("fake-sectors-key", cache),
            eodhd=EodhdProvider("", cache),
            yahoo=yahoo_stub,
            tracker=SignalTrackerStore(":memory:"),
        )
        client = TestClient(create_app(service=svc, api_key=""))

        # Both GoAPI and Sectors fail -> gracefully falls back to Yahoo Finance
        detail = client.get("/api/stocks/TLKM/detail")
        self.assertEqual(detail.status_code, 200)
        self.assertEqual(detail.json()["ticker"], "TLKM")

        my = client.get("/api/v1/fundamentals/multi-year/TLKM")
        self.assertEqual(my.status_code, 200)
        self.assertEqual(my.json()["provider"], "yahoo_finance")

        ca = client.get("/api/v1/corporate-actions/TLKM")
        self.assertEqual(ca.status_code, 200)
        self.assertEqual(ca.json()["provider"], "yahoo_finance")

    def test_paid_sectors_provider_takes_priority(self) -> None:
        cache = TTLCache(default_ttl=60.0)
        yahoo_stub = _StubYahooProvider(cache)
        svc = IDXMarketDataService(
            cache=cache,
            goapi=GoApiProvider("", cache),
            sectors=_WorkingSectorsProvider("live-sectors-key", cache),
            eodhd=EodhdProvider("", cache),
            yahoo=yahoo_stub,
            tracker=SignalTrackerStore(":memory:"),
        )
        client = TestClient(create_app(service=svc, api_key=""))
        my = client.get("/api/v1/fundamentals/multi-year/BRIS")
        self.assertEqual(my.status_code, 200)
        self.assertEqual(my.json()["provider"], "sectors")
        self.assertEqual(my.json()["summary"]["per"], 11.5)


    def test_root_endpoint_get_and_head(self) -> None:
        res_get = self.client.get("/")
        self.assertEqual(res_get.status_code, 200)
        data = res_get.json()
        self._assert_no_nan(data)
        self.assertEqual(
            set(data.keys()),
            {
                "status",
                "service",
                "version",
                "health",
                "universeCount",
                "syariahCount",
            },
        )
        for hidden_key in (
            "registeredDevices",
            "prewarm",
            "fcmConfigured",
            "geminiConfigured",
            "geminiModel",
            "docs",
        ):
            self.assertNotIn(hidden_key, data)
        self.assertEqual(data["status"], "ok")
        self.assertEqual(data["service"], SERVICE_NAME)
        self.assertEqual(data["version"], "2.0.0")
        self.assertEqual(SERVICE_VERSION, "2.0.0")
        self.assertEqual(data["health"], "/health")
        self.assertEqual(data["universeCount"], 290)
        self.assertEqual(data["syariahCount"], 242)

        res_head = self.client.head("/")
        self.assertEqual(res_head.status_code, 200)

        # Root endpoint remains accessible even when SAHAMBOT_API_KEY is enabled
        os.environ["SAHAMBOT_API_KEY"] = "secret-sahambot-key"
        self.assertEqual(self.client.get("/").status_code, 200)
        self.assertEqual(self.client.head("/").status_code, 200)

    def test_openapi_docs_gated_by_env_flag(self) -> None:
        old_val = os.environ.pop("ENABLE_OPENAPI_DOCS", None)
        try:
            # Default (unset): OpenAPI endpoints are disabled (404)
            client_disabled = TestClient(create_app(service=self.service, api_key=""))
            self.assertEqual(client_disabled.get("/docs").status_code, 404)
            self.assertEqual(client_disabled.get("/redoc").status_code, 404)
            self.assertEqual(client_disabled.get("/openapi.json").status_code, 404)
            self.assertNotIn("docs", client_disabled.get("/").json())

            # Explicitly enabled: OpenAPI endpoints return 200
            for truthy in ("1", "true", "yes"):
                os.environ["ENABLE_OPENAPI_DOCS"] = truthy
                client_enabled = TestClient(create_app(service=self.service, api_key=""))
                self.assertEqual(client_enabled.get("/docs").status_code, 200)
                self.assertEqual(client_enabled.get("/redoc").status_code, 200)
                self.assertEqual(client_enabled.get("/openapi.json").status_code, 200)
                self.assertEqual(client_enabled.get("/").json().get("docs"), "/docs")
        finally:
            if old_val is None:
                os.environ.pop("ENABLE_OPENAPI_DOCS", None)
            else:
                os.environ["ENABLE_OPENAPI_DOCS"] = old_val

    def test_idx_universe_sync_290_tickers(self) -> None:
        self.assertEqual(len(IDX_UNIVERSE), 290)
        self.assertEqual(syariah_universe_count(), 242)
        non_syariah = sum(1 for m in IDX_UNIVERSE.values() if not m.get("isSyariah"))
        self.assertEqual(non_syariah, 48)

        # Spot-check exact metadata synced from Android IdxSyariahUniverse.kt
        self.assertEqual(
            IDX_UNIVERSE["BRIS"],
            {
                "name": "Bank Syariah Indonesia Tbk.",
                "sector": "Financial Services",
                "board": "Utama",
                "isSyariah": True,
            },
        )
        self.assertEqual(
            IDX_UNIVERSE["BBCA"],
            {
                "name": "Bank Central Asia Tbk.",
                "sector": "Financial Services",
                "board": "Utama",
                "isSyariah": False,
            },
        )
        self.assertTrue(IDX_UNIVERSE["WEHA"]["isSyariah"])
        self.assertEqual(IDX_UNIVERSE["WEHA"]["sector"], "Transportation & Logistics")
        self.assertFalse(IDX_UNIVERSE["GIAA"]["isSyariah"])

    def test_screener_concurrent_batch_and_scan_limit(self) -> None:
        os.environ["SCREENER_SCAN_LIMIT"] = "8"
        res_empty_q = self.client.get("/api/screener", params={"syariah_only": "false", "q": ""})
        self.assertEqual(res_empty_q.status_code, 200)
        items = res_empty_q.json()["items"]
        self.assertEqual(len(items), 8)

        # Non-empty q searches across all 290 tickers (e.g., WEHA is near the end of the 290 list)
        res_tail = self.client.get("/api/screener", params={"syariah_only": "true", "q": "WEHA"})
        self.assertEqual(res_tail.status_code, 200)
        tail_items = res_tail.json()["items"]
        self.assertEqual(len(tail_items), 1)
        self.assertEqual(tail_items[0]["ticker"], "WEHA")
        self.assertEqual(tail_items[0]["name"], "WEHA Transportasi Indonesia Tbk.")


class TestYahooCrumbAuth(unittest.TestCase):
    def test_yahoo_crumb_acquisition_and_401_retry(self) -> None:
        calls: list[tuple[str, str]] = []
        state = {"crumb_fetch_count": 0, "summary_attempts": 0}

        sample_quote_summary = {
            "quoteSummary": {
                "result": [
                    {
                        "summaryDetail": {
                            "trailingPE": {"raw": 14.2},
                            "forwardPE": {"raw": 12.9},
                            "dividendYield": {"raw": 0.035},
                            "marketCap": {"raw": 1_000_000_000_000_000.0},
                        },
                        "defaultKeyStatistics": {"priceToBook": {"raw": 2.8}},
                        "financialData": {
                            "financialCurrency": "IDR",
                            "returnOnEquity": {"raw": 0.195},
                            "profitMargins": {"raw": 0.28},
                            "debtToEquity": {"raw": 45.0},
                            "freeCashflow": {"raw": 50_000_000_000_000.0},
                        },
                        "incomeStatementHistory": {"incomeStatementHistory": []},
                        "incomeStatementHistoryQuarterly": {"incomeStatementHistory": []},
                    }
                ]
            }
        }

        def handler(request: httpx.Request) -> httpx.Response:
            url_str = str(request.url)
            calls.append((request.method, url_str))
            if request.url.host == "fc.yahoo.com":
                # fc.yahoo.com typically returns 404 while setting session cookies
                return httpx.Response(404, headers={"Set-Cookie": "A3=mock-cookie; Path=/"})
            if request.url.path == "/v1/test/getcrumb":
                state["crumb_fetch_count"] += 1
                if state["crumb_fetch_count"] == 1:
                    return httpx.Response(200, text="crumb-initial-1")
                if request.url.host == "query1.finance.yahoo.com":
                    # Simulate query1 failure to verify fallback to query2
                    return httpx.Response(503, text="Service Unavailable")
                return httpx.Response(200, text="crumb-refreshed-2")
            if "/v10/finance/quoteSummary/" in request.url.path:
                state["summary_attempts"] += 1
                crumb = request.url.params.get("crumb")
                if state["summary_attempts"] == 1:
                    assert crumb == "crumb-initial-1"
                    return httpx.Response(401, json={"finance": {"error": {"code": "Unauthorized"}}})
                assert crumb == "crumb-refreshed-2"
                return httpx.Response(200, json=sample_quote_summary)
            return httpx.Response(404)

        client = httpx.Client(
            transport=httpx.MockTransport(handler),
            headers={"User-Agent": YAHOO_USER_AGENT},
            follow_redirects=True,
        )
        provider = YahooFinanceProvider(cache=TTLCache(default_ttl=300.0), client=client)

        # 1st call: gets crumb-initial-1 -> 401 -> refreshes via fallback query2 -> retries with crumb-refreshed-2 -> 200
        fund_bbca = provider.fetch_fundamentals("BBCA")
        self.assertEqual(fund_bbca["provider"], "yahoo_finance")
        self.assertEqual(fund_bbca["per"], 14.2)
        self.assertEqual(fund_bbca["roePct"], 19.5)
        self.assertEqual(fund_bbca["derRatio"], 0.45)
        self.assertEqual(state["summary_attempts"], 2)
        self.assertEqual(provider._crumb, "crumb-refreshed-2")

        # 2nd call for a different ticker: reuses cached crumb-refreshed-2 without re-fetching getcrumb
        crumb_calls_before = sum(1 for _, u in calls if "/v1/test/getcrumb" in u)
        fund_tlkm = provider.fetch_fundamentals("TLKM")
        crumb_calls_after = sum(1 for _, u in calls if "/v1/test/getcrumb" in u)
        self.assertEqual(fund_tlkm["per"], 14.2)
        self.assertEqual(crumb_calls_after, crumb_calls_before)




class TestFcmPushAndCronEndpoints(unittest.TestCase):
    def setUp(self) -> None:
        os.environ.pop("SAHAMBOT_API_KEY", None)
        os.environ.pop("FIREBASE_SERVICE_ACCOUNT_JSON", None)
        os.environ.pop("FIREBASE_SERVICE_ACCOUNT_PATH", None)
        os.environ["SCREENER_SCAN_LIMIT"] = "5"
        self.cache = TTLCache(default_ttl=300.0)
        self.yahoo = _StubYahooProvider(self.cache)
        self.service = IDXMarketDataService(
            cache=self.cache,
            goapi=GoApiProvider("", self.cache),
            sectors=SectorsProvider("", self.cache),
            eodhd=EodhdProvider("", self.cache),
            yahoo=self.yahoo,
            tracker=SignalTrackerStore(":memory:"),
        )

    def tearDown(self) -> None:
        os.environ.pop("SAHAMBOT_API_KEY", None)
        os.environ.pop("FIREBASE_SERVICE_ACCOUNT_JSON", None)
        os.environ.pop("FIREBASE_SERVICE_ACCOUNT_PATH", None)
        os.environ.pop("SCREENER_SCAN_LIMIT", None)

    def test_device_token_store_memory_and_sqlite(self) -> None:
        mem = DeviceTokenStore(backend="memory")
        self.assertEqual(mem.count(), 0)
        self.assertTrue(mem.register("tok-1", platform="android", app_version="1.2.0"))
        self.assertTrue(mem.register("tok-1", platform="android", app_version="1.2.1"))
        self.assertTrue(mem.register("tok-2", platform="android"))
        self.assertEqual(mem.count(), 2)
        self.assertEqual(set(mem.list_tokens()), {"tok-1", "tok-2"})
        self.assertTrue(mem.unregister("tok-1"))
        self.assertFalse(mem.unregister("tok-1"))
        self.assertEqual(mem.list_tokens(), ["tok-2"])

        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "tracker.db")
            s1 = DeviceTokenStore(backend="sqlite", sqlite_path=db_path)
            s1.register("sql-tok-a", platform="android", app_version="1.2.0")
            s1.register("sql-tok-b", platform="android", app_version="1.2.0")
            self.assertEqual(s1.count(), 2)
            s1.close()

            s2 = DeviceTokenStore(backend="sqlite", sqlite_path=db_path)
            self.assertEqual(s2.count(), 2)
            self.assertEqual(set(s2.list_tokens()), {"sql-tok-a", "sql-tok-b"})
            self.assertTrue(s2.unregister("sql-tok-a"))
            self.assertEqual(s2.count(), 1)
            s2.close()

    def test_device_register_endpoint_and_auth(self) -> None:
        fcm = FcmPushClient(token_store=DeviceTokenStore(backend="memory"))
        client = TestClient(create_app(service=self.service, fcm_client=fcm, api_key=""))

        # Blank token rejected with 422
        bad = client.post("/api/devices/register", json={"token": "   ", "platform": "android"})
        self.assertEqual(bad.status_code, 422)

        # Valid registration
        r1 = client.post(
            "/api/devices/register",
            json={"token": "fcm-device-token-1", "platform": "android", "appVersion": "8.0.0"},
        )
        self.assertEqual(r1.status_code, 200)
        self.assertEqual(
            r1.json(),
            {"status": "ok", "registeredDevices": 1, "fcmConfigured": False},
        )

        # Duplicate token does not inflate count
        r2 = client.post(
            "/api/devices/register",
            json={"token": "fcm-device-token-1", "platform": "android", "appVersion": "8.0.1"},
        )
        self.assertEqual(r2.status_code, 200)
        self.assertEqual(r2.json()["registeredDevices"], 1)

        # Public root hides internal flags & registeredDevices; authenticated /api/health retains them
        root = client.get("/").json()
        self.assertNotIn("registeredDevices", root)
        self.assertNotIn("fcmConfigured", root)
        self.assertNotIn("geminiConfigured", root)
        self.assertNotIn("geminiModel", root)
        health_auth = client.get("/api/health").json()
        self.assertEqual(health_auth["registeredDevices"], 1)
        self.assertFalse(health_auth["fcmConfigured"])

        # API key protection
        os.environ["SAHAMBOT_API_KEY"] = "cron-secret-key"
        self.assertEqual(
            client.post("/api/devices/register", json={"token": "tok-2"}).status_code,
            401,
        )
        self.assertEqual(
            client.post(
                "/api/devices/register",
                json={"token": "tok-2"},
                headers={"X-API-Key": "cron-secret-key"},
            ).status_code,
            200,
        )

    def test_cron_endpoints_graceful_when_fcm_unconfigured(self) -> None:
        fcm = FcmPushClient(token_store=DeviceTokenStore(backend="memory"))
        fcm.token_store.register("fcm-unconf-device-1")
        client = TestClient(create_app(service=self.service, fcm_client=fcm, api_key=""))

        for path, expected_type, expected_title_sub in [
            ("/api/cron/morning-brief", "morning_brief", "Morning Brief"),
            ("/api/cron/closing-brief", "closing_brief", "Closing Brief"),
            ("/api/cron/test-push", "test_push", "SahamBot Push Aktif"),
        ]:
            res = client.post(path)
            self.assertEqual(res.status_code, 200, f"Unexpected status for {path}: {res.text}")
            data = res.json()
            self.assertEqual(data["status"], "ok")
            self.assertEqual(data["briefType"], expected_type)
            self.assertIn(expected_title_sub, data["title"])
            self.assertFalse(data["fcmConfigured"])
            self.assertEqual(data["sent"], 0)
            self.assertEqual(data["failed"], 0)
            self.assertEqual(data["registeredDevices"], 1)
            self.assertEqual(data["message"], UNCONFIGURED_MESSAGE)

        # Auth check on cron endpoints
        os.environ["SAHAMBOT_API_KEY"] = "cron-secret-key"
        self.assertEqual(client.post("/api/cron/test-push").status_code, 401)
        self.assertEqual(
            client.post("/api/cron/test-push", headers={"X-API-Key": "cron-secret-key"}).status_code,
            200,
        )

    def test_default_fcm_tokens_seeded_from_env_and_list_endpoint(self) -> None:
        old_val = os.environ.get("DEFAULT_FCM_TOKENS")
        os.environ["DEFAULT_FCM_TOKENS"] = "tok_env_1, tok_env_2\ntok_env_3"
        try:
            store = DeviceTokenStore(backend="memory")
            self.assertEqual(store.count(), 3)
            self.assertEqual(set(store.list_tokens()), {"tok_env_1", "tok_env_2", "tok_env_3"})
            fcm = FcmPushClient(token_store=store, service_account_json="")
            app = create_app(service=IDXMarketDataService(), fcm_client=fcm, api_key="")
            client = TestClient(app)
            r = client.get("/api/devices/tokens")
            self.assertEqual(r.status_code, 200)
            body = r.json()
            self.assertEqual(body["registeredDevices"], 3)
            self.assertNotIn("tokens", body)
        finally:
            if old_val is None:
                os.environ.pop("DEFAULT_FCM_TOKENS", None)
            else:
                os.environ["DEFAULT_FCM_TOKENS"] = old_val

    def test_fcm_http_v1_mocked_send_and_invalid_token_cleanup(self) -> None:
        sa_info = {
            "type": "service_account",
            "project_id": "sahambot-test-proj",
            "private_key_id": "key-1",
            "client_email": "fcm@sahambot-test-proj.iam.gserviceaccount.com",
        }
        # Test base64-encoded FIREBASE_SERVICE_ACCOUNT_JSON
        os.environ["FIREBASE_SERVICE_ACCOUNT_JSON"] = base64.b64encode(
            json.dumps(sa_info).encode("utf-8")
        ).decode("ascii")

        sent_requests: list[tuple[str, str, dict[str, Any]]] = []

        def fcm_handler(request: httpx.Request) -> httpx.Response:
            body = json.loads(request.content.decode("utf-8"))
            sent_requests.append((str(request.url), request.headers.get("Authorization", ""), body))
            tok = body["message"]["token"]
            if tok == "tok-valid":
                return httpx.Response(200, json={"name": "projects/sahambot-test-proj/messages/123"})
            if tok == "tok-404":
                return httpx.Response(
                    404,
                    json={"error": {"code": 404, "message": "Requested entity was not found.", "status": "NOT_FOUND"}},
                )
            if tok == "tok-unregistered":
                return httpx.Response(
                    400,
                    json={
                        "error": {
                            "code": 400,
                            "message": "Invalid registration token",
                            "details": [{"@type": "type.googleapis.com/google.firebase.fcm.v1.FcmError", "errorCode": "UNREGISTERED"}],
                        }
                    },
                )
            return httpx.Response(500, text="Server error")

        mock_http = httpx.Client(transport=httpx.MockTransport(fcm_handler))
        store = DeviceTokenStore(backend="memory")
        store.register("tok-valid")
        store.register("tok-404")
        store.register("tok-unregistered")

        fcm = FcmPushClient(
            token_store=store,
            http_client=mock_http,
            access_token_provider=lambda info: f"mock-bearer-{info['project_id']}",
        )
        client = TestClient(create_app(service=self.service, fcm_client=fcm, api_key=""))

        # Public root hides fcmConfigured and registeredDevices; /api/health reports both
        root = client.get("/").json()
        self.assertNotIn("fcmConfigured", root)
        self.assertNotIn("registeredDevices", root)
        health_auth = client.get("/api/health").json()
        self.assertTrue(health_auth["fcmConfigured"])
        self.assertEqual(health_auth["registeredDevices"], 3)

        # Trigger test-push -> 1 sent, 2 failed & auto-removed
        res = client.post("/api/cron/test-push")
        self.assertEqual(res.status_code, 200)
        data = res.json()
        self.assertTrue(data["fcmConfigured"])
        self.assertEqual(data["title"], "SahamBot Push Aktif")
        self.assertEqual(data["sent"], 1)
        self.assertEqual(data["failed"], 2)
        self.assertEqual(data["removedInvalid"], 2)
        self.assertEqual(data["registeredDevices"], 1)
        self.assertEqual(store.list_tokens(), ["tok-valid"])

        # Verify HTTP v1 endpoint and Bearer header
        self.assertEqual(len(sent_requests), 3)
        for url, auth_header, payload in sent_requests:
            self.assertEqual(url, "https://fcm.googleapis.com/v1/projects/sahambot-test-proj/messages:send")
            self.assertEqual(auth_header, "Bearer mock-bearer-sahambot-test-proj")
            self.assertEqual(payload["message"]["notification"]["title"], "SahamBot Push Aktif")
            self.assertEqual(
                payload["message"]["android"]["notification"]["channel_id"],
                "sahambot_price_alerts",
            )

        # Trigger morning-brief & closing-brief -> only remaining valid token receives them
        sent_requests.clear()
        m_res = client.post("/api/cron/morning-brief")
        self.assertEqual(m_res.status_code, 200)
        self.assertEqual(m_res.json()["sent"], 1)
        self.assertIn("IHSG", m_res.json()["body"])

        c_res = client.post("/api/cron/closing-brief")
        self.assertEqual(c_res.status_code, 200)
        self.assertEqual(c_res.json()["sent"], 1)
        self.assertIn("Penutupan IHSG", c_res.json()["body"])
        brief_requests = [
            req for req in sent_requests
            if req[2]["message"].get("data", {}).get("type") in ("morning_brief", "closing_brief")
        ]
        self.assertEqual(len(brief_requests), 2)
        for _, _, payload in brief_requests:
            self.assertEqual(
                payload["message"]["android"]["notification"]["channel_id"],
                "sahambot_scheduled_reports",
            )

        # Direct send_to_all with type='report' uses scheduled reports channel; default uses price alerts
        sent_requests.clear()
        fcm.send_to_all(title="Weekly Report", body="Ringkasan mingguan", data={"type": "report"})
        fcm.send_to_all(title="Alert BBCA", body="Target tercapai", data={"type": "price_alert"})
        self.assertEqual(len(sent_requests), 2)
        self.assertEqual(
            sent_requests[0][2]["message"]["android"]["notification"]["channel_id"],
            "sahambot_scheduled_reports",
        )
        self.assertEqual(
            sent_requests[1][2]["message"]["android"]["notification"]["channel_id"],
            "sahambot_price_alerts",
        )
        mock_http.close()



class TestVerdictAliasesAndEodhdCircuitBreaker(unittest.TestCase):
    def tearDown(self) -> None:
        os.environ.pop("SCREENER_SCAN_LIMIT", None)

    def test_screener_indonesian_verdict_filter_aliases(self) -> None:
        cache = TTLCache(default_ttl=300.0)
        yahoo = _StubYahooProvider(cache)
        svc = IDXMarketDataService(
            cache=cache,
            goapi=GoApiProvider("", cache),
            sectors=SectorsProvider("", cache),
            eodhd=EodhdProvider("", cache),
            yahoo=yahoo,
            tracker=SignalTrackerStore(":memory:"),
        )

        # Pick 6 syariah tickers from IDX_UNIVERSE and assign distinct verdicts
        syariah_tickers = [t for t, m in IDX_UNIVERSE.items() if m.get("isSyariah")][:6]
        verdict_map = {
            syariah_tickers[0]: "BUY",
            syariah_tickers[1]: "ACCUMULATE",
            syariah_tickers[2]: "WAIT",
            syariah_tickers[3]: "HOLD",
            syariah_tickers[4]: "AVOID",
            syariah_tickers[5]: "SELL",
        }

        original_analyze = svc._analyze_stock

        def patched_analyze(
            ticker: str, bars: list[dict[str, Any]], fund=None, ihsg_ret20=None, regime_status=None
        ):
            res = original_analyze(
                ticker, bars, fund=fund, ihsg_ret20=ihsg_ret20, regime_status=regime_status
            )
            if ticker in verdict_map:
                res["cek"]["verdict"] = verdict_map[ticker]
            return res

        svc._analyze_stock = patched_analyze  # type: ignore[method-assign]
        os.environ["SCREENER_SCAN_LIMIT"] = "6"
        client = TestClient(create_app(service=svc, api_key=""))

        # LAYAK -> BUY, ACCUMULATE, LAYAK
        res_layak = client.get("/api/screener", params={"syariah_only": "true", "signal": "LAYAK"})
        self.assertEqual(res_layak.status_code, 200)
        layak_tickers = {it["ticker"] for it in res_layak.json()["items"]}
        self.assertEqual(layak_tickers, {syariah_tickers[0], syariah_tickers[1]})

        # Case-insensitive alias check
        res_layak_lower = client.get("/api/screener", params={"syariah_only": "true", "signal": "layak"})
        self.assertEqual(res_layak_lower.status_code, 200)
        self.assertEqual(
            {it["ticker"] for it in res_layak_lower.json()["items"]},
            {syariah_tickers[0], syariah_tickers[1]},
        )

        # TUNGGU -> WAIT, HOLD, TUNGGU
        res_tunggu = client.get("/api/screener", params={"syariah_only": "true", "signal": "TUNGGU"})
        self.assertEqual(res_tunggu.status_code, 200)
        tunggu_tickers = {it["ticker"] for it in res_tunggu.json()["items"]}
        self.assertEqual(tunggu_tickers, {syariah_tickers[2], syariah_tickers[3]})

        # HINDARI -> AVOID, SELL, HINDARI
        res_hindari = client.get("/api/screener", params={"syariah_only": "true", "signal": "HINDARI"})
        self.assertEqual(res_hindari.status_code, 200)
        hindari_tickers = {it["ticker"] for it in res_hindari.json()["items"]}
        self.assertEqual(hindari_tickers, {syariah_tickers[4], syariah_tickers[5]})

        # Direct English verdict still matches strictly
        res_buy = client.get("/api/screener", params={"syariah_only": "true", "signal": "BUY"})
        self.assertEqual(res_buy.status_code, 200)
        self.assertEqual({it["ticker"] for it in res_buy.json()["items"]}, {syariah_tickers[0]})

    def test_eodhd_circuit_breaker_on_402_and_429_skips_subsequent_calls(self) -> None:
        for status_code in (402, 429):
            with self.subTest(status_code=status_code):
                cache = TTLCache(default_ttl=300.0)
                yahoo = _StubYahooProvider(cache)
                eodhd_requests: list[str] = []

                def eodhd_handler(request: httpx.Request) -> httpx.Response:
                    eodhd_requests.append(str(request.url))
                    return httpx.Response(status_code, json={"message": "Quota exceeded"})

                mock_http = httpx.Client(transport=httpx.MockTransport(eodhd_handler))
                eodhd = EodhdProvider("live-eodhd-key", cache, client=mock_http)
                svc = IDXMarketDataService(
                    cache=cache,
                    goapi=GoApiProvider("", cache),
                    sectors=SectorsProvider("", cache),
                    eodhd=eodhd,
                    yahoo=yahoo,
                    tracker=SignalTrackerStore(":memory:"),
                )

                self.assertTrue(eodhd.enabled)
                self.assertFalse(eodhd.is_quota_blocked)

                # First call hits EODHD -> receives 402/429 -> trips 60-min breaker -> falls back to Yahoo
                bars1, provider1 = svc.get_ohlcv_with_fallback("BBCA")
                self.assertEqual(provider1, "yahoo_finance")
                self.assertGreater(len(bars1), 50)
                self.assertEqual(len(eodhd_requests), 1)
                self.assertTrue(eodhd.is_quota_blocked)
                self.assertFalse(eodhd.enabled)
                self.assertGreater(eodhd._quota_blocked_until - time.monotonic(), 3500.0)

                # Subsequent OHLCV, fundamentals, and corporate action calls skip EODHD completely
                bars2, provider2 = svc.get_ohlcv_with_fallback("TLKM")
                self.assertEqual(provider2, "yahoo_finance")
                self.assertGreater(len(bars2), 50)

                fund = svc.get_fundamentals_with_fallback("BRIS")
                self.assertEqual(fund["provider"], "yahoo_finance")

                ca = svc.get_corporate_actions("ASII")
                self.assertEqual(ca["provider"], "yahoo_finance")

                # Direct call on EodhdProvider also fails fast without HTTP request
                with self.assertRaises(RuntimeError):
                    eodhd.fetch_ohlcv("BMRI")

                # Still only 1 HTTP call ever sent to EODHD
                self.assertEqual(len(eodhd_requests), 1)

                # Expiring the 60-min cooldown re-enables EODHD
                eodhd._quota_blocked_until = time.monotonic() - 1.0
                self.assertFalse(eodhd.is_quota_blocked)
                self.assertTrue(eodhd.enabled)
                mock_http.close()

class TestGeminiAiProxyEndpoints(unittest.TestCase):
    def setUp(self) -> None:
        os.environ.pop("SAHAMBOT_API_KEY", None)
        os.environ.pop("GEMINI_API_KEY", None)
        os.environ.pop("GEMINI_MODEL", None)
        self.cache = TTLCache(default_ttl=300.0)
        self.yahoo = _StubYahooProvider(self.cache)
        self.service = IDXMarketDataService(
            cache=self.cache,
            goapi=GoApiProvider("", self.cache),
            sectors=SectorsProvider("", self.cache),
            eodhd=EodhdProvider("", self.cache),
            yahoo=self.yahoo,
            tracker=SignalTrackerStore(":memory:"),
        )
        self.fcm = FcmPushClient(token_store=DeviceTokenStore(backend="memory"))

    def tearDown(self) -> None:
        os.environ.pop("SAHAMBOT_API_KEY", None)
        os.environ.pop("GEMINI_API_KEY", None)
        os.environ.pop("GEMINI_MODEL", None)

    def test_root_omits_and_api_health_reports_gemini_configured_and_model(self) -> None:
        # Unconfigured by default: GET / omits internal config flags, /api/health retains them
        client_unconf = TestClient(
            create_app(
                service=self.service,
                fcm_client=self.fcm,
                gemini_client=GeminiRestClient(api_key=""),
                api_key="health-secret",
            )
        )
        root_unconf = client_unconf.get("/").json()
        self.assertNotIn("fcmConfigured", root_unconf)
        self.assertNotIn("geminiConfigured", root_unconf)
        self.assertNotIn("geminiModel", root_unconf)
        health_unconf = client_unconf.get("/api/health", headers={"X-API-Key": "health-secret"}).json()
        self.assertFalse(health_unconf["geminiConfigured"])
        self.assertEqual(health_unconf["geminiModel"], DEFAULT_GEMINI_MODEL)

        # Configured via env vars
        os.environ["GEMINI_API_KEY"] = "test-gemini-secret"
        os.environ["GEMINI_MODEL"] = "gemini-3.8-flash"
        client_conf = TestClient(
            create_app(service=self.service, fcm_client=self.fcm, api_key="health-secret")
        )
        root_conf = client_conf.get("/").json()
        self.assertNotIn("geminiConfigured", root_conf)
        self.assertNotIn("geminiModel", root_conf)
        health_conf = client_conf.get("/api/health", headers={"X-API-Key": "health-secret"}).json()
        self.assertTrue(health_conf["geminiConfigured"])
        self.assertEqual(health_conf["geminiModel"], "gemini-3.8-flash")

    def test_ai_endpoints_return_503_when_unconfigured_and_enforce_api_key(self) -> None:
        gemini = GeminiRestClient(api_key="")
        client = TestClient(create_app(service=self.service, fcm_client=self.fcm, gemini_client=gemini, api_key=""))

        r_gen = client.post(
            "/api/ai/generate",
            json={
                "systemPrompt": "Anda analis saham IDX.",
                "userPrompt": "Analisa BBCA.",
                "expectJson": True,
                "temperature": 0.25,
            },
        )
        self.assertEqual(r_gen.status_code, 503)
        self.assertEqual(r_gen.json()["detail"], UNCONFIGURED_GEMINI_MESSAGE)

        r_chat = client.post(
            "/api/ai/chat",
            json={
                "systemPrompt": "Anda asisten saham IDX.",
                "history": [],
                "message": "Bagaimana prospek BBCA?",
                "temperature": 0.35,
            },
        )
        self.assertEqual(r_chat.status_code, 503)
        self.assertEqual(r_chat.json()["detail"], UNCONFIGURED_GEMINI_MESSAGE)

        # X-API-Key protection takes precedence before 503
        os.environ["SAHAMBOT_API_KEY"] = "ai-proxy-secret"
        self.assertEqual(
            client.post(
                "/api/ai/generate",
                json={"systemPrompt": "sys", "userPrompt": "usr"},
            ).status_code,
            401,
        )
        self.assertEqual(
            client.post(
                "/api/ai/chat",
                json={"systemPrompt": "sys", "history": [], "message": "halo"},
            ).status_code,
            401,
        )
        self.assertEqual(
            client.post(
                "/api/ai/generate",
                json={"systemPrompt": "sys", "userPrompt": "usr"},
                headers={"X-API-Key": "ai-proxy-secret"},
            ).status_code,
            503,
        )

    def test_ai_generate_mocked_json_and_404_fallback(self) -> None:
        captured: list[tuple[str, str, dict[str, Any]]] = []
        sample_json = json.dumps({"verdict": "BUY", "confidence": 84, "summary": "Momentum kuat"})

        def primary_handler(request: httpx.Request) -> httpx.Response:
            body = json.loads(request.content.decode("utf-8"))
            captured.append((str(request.url), request.headers.get("x-goog-api-key", ""), body))
            return httpx.Response(
                200,
                json={
                    "candidates": [
                        {
                            "content": {
                                "role": "model",
                                "parts": [{"text": sample_json}],
                            },
                            "finishReason": "STOP",
                        }
                    ]
                },
            )

        mock_http = httpx.Client(transport=httpx.MockTransport(primary_handler))
        gemini = GeminiRestClient(
            api_key="AIza-mock-key-123",
            model="gemini-3.8-flash",
            http_client=mock_http,
        )
        client = TestClient(create_app(service=self.service, fcm_client=self.fcm, gemini_client=gemini, api_key=""))

        res = client.post(
            "/api/ai/generate",
            json={
                "systemPrompt": "Jawab dalam format JSON ketat.",
                "userPrompt": "Evaluasi saham TLKM.",
                "expectJson": True,
                "temperature": 0.2,
            },
        )
        self.assertEqual(res.status_code, 200)
        data = res.json()
        self.assertEqual(
            set(data.keys()),
            {"status", "text", "model", "geminiConfigured"},
        )
        self.assertEqual(data["status"], "ok")
        self.assertEqual(data["text"], sample_json)
        self.assertEqual(data["model"], "gemini-3.8-flash")
        self.assertTrue(data["geminiConfigured"])

        self.assertEqual(len(captured), 1)
        url, key_hdr, req_body = captured[0]
        self.assertEqual(
            url,
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent",
        )
        self.assertEqual(key_hdr, "AIza-mock-key-123")
        self.assertEqual(req_body["systemInstruction"]["parts"][0]["text"], "Jawab dalam format JSON ketat.")
        self.assertEqual(req_body["contents"][0]["role"], "user")
        self.assertEqual(req_body["contents"][0]["parts"][0]["text"], "Evaluasi saham TLKM.")
        self.assertEqual(req_body["generationConfig"]["responseMimeType"], "application/json")
        self.assertAlmostEqual(req_body["generationConfig"]["temperature"], 0.2)
        mock_http.close()

        # Verify 404 fallback to gemini-3.5-flash-lite
        fallback_urls: list[str] = []

        def fallback_handler(request: httpx.Request) -> httpx.Response:
            fallback_urls.append(str(request.url))
            if f"{DEFAULT_GEMINI_MODEL}:generateContent" in str(request.url):
                return httpx.Response(404, json={"error": {"code": 404, "message": "Model not found"}})
            return httpx.Response(
                200,
                json={"candidates": [{"content": {"parts": [{"text": '{"ok": true}'}]}}]},
            )

        fb_http = httpx.Client(transport=httpx.MockTransport(fallback_handler))
        gemini_fb = GeminiRestClient(api_key="AIza-mock-key-fb", http_client=fb_http)
        fb_client = TestClient(create_app(service=self.service, fcm_client=self.fcm, gemini_client=gemini_fb, api_key=""))

        fb_res = fb_client.post(
            "/api/ai/generate",
            json={"systemPrompt": "sys", "userPrompt": "usr", "expectJson": True},
        )
        self.assertEqual(fb_res.status_code, 200)
        self.assertEqual(fb_res.json()["model"], FALLBACK_GEMINI_MODEL)
        self.assertEqual(fb_res.json()["text"], '{"ok": true}')
        self.assertEqual(len(fallback_urls), 2)
        self.assertIn(f"{DEFAULT_GEMINI_MODEL}:generateContent", fallback_urls[0])
        self.assertIn(f"{FALLBACK_GEMINI_MODEL}:generateContent", fallback_urls[1])
        fb_http.close()

    def test_ai_chat_mocked_multi_turn(self) -> None:
        captured: list[tuple[str, str, dict[str, Any]]] = []

        def chat_handler(request: httpx.Request) -> httpx.Response:
            body = json.loads(request.content.decode("utf-8"))
            captured.append((str(request.url), request.headers.get("x-goog-api-key", ""), body))
            return httpx.Response(
                200,
                json={
                    "candidates": [
                        {
                            "content": {
                                "role": "model",
                                "parts": [
                                    {"text": "Support kuat BBCA berada di area 9.200 dengan R/R 1:2.3."}
                                ],
                            }
                        }
                    ]
                },
            )

        mock_http = httpx.Client(transport=httpx.MockTransport(chat_handler))
        gemini = GeminiRestClient(api_key="AIza-chat-key", http_client=mock_http)
        client = TestClient(create_app(service=self.service, fcm_client=self.fcm, gemini_client=gemini, api_key=""))

        res = client.post(
            "/api/ai/chat",
            json={
                "systemPrompt": "Anda mentor teknikal IDX untuk saham BBCA.",
                "history": [
                    {"role": "user", "text": "Tren BBCA saat ini bagaimana?"},
                    {"role": "model", "text": "Tren jangka menengah BBCA masih bullish di atas MA50."},
                ],
                "message": "Di mana area support terdekatnya?",
                "temperature": 0.35,
            },
        )
        self.assertEqual(res.status_code, 200)
        data = res.json()
        self.assertEqual(
            set(data.keys()),
            {"status", "reply", "model", "geminiConfigured"},
        )
        self.assertEqual(data["status"], "ok")
        self.assertIn("9.200", data["reply"])
        self.assertEqual(data["model"], DEFAULT_GEMINI_MODEL)
        self.assertTrue(data["geminiConfigured"])

        self.assertEqual(len(captured), 1)
        url, key_hdr, req_body = captured[0]
        self.assertIn(f"{DEFAULT_GEMINI_MODEL}:generateContent", url)
        self.assertEqual(key_hdr, "AIza-chat-key")
        self.assertEqual(req_body["systemInstruction"]["parts"][0]["text"], "Anda mentor teknikal IDX untuk saham BBCA.")
        self.assertNotIn("responseMimeType", req_body["generationConfig"])
        self.assertAlmostEqual(req_body["generationConfig"]["temperature"], 0.35)
        self.assertEqual(
            req_body["contents"],
            [
                {"role": "user", "parts": [{"text": "Tren BBCA saat ini bagaimana?"}]},
                {"role": "model", "parts": [{"text": "Tren jangka menengah BBCA masih bullish di atas MA50."}]},
                {"role": "user", "parts": [{"text": "Di mana area support terdekatnya?"}]},
            ],
        )
        mock_http.close()




class TestV13MuseAuditFixes(unittest.TestCase):
    def setUp(self) -> None:
        for k in (
            "SAHAMBOT_API_KEY",
            "ALLOW_UNAUTHENTICATED",
            "AI_RATE_LIMIT_PER_MIN",
            "AI_MAX_OUTPUT_TOKENS",
            "GEMINI_API_KEY",
            "GEMINI_MODEL",
        ):
            os.environ.pop(k, None)
        self.cache = TTLCache(default_ttl=300.0)
        self.yahoo = _StubYahooProvider(self.cache)
        self.service = IDXMarketDataService(
            cache=self.cache,
            goapi=GoApiProvider("", self.cache),
            sectors=SectorsProvider("", self.cache),
            eodhd=EodhdProvider("", self.cache),
            yahoo=self.yahoo,
            tracker=SignalTrackerStore(":memory:"),
        )
        self.fcm = FcmPushClient(token_store=DeviceTokenStore(backend="memory"))

    def tearDown(self) -> None:
        for k in (
            "SAHAMBOT_API_KEY",
            "ALLOW_UNAUTHENTICATED",
            "AI_RATE_LIMIT_PER_MIN",
            "AI_MAX_OUTPUT_TOKENS",
            "GEMINI_API_KEY",
            "GEMINI_MODEL",
            "NO_PROXY",
        ):
            os.environ.pop(k, None)

    def _make_clean_buy_bars(self) -> list[dict[str, Any]]:
        """Generate bars in an uptrend with last_c right near SMA20 (good pullback entry, RSI < 70)."""
        base = datetime(2025, 1, 1)
        bars: list[dict[str, Any]] = []
        price = 1000.0
        for i in range(180):
            dt = base + timedelta(days=i)
            # Gentle steady uptrend with small pullbacks so RSI stays ~55-65 and last_c ~= SMA20
            if i >= 170:
                delta = -2.0 if i % 2 == 0 else 1.5
            else:
                delta = 4.0 if i % 3 != 0 else -2.5
            o = round(price, 2)
            c = round(max(100.0, price + delta), 2)
            h = round(max(o, c) + 8.0, 2)
            l = round(max(50.0, min(o, c) - 6.0), 2)
            v = 15_000_000 if c >= o else 8_000_000
            bars.append(
                {
                    "timestamp": dt.strftime("%Y-%m-%d"),
                    "open": o,
                    "high": h,
                    "low": l,
                    "close": c,
                    "volume": v,
                }
            )
            price = c
        return bars

    def test_price_vs_zone_gate_and_net_rr_now(self) -> None:
        # Case A: Price spikes far above SMA20 (>2% above entry_ref AND >= TP1) -> net_rr_now == 0.0, vetoed to WAIT
        bars = self._make_clean_buy_bars()
        bars_spike = [dict(b) for b in bars]
        last = bars_spike[-1]
        # Spike +15% on the final bar -> well above entry_ref * 1.02 and >= TP1
        spike_c = round(last["close"] * 1.15, 2)
        bars_spike[-1] = {
            "timestamp": last["timestamp"],
            "open": last["close"],
            "high": spike_c + 10.0,
            "low": last["close"] - 5.0,
            "close": spike_c,
            "volume": 25_000_000,
        }
        detail_spike = self.service._analyze_stock("TLKM", bars_spike, fund={"roePct": 20.0, "per": 12.0, "dividendYieldPct": 4.0})
        self.assertEqual(detail_spike["levels"]["netRiskRewardRatio"], 0.0)
        self.assertTrue(detail_spike["powerScore"]["vetoCapped"])
        self.assertNotIn(detail_spike["cek"]["verdict"], {"BUY", "ACCUMULATE"})
        self.assertEqual(detail_spike["cek"]["verdict"], "WAIT")
        self.assertLessEqual(detail_spike["powerScore"]["pct"], 59)

        # Case B: Price slightly above entry_ref * 1.02 (e.g. +3.5%) but below TP1 -> vetoed to WAIT
        bars_chase = [dict(b) for b in bars]
        last2 = bars_chase[-1]
        chase_c = round(last2["close"] * 1.035, 2)
        bars_chase[-1] = {
            "timestamp": last2["timestamp"],
            "open": last2["close"],
            "high": chase_c + 5.0,
            "low": last2["close"] - 3.0,
            "close": chase_c,
            "volume": 18_000_000,
        }
        detail_chase = self.service._analyze_stock("TLKM", bars_chase, fund={"roePct": 20.0, "per": 12.0, "dividendYieldPct": 4.0})
        self.assertTrue(detail_chase["powerScore"]["vetoCapped"])
        self.assertNotIn(detail_chase["cek"]["verdict"], {"BUY", "ACCUMULATE"})
        self.assertTrue(
            any("zona beli" in r.lower() or "tp1" in r.lower() or "risk:reward" in r.lower() for r in detail_chase["powerScore"]["vetoReasons"])
        )

    def test_bearish_regime_and_rsi_overbought_veto(self) -> None:
        fund_strong = {"roePct": 22.0, "per": 11.0, "dividendYieldPct": 4.5}
        bars = self._make_clean_buy_bars()

        # Under BULLISH regime, clean pullback setup can achieve BUY/ACCUMULATE
        detail_bull = self.service._analyze_stock("TLKM", bars, fund=fund_strong, regime_status="BULLISH")
        self.assertIn(detail_bull["cek"]["verdict"], {"BUY", "ACCUMULATE"})

        # Under BEARISH or DEFENSIVE regime, same setup is vetoed and cannot emit BUY/ACCUMULATE
        for reg in ("BEARISH", "DEFENSIVE"):
            detail_def = self.service._analyze_stock("TLKM", bars, fund=fund_strong, regime_status=reg)
            self.assertTrue(detail_def["powerScore"]["vetoCapped"])
            self.assertNotIn(detail_def["cek"]["verdict"], {"BUY", "ACCUMULATE"})
            self.assertTrue(any(reg in r for r in detail_def["powerScore"]["vetoReasons"]))

        # RSI14 >= 70.0 veto prevents BUY even under BULLISH regime
        base = datetime(2025, 1, 1)
        overbought_bars: list[dict[str, Any]] = []
        p = 1000.0
        for i in range(180):
            dt = base + timedelta(days=i)
            # Relentless climb -> RSI14 well above 70
            p = round(p + 12.0, 2)
            overbought_bars.append(
                {
                    "timestamp": dt.strftime("%Y-%m-%d"),
                    "open": p - 4.0,
                    "high": p + 6.0,
                    "low": p - 6.0,
                    "close": p,
                    "volume": 20_000_000,
                }
            )
        detail_rsi = self.service._analyze_stock("TLKM", overbought_bars, fund=fund_strong, regime_status="BULLISH")
        self.assertGreaterEqual(detail_rsi["candles"][-1]["rsi14"], 70.0)
        self.assertTrue(detail_rsi["powerScore"]["vetoCapped"])
        self.assertNotIn(detail_rsi["cek"]["verdict"], {"BUY", "ACCUMULATE"})
        self.assertTrue(any("RSI14 overbought" in r for r in detail_rsi["powerScore"]["vetoReasons"]))

    def test_bei_asymmetric_arb_limit_7_pct(self) -> None:
        self.assertEqual(_idx_arb_limit_pct(150.0), 7.0)
        self.assertEqual(_idx_arb_limit_pct(2500.0), 7.0)
        self.assertEqual(_idx_arb_limit_pct(9500.0), 7.0)
        bars = self._make_clean_buy_bars()
        detail = self.service._analyze_stock("BBCA", bars)
        self.assertEqual(detail["levels"]["arbLimitPct"], 7.0)

    def test_signal_tracker_expired_and_filled_count(self) -> None:
        tracker = SignalTrackerStore(":memory:")
        # 1. Stale PENDING signal (>7 days old) -> should become EXPIRED on evaluate()
        stale_id = tracker.record(
            {
                "ticker": "TLKM",
                "verdict": "BUY",
                "powerScore": 80,
                "entryPrice": 3000.0,
                "stopLoss": 2850.0,
                "takeProfit1": 3300.0,
                "regime": "BULLISH",
            }
        )
        old_ts = (datetime.now() - timedelta(days=10)).isoformat(timespec="seconds")
        tracker._conn.execute("UPDATE signal_records SET created_at = ? WHERE id = ?", (old_ts, stale_id))
        tracker._conn.commit()

        # 2. Fresh PENDING signal that fills to OPEN (price <= entry*1.02, between SL and TP1)
        tracker.record(
            {
                "ticker": "BBCA",
                "verdict": "BUY",
                "powerScore": 82,
                "entryPrice": 9500.0,
                "stopLoss": 9000.0,
                "takeProfit1": 10500.0,
                "regime": "BULLISH",
            }
        )

        # 3. Fresh PENDING signal that hits TP1 -> TP1_HIT (truly filled/closed)
        tracker.record(
            {
                "ticker": "BRIS",
                "verdict": "BUY",
                "powerScore": 84,
                "entryPrice": 2500.0,
                "stopLoss": 2350.0,
                "takeProfit1": 2520.0,
                "regime": "BULLISH",
            }
        )

        # 4. Fresh PENDING signal that stays PENDING (price > entry * 1.02)
        tracker.record(
            {
                "ticker": "ASII",
                "verdict": "BUY",
                "powerScore": 78,
                "entryPrice": 5000.0,
                "stopLoss": 4700.0,
                "takeProfit1": 5600.0,
                "regime": "NEUTRAL",
            }
        )

        prices = {
            "TLKM": 3000.0,  # would fill if not expired, but >7d old -> EXPIRED
            "BBCA": 9550.0,  # <= 9500*1.02 -> OPEN
            "BRIS": 2530.0,  # <= 2500*1.02 (2550) AND >= 2520 -> TP1_HIT
            "ASII": 5300.0,  # > 5000*1.02 -> stays PENDING
        }
        updated = tracker.evaluate(lambda t: prices[t])
        self.assertEqual(updated, 3)

        rep = tracker.report()
        self.assertEqual(rep["totalRecords"], 4)
        self.assertEqual(rep["expiredUnfilled"], 1)
        self.assertEqual(rep["open"], 1)
        self.assertEqual(rep["pending"], 1)
        self.assertEqual(rep["tp1HitCount"], 1)
        self.assertEqual(rep["closedCount"], 1)
        # filledCount must count ONLY truly filled/closed trades, NOT OPEN or PENDING
        self.assertEqual(rep["filledCount"], 1)
        self.assertEqual(rep["byRegime"]["BULLISH"]["filled"], 1)

    def test_fail_closed_auth_and_allow_unauthenticated(self) -> None:
        # Default create_app() with empty SAHAMBOT_API_KEY and ALLOW_UNAUTHENTICATED unset -> fail-closed 503
        app_closed = create_app(service=self.service, fcm_client=self.fcm)
        client = TestClient(app_closed)
        self.assertEqual(client.get("/").status_code, 200)
        self.assertEqual(client.get("/health").status_code, 200)
        self.assertEqual(client.get("/api/health").status_code, 503)
        self.assertEqual(client.get("/api/regime").status_code, 503)

        # ALLOW_UNAUTHENTICATED=true explicitly opts into unauthenticated mode
        os.environ["ALLOW_UNAUTHENTICATED"] = "true"
        self.assertEqual(client.get("/api/health").status_code, 200)

        # Setting SAHAMBOT_API_KEY enforces X-API-Key (401 without, 200 with)
        os.environ["ALLOW_UNAUTHENTICATED"] = "false"
        os.environ["SAHAMBOT_API_KEY"] = "prod-key-v13"
        self.assertEqual(client.get("/api/health").status_code, 401)
        self.assertEqual(
            client.get("/api/health", headers={"X-API-Key": "prod-key-v13"}).status_code,
            200,
        )

    def test_devices_tokens_is_count_only(self) -> None:
        self.fcm.token_store.register("secret-fcm-token-abc")
        self.fcm.token_store.register("secret-fcm-token-xyz")
        client = TestClient(create_app(service=self.service, fcm_client=self.fcm, api_key=""))
        res = client.get("/api/devices/tokens")
        self.assertEqual(res.status_code, 200)
        body = res.json()
        self.assertEqual(body["status"], "ok")
        self.assertEqual(body["registeredDevices"], 2)
        self.assertNotIn("tokens", body)

    def test_ai_rate_limiter_and_max_output_tokens(self) -> None:
        captured_bodies: list[dict[str, Any]] = []

        def ok_handler(request: httpx.Request) -> httpx.Response:
            captured_bodies.append(json.loads(request.content.decode("utf-8")))
            return httpx.Response(
                200,
                json={"candidates": [{"content": {"parts": [{"text": '{"ok": true}'}]}}]},
            )

        mock_http = httpx.Client(transport=httpx.MockTransport(ok_handler))
        gemini = GeminiRestClient(api_key="AIza-rate-key", http_client=mock_http)
        os.environ["AI_RATE_LIMIT_PER_MIN"] = "2"
        os.environ["AI_MAX_OUTPUT_TOKENS"] = "1024"
        client = TestClient(
            create_app(service=self.service, fcm_client=self.fcm, gemini_client=gemini, api_key="")
        )

        # 1st call (/api/ai/generate) -> 200, maxOutputTokens == 1024
        r1 = client.post(
            "/api/ai/generate",
            json={"systemPrompt": "sys", "userPrompt": "usr", "expectJson": True},
        )
        self.assertEqual(r1.status_code, 200)
        self.assertEqual(captured_bodies[0]["generationConfig"]["maxOutputTokens"], 1024)

        # 2nd call (/api/ai/chat) -> 200, maxOutputTokens == 1024 (shares same sliding window)
        r2 = client.post(
            "/api/ai/chat",
            json={"systemPrompt": "sys", "history": [], "message": "halo"},
        )
        self.assertEqual(r2.status_code, 200)
        self.assertEqual(captured_bodies[1]["generationConfig"]["maxOutputTokens"], 1024)

        # 3rd call within 1 minute -> HTTP 429
        r3 = client.post(
            "/api/ai/generate",
            json={"systemPrompt": "sys", "userPrompt": "usr2"},
        )
        self.assertEqual(r3.status_code, 429)

        # Verify default maxOutputTokens == 2048 when env unset
        os.environ.pop("AI_MAX_OUTPUT_TOKENS", None)
        self.assertEqual(gemini._resolve_max_output_tokens(), DEFAULT_MAX_OUTPUT_TOKENS)
        self.assertEqual(DEFAULT_MAX_OUTPUT_TOKENS, 2048)
        mock_http.close()

    def test_http_clients_ignore_ipv6_no_proxy_env(self) -> None:
        os.environ["NO_PROXY"] = "localhost,127.0.0.1,::1,fe80::/10"
        cache = TTLCache(default_ttl=60.0)
        # None of these should raise httpx.InvalidURL even with IPv6 NO_PROXY entries
        yf = YahooFinanceProvider(cache=cache)
        go = GoApiProvider("k", cache=cache)
        sec = SectorsProvider("k", cache=cache)
        eo = EodhdProvider("k", cache=cache)
        self.assertFalse(yf._client._trust_env)
        self.assertFalse(go._client._trust_env)
        self.assertFalse(sec._client._trust_env)
        self.assertFalse(eo._client._trust_env)
        yf._client.close()
        go._client.close()
        sec._client.close()
        eo._client.close()



class TestV17BackendAuditHardening(unittest.TestCase):
    def setUp(self) -> None:
        for k in (
            "SAHAMBOT_API_KEY",
            "ALLOW_UNAUTHENTICATED",
            "AI_RATE_LIMIT_PER_MIN",
            "SCREENER_RATE_LIMIT_PER_MIN",
            "STOCKBIT_RATE_LIMIT_PER_MIN",
            "FALLBACK_GEMINI_MODEL",
            "GEMINI_API_KEY",
            "GEMINI_MODEL",
            "SCREENER_SCAN_LIMIT",
        ):
            os.environ.pop(k, None)
        self.cache = TTLCache(default_ttl=300.0)
        self.yahoo = _StubYahooProvider(self.cache)
        self.service = IDXMarketDataService(
            cache=self.cache,
            goapi=GoApiProvider("", self.cache),
            sectors=SectorsProvider("", self.cache),
            eodhd=EodhdProvider("", self.cache),
            yahoo=self.yahoo,
            tracker=SignalTrackerStore(":memory:"),
        )
        self.fcm = FcmPushClient(token_store=DeviceTokenStore(backend="memory"))

    def tearDown(self) -> None:
        for k in (
            "SAHAMBOT_API_KEY",
            "ALLOW_UNAUTHENTICATED",
            "AI_RATE_LIMIT_PER_MIN",
            "SCREENER_RATE_LIMIT_PER_MIN",
            "STOCKBIT_RATE_LIMIT_PER_MIN",
            "FALLBACK_GEMINI_MODEL",
            "GEMINI_API_KEY",
            "GEMINI_MODEL",
            "SCREENER_SCAN_LIMIT",
        ):
            os.environ.pop(k, None)

    def test_sqlite_busy_timeout_and_cache_cap_pruning(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            c = SQLiteTTLCache(db_path=os.path.join(tmpdir, "c.db"), default_ttl=10.0, max_entries=3)
            self.assertEqual(c._conn.execute("PRAGMA busy_timeout;").fetchone()[0], 5000)
            c.set("expired_k", {"v": 0}, ttl=0.03)
            time.sleep(0.05)
            c.set("k1", {"v": 1}, ttl=10.0)
            c.set("k2", {"v": 2}, ttl=20.0)
            c.set("k3", {"v": 3}, ttl=30.0)
            c.set("k4", {"v": 4}, ttl=40.0)
            # Expired key pruned and cap=3 enforced (soonest-to-expire k1 evicted)
            self.assertEqual(c.stats()["entries"], 3)
            self.assertEqual(c.stats()["maxEntries"], 3)
            self.assertIsNone(c.get("expired_k"))
            self.assertIsNone(c.get("k1"))
            self.assertEqual(c.get("k4"), {"v": 4})
            c.close()

            tracker = SignalTrackerStore(os.path.join(tmpdir, "t.db"))
            self.assertEqual(tracker._conn.execute("PRAGMA busy_timeout;").fetchone()[0], 5000)
            tracker._conn.close()

            dev_store = DeviceTokenStore(backend="sqlite", sqlite_path=os.path.join(tmpdir, "d.db"))
            self.assertEqual(dev_store._conn.execute("PRAGMA busy_timeout;").fetchone()[0], 5000)
            dev_store.close()

    def test_falling_knife_liquidity_veto_and_idx_tick_rounding(self) -> None:
        # 1) IDX BEI tick rounding across all 5 price tiers
        self.assertEqual(_round_idx_tick(153.4), 153.0)
        self.assertEqual(_round_idx_tick(341.3), 342.0)
        self.assertEqual(_round_idx_tick(1233.0), 1235.0)
        self.assertEqual(_round_idx_tick(3416.0), 3420.0)
        self.assertEqual(_round_idx_tick(9213.0), 9225.0)

        # 2) Falling Knife veto: close < sma50 < sma200
        base = datetime(2025, 1, 1)
        fk_bars: list[dict[str, Any]] = []
        p = 5000.0
        for i in range(240):
            dt = base + timedelta(days=i)
            p = max(500.0, round(p - 12.0, 2))
            fk_bars.append(
                {
                    "timestamp": dt.strftime("%Y-%m-%d"),
                    "open": p + 5.0,
                    "high": p + 15.0,
                    "low": p - 10.0,
                    "close": p,
                    "volume": 5_000_000,
                }
            )
        detail_fk = self.service._analyze_stock("TLKM", fk_bars, fund={"roePct": 20.0, "per": 10.0})
        self.assertTrue(detail_fk["powerScore"]["vetoCapped"])
        self.assertLessEqual(detail_fk["powerScore"]["pct"], 59)
        self.assertNotIn(detail_fk["cek"]["verdict"], {"BUY", "ACCUMULATE"})
        self.assertTrue(any("Falling Knife" in r for r in detail_fk["powerScore"]["vetoReasons"]))

        # Verify levels are snapped to valid IDX ticks
        lvl = detail_fk["levels"]
        for key in ("entryPullbackMa20", "sl1xAtr", "tp1", "tp2"):
            val = lvl[key]
            self.assertIsNotNone(val)
            self.assertEqual(val, _round_idx_tick(val))

        # 3) Liquidity veto: avg daily value < 500_000_000 IDR when volume > 0
        illiq_bars: list[dict[str, Any]] = []
        p2 = 1000.0
        for i in range(180):
            dt = base + timedelta(days=i)
            delta = -2.0 if (i >= 170 and i % 2 == 0) else (1.5 if i >= 170 else (4.0 if i % 3 != 0 else -2.5))
            o = round(p2, 2)
            c = round(max(100.0, p2 + delta), 2)
            illiq_bars.append(
                {
                    "timestamp": dt.strftime("%Y-%m-%d"),
                    "open": o,
                    "high": round(max(o, c) + 8.0, 2),
                    "low": round(max(50.0, min(o, c) - 6.0), 2),
                    "close": c,
                    "volume": 100_000,  # ~100M IDR/day < 500M IDR
                }
            )
            p2 = c
        detail_illiq = self.service._analyze_stock(
            "TLKM", illiq_bars, fund={"roePct": 22.0, "per": 10.0, "dividendYieldPct": 4.0}, regime_status="BULLISH"
        )
        self.assertTrue(detail_illiq["powerScore"]["vetoCapped"])
        self.assertNotIn(detail_illiq["cek"]["verdict"], {"BUY", "ACCUMULATE"})
        self.assertTrue(any("Likuiditas rendah" in r for r in detail_illiq["powerScore"]["vetoReasons"]))

    def test_screener_reweights_without_fund_and_uses_cached_fundamentals(self) -> None:
        bars = _generate_synthetic_bars(180, start_price=2000.0, drift=2.0)
        no_fund = self.service._analyze_stock("TLKM", bars, fund=None, regime_status="BULLISH")
        self.assertIsNone(no_fund["pillarScores"]["fundamental"])
        self.assertIsNone(no_fund["fundamental"]["scorePct"])
        self.assertNotEqual(no_fund["pillarScores"]["dominantSignal"], "Fundamental")

        # Warm fundamentals in cache -> get_screener should pick it up without calling fetch_fundamentals
        self.cache.set(
            "yf:fund:TLKM",
            {"provider": "yahoo_finance", "roePct": 22.0, "per": 11.0, "dividendYieldPct": 4.5},
            ttl=600.0,
        )
        self.assertIsNotNone(self.service.get_cached_fundamentals("TLKM"))
        self.yahoo.calls.clear()
        res = self.service.get_screener(syariah_only=True, signal="ALL", query="TLKM")
        self.assertEqual(len(res["items"]), 1)
        self.assertFalse(any(c.startswith("fund:") for c in self.yahoo.calls))

    def test_gemini_429_503_fallback_env_override_and_shared_pool(self) -> None:
        os.environ["FALLBACK_GEMINI_MODEL"] = "gemini-custom-lite"
        for status_code in (429, 503):
            with self.subTest(status_code=status_code):
                urls: list[str] = []

                def handler(request: httpx.Request) -> httpx.Response:
                    urls.append(str(request.url))
                    if DEFAULT_GEMINI_MODEL in str(request.url):
                        return httpx.Response(status_code, json={"error": {"message": f"HTTP {status_code}"}})
                    return httpx.Response(
                        200,
                        json={"candidates": [{"content": {"parts": [{"text": '{"fallback": true}'}]}}]},
                    )

                mock_http = httpx.Client(transport=httpx.MockTransport(handler))
                client_ai = GeminiRestClient(api_key="AIza-test", http_client=mock_http)
                out = client_ai.generate(system_prompt="sys", user_prompt="usr")
                self.assertEqual(out["model"], "gemini-custom-lite")
                self.assertEqual(out["text"], '{"fallback": true}')
                self.assertEqual(len(urls), 2)
                self.assertIn("gemini-custom-lite:generateContent", urls[1])
                mock_http.close()

        # Verify shared httpx.Client pool is instantiated once and reused
        pooled = GeminiRestClient(api_key="AIza-pool")
        self.assertIsNotNone(pooled._http_client)
        self.assertFalse(pooled._http_client._trust_env)
        first_client = pooled._http_client
        self.assertIs(pooled._http_client, first_client)
        pooled.close()

    def test_x_forwarded_for_rate_limiter_eviction_and_screener_limit(self) -> None:
        # 1) Stale bucket eviction on _SlidingWindowRateLimiter
        limiter = _SlidingWindowRateLimiter(window_seconds=0.05, evict_interval_checks=2)
        self.assertTrue(limiter.check("10.0.0.1", 5))
        self.assertIn("10.0.0.1", limiter._buckets)
        time.sleep(0.07)
        self.assertTrue(limiter.check("10.0.0.2", 5))
        self.assertNotIn("10.0.0.1", limiter._buckets)

        # 2) X-Forwarded-For first IP keying + /api/screener rate limit
        os.environ["SCREENER_RATE_LIMIT_PER_MIN"] = "2"
        os.environ["SCREENER_SCAN_LIMIT"] = "2"
        client = TestClient(_with_peer_host(create_app(service=self.service, fcm_client=self.fcm, api_key=""), "127.0.0.1"))

        h_ip1 = {"X-Forwarded-For": "203.0.113.10, 10.0.0.1"}
        h_ip2 = {"X-Forwarded-For": "198.51.100.22, 10.0.0.1"}
        self.assertEqual(client.get("/api/screener", params={"q": "TLKM"}, headers=h_ip1).status_code, 200)
        self.assertEqual(client.get("/api/screener", params={"q": "TLKM"}, headers=h_ip1).status_code, 200)
        self.assertEqual(client.get("/api/screener", params={"q": "TLKM"}, headers=h_ip1).status_code, 429)
        # Distinct first IP in X-Forwarded-For still allowed
        self.assertEqual(client.get("/api/screener", params={"q": "TLKM"}, headers=h_ip2).status_code, 200)

    def test_pydantic_request_bounds_max_length_and_temperature(self) -> None:
        gemini = GeminiRestClient(api_key="AIza-bounds")
        client = TestClient(create_app(service=self.service, fcm_client=self.fcm, gemini_client=gemini, api_key=""))

        # AiGenerateRequest: userPrompt > 40000 and temperature out of [0, 2]
        r_long_prompt = client.post(
            "/api/ai/generate",
            json={"systemPrompt": "sys", "userPrompt": "x" * 40001, "temperature": 0.25},
        )
        self.assertEqual(r_long_prompt.status_code, 422)

        r_bad_temp = client.post(
            "/api/ai/generate",
            json={"systemPrompt": "sys", "userPrompt": "hi", "temperature": 2.5},
        )
        self.assertEqual(r_bad_temp.status_code, 422)

        # AiChatRequest: message > 20000 and history > 50 turns
        r_long_msg = client.post(
            "/api/ai/chat",
            json={"systemPrompt": "sys", "history": [], "message": "m" * 20001},
        )
        self.assertEqual(r_long_msg.status_code, 422)

        r_long_hist = client.post(
            "/api/ai/chat",
            json={
                "systemPrompt": "sys",
                "history": [{"role": "user", "text": "hi"} for _ in range(51)],
                "message": "hello",
            },
        )
        self.assertEqual(r_long_hist.status_code, 422)

        # DeviceRegisterRequest: token > 512 and platform > 32
        r_long_tok = client.post(
            "/api/devices/register",
            json={"token": "t" * 513, "platform": "android"},
        )
        self.assertEqual(r_long_tok.status_code, 422)
        r_long_plat = client.post(
            "/api/devices/register",
            json={"token": "tok-ok", "platform": "p" * 33},
        )
        self.assertEqual(r_long_plat.status_code, 422)
        gemini.close()


class TestV18AuditHardening(unittest.TestCase):
    def setUp(self) -> None:
        for k in (
            "SAHAMBOT_API_KEY",
            "ALLOW_UNAUTHENTICATED",
            "API_RATE_LIMIT_PER_MIN",
            "SCREENER_RATE_LIMIT_PER_MIN",
            "TRUSTED_PROXY_IPS",
            "CORS_ALLOW_ORIGINS",
        ):
            os.environ.pop(k, None)
        self.cache = TTLCache(default_ttl=300.0)
        self.yahoo = _StubYahooProvider(self.cache)
        self.service = IDXMarketDataService(
            cache=self.cache,
            goapi=GoApiProvider("", self.cache),
            sectors=SectorsProvider("", self.cache),
            eodhd=EodhdProvider("", self.cache),
            yahoo=self.yahoo,
            tracker=SignalTrackerStore(":memory:"),
        )
        self.fcm = FcmPushClient(token_store=DeviceTokenStore(backend="memory"))

    def tearDown(self) -> None:
        for k in (
            "SAHAMBOT_API_KEY",
            "ALLOW_UNAUTHENTICATED",
            "API_RATE_LIMIT_PER_MIN",
            "SCREENER_RATE_LIMIT_PER_MIN",
            "TRUSTED_PROXY_IPS",
            "CORS_ALLOW_ORIGINS",
        ):
            os.environ.pop(k, None)

    def test_b2_untrusted_xff_spoofing_rejected_and_trusted_proxy_honored(self) -> None:
        os.environ["API_RATE_LIMIT_PER_MIN"] = "2"
        app = create_app(service=self.service, fcm_client=self.fcm, api_key="")

        # 1) Direct untrusted public caller tries to spoof distinct X-Forwarded-For values -> ignored!
        untrusted = TestClient(_with_peer_host(app, "203.0.113.99"))
        self.assertEqual(
            untrusted.get("/api/regime", headers={"X-Forwarded-For": "1.1.1.1"}).status_code,
            200,
        )
        self.assertEqual(
            untrusted.get("/api/regime", headers={"X-Forwarded-For": "2.2.2.2"}).status_code,
            200,
        )
        # 3rd request from same untrusted peer hits 429 despite spoofed XFF
        self.assertEqual(
            untrusted.get("/api/regime", headers={"X-Forwarded-For": "3.3.3.3"}).status_code,
            429,
        )

        # 2) Trusted private proxy (10.x) -> X-Forwarded-For IS honored
        trusted = TestClient(_with_peer_host(app, "10.0.0.5"))
        self.assertEqual(
            trusted.get("/api/regime", headers={"X-Forwarded-For": "198.51.100.10"}).status_code,
            200,
        )
        self.assertEqual(
            trusted.get("/api/regime", headers={"X-Forwarded-For": "198.51.100.10"}).status_code,
            200,
        )
        self.assertEqual(
            trusted.get("/api/regime", headers={"X-Forwarded-For": "198.51.100.10"}).status_code,
            429,
        )
        self.assertEqual(
            trusted.get("/api/regime", headers={"X-Forwarded-For": "198.51.100.11"}).status_code,
            200,
        )

        # 3) TRUSTED_PROXY_IPS=none ignores XFF even from 127.0.0.1
        os.environ["TRUSTED_PROXY_IPS"] = "none"
        app_none = create_app(service=self.service, fcm_client=self.fcm, api_key="")
        loopback = TestClient(_with_peer_host(app_none, "127.0.0.1"))
        self.assertEqual(
            loopback.get("/api/regime", headers={"X-Forwarded-For": "198.51.100.1"}).status_code,
            200,
        )
        self.assertEqual(
            loopback.get("/api/regime", headers={"X-Forwarded-For": "198.51.100.2"}).status_code,
            200,
        )
        self.assertEqual(
            loopback.get("/api/regime", headers={"X-Forwarded-For": "198.51.100.3"}).status_code,
            429,
        )

    def test_b2_global_api_rate_limit_across_endpoints(self) -> None:
        os.environ["API_RATE_LIMIT_PER_MIN"] = "3"
        client = TestClient(_with_peer_host(create_app(service=self.service, fcm_client=self.fcm, api_key=""), "127.0.0.1"))
        hdr = {"X-Forwarded-For": "198.51.100.55"}
        self.assertEqual(client.get("/api/regime", headers=hdr).status_code, 200)
        self.assertEqual(client.get("/api/stocks/BBCA/detail", headers=hdr).status_code, 200)
        self.assertEqual(client.get("/api/tracker/report", headers=hdr).status_code, 200)
        # 4th call across /api/* general endpoints (e.g. devices / cron) hits 429
        self.assertEqual(client.get("/api/devices/tokens", headers=hdr).status_code, 429)
        self.assertEqual(client.post("/api/cron/test-push", headers=hdr).status_code, 429)
        # Health endpoints remain accessible
        self.assertEqual(client.get("/health", headers=hdr).status_code, 200)

    def test_b3_safe_cors_default_empty_and_explicit_allowlist(self) -> None:
        # Default CORS_ALLOW_ORIGINS unset -> empty list [], blocks untrusted web origins
        os.environ.pop("CORS_ALLOW_ORIGINS", None)
        client_default = TestClient(create_app(service=self.service, fcm_client=self.fcm, api_key=""))
        r_blocked = client_default.get("/health", headers={"Origin": "https://evil.example.com"})
        self.assertEqual(r_blocked.status_code, 200)
        self.assertNotIn("access-control-allow-origin", r_blocked.headers)

        # Explicit allowlist permits only listed origin
        os.environ["CORS_ALLOW_ORIGINS"] = "https://trusted.example.com"
        client_allow = TestClient(create_app(service=self.service, fcm_client=self.fcm, api_key=""))
        r_ok = client_allow.get("/health", headers={"Origin": "https://trusted.example.com"})
        self.assertEqual(r_ok.status_code, 200)
        self.assertEqual(r_ok.headers.get("access-control-allow-origin"), "https://trusted.example.com")
        r_evil = client_allow.get("/health", headers={"Origin": "https://evil.example.com"})
        self.assertNotIn("access-control-allow-origin", r_evil.headers)

    def test_b5_discriminative_fundamental_score_20_to_100_and_none_when_missing(self) -> None:
        from main import StockDetailResponse

        bars = _generate_synthetic_bars(180, start_price=2500.0, drift=2.0)

        # 1) Missing fundamentals -> pillarScores.fundamental is None & scorePct is None (validates Pydantic DTO)
        detail_none = self.service._analyze_stock("TLKM", bars, fund=None, regime_status="BULLISH")
        self.assertIsNone(detail_none["pillarScores"]["fundamental"])
        self.assertIsNone(detail_none["fundamental"]["scorePct"])
        detail_none.pop("_rsIhsg20d", None)
        validated = StockDetailResponse(**detail_none)
        self.assertIsNone(validated.pillarScores.fundamental)

        # 2) Weak/distressed fundamentals -> penalized down to floor 20
        weak_fund = {
            "provider": "yahoo_finance",
            "roePct": -12.0,
            "per": -8.0,
            "pbv": 7.5,
            "derRatio": 3.2,
            "dividendYieldPct": 0.0,
        }
        detail_weak = self.service._analyze_stock("TLKM", bars, fund=weak_fund, regime_status="BULLISH")
        self.assertEqual(detail_weak["pillarScores"]["fundamental"], 20)
        self.assertEqual(detail_weak["fundamental"]["scorePct"], 20)

        # 3) Mediocre/neutral fundamentals -> mid-range (~50)
        mid_fund = {
            "provider": "yahoo_finance",
            "roePct": 9.0,
            "per": 22.0,
            "pbv": 3.0,
            "derRatio": 1.2,
            "dividendYieldPct": 1.5,
        }
        detail_mid = self.service._analyze_stock("TLKM", bars, fund=mid_fund, regime_status="BULLISH")
        self.assertEqual(detail_mid["pillarScores"]["fundamental"], 50)

        # 4) Strong fundamentals -> rewarded up to 100
        strong_fund = {
            "provider": "yahoo_finance",
            "roePct": 24.0,
            "per": 11.0,
            "pbv": 1.2,
            "derRatio": 0.4,
            "dividendYieldPct": 5.5,
        }
        detail_strong = self.service._analyze_stock("TLKM", bars, fund=strong_fund, regime_status="BULLISH")
        self.assertEqual(detail_strong["pillarScores"]["fundamental"], 100)
        self.assertLess(detail_weak["pillarScores"]["fundamental"], detail_mid["pillarScores"]["fundamental"])
        self.assertLess(detail_mid["pillarScores"]["fundamental"], detail_strong["pillarScores"]["fundamental"])

    def test_xff_rightmost_untrusted_ip_anti_spoofing(self) -> None:
        os.environ["API_RATE_LIMIT_PER_MIN"] = "2"
        os.environ["TRUSTED_PROXY_IPS"] = "10.,127.0.0.1"
        app = create_app(service=self.service, fcm_client=self.fcm, api_key="")
        # Request arrives via trusted proxy 10.0.0.5; attacker prepends rotating spoofed leftmost IPs
        # while the real client IP (203.0.113.77) is appended by the edge proxy before internal hop 10.0.0.2
        via_proxy = TestClient(_with_peer_host(app, "10.0.0.5"))
        self.assertEqual(
            via_proxy.get("/api/regime", headers={"X-Forwarded-For": "1.1.1.1, 203.0.113.77, 10.0.0.2"}).status_code,
            200,
        )
        self.assertEqual(
            via_proxy.get("/api/regime", headers={"X-Forwarded-For": "2.2.2.2, 203.0.113.77, 10.0.0.2"}).status_code,
            200,
        )
        # 3rd request MUST hit 429 for 203.0.113.77 despite spoofed leftmost 3.3.3.3
        self.assertEqual(
            via_proxy.get("/api/regime", headers={"X-Forwarded-For": "3.3.3.3, 203.0.113.77, 10.0.0.2"}).status_code,
            429,
        )
        # Different real client IP (198.51.100.88) still has its own fresh bucket
        self.assertEqual(
            via_proxy.get("/api/regime", headers={"X-Forwarded-For": "3.3.3.3, 198.51.100.88, 10.0.0.2"}).status_code,
            200,
        )

    def test_fcm_404_wrong_project_preserves_tokens_while_canonical_unregistered_deletes(self) -> None:
        from fcm import _is_unregistered_response

        wrong_project_body = json.dumps({
            "error": {
                "code": 404,
                "message": "Project 'wrong-proj' was not found or FCM API is disabled.",
                "status": "NOT_FOUND",
            }
        })
        canonical_unreg_body = json.dumps({
            "error": {
                "code": 404,
                "message": "Requested entity was not found.",
                "status": "NOT_FOUND",
            }
        })

        self.assertFalse(_is_unregistered_response(404, wrong_project_body))
        self.assertTrue(_is_unregistered_response(404, canonical_unreg_body))

        # End-to-end token store verification via FcmPushClient.send_to_all()
        sa_json = json.dumps({
            "type": "service_account",
            "project_id": "sahambot-test-proj",
            "private_key_id": "k1",
            "private_key": "-----BEGIN PRIVATE KEY-----\nFAKE\n-----END PRIVATE KEY-----\n",
            "client_email": "fcm@sahambot-test-proj.iam.gserviceaccount.com",
        })

        def handler(request: httpx.Request) -> httpx.Response:
            payload = json.loads(request.content.decode("utf-8"))
            tok = payload["message"]["token"]
            if tok == "tok-wrong-proj":
                return httpx.Response(404, text=wrong_project_body)
            return httpx.Response(404, text=canonical_unreg_body)

        store = DeviceTokenStore(backend="memory")
        store.register("tok-wrong-proj", platform="android")
        store.register("tok-dead", platform="android")
        fcm_client = FcmPushClient(
            token_store=store,
            service_account_json=sa_json,
            http_client=httpx.Client(transport=httpx.MockTransport(handler)),
            access_token_provider=lambda info: "mock-access-token",
        )
        summary = fcm_client.send_to_all("Test", "Body")
        self.assertEqual(summary["removedInvalid"], 1)
        # Wrong-project 404 token MUST be preserved; canonical NOT_FOUND token MUST be removed
        self.assertEqual(store.list_tokens(), ["tok-wrong-proj"])

    def test_gemini_chat_normalizes_consecutive_same_role_and_leading_model_turns(self) -> None:
        captured_payloads: list[dict[str, Any]] = []

        def handler(request: httpx.Request) -> httpx.Response:
            captured_payloads.append(json.loads(request.content.decode("utf-8")))
            return httpx.Response(
                200,
                json={
                    "candidates": [
                        {"content": {"parts": [{"text": "Ringkasan siap."}]}}
                    ]
                },
            )

        gemini = GeminiRestClient(
            api_key="test-gemini-key",
            http_client=httpx.Client(transport=httpx.MockTransport(handler)),
        )
        try:
            res = gemini.chat(
                system_prompt="Anda analis BEI.",
                history=[
                    {"role": "model", "text": "Leading model greeting to drop"},
                    {"role": "user", "text": "Pertanyaan 1"},
                    {"role": "user", "text": "Pertanyaan 2"},
                    {"role": "assistant", "text": "Jawaban A"},
                    {"role": "model", "text": "Jawaban B"},
                    {"role": "user", "text": "Pertanyaan 3"},
                ],
                message="Pertanyaan 4",
            )
            self.assertEqual(res["reply"], "Ringkasan siap.")
            self.assertEqual(len(captured_payloads), 1)
            contents = captured_payloads[0]["contents"]
            # Must start with 'user' and strictly alternate user -> model -> user
            roles = [c["role"] for c in contents]
            self.assertEqual(roles, ["user", "model", "user"])
            self.assertIn("Pertanyaan 1", contents[0]["parts"][0]["text"])
            self.assertIn("Pertanyaan 2", contents[0]["parts"][0]["text"])
            self.assertIn("Jawaban A", contents[1]["parts"][0]["text"])
            self.assertIn("Jawaban B", contents[1]["parts"][0]["text"])
            self.assertIn("Pertanyaan 3", contents[2]["parts"][0]["text"])
            self.assertIn("Pertanyaan 4", contents[2]["parts"][0]["text"])
        finally:
            gemini.close()



from stockbit_provider import StockbitProvider


def _build_mock_service() -> IDXMarketDataService:
    cache = TTLCache(default_ttl=300.0)
    return IDXMarketDataService(
        cache=cache,
        goapi=GoApiProvider("", cache),
        sectors=SectorsProvider("", cache),
        eodhd=EodhdProvider("", cache),
        yahoo=_StubYahooProvider(cache),
    )


class TestV21BackendHardening(unittest.TestCase):
    """Regression tests for SahamBot Pro v21.0 backend hardening (P0-1, P0-2, P1-Backend)."""

    def setUp(self) -> None:
        self._orig_env = {
            k: os.environ.get(k)
            for k in (
                "SAHAMBOT_API_KEY",
                "SAHAMBOT_ADMIN_API_KEY",
                "ALLOW_UNAUTHENTICATED",
                "LIVE_SCAN_LIMIT",
                "LIVE_SCAN_ENABLED",
                "PREWARM_ENABLED",
            )
        }
        for k in self._orig_env:
            os.environ.pop(k, None)
        self.service = _build_mock_service()
        self.app = create_app(
            service=self.service,
            fcm_client=FcmPushClient(token_store=DeviceTokenStore(backend="memory")),
            gemini_client=GeminiRestClient(api_key=""),
            stockbit_provider=StockbitProvider(cache=TTLCache(default_ttl=300.0), min_interval_sec=0.0),
        )
        self.client = TestClient(self.app)

    def tearDown(self) -> None:
        for k, v in self._orig_env.items():
            if v is None:
                os.environ.pop(k, None)
            else:
                os.environ[k] = v

    def test_admin_endpoints_require_admin_key_and_reject_regular_api_key_with_403(self) -> None:
        from unittest.mock import patch

        os.environ["SAHAMBOT_API_KEY"] = "regular-user-key"
        os.environ["SAHAMBOT_ADMIN_API_KEY"] = "super-secret-admin-key"

        endpoints = [
            ("POST", "/admin/refresh-data", {"tickers": ["BBCA"], "period": "1y"}),
            ("POST", "/admin/backfill", {"tickers": ["BBCA"], "months": 3, "stepBars": 5}),
            ("POST", "/admin/backfill-outcomes", None),
            ("POST", "/admin/paper-fills", None),
            ("POST", "/admin/live-scan", {"tickers": ["BBCA"], "period": "3y"}),
            ("GET", "/admin/live-scan-status", None),
        ]

        for method, path, payload in endpoints:
            # Missing headers -> 401
            r_missing = self.client.request(method, path, json=payload)
            self.assertEqual(r_missing.status_code, 401, f"{method} {path} should 401 without key")

            # Regular X-API-Key -> 403 Forbidden
            r_regular = self.client.request(
                method, path, json=payload, headers={"X-API-Key": "regular-user-key"}
            )
            self.assertEqual(
                r_regular.status_code,
                403,
                f"{method} {path} should 403 with regular API key when SAHAMBOT_ADMIN_API_KEY is set",
            )

        # Valid X-Admin-Key -> succeeds on all 6 endpoints
        with (
            patch("alpha.market_data.refresh_universe", return_value={"ok": 1}),
            patch("alpha.backfiller.replay_history", return_value={"inserted": 0}),
            patch("alpha.backfiller.backfill_outcomes", return_value={"updated": 0}),
            patch("alpha.paper_fill_job.process_pending_paper_fills", return_value={"filled": 0}),
            patch("alpha.daily_live_scan.run_daily_live_scan", return_value={"status": "OK", "scanned": 1}),
            patch("alpha.daily_live_scan.get_live_scan_status", return_value={"status": "OK"}),
        ):
            hdr = {"X-Admin-Key": "super-secret-admin-key"}
            self.assertEqual(
                self.client.post("/admin/refresh-data", json={"tickers": ["BBCA"], "period": "1y"}, headers=hdr).status_code,
                200,
            )
            self.assertEqual(
                self.client.post("/admin/backfill", json={"tickers": ["BBCA"], "months": 3, "stepBars": 5}, headers=hdr).status_code,
                200,
            )
            self.assertEqual(self.client.post("/admin/backfill-outcomes", headers=hdr).status_code, 200)
            self.assertEqual(self.client.post("/admin/paper-fills", headers=hdr).status_code, 200)
            self.assertEqual(
                self.client.post("/admin/live-scan", json={"tickers": ["BBCA"]}, headers=hdr).status_code,
                202,
            )
            self.assertEqual(self.client.get("/admin/live-scan-status", headers=hdr).status_code, 200)

    def test_admin_endpoints_return_409_on_concurrent_job(self) -> None:
        os.environ["SAHAMBOT_ADMIN_API_KEY"] = "admin-lock-key"
        hdr = {"X-Admin-Key": "admin-lock-key"}

        cases = [
            ("refresh-data", "/admin/refresh-data", {"tickers": ["BBCA"], "period": "1y"}),
            ("backfill", "/admin/backfill", {"tickers": ["BBCA"], "months": 3, "stepBars": 5}),
            ("backfill-outcomes", "/admin/backfill-outcomes", None),
            ("paper-fills", "/admin/paper-fills", None),
            ("live-scan", "/admin/live-scan", {"tickers": ["BBCA"]}),
        ]
        for lock_name, path, payload in cases:
            lock = self.app.state.admin_job_locks[lock_name]
            self.assertTrue(lock.acquire(blocking=False))
            try:
                res = self.client.post(path, json=payload, headers=hdr)
                self.assertEqual(res.status_code, 409, f"{path} should return 409 when {lock_name} lock is held")
            finally:
                lock.release()

    def test_admin_validation_period_tickers_and_safe_int_env(self) -> None:
        from unittest.mock import patch

        os.environ["SAHAMBOT_ADMIN_API_KEY"] = "admin-val-key"
        hdr = {"X-Admin-Key": "admin-val-key"}

        # Invalid period -> 422
        r_bad_period = self.client.post(
            "/admin/refresh-data",
            json={"tickers": ["BBCA"], "period": "99y"},
            headers=hdr,
        )
        self.assertEqual(r_bad_period.status_code, 422)

        # Invalid ticker format -> 422
        r_bad_ticker = self.client.post(
            "/admin/backfill",
            json={"tickers": ["BAD!TICKER"], "months": 3, "stepBars": 5},
            headers=hdr,
        )
        self.assertEqual(r_bad_ticker.status_code, 422)

        # Excessive ticker count (> 200) -> 422
        too_many = [f"T{i:03d}" for i in range(205)]
        r_too_many = self.client.post(
            "/admin/live-scan",
            json={"tickers": too_many},
            headers=hdr,
        )
        self.assertEqual(r_too_many.status_code, 422)

        # Invalid LIVE_SCAN_LIMIT env falls back safely via _safe_int_env
        os.environ["LIVE_SCAN_LIMIT"] = "not-an-integer"
        with patch("alpha.daily_live_scan.run_daily_live_scan", return_value={"status": "OK"}):
            r_scan = self.client.post("/admin/live-scan", json={}, headers=hdr)
            self.assertEqual(r_scan.status_code, 202)
            self.assertEqual(r_scan.json()["n_tickers"], 120)

    def test_admin_live_scan_async_202_and_sync_ndjson_streaming(self) -> None:
        from unittest.mock import patch

        os.environ["SAHAMBOT_ADMIN_API_KEY"] = "admin-stream-key"
        hdr = {"X-Admin-Key": "admin-stream-key"}

        def _fake_scan(tickers, svc, stockbit_provider=None, progress_callback=None):
            if progress_callback is not None:
                progress_callback({"event": "progress", "processed": len(tickers), "total": len(tickers), "scanned": len(tickers)})
            return {"status": "OK", "scanned": len(tickers), "inserted": len(tickers)}

        with patch("alpha.daily_live_scan.run_daily_live_scan", side_effect=_fake_scan):
            # 1) Default async returns 202 Accepted + job_id
            r_async = self.client.post("/admin/live-scan", json={"tickers": ["BBCA", "TLKM"]}, headers=hdr)
            self.assertEqual(r_async.status_code, 202)
            body = r_async.json()
            self.assertEqual(body["status"], "live_scan_started")
            self.assertTrue(body["job_id"].startswith("live-scan-"))
            self.assertEqual(body["n_tickers"], 2)
            self.assertEqual(body["status_url"], "/admin/live-scan-status")
            self.assertFalse(self.app.state.admin_job_locks["live-scan"].locked())

            # 2) sync=true streams NDJSON progress + completed event and releases lock
            r_sync = self.client.post(
                "/admin/live-scan?sync=true",
                json={"tickers": ["BBCA", "TLKM"]},
                headers=hdr,
            )
            self.assertEqual(r_sync.status_code, 200)
            self.assertIn("application/x-ndjson", r_sync.headers.get("content-type", ""))
            lines = [json.loads(ln) for ln in r_sync.text.strip().splitlines() if ln.strip()]
            events = [item["event"] for item in lines]
            self.assertIn("accepted", events)
            self.assertIn("progress", events)
            self.assertEqual(events[-1], "completed")
            self.assertEqual(lines[-1]["status"], "live_scan_completed")
            self.assertEqual(lines[-1]["result"]["scanned"], 2)
            self.assertFalse(self.app.state.admin_job_locks["live-scan"].locked())

    def test_fastapi_lifespan_closes_clients_and_sets_stop_event(self) -> None:
        closed_names: list[str] = []

        class _Closable:
            def __init__(self, name: str) -> None:
                self.name = name

            def close(self) -> None:
                closed_names.append(self.name)

        class _SpyFcm(FcmPushClient):
            def close(self) -> None:
                closed_names.append("fcm")
                super().close()

        class _SpyGemini(GeminiRestClient):
            def close(self) -> None:
                closed_names.append("gemini")
                super().close()

        class _SpyStockbit(StockbitProvider):
            def close(self) -> None:
                closed_names.append("stockbit")
                super().close()

        svc = _build_mock_service()
        svc.cache = _Closable("cache")
        app = create_app(
            service=svc,
            fcm_client=_SpyFcm(token_store=DeviceTokenStore(backend="memory")),
            gemini_client=_SpyGemini(api_key=""),
            stockbit_provider=_SpyStockbit(cache=TTLCache(default_ttl=300.0), min_interval_sec=0.0),
            api_key="",
        )
        with TestClient(app) as client:
            self.assertFalse(app.state.stop_event.is_set())
            self.assertEqual(client.get("/health").status_code, 200)

        self.assertTrue(app.state.stop_event.is_set())
        for expected in ("cache", "fcm", "gemini", "stockbit"):
            self.assertIn(expected, closed_names)

    def test_device_token_store_caps_max_devices_with_lru_eviction(self) -> None:
        # Default cap is 500
        default_store = DeviceTokenStore(backend="memory")
        self.assertEqual(default_store.max_devices, 500)

        # Memory mode LRU eviction
        mem_store = DeviceTokenStore(backend="memory", max_devices=5)
        for i in range(8):
            mem_store.register(f"tok-{i}")
        self.assertEqual(mem_store.count(), 5)
        self.assertEqual(set(mem_store.list_tokens()), {f"tok-{i}" for i in range(3, 8)})

        # SQLite mode LRU eviction
        sql_store = DeviceTokenStore(backend="sqlite", sqlite_path=":memory:", max_devices=5)
        try:
            for i in range(8):
                sql_store.register(f"sql-tok-{i}")
            self.assertEqual(sql_store.count(), 5)
            self.assertEqual(set(sql_store.list_tokens()), {f"sql-tok-{i}" for i in range(3, 8)})
        finally:
            sql_store.close()



    def test_v22_2_admin_live_scan_lock_owned_by_worker_and_bounded_queue(self) -> None:
        """[P1 #2] Lock released only when _sync_worker finishes; bounded queue drops on full; setup error releases lock."""
        import threading as _th
        from unittest.mock import patch

        os.environ["SAHAMBOT_ADMIN_API_KEY"] = "adm-v22-2"
        app = create_app(api_key="reg-v22-2")
        client = TestClient(app, raise_server_exceptions=False)
        hdrs = {"X-Admin-Key": "adm-v22-2"}

        # 1. Backfill releases lock if SahamBotEngine(svc) raises
        with patch("alpha.engine_adapter.SahamBotEngine", side_effect=RuntimeError("boom-engine")):
            r_err = client.post("/admin/backfill", headers=hdrs, json={"tickers": ["BBCA"]})
            self.assertEqual(r_err.status_code, 500)
        # Lock must NOT stay stuck (subsequent call succeeds or does not 409)
        with patch("alpha.backfiller.replay_history", return_value=None):
            r_ok = client.post("/admin/backfill", headers=hdrs, json={"tickers": ["BBCA"]})
            self.assertEqual(r_ok.status_code, 200)

        # 2. Live-scan sync with >300 progress events never blocks (bounded queue=256 drop-on-full)
        worker_release = _th.Event()
        worker_started = _th.Event()

        def fake_live_scan(tickers, svc, stockbit_provider=None, progress_callback=None):
            worker_started.set()
            if progress_callback:
                for i in range(320):
                    progress_callback({"event": "progress", "idx": i})
            worker_release.wait(timeout=3.0)
            return {"scanned": len(tickers)}

        with patch("alpha.daily_live_scan.run_daily_live_scan", side_effect=fake_live_scan):
            worker_release.set()
            r_sync = client.post(
                "/admin/live-scan?sync=true",
                headers=hdrs,
                json={"tickers": ["BBCA"]},
            )
            self.assertEqual(r_sync.status_code, 200)
            lines = [json.loads(line) for line in r_sync.text.strip().splitlines() if line.strip()]
            self.assertEqual(lines[0]["event"], "accepted")
            self.assertEqual(lines[-1]["event"], "completed")
            # Lock released after worker completes -> next call must not 409
            r_next = client.post(
                "/admin/live-scan?sync=true",
                headers=hdrs,
                json={"tickers": ["BBCA"]},
            )
            self.assertEqual(r_next.status_code, 200)

    def test_v22_2_tracker_concurrent_dedup_index_and_bounds(self) -> None:
        """[P1 #3 & P1 #6] Outer lock prevents concurrent duplicate inserts, creates index, and enforces payload bounds."""
        import concurrent.futures
        import tempfile

        with tempfile.TemporaryDirectory() as tmpdir:
            os.environ["CACHE_BACKEND"] = "sqlite"
            os.environ["TRACKER_SQLITE_PATH"] = os.path.join(tmpdir, "tracker_v22_2.db")
            svc = IDXMarketDataService()
            app = create_app(service=svc, api_key="trk-v22-2")
            client = TestClient(app)
            hdrs = {"X-API-Key": "trk-v22-2"}

            # [P1 #6] Bounds validation -> 422 on oversized verdict, regime, vetoReasons count/length
            r_bad_verdict = client.post(
                "/api/tracker/record",
                headers=hdrs,
                json={"ticker": "BBCA", "verdict": "A" * 65},
            )
            self.assertEqual(r_bad_verdict.status_code, 422)

            r_bad_regime = client.post(
                "/api/tracker/record",
                headers=hdrs,
                json={"ticker": "BBCA", "verdict": "BUY", "regime": "R" * 65},
            )
            self.assertEqual(r_bad_regime.status_code, 422)

            r_too_many_vetos = client.post(
                "/api/tracker/record",
                headers=hdrs,
                json={"ticker": "BBCA", "verdict": "WAIT", "vetoReasons": [f"r{i}" for i in range(33)]},
            )
            self.assertEqual(r_too_many_vetos.status_code, 422)

            r_long_veto = client.post(
                "/api/tracker/record",
                headers=hdrs,
                json={"ticker": "BBCA", "verdict": "WAIT", "vetoReasons": ["x" * 161]},
            )
            self.assertEqual(r_long_veto.status_code, 422)

            # [P1 #3] Concurrent identical POST /api/tracker/record produces only 1 row
            payload = {
                "ticker": "BBCA",
                "verdict": "BUY",
                "powerScore": 82,
                "currentPrice": 9200.0,
                "entryPrice": 9150.0,
                "stopLoss": 8800.0,
                "takeProfit1": 9800.0,
                "regime": "BULLISH",
                "priceTime": "2026-12-08",
                "vetoReasons": ["ok-reason"],
            }

            def _send_one(_: int):
                return client.post("/api/tracker/record", headers=hdrs, json=payload)

            with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
                responses = list(pool.map(_send_one, range(6)))

            for r in responses:
                self.assertEqual(r.status_code, 200)
            inserted_counts = [r.json()["updatedCount"] for r in responses]
            self.assertEqual(sum(inserted_counts), 1)

            r_list = client.get("/api/tracker/records", headers=hdrs)
            self.assertEqual(r_list.status_code, 200)
            self.assertEqual(len(r_list.json()["records"]), 1)

            # Verify idx_signal_records_ticker_id exists in tracker DB
            conn = svc.tracker._conn
            idx_names = {
                row[1]
                for row in conn.execute("PRAGMA index_list(signal_records)").fetchall()
            }
            self.assertIn("idx_signal_records_ticker_id", idx_names)
            conn.close()

    def test_v22_2_calibrate_weights_get_is_read_only(self) -> None:
        """[P2 #15] GET /report/calibrate-weights must pass log_proposal=False."""
        from unittest.mock import patch

        app = create_app(api_key="cal-v22-2")
        client = TestClient(app)
        captured: dict = {}

        def fake_calibrate(*, log_proposal=True, engine_version=None):
            captured["log_proposal"] = log_proposal
            captured["engine_version"] = engine_version
            return {"status": "ok", "logged": log_proposal}

        with patch("alpha.reports.get_weight_calibration_report", side_effect=fake_calibrate):
            r = client.get("/report/calibrate-weights", headers={"X-API-Key": "cal-v22-2"})
            self.assertEqual(r.status_code, 200)
            self.assertFalse(captured["log_proposal"])

    def test_v22_2_fcm_caches_service_account_info(self) -> None:
        """[P3 #22] FcmPushClient caches parsed service account info across repeated probes."""
        from unittest.mock import patch
        import fcm as fcm_mod

        sa_json = json.dumps({"project_id": "demo-proj", "client_email": "a@b.iam.gserviceaccount.com"})
        client = FcmPushClient(
            token_store=DeviceTokenStore(backend="memory"),
            service_account_json=sa_json,
        )
        with patch.object(fcm_mod, "_parse_service_account_json", wraps=fcm_mod._parse_service_account_json) as spy:
            self.assertTrue(client.is_configured())
            self.assertTrue(client.is_configured())
            self.assertTrue(client.is_configured())
            self.assertEqual(spy.call_count, 1)

    def test_v22_2_dockerfile_uses_setpriv_for_sigterm(self) -> None:
        """[P2 #12] Dockerfile uses exec setpriv instead of su so SIGTERM reaches uvicorn."""
        dockerfile_path = os.path.join(os.path.dirname(__file__), "Dockerfile")
        with open(dockerfile_path, "r", encoding="utf-8") as fh:
            content = fh.read()
        self.assertIn(
            "exec setpriv --reuid=appuser --regid=appuser --init-groups uvicorn main:app --host 0.0.0.0 --port ${PORT:-8000}",
            content,
        )
        self.assertNotIn("su -s /bin/sh appuser", content)



class TestV225BackendLocksAndSecurity(unittest.TestCase):
    """Regression tests for SahamBot Pro v22.5 re-audit items #3, #10, #13."""

    def test_p1_3_live_scan_loop_uses_shared_admin_job_locks(self) -> None:
        import threading
        from datetime import datetime, timedelta, timezone
        from main import _LiveScanSchedulerState, _run_with_nonblocking_lock

        # 1. Non-blocking helper skips cleanly when lock is held and releases on error
        lock = threading.Lock()
        called = 0

        def _ok_fn():
            nonlocal called
            called += 1
            return {"status": "OK"}

        lock.acquire()
        try:
            res_locked = _run_with_nonblocking_lock(lock, "LIVE_SCAN", _ok_fn)
            self.assertTrue(res_locked.get("skipped"))
            self.assertEqual(called, 0)
        finally:
            lock.release()

        res_ok = _run_with_nonblocking_lock(lock, "LIVE_SCAN", _ok_fn)
        self.assertEqual(res_ok.get("status"), "OK")
        self.assertEqual(called, 1)
        self.assertFalse(lock.locked())

        def _boom():
            raise RuntimeError("boom")

        with self.assertRaises(RuntimeError):
            _run_with_nonblocking_lock(lock, "LIVE_SCAN", _boom)
        self.assertFalse(lock.locked())

        # 2. Scheduler step does not mark day done or count failure when skipped due to lock
        wib = timezone(timedelta(hours=7))
        sched = _LiveScanSchedulerState(max_daily_retries=3, base_backoff_sec=600.0)
        t_after_close = datetime(2026, 12, 8, 17, 45, tzinfo=wib)  # Tuesday
        sched.step(
            t_after_close,
            mono_now=100.0,
            run_paper_fills=lambda: {"status": "SKIPPED_LOCKED", "skipped": True},
            get_status_fn=lambda: {"lastRunAtWib": None, "lastRunType": None},
            run_scan_fn=lambda: {"status": "SKIPPED_LOCKED", "skipped": True},
        )
        self.assertIsNone(sched.last_fill_day)
        self.assertIsNone(sched.last_done_day)
        self.assertEqual(sched.scan_fail_count, 0)

        # 3. create_app exposes shared admin_job_locks instantiated before lifespan
        app = create_app(api_key="lock-test-key")
        self.assertIn("paper-fills", app.state.admin_job_locks)
        self.assertIn("live-scan", app.state.admin_job_locks)
        client = TestClient(app)
        app.state.admin_job_locks["paper-fills"].acquire()
        try:
            r = client.post("/admin/paper-fills", headers={"X-API-Key": "lock-test-key"})
            self.assertEqual(r.status_code, 409)
        finally:
            app.state.admin_job_locks["paper-fills"].release()

    def test_p2_10_fcm_oauth2_error_is_sanitized_in_response(self) -> None:
        store = DeviceTokenStore(backend="memory")
        store.register("dev-token-1")
        sa_json = json.dumps({
            "type": "service_account",
            "project_id": "sahambot-test",
            "private_key_id": "kid1",
            "client_email": "bot@sahambot-test.iam.gserviceaccount.com",
        })

        def _failing_oauth(_info):
            raise RuntimeError(
                "Failed reading /etc/secrets/firebase-sa.json for "
                "https://oauth2.googleapis.com/token?client_secret=supersecret123&code=abc "
                "with Bearer ya29.secret_token_999 and private_key=my_secret_key"
            )

        client = FcmPushClient(
            token_store=store,
            service_account_json=sa_json,
            access_token_provider=_failing_oauth,
        )
        with self.assertLogs("sahambot.fcm", level="ERROR") as cm:
            res = client.send_to_all("Morning Brief", "Test body")

        self.assertEqual(res["sent"], 0)
        self.assertEqual(res["failed"], 1)
        msg = res["message"]
        self.assertTrue(msg.startswith("Gagal autentikasi FCM OAuth2:"))
        self.assertNotIn("/etc/secrets/firebase-sa.json", msg)
        self.assertNotIn("supersecret123", msg)
        self.assertNotIn("ya29.secret_token_999", msg)
        self.assertNotIn("my_secret_key", msg)
        self.assertNotIn("?client_secret=", msg)
        self.assertIn("[REDACTED_PATH]", msg)
        self.assertIn("[REDACTED]", msg)
        # Full details are logged server-side
        self.assertTrue(any("supersecret123" in line for line in cm.output))

    def test_p3_13_screener_query_max_length_and_tracker_evaluate_lock_409(self) -> None:
        class _StubSvc(IDXMarketDataService):
            def __init__(self):
                super().__init__()
                self.raise_eval = False

            def get_screener(self, syariah_only: bool = True, signal: str = "ALL", query: str = "", bypass_cache: bool = False):
                return {"updatedAt": "2026-12-08T10:00:00+07:00", "regime": "NEUTRAL", "items": []}

        svc = _StubSvc()

        def _fake_eval(_price_fn):
            if svc.raise_eval:
                raise RuntimeError("eval boom")
            return 2

        svc.tracker.evaluate = _fake_eval  # type: ignore[method-assign]
        app = create_app(service=svc, api_key="p3-13-key")
        client = TestClient(app)
        hdrs = {"X-API-Key": "p3-13-key"}

        # /api/screener signal > 32 chars -> 422; q > 64 chars -> 422
        r_sig = client.get(f"/api/screener?signal={'A' * 33}", headers=hdrs)
        self.assertEqual(r_sig.status_code, 422)
        r_q = client.get(f"/api/screener?q={'B' * 65}", headers=hdrs)
        self.assertEqual(r_q.status_code, 422)
        r_ok = client.get("/api/screener?signal=BUY&q=BBCA", headers=hdrs)
        self.assertEqual(r_ok.status_code, 200)

        # POST /api/tracker/evaluate -> 409 when lock is held, 200 when free
        app.state.tracker_evaluate_lock.acquire()
        try:
            r_busy = client.post("/api/tracker/evaluate", headers=hdrs)
            self.assertEqual(r_busy.status_code, 409)
        finally:
            app.state.tracker_evaluate_lock.release()

        r_eval = client.post("/api/tracker/evaluate", headers=hdrs)
        self.assertEqual(r_eval.status_code, 200)
        self.assertEqual(r_eval.json()["updatedCount"], 2)
        self.assertFalse(app.state.tracker_evaluate_lock.locked())

        # Exception during evaluate still releases the lock
        svc.raise_eval = True
        with self.assertRaises(RuntimeError):
            client.post("/api/tracker/evaluate", headers=hdrs)
        self.assertFalse(app.state.tracker_evaluate_lock.locked())


if __name__ == "__main__":
    unittest.main()


def test_head_health_endpoints_return_200():
    app = create_app(api_key="test-key-v19")
    client = TestClient(app)
    r1 = client.head("/health")
    assert r1.status_code == 200
    r2 = client.head("/api/health", headers={"X-API-Key": "test-key-v19"})
    assert r2.status_code == 200
    r3 = client.head("/api/health")
    assert r3.status_code == 401


def test_screener_uses_1y_period_and_catches_falling_knife():
    class _FakeService(IDXMarketDataService):
        def __init__(self):
            super().__init__()
            self.requested_periods = []

        def get_regime(self):
            return {"status": "NEUTRAL", "label": "Sideways", "exposureScale": 0.7}

        def get_ohlcv_with_fallback(self, ticker: str, period: str = "1y", interval: str = "1d"):
            self.requested_periods.append((ticker, period))
            # 240 declining bars so price < SMA50 < SMA200 (Falling Knife)
            bars = []
            for i in range(240):
                px = 3000.0 - i * 5.0
                bars.append({
                    "timestamp": 1735689600 + i * 86400,
                    "open": px + 5.0,
                    "high": px + 15.0,
                    "low": px - 15.0,
                    "close": px,
                    "volume": 5_000_000,
                })
            return bars, "fake"

        def get_cached_fundamentals(self, ticker: str):
            return None

    svc = _FakeService()
    res = svc.get_screener(syariah_only=True, signal="ALL", query="TLKM")
    assert any(t == "TLKM" and p == "1y" for t, p in svc.requested_periods)
    assert len(res["items"]) == 1
    item = res["items"][0]
    assert any("falling knife" in r.lower() for r in item["vetoReasons"])


def test_daily_briefing_excludes_falling_knife_from_top_watchlist():
    class _StubBriefingService(IDXMarketDataService):
        def get_regime(self):
            return {"status": "BEARISH", "label": "Downtrend", "exposureScale": 0.35}

        def get_screener(self, syariah_only: bool = True, signal: str = "ALL", query: str = "", bypass_cache: bool = False):
            return {
                "updatedAt": "2026-12-03T12:00:00+07:00",
                "regime": "BEARISH",
                "items": [
                    {
                        "ticker": "TLKM",
                        "verdict": "WAIT",
                        "powerScore": 59,
                        "netRiskReward": 1.9,
                        "vetoReasons": ["Falling Knife: harga < SMA50 < SMA200", "Regime IHSG BEARISH"],
                    },
                    {
                        "ticker": "SMRA",
                        "verdict": "WAIT",
                        "powerScore": 59,
                        "netRiskReward": 1.78,
                        "vetoReasons": ["Regime IHSG BEARISH"],
                    },
                ],
            }

    app = create_app(service=_StubBriefingService(), api_key="brief-key")
    client = TestClient(app)
    r = client.get("/api/briefing?syariah_only=true&top_n=5", headers={"X-API-Key": "brief-key"})
    assert r.status_code == 200
    body = r.json()
    assert body["counts"]["totalScanned"] == 2
    assert body["counts"]["buy"] == 0
    tickers = [x["ticker"] for x in body["topWatchlist"]]
    assert tickers == ["SMRA"]


class ForensicAndOverlayV231Test(unittest.TestCase):
    """v23.1 Workstream 1A regression tests for /api/stocks/{ticker}/forensic, overlay_events, and overlayFlags."""

    def _make_mock_response(self, status_code: int, payload: dict):
        resp = mock.MagicMock()
        resp.status_code = status_code
        resp.json.return_value = payload
        if status_code >= 400:
            resp.raise_for_status.side_effect = RuntimeError(f"HTTP {status_code}")
        else:
            resp.raise_for_status.return_value = None
        return resp

    def test_forensic_non_financial_complete_with_sector_medians_and_401_retry(self) -> None:
        svc = IDXMarketDataService(cache=TTLCache(default_ttl=300.0))
        # Seed cached sector peers in Communication Services
        svc.cache.set("yf:fund:EXCL", {"per": 20.0, "pbv": 2.0, "roePct": 10.0}, ttl=3600.0)
        svc.cache.set("yf:fund:ISAT", {"per": 18.0, "pbv": 2.4, "roePct": 12.0}, ttl=3600.0)
        svc.cache.set("yf:fund:TLKM", {"per": 12.0, "pbv": 1.8, "roePct": 18.0}, ttl=3600.0)

        yahoo_payload = {
            "quoteSummary": {
                "result": [
                    {
                        "assetProfile": {"sector": "Communication Services", "industry": "Telecom Services"},
                        "financialData": {
                            "operatingCashflow": {"raw": 60_000_000_000_000.0},
                            "freeCashflow": {"raw": 30_000_000_000_000.0},
                            "ebitda": {"raw": 75_000_000_000_000.0},
                            "totalDebt": {"raw": 70_000_000_000_000.0},
                            "totalCash": {"raw": 25_000_000_000_000.0},
                            "returnOnEquity": {"raw": 0.185},
                            "profitMargins": {"raw": 0.165},
                        },
                        "summaryDetail": {
                            "trailingPE": {"raw": 12.0},
                            "payoutRatio": {"raw": 0.68},
                        },
                        "cashflowStatementHistory": {
                            "cashflowStatements": [
                                {"dividendsPaid": {"raw": -15_000_000_000_000.0}}
                            ]
                        },
                        "incomeStatementHistory": {
                            "incomeStatementHistory": [
                                {
                                    "netIncome": {"raw": 25_000_000_000_000.0},
                                    "ebit": {"raw": 45_000_000_000_000.0},
                                    "interestExpense": {"raw": -4_500_000_000_000.0},
                                }
                            ]
                        },
                    }
                ]
            }
        }

        svc.yahoo._ensure_crumb = mock.MagicMock(side_effect=["stale-crumb", "fresh-crumb"])
        svc.yahoo._client = mock.MagicMock()
        svc.yahoo._client.get.side_effect = [
            self._make_mock_response(401, {}),
            self._make_mock_response(200, yahoo_payload),
        ]

        app = create_app(service=svc, api_key="forensic-key")
        client = TestClient(app)

        r = client.get("/api/stocks/TLKM/forensic", headers={"X-API-Key": "forensic-key"})
        self.assertEqual(r.status_code, 200)
        body = r.json()
        self.assertEqual(body["schemaVersion"], "1.0")
        self.assertEqual(body["ticker"], "TLKM")
        self.assertEqual(body["sector"], "Communication Services")
        self.assertFalse(body["isFinancialSector"])
        self.assertEqual(body["dataStatus"], "COMPLETE")
        self.assertEqual(body["availableMetricsCount"], 5)
        self.assertEqual(body["totalMetricsCount"], 5)
        self.assertAlmostEqual(body["ocfToNetIncomeRatio"], 2.4, places=2)
        self.assertAlmostEqual(body["payoutRatioPct"], 68.0, places=2)
        self.assertAlmostEqual(body["dividendToFcfPct"], 50.0, places=2)
        self.assertAlmostEqual(body["interestCoverageRatio"], 10.0, places=2)
        self.assertAlmostEqual(body["netDebtToEbitda"], 0.6, places=2)
        self.assertAlmostEqual(body["sectorMedianPer"], 18.0, places=2)
        self.assertAlmostEqual(body["sectorMedianPbv"], 2.0, places=2)
        self.assertAlmostEqual(body["sectorMedianRoe"], 12.0, places=2)
        # PER 12 vs median 18 -> +33.33% discount
        self.assertAlmostEqual(body["relativePerDiscountPct"], 33.33, places=2)
        # PBV 1.8 (cached fallback) vs median 2.0 -> +10.0% discount
        self.assertAlmostEqual(body["relativePbvDiscountPct"], 10.0, places=2)
        self.assertEqual(svc.yahoo._client.get.call_count, 2)

        # Second call hits 24h TTL cache (zero extra Yahoo HTTP calls)
        r2 = client.get("/api/stocks/TLKM/forensic", headers={"X-API-Key": "forensic-key"})
        self.assertEqual(r2.status_code, 200)
        self.assertEqual(svc.yahoo._client.get.call_count, 2)

    def test_forensic_financial_sector_and_partial_unavailable_states(self) -> None:
        svc = IDXMarketDataService(cache=TTLCache(default_ttl=300.0))
        svc.cache.set("yf:fund:BBRI", {"per": 12.0, "pbv": 2.4, "roePct": 19.0}, ttl=3600.0)
        svc.cache.set("yf:fund:BMRI", {"per": 11.0, "pbv": 2.2, "roePct": 20.0}, ttl=3600.0)
        svc.cache.set("yf:fund:BBCA", {"per": 22.0, "pbv": 4.4, "roePct": 21.0, "npmPct": 48.0}, ttl=3600.0)

        # Financial sector (BBCA): no OCF/FCF/interestCoverage, but ROE/PBV/NPM/PER present -> COMPLETE
        bbca_payload = {
            "quoteSummary": {
                "result": [
                    {
                        "assetProfile": {"sector": "Financial Services", "industry": "Banks - Regional"},
                        "financialData": {
                            "returnOnEquity": {"raw": 0.215},
                            "profitMargins": {"raw": 0.485},
                        },
                        "summaryDetail": {"trailingPE": {"raw": 22.0}},
                    }
                ]
            }
        }
        svc.yahoo._ensure_crumb = mock.MagicMock(return_value="crumb-ok")
        svc.yahoo._client = mock.MagicMock()
        svc.yahoo._client.get.side_effect = [
            self._make_mock_response(200, bbca_payload),
            RuntimeError("Yahoo timeout"),
        ]

        app = create_app(service=svc, api_key="forensic-key")
        client = TestClient(app)

        r_bank = client.get("/api/stocks/BBCA/forensic", headers={"X-API-Key": "forensic-key"})
        self.assertEqual(r_bank.status_code, 200)
        bb = r_bank.json()
        self.assertTrue(bb["isFinancialSector"])
        self.assertEqual(bb["dataStatus"], "COMPLETE")
        self.assertGreaterEqual(bb["availableMetricsCount"], 4)
        self.assertIsNone(bb["ocfToNetIncomeRatio"])
        self.assertIsNone(bb["interestCoverageRatio"])
        self.assertAlmostEqual(bb["roePct"], 21.5, places=2)

        # Yahoo error + empty cache -> UNAVAILABLE (graceful 200, never 500)
        r_unavail = client.get("/api/stocks/ASII/forensic", headers={"X-API-Key": "forensic-key"})
        self.assertEqual(r_unavail.status_code, 200)
        bu = r_unavail.json()
        self.assertEqual(bu["dataStatus"], "UNAVAILABLE")
        self.assertEqual(bu["availableMetricsCount"], 0)
        self.assertFalse(bu["isFinancialSector"])

    def test_forensic_auth_ticker_validation_and_rate_limit(self) -> None:
        svc = IDXMarketDataService(cache=TTLCache(default_ttl=300.0))
        svc.yahoo._ensure_crumb = mock.MagicMock(return_value="crumb-ok")
        svc.yahoo._client = mock.MagicMock()
        svc.yahoo._client.get.return_value = self._make_mock_response(200, {"quoteSummary": {"result": [{}]}})

        with mock.patch.dict(os.environ, {"OVERLAY_RATE_LIMIT_PER_MIN": "2"}, clear=False):
            app = create_app(service=svc, api_key="forensic-key")
            client = TestClient(app)

            self.assertEqual(client.get("/api/stocks/BBCA/forensic").status_code, 401)
            self.assertEqual(
                client.get("/api/stocks/^JKSE/forensic", headers={"X-API-Key": "forensic-key"}).status_code,
                422,
            )
            self.assertEqual(
                client.get("/api/stocks/BBCA/forensic", headers={"X-API-Key": "forensic-key"}).status_code,
                200,
            )
            self.assertEqual(
                client.get("/api/stocks/BBCA/forensic", headers={"X-API-Key": "forensic-key"}).status_code,
                429,
            )

    def test_overlay_events_counterfactual_logging_and_180_day_auto_prune(self) -> None:
        import tempfile

        with tempfile.TemporaryDirectory() as tmpdir:
            tracker_db = os.path.join(tmpdir, "tracker_overlay.db")
            tracker = SignalTrackerStore(tracker_db)
            svc = IDXMarketDataService(cache=TTLCache(default_ttl=60.0), tracker=tracker)
            app = create_app(service=svc, api_key="ov-key")
            client = TestClient(app)

            # Reject overlaySnapshot exceeding max_length=2048
            r_too_long = client.post(
                "/api/tracker/record",
                headers={"X-API-Key": "ov-key"},
                json={
                    "ticker": "BBCA",
                    "verdict": "BUY",
                    "powerScore": 80,
                    "overlaySnapshot": "x" * 2049,
                },
            )
            self.assertEqual(r_too_long.status_code, 422)

            # First valid record creates overlay_events table & inserts snapshot
            r1 = client.post(
                "/api/tracker/record",
                headers={"X-API-Key": "ov-key"},
                json={
                    "ticker": "BBCA",
                    "verdict": "BUY",
                    "powerScore": 82,
                    "priceTime": "2026-12-08T16:00:00+07:00",
                    "overlaySnapshot": json.dumps({"shadowMode": True, "warnings": ["BANDAR_OK"]}),
                },
            )
            self.assertEqual(r1.status_code, 200)

            # Inject 1 old row (>180 days) and 1 recent row (10 days)
            with tracker._lock:
                tracker._conn.execute(
                    """
                    INSERT INTO overlay_events (signal_record_id, ticker, event_time, verdict, overlay_snapshot, created_at)
                    VALUES (NULL, 'TLKM', '2026-05-01T10:00:00+07:00', 'WAIT', '{"old":true}', datetime('now', '-185 days'))
                    """
                )
                tracker._conn.execute(
                    """
                    INSERT INTO overlay_events (signal_record_id, ticker, event_time, verdict, overlay_snapshot, created_at)
                    VALUES (NULL, 'ASII', '2026-11-28T10:00:00+07:00', 'BUY', '{"recent":true}', datetime('now', '-10 days'))
                    """
                )
                tracker._conn.commit()

            # Trigger another record with overlaySnapshot -> auto-prunes >180d row
            r2 = client.post(
                "/api/tracker/record",
                headers={"X-API-Key": "ov-key"},
                json={
                    "ticker": "BBRI",
                    "verdict": "ACCUMULATE",
                    "powerScore": 75,
                    "priceTime": "2026-12-08T16:05:00+07:00",
                    "overlaySnapshot": json.dumps({"shadowMode": True, "warnings": ["LIQUIDITY_OK"]}),
                },
            )
            self.assertEqual(r2.status_code, 200)

            with tracker._lock:
                rows = tracker._conn.execute(
                    "SELECT ticker, overlay_snapshot FROM overlay_events ORDER BY id ASC"
                ).fetchall()
            tickers = [r[0] for r in rows]
            self.assertNotIn("TLKM", tickers, "Row older than 180 days must be auto-pruned")
            self.assertIn("ASII", tickers, "Recent 10-day row must be retained")
            self.assertIn("BBCA", tickers)
            self.assertIn("BBRI", tickers)
            tracker._conn.close()

    def test_authenticated_health_exposes_overlay_flags(self) -> None:
        app = create_app(api_key="health-key")
        client = TestClient(app)

        # Defaults: all true (v23.1 + v23.2 + v23.3 flags)
        with mock.patch.dict(
            os.environ,
            {
                "ENABLE_OVERLAY_BANDAR": "",
                "ENABLE_OVERLAY_FORENSIC": "",
                "ENABLE_OVERLAY_LIQUIDITY": "",
                "ENABLE_OVERLAY_SHADOW_MODE": "",
                "ENABLE_OVERLAY_SECTOR_REGIME": "",
                "ENABLE_OVERLAY_CALENDAR": "",
                "ENABLE_OVERLAY_PORTFOLIO_RISK": "",
            },
            clear=False,
        ):
            r = client.get("/api/health", headers={"X-API-Key": "health-key"})
            self.assertEqual(r.status_code, 200)
            flags = r.json()["overlayFlags"]
            self.assertEqual(
                flags,
                {
                    "overlayBandar": True,
                    "overlayForensic": True,
                    "overlayLiquidity": True,
                    "overlayShadowMode": True,
                    "overlaySectorRegime": True,
                    "overlayCalendar": True,
                    "overlayPortfolioRisk": True,
                },
            )

        # Env overrides
        with mock.patch.dict(
            os.environ,
            {
                "ENABLE_OVERLAY_BANDAR": "false",
                "ENABLE_OVERLAY_FORENSIC": "true",
                "ENABLE_OVERLAY_LIQUIDITY": "0",
                "ENABLE_OVERLAY_SHADOW_MODE": "false",
                "ENABLE_OVERLAY_SECTOR_REGIME": "false",
                "ENABLE_OVERLAY_CALENDAR": "0",
                "ENABLE_OVERLAY_PORTFOLIO_RISK": "false",
            },
            clear=False,
        ):
            r2 = client.get("/api/health", headers={"X-API-Key": "health-key"})
            self.assertEqual(r2.status_code, 200)
            flags2 = r2.json()["overlayFlags"]
            self.assertFalse(flags2["overlayBandar"])
            self.assertTrue(flags2["overlayForensic"])
            self.assertFalse(flags2["overlayLiquidity"])
            self.assertFalse(flags2["overlayShadowMode"])
            self.assertFalse(flags2["overlaySectorRegime"])
            self.assertFalse(flags2["overlayCalendar"])
            self.assertFalse(flags2["overlayPortfolioRisk"])


class CalendarAndOverlayV232Test(unittest.TestCase):
    """v23.2 Workstream 2C regression tests for GET /api/stocks/{ticker}/calendar and overlayFlags."""

    def _make_mock_response(self, status_code: int, payload: dict):
        resp = mock.MagicMock()
        resp.status_code = status_code
        resp.json.return_value = payload
        if status_code >= 400:
            resp.raise_for_status.side_effect = RuntimeError(f"HTTP {status_code}")
        else:
            resp.raise_for_status.return_value = None
        return resp

    def test_calendar_complete_parsing_wib_401_retry_and_12h_cache_hit(self) -> None:
        svc = IDXMarketDataService(cache=TTLCache(default_ttl=300.0))
        # Seed cached corporate actions to verify HMETD/Warrant/Tender Offer detection without extra HTTP
        svc.cache.set(
            "yf:corp:BBCA",
            {
                "dividends": [],
                "splits": [],
                "rightsIssues": [
                    {"title": "Rencana HMETD / Rights Issue Tahap I", "date": "2026-12-18"},
                    {"title": "Penawaran Tender Offer Saham", "date": "2026-12-22"},
                    {"title": "Penerbitan Warrant Seri II", "date": "2026-12-28"},
                ],
            },
            ttl=3600.0,
        )

        # 2026-12-10 17:00:00 UTC == 2026-12-11 00:00:00 WIB -> must map to 2026-12-11 WIB!
        # 2026-12-15 00:00:00 UTC == 2026-12-15 07:00:00 WIB -> 2026-12-15
        # 2026-12-16 00:00:00 UTC == 2026-12-16 07:00:00 WIB -> 2026-12-16
        # 2026-12-20 00:00:00 UTC == 2026-12-20 07:00:00 WIB -> 2026-12-20
        yahoo_payload = {
            "quoteSummary": {
                "result": [
                    {
                        "calendarEvents": {
                            "exDividendDate": {"raw": 1796922000, "fmt": "2026-12-10"},
                            "dividendDate": {"raw": 1797724800, "fmt": "2026-12-20"},
                            "earnings": {
                                "earningsDate": [
                                    {"raw": 1797292800, "fmt": "2026-12-15"},
                                    {"raw": 1797379200, "fmt": "2026-12-16"},
                                ]
                            },
                        },
                        "defaultKeyStatistics": {
                            "lastSplitFactor": "5:1",
                            "lastSplitDate": {"raw": 1634083200, "fmt": "2021-10-13"},
                        },
                        "summaryDetail": {},
                    }
                ]
            }
        }

        svc.yahoo._ensure_crumb = mock.MagicMock(side_effect=["stale-crumb", "fresh-crumb"])
        svc.yahoo._client = mock.MagicMock()
        svc.yahoo._client.get.side_effect = [
            self._make_mock_response(401, {}),
            self._make_mock_response(200, yahoo_payload),
        ]

        set_calls = []
        orig_set = svc.cache.set

        def _spy_set(key, value, ttl=None):
            set_calls.append((key, ttl))
            return orig_set(key, value, ttl=ttl)

        svc.cache.set = _spy_set

        app = create_app(service=svc, api_key="cal-key")
        client = TestClient(app)

        r = client.get("/api/stocks/BBCA/calendar", headers={"X-API-Key": "cal-key"})
        self.assertEqual(r.status_code, 200)
        body = r.json()
        self.assertEqual(body["schemaVersion"], "1.0")
        self.assertEqual(body["ticker"], "BBCA")
        self.assertEqual(body["dataStatus"], "COMPLETE")
        self.assertEqual(body["exDividendDate"], "2026-12-11")
        self.assertEqual(body["dividendDate"], "2026-12-20")
        self.assertEqual(body["earningsDateStart"], "2026-12-15")
        self.assertEqual(body["earningsDateEnd"], "2026-12-16")
        self.assertEqual(body["lastSplitFactor"], "5:1")
        self.assertEqual(body["lastSplitDate"], "2021-10-13")
        self.assertTrue(body["fetchedAt"])

        action_types = {a["type"]: a["severity"] for a in body["corporateActions"]}
        self.assertEqual(action_types.get("STOCK_SPLIT"), "CAUTION")
        self.assertEqual(action_types.get("RIGHTS_ISSUE_HMETD"), "HIGH")
        self.assertEqual(action_types.get("TENDER_OFFER"), "HIGH")
        self.assertEqual(action_types.get("WARRANT"), "CAUTION")

        # 401 crumb retry called twice total
        self.assertEqual(svc.yahoo._client.get.call_count, 2)
        svc.yahoo._ensure_crumb.assert_any_call(force=False)
        svc.yahoo._ensure_crumb.assert_any_call(force=True)
        # Cached with 12h TTL (43200s)
        self.assertIn(("calendar:v1:BBCA", 43200.0), set_calls)

        # Second request hits 12h TTL cache -> zero extra Yahoo HTTP calls
        r2 = client.get("/api/stocks/BBCA/calendar", headers={"X-API-Key": "cal-key"})
        self.assertEqual(r2.status_code, 200)
        self.assertEqual(r2.json()["exDividendDate"], "2026-12-11")
        self.assertEqual(svc.yahoo._client.get.call_count, 2)

    def test_calendar_partial_reverse_split_and_unavailable_fallback(self) -> None:
        svc = IDXMarketDataService(cache=TTLCache(default_ttl=300.0))
        partial_payload = {
            "quoteSummary": {
                "result": [
                    {
                        "calendarEvents": {},
                        "defaultKeyStatistics": {
                            "lastSplitFactor": "1:10",
                            "lastSplitDate": {"raw": 1767225600, "fmt": "2026-01-01"},
                        },
                        "summaryDetail": {},
                    }
                ]
            }
        }
        svc.yahoo._ensure_crumb = mock.MagicMock(return_value="crumb-ok")
        svc.yahoo._client = mock.MagicMock()
        svc.yahoo._client.get.side_effect = [
            self._make_mock_response(200, partial_payload),
            RuntimeError("Yahoo calendar timeout"),
        ]

        app = create_app(service=svc, api_key="cal-key")
        client = TestClient(app)

        # Only lastSplitFactor/lastSplitDate (reverse split 1:10) -> PARTIAL
        r_partial = client.get("/api/stocks/FREN/calendar", headers={"X-API-Key": "cal-key"})
        self.assertEqual(r_partial.status_code, 200)
        bp = r_partial.json()
        self.assertEqual(bp["dataStatus"], "PARTIAL")
        self.assertIsNone(bp["exDividendDate"])
        self.assertEqual(bp["lastSplitFactor"], "1:10")
        self.assertEqual(bp["corporateActions"][0]["type"], "REVERSE_SPLIT")
        self.assertEqual(bp["corporateActions"][0]["severity"], "HIGH")

        # Yahoo error + no cached corporate actions -> UNAVAILABLE (graceful HTTP 200)
        r_unavail = client.get("/api/stocks/ASII/calendar", headers={"X-API-Key": "cal-key"})
        self.assertEqual(r_unavail.status_code, 200)
        bu = r_unavail.json()
        self.assertEqual(bu["dataStatus"], "UNAVAILABLE")
        self.assertEqual(bu["corporateActions"], [])
        self.assertIsNone(bu["exDividendDate"])

    def test_calendar_auth_strict_ticker_and_rate_limit_429(self) -> None:
        svc = IDXMarketDataService(cache=TTLCache(default_ttl=300.0))
        svc.yahoo._ensure_crumb = mock.MagicMock(return_value="crumb-ok")
        svc.yahoo._client = mock.MagicMock()
        svc.yahoo._client.get.return_value = self._make_mock_response(200, {"quoteSummary": {"result": [{}]}})

        with mock.patch.dict(os.environ, {"OVERLAY_RATE_LIMIT_PER_MIN": "2"}, clear=False):
            app = create_app(service=svc, api_key="cal-key")
            client = TestClient(app)

            self.assertEqual(client.get("/api/stocks/TLKM/calendar").status_code, 401)
            self.assertEqual(
                client.get("/api/stocks/^JKSE/calendar", headers={"X-API-Key": "cal-key"}).status_code,
                422,
            )
            self.assertEqual(
                client.get("/api/stocks/TLKM/calendar", headers={"X-API-Key": "cal-key"}).status_code,
                200,
            )
            self.assertEqual(
                client.get("/api/stocks/TLKM/calendar", headers={"X-API-Key": "cal-key"}).status_code,
                429,
            )


class OverlaySummaryAndPortfolioRiskV233Test(unittest.TestCase):
    """v23.3 Workstream 3 regression tests for GET /api/tracker/overlay-summary and overlayPortfolioRisk flag."""

    def test_overlay_summary_auth_401_and_rate_limit_429(self) -> None:
        import tempfile

        with tempfile.TemporaryDirectory() as tmpdir:
            tracker_db = os.path.join(tmpdir, "tracker_v233_auth.db")
            tracker = SignalTrackerStore(tracker_db)
            svc = IDXMarketDataService(cache=TTLCache(default_ttl=60.0), tracker=tracker)
            with mock.patch.dict(os.environ, {"OVERLAY_RATE_LIMIT_PER_MIN": "2"}, clear=False):
                app = create_app(service=svc, api_key="v233-key")
                client = TestClient(app)

                self.assertEqual(client.get("/api/tracker/overlay-summary").status_code, 401)
                self.assertEqual(
                    client.get("/api/tracker/overlay-summary", headers={"X-API-Key": "wrong"}).status_code,
                    401,
                )
                self.assertEqual(
                    client.get("/api/tracker/overlay-summary", headers={"X-API-Key": "v233-key"}).status_code,
                    200,
                )
                self.assertEqual(
                    client.get("/api/tracker/overlay-summary", headers={"X-API-Key": "v233-key"}).status_code,
                    200,
                )
                self.assertEqual(
                    client.get("/api/tracker/overlay-summary", headers={"X-API-Key": "v233-key"}).status_code,
                    429,
                )
            tracker._conn.close()

    def test_overlay_summary_empty_below_30_and_ready_at_30(self) -> None:
        import tempfile

        with tempfile.TemporaryDirectory() as tmpdir:
            tracker_db = os.path.join(tmpdir, "tracker_v233_summary.db")
            tracker = SignalTrackerStore(tracker_db)
            svc = IDXMarketDataService(cache=TTLCache(default_ttl=60.0), tracker=tracker)
            app = create_app(service=svc, api_key="v233-key")
            client = TestClient(app)

            # 1. Empty fresh DB -> not ready
            r0 = client.get("/api/tracker/overlay-summary", headers={"X-API-Key": "v233-key"})
            self.assertEqual(r0.status_code, 200)
            self.assertEqual(
                r0.json(),
                {
                    "schemaVersion": "1.0",
                    "totalEvents": 0,
                    "uniqueTickerDayEvents": 0,
                    "shadowEnforcementMinN": 30,
                    "isReadyForEnforcement": False,
                    "retentionDays": 180,
                },
            )

            # 2. Seed 29 events across 25 unique (ticker, day) pairs -> still not ready
            with tracker._lock:
                for i in range(25):
                    day = f"2026-11-{(i % 25) + 1:02d}T10:00:00+07:00"
                    tracker._conn.execute(
                        """
                        INSERT INTO overlay_events (signal_record_id, ticker, event_time, verdict, overlay_snapshot)
                        VALUES (NULL, ?, ?, 'BUY', '{"shadowMode":true}')
                        """,
                        ("BBCA", day),
                    )
                # Add 4 duplicate ticker-day events on 2026-11-01 (different times)
                for j in range(4):
                    tracker._conn.execute(
                        """
                        INSERT INTO overlay_events (signal_record_id, ticker, event_time, verdict, overlay_snapshot)
                        VALUES (NULL, 'bbca', ?, 'BUY', '{"shadowMode":true}')
                        """,
                        (f"2026-11-01T1{j + 1}:00:00+07:00",),
                    )
                tracker._conn.commit()

            r29 = client.get("/api/tracker/overlay-summary", headers={"X-API-Key": "v233-key"})
            self.assertEqual(r29.status_code, 200)
            d29 = r29.json()
            self.assertEqual(d29["totalEvents"], 29)
            self.assertEqual(d29["uniqueTickerDayEvents"], 25)
            self.assertEqual(d29["shadowEnforcementMinN"], 30)
            self.assertFalse(d29["isReadyForEnforcement"])
            self.assertEqual(d29["retentionDays"], 180)

            # 3. Insert 30th event on a new ticker-day -> ready for enforcement
            with tracker._lock:
                tracker._conn.execute(
                    """
                    INSERT INTO overlay_events (signal_record_id, ticker, event_time, verdict, overlay_snapshot)
                    VALUES (NULL, 'BBRI', '2026-12-08T15:00:00+07:00', 'ACCUMULATE', '{"shadowMode":true}')
                    """
                )
                tracker._conn.commit()

            r30 = client.get("/api/tracker/overlay-summary", headers={"X-API-Key": "v233-key"})
            self.assertEqual(r30.status_code, 200)
            d30 = r30.json()
            self.assertEqual(d30["schemaVersion"], "1.0")
            self.assertEqual(d30["totalEvents"], 30)
            self.assertEqual(d30["uniqueTickerDayEvents"], 26)
            self.assertEqual(d30["shadowEnforcementMinN"], 30)
            self.assertTrue(d30["isReadyForEnforcement"])
            self.assertEqual(d30["retentionDays"], 180)
            tracker._conn.close()

    def test_overlay_portfolio_risk_flag_in_health(self) -> None:
        app = create_app(api_key="v233-health")
        client = TestClient(app)

        with mock.patch.dict(os.environ, {"ENABLE_OVERLAY_PORTFOLIO_RISK": ""}, clear=False):
            r_def = client.get("/api/health", headers={"X-API-Key": "v233-health"})
            self.assertEqual(r_def.status_code, 200)
            flags = r_def.json()["overlayFlags"]
            self.assertTrue(flags["overlayPortfolioRisk"])
            for k in (
                "overlayBandar",
                "overlayForensic",
                "overlayLiquidity",
                "overlayShadowMode",
                "overlaySectorRegime",
                "overlayCalendar",
            ):
                self.assertIn(k, flags)

        with mock.patch.dict(os.environ, {"ENABLE_OVERLAY_PORTFOLIO_RISK": "0"}, clear=False):
            r_off = client.get("/api/health", headers={"X-API-Key": "v233-health"})
            self.assertEqual(r_off.status_code, 200)
            self.assertFalse(r_off.json()["overlayFlags"]["overlayPortfolioRisk"])
