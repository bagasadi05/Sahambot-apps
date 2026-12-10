"""Unit tests for backend/ohlcv_backup.py (3-layer free OHLCV backup)."""

from __future__ import annotations

import os
import tempfile
import unittest
from unittest import mock

import httpx
from fastapi.testclient import TestClient

from cache import TTLCache
from main import create_app
from ohlcv_backup import (
    AlphaVantageFallbackClient,
    EodhdFallbackClient,
    OhlcvSnapshotStore,
    ResilientYahooProvider,
    create_resilient_yahoo_provider,
)
from providers import YahooFinanceProvider


def _sample_bars(close_val: float = 9500.0) -> list[dict]:
    return [
        {
            "timestamp": "2026-12-08",
            "open": close_val - 100.0,
            "high": close_val + 50.0,
            "low": close_val - 150.0,
            "close": close_val,
            "volume": 12_500_000,
        },
        {
            "timestamp": "2026-12-09",
            "open": close_val,
            "high": close_val + 100.0,
            "low": close_val - 50.0,
            "close": close_val + 75.0,
            "volume": 15_000_000,
        },
    ]


class _FakeYahoo(YahooFinanceProvider):
    def __init__(self, cache: TTLCache, bars: list[dict] | None = None, fail: bool = False) -> None:
        super().__init__(cache=cache, client=mock.MagicMock())
        self.bars = bars if bars is not None else _sample_bars()
        self.fail = fail
        self.calls = 0

    def fetch_ohlcv(self, ticker: str, period: str = "1y", interval: str = "1d", ttl: float = 60.0):
        self.calls += 1
        if self.fail:
            raise httpx.HTTPStatusError(
                "429 Too Many Requests",
                request=httpx.Request("GET", "https://query1.finance.yahoo.com"),
                response=httpx.Response(429),
            )
        return list(self.bars)


class TestOhlcvBackup(unittest.TestCase):
    def test_primary_success_persists_snapshot_and_skips_backup_apis(self) -> None:
        cache = TTLCache(default_ttl=60.0)
        store = OhlcvSnapshotStore(db_path=":memory:")
        yahoo = _FakeYahoo(cache, bars=_sample_bars(9200.0))
        eodhd_mock = mock.MagicMock()
        eodhd_mock.available = True
        eodhd_mock.configured = True
        eodhd_mock.status.return_value = {"configured": True, "dailyLimit": 18, "usedToday": 0, "circuitBlocked": False}

        provider = ResilientYahooProvider(
            yahoo=yahoo,
            snapshot_store=store,
            eodhd_backup=eodhd_mock,
        )
        try:
            bars = provider.fetch_ohlcv("BBCA", period="1y", interval="1d")
            self.assertEqual(len(bars), 2)
            self.assertEqual(bars[-1]["close"], 9275.0)
            self.assertEqual(eodhd_mock.fetch_ohlcv.call_count, 0)
            self.assertEqual(store.count(), 1)
            stats = provider.backup_stats()
            self.assertEqual(stats["liveHits"], 1)
            self.assertEqual(stats["backupApiHits"], 0)
            self.assertEqual(stats["snapshotFallbackHits"], 0)
            self.assertEqual(stats["storedSnapshots"], 1)
        finally:
            provider.close()

    def test_stale_while_error_snapshot_survives_restart(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "ohlcv_backup.db")

            # Run 1: Yahoo succeeds -> snapshot persisted to disk
            cache1 = TTLCache(default_ttl=60.0)
            store1 = OhlcvSnapshotStore(db_path=db_path)
            provider1 = ResilientYahooProvider(
                yahoo=_FakeYahoo(cache1, bars=_sample_bars(4100.0), fail=False),
                snapshot_store=store1,
            )
            bars1 = provider1.fetch_ohlcv("TLKM", period="1y", interval="1d")
            self.assertEqual(bars1[-1]["close"], 4175.0)
            provider1.close()

            # Run 2 (simulated Fly.io cold start): fresh cache + Yahoo 429 -> serves disk snapshot
            cache2 = TTLCache(default_ttl=60.0)
            store2 = OhlcvSnapshotStore(db_path=db_path)
            provider2 = ResilientYahooProvider(
                yahoo=_FakeYahoo(cache2, fail=True),
                snapshot_store=store2,
            )
            try:
                bars2 = provider2.fetch_ohlcv("TLKM", period="1y", interval="1d")
                self.assertEqual(len(bars2), 2)
                self.assertEqual(bars2[-1]["close"], 4175.0)
                stats = provider2.backup_stats()
                self.assertEqual(stats["snapshotFallbackHits"], 1)
                self.assertEqual(stats["failures"], 0)
                # Also warms TTL cache briefly
                self.assertIsNotNone(cache2.get("yf:ohlcv:TLKM.JK:1y:1d"))
            finally:
                provider2.close()

    def test_expired_snapshot_raises_primary_error(self) -> None:
        cache = TTLCache(default_ttl=60.0)
        store = OhlcvSnapshotStore(db_path=":memory:", max_age_seconds=60.0)
        store.save("yf:ohlcv:ASII.JK:1y:1d", "ASII.JK", "1y", "1d", "yahoo_finance", _sample_bars())
        # Force updated_at to be 2 hours old
        store._conn.execute("UPDATE ohlcv_snapshots SET updated_at = updated_at - 7200")
        store._conn.commit()

        provider = ResilientYahooProvider(
            yahoo=_FakeYahoo(cache, fail=True),
            snapshot_store=store,
        )
        try:
            with self.assertRaises(httpx.HTTPStatusError):
                provider.fetch_ohlcv("ASII", period="1y", interval="1d")
            self.assertEqual(provider.backup_stats()["failures"], 1)
        finally:
            provider.close()

    def test_eodhd_fallback_only_called_on_yahoo_failure_and_respects_daily_budget(self) -> None:
        cache = TTLCache(default_ttl=60.0)
        store = OhlcvSnapshotStore(db_path=":memory:")

        def _handler(request: httpx.Request) -> httpx.Response:
            return httpx.Response(
                200,
                json=[
                    {"date": "2026-12-08", "open": 5000, "high": 5100, "low": 4950, "close": 5050, "volume": 1000000},
                    {"date": "2026-12-09", "open": 5050, "high": 5200, "low": 5000, "close": 5150, "volume": 1500000},
                ],
            )

        eodhd_client = EodhdFallbackClient(
            api_key="test-eodhd-key",
            cache=cache,
            daily_limit=1,
            client=httpx.Client(transport=httpx.MockTransport(_handler)),
        )
        provider = ResilientYahooProvider(
            yahoo=_FakeYahoo(cache, fail=True),
            snapshot_store=store,
            eodhd_backup=eodhd_client,
        )
        try:
            # First failure -> served by EODHD backup (consumes budget 1/1)
            bars = provider.fetch_ohlcv("BBRI", period="1y", interval="1d")
            self.assertEqual(len(bars), 2)
            self.assertEqual(bars[-1]["close"], 5150.0)
            self.assertEqual(provider.backup_stats()["backupApiHits"], 1)
            self.assertEqual(eodhd_client.status()["usedToday"], 1)

            # Second ticker -> budget exhausted, no snapshot -> raises Yahoo error
            with self.assertRaises(httpx.HTTPStatusError):
                provider.fetch_ohlcv("BMRI", period="1y", interval="1d")
        finally:
            provider.close()

    def test_alphavantage_fallback_parses_series_and_trips_on_quota_note(self) -> None:
        calls = {"n": 0}

        def _handler(request: httpx.Request) -> httpx.Response:
            calls["n"] += 1
            if calls["n"] == 1:
                return httpx.Response(
                    200,
                    json={
                        "Time Series (Daily)": {
                            "2026-12-09": {
                                "1. open": "1400.0",
                                "2. high": "1450.0",
                                "3. low": "1390.0",
                                "4. close": "1440.0",
                                "5. volume": "9000000",
                            },
                            "2026-12-08": {
                                "1. open": "1380.0",
                                "2. high": "1410.0",
                                "3. low": "1370.0",
                                "4. close": "1400.0",
                                "5. volume": "7500000",
                            },
                        }
                    },
                )
            return httpx.Response(200, json={"Information": "Standard API rate limit is 25 requests per day."})

        av = AlphaVantageFallbackClient(
            api_key="test-av-key",
            daily_limit=10,
            client=httpx.Client(transport=httpx.MockTransport(_handler)),
        )
        try:
            bars = av.fetch_ohlcv("KLBF", period="1y", interval="1d")
            self.assertEqual([b["timestamp"] for b in bars], ["2026-12-08", "2026-12-09"])
            self.assertEqual(bars[-1]["close"], 1440.0)
            self.assertEqual(bars[-1]["volume"], 9000000)

            # Index ^JKSE is rejected cleanly without consuming budget
            with self.assertRaises(ValueError):
                av.fetch_ohlcv("^JKSE", period="1y", interval="1d")

            # Quota notice trips circuit breaker
            with self.assertRaises(RuntimeError):
                av.fetch_ohlcv("ICBP", period="1y", interval="1d")
            self.assertTrue(av.status()["circuitBlocked"])
            self.assertFalse(av.available)
        finally:
            av.close()

    def test_transparent_delegation_and_health_endpoint(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            env = {
                "SAHAMBOT_API_KEY": "secret-test-key",
                "OHLCV_BACKUP_ENABLED": "true",
                "OHLCV_BACKUP_SQLITE_PATH": os.path.join(tmpdir, "backup.db"),
                "CACHE_BACKEND": "memory",
                "TRACKER_SQLITE_PATH": os.path.join(tmpdir, "tracker.db"),
            }
            with mock.patch.dict(os.environ, env, clear=False):
                app = create_app()
                # Delegation check: _client and _ensure_crumb exist on wrapped yahoo
                self.assertTrue(hasattr(app.state.market_service.yahoo, "_client"))
                self.assertTrue(hasattr(app.state.market_service.yahoo, "_ensure_crumb"))
                with TestClient(app) as client:
                    resp = client.get("/api/health", headers={"X-API-Key": "secret-test-key"})
                    self.assertEqual(resp.status_code, 200)
                    body = resp.json()
                    self.assertIn("ohlcvBackup", body)
                    self.assertTrue(body["ohlcvBackup"]["enabled"])
                    self.assertEqual(body["ohlcvBackup"]["storedSnapshots"], 0)


    def test_write_coalescing_skips_redundant_disk_writes(self) -> None:
        cache = TTLCache(default_ttl=60.0)
        store = OhlcvSnapshotStore(db_path=":memory:", min_save_interval_seconds=600.0)
        yahoo = _FakeYahoo(cache, bars=_sample_bars(9200.0))
        provider = ResilientYahooProvider(yahoo=yahoo, snapshot_store=store)
        try:
            for _ in range(3):
                provider.fetch_ohlcv("BBCA", period="1y", interval="1d")
            self.assertEqual(store.write_count, 1)
            self.assertEqual(store.coalesced_skips, 2)
            stats = provider.backup_stats()
            self.assertEqual(stats["snapshotWrites"], 1)
            self.assertEqual(stats["coalescedSkips"], 2)
        finally:
            provider.close()

    def test_throttled_pruning_enforces_max_entries(self) -> None:
        store = OhlcvSnapshotStore(
            db_path=":memory:",
            max_entries=3,
            min_save_interval_seconds=0.0,
            prune_interval=2,
        )
        try:
            for idx in range(6):
                store.save(
                    f"yf:ohlcv:T{idx}.JK:1y:1d",
                    f"T{idx}.JK",
                    "1y",
                    "1d",
                    "yahoo_finance",
                    _sample_bars(1000.0 + idx),
                )
            self.assertLessEqual(store.count(), 3)
        finally:
            store.close()

    def test_fallback_response_headers_emitted_on_snapshot_hit(self) -> None:
        from providers import IDXMarketDataService

        cache = TTLCache(default_ttl=60.0)
        store = OhlcvSnapshotStore(db_path=":memory:")
        # Pre-seed a 210-bar IHSG snapshot so get_regime() computes cleanly
        bars = [
            {
                "timestamp": f"2026-01-{(i % 28) + 1:02d}",
                "open": 7000.0 + i,
                "high": 7050.0 + i,
                "low": 6950.0 + i,
                "close": 7020.0 + i,
                "volume": 100_000_000,
            }
            for i in range(210)
        ]
        store.save("yf:ohlcv:^JKSE:1y:1d", "^JKSE", "1y", "1d", "yahoo_finance", bars, force=True)
        resilient = ResilientYahooProvider(
            yahoo=_FakeYahoo(cache, fail=True),
            snapshot_store=store,
        )
        svc = IDXMarketDataService(cache=cache, yahoo=resilient)
        with mock.patch.dict(os.environ, {"SAHAMBOT_API_KEY": "hdr-key"}, clear=False):
            app = create_app(service=svc)
            with TestClient(app) as client:
                resp = client.get("/api/regime", headers={"X-API-Key": "hdr-key"})
                self.assertEqual(resp.status_code, 200)
                self.assertEqual(resp.headers.get("X-OHLCV-Fallback"), "snapshot")
                self.assertEqual(resp.headers.get("X-OHLCV-Fallback-Source"), "yahoo_finance")
                self.assertIsNotNone(resp.headers.get("X-OHLCV-Fallback-Age"))

    def test_dockerfile_copies_all_backend_modules(self) -> None:
        dockerfile_path = os.path.join(os.path.dirname(__file__), "Dockerfile")
        with open(dockerfile_path, "r", encoding="utf-8") as fh:
            content = fh.read()
        for mod in (
            "ohlcv_backup.py",
            "schemas.py",
            "stockbit_parsers.py",
            "stockbit_session.py",
            "OHLCV_BACKUP_SQLITE_PATH",
        ):
            self.assertIn(mod, content, f"Missing {mod} in backend/Dockerfile")

    def test_external_cron_alpha_endpoints(self) -> None:
        from providers import IDXMarketDataService

        cache = TTLCache(default_ttl=60.0)
        svc = IDXMarketDataService(cache=cache, yahoo=_FakeYahoo(cache))
        with mock.patch.dict(
            os.environ,
            {"SAHAMBOT_API_KEY": "user-key", "SAHAMBOT_ADMIN_API_KEY": "admin-key"},
            clear=False,
        ):
            app = create_app(service=svc)
            with TestClient(app) as client:
                # Requires admin key (403 with non-admin key)
                r_unauth = client.post("/api/cron/paper-fills", headers={"X-API-Key": "user-key"})
                self.assertEqual(r_unauth.status_code, 403)

                with mock.patch(
                    "alpha.paper_fill_job.process_pending_paper_fills",
                    return_value={"processed": 2, "filled": 1},
                ):
                    r_pf = client.post("/api/cron/paper-fills", headers={"X-Admin-Key": "admin-key"})
                    self.assertEqual(r_pf.status_code, 200)
                    body_pf = r_pf.json()
                    self.assertEqual(body_pf["status"], "ok")
                    self.assertEqual(body_pf["job"], "paper-fills")
                    self.assertEqual(body_pf["result"]["filled"], 1)

                today_wib = "2099-01-01"
                with (
                    mock.patch("routers.cron_alpha.now_wib_iso", return_value=f"{today_wib}T17:30:00+07:00"),
                    mock.patch(
                        "alpha.daily_live_scan.get_live_scan_status",
                        return_value={"last_scan_date": today_wib, "status": "ok"},
                    ),
                ):
                    r_skip = client.post("/api/cron/live-scan", headers={"X-Admin-Key": "admin-key"})
                    self.assertEqual(r_skip.status_code, 200)
                    self.assertEqual(r_skip.json()["status"], "skipped")

if __name__ == "__main__":
    unittest.main()
