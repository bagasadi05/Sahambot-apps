"""Unit & integration tests for operational hardening fixes (bei_rules, Stockbit revocation, PIT fundamentals, ops health, SQLite backup)."""

from __future__ import annotations

import base64
import gzip
import json
import os
import sqlite3
import tempfile
import time
import unittest
from pathlib import Path
from unittest import mock

from fastapi.testclient import TestClient


def _jwt_with_exp(exp_ts: int, tag: str = "tok") -> str:
    hdr = base64.urlsafe_b64encode(json.dumps({"alg": "HS256", "typ": "JWT"}).encode()).decode().rstrip("=")
    pld = base64.urlsafe_b64encode(json.dumps({"sub": tag, "exp": exp_ts}).encode()).decode().rstrip("=")
    return f"{hdr}.{pld}.sig"


class TestOpsHardeningFixes(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self._tmp.name) / "alpha.db"

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_bei_rules_trade_date_none_no_name_error_and_days_remaining(self) -> None:
        from alpha.bei_rules import arb_limit_pct, describe_active_arb_rule, is_arb_hit

        # Must not raise NameError when trade_date is omitted
        pct = arb_limit_pct(1000.0)
        self.assertIn(pct, (7.0, 15.0))
        self.assertIsInstance(is_arb_hit(1000.0, 930.0), bool)

        meta = describe_active_arb_rule("2026-12-16")
        self.assertEqual(meta["arb_pct"], 7.0)
        self.assertEqual(meta["days_remaining"], 15)

        meta_default = describe_active_arb_rule()
        self.assertIsNotNone(meta_default["trade_date"])

    def test_stockbit_cron_revocation_sets_needs_renewal_and_clears_on_rotation(self) -> None:
        from alpha.db import init_db, tx
        from alpha.stockbit_cron_session import (
            get_cron_stockbit_session_status,
            load_cron_stockbit_tokens,
            record_cron_stockbit_error,
            save_cron_stockbit_tokens,
        )
        import routers.fcm as fcm_mod

        now = int(time.time())
        expired_acc = _jwt_with_exp(now - 3600, "acc_exp")
        future_ref = _jwt_with_exp(now + 4 * 86400, "ref_future")
        fresh_acc = _jwt_with_exp(now + 24 * 3600, "acc_new")
        fresh_ref = _jwt_with_exp(now + 7 * 86400, "ref_new")

        with mock.patch.dict(
            os.environ,
            {
                "STOCKBIT_ACCESS_TOKEN": expired_acc,
                "STOCKBIT_REFRESH_TOKEN": future_ref,
                "ALPHA_DB_PATH": str(self.db_path),
            },
            clear=False,
        ):
            # 1) Fallback inference from LIVE_SCAN run_log when no explicit health row exists yet
            init_db(self.db_path)
            with tx(self.db_path) as cx:
                cx.execute(
                    "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES ('LIVE_SCAN', '2026-12-16T17:30:00+07:00', '2026-12-16T17:34:00+07:00', ?)",
                    (json.dumps({"status": "OK", "stockbit_stop_reason": "TOKEN_EXPIRED"}),),
                )
            st_inferred = get_cron_stockbit_session_status(db_path=self.db_path)
            self.assertTrue(st_inferred["revoked"])
            self.assertEqual(st_inferred["lastError"], "TOKEN_EXPIRED")
            self.assertTrue(st_inferred["needsRenewalSoon"])

            # 2) Explicit record_cron_stockbit_error + FCM push message check
            _, _, seed_key = load_cron_stockbit_tokens(db_path=self.db_path)
            self.assertTrue(record_cron_stockbit_error(seed_key, "TOKEN_EXPIRED", db_path=self.db_path))
            st_rev = get_cron_stockbit_session_status(db_path=self.db_path)
            self.assertTrue(st_rev["revoked"])
            self.assertTrue(st_rev["needsRenewalSoon"])

            sent: list[dict] = []

            class _FakeFcm:
                def is_configured(self) -> bool:
                    return True

                def send_to_all(self, *, title: str, body: str, data: dict) -> dict:
                    sent.append({"title": title, "body": body, "data": data})
                    return {"sent": 1}

            fcm_mod._TOKEN_EXPIRY_ALERT_DAY = None
            fcm_mod._maybe_send_stockbit_renewal_push(_FakeFcm(), "2026-12-16T18:00:00+07:00")
            self.assertEqual(len(sent), 1)
            self.assertIn("ditolak/terotasi", sent[0]["body"])

            # 3) Rotating & saving fresh tokens clears revoked state
            self.assertTrue(
                save_cron_stockbit_tokens(
                    seed_key,
                    access_token=fresh_acc,
                    refresh_token=fresh_ref,
                    db_path=self.db_path,
                )
            )
            st_ok = get_cron_stockbit_session_status(db_path=self.db_path)
            self.assertFalse(st_ok["revoked"])
            self.assertIsNone(st_ok["lastError"])
            self.assertTrue(st_ok["accessValid"])
            self.assertFalse(st_ok["needsRenewalSoon"])

    def test_fundamental_snapshot_archiving_and_warehouse_status(self) -> None:
        from alpha.db import get_conn, init_db
        from alpha.warehouse import get_warehouse_status, save_fundamental_snapshot

        init_db(self.db_path)
        self.assertFalse(
            save_fundamental_snapshot(
                "2026-12-16",
                "BBCA",
                {"provider": "fallback_empty", "per": None},
                db_path=self.db_path,
            )
        )
        saved = save_fundamental_snapshot(
            "2026-12-16",
            "bbca.jk",
            {
                "provider": "yahoo_finance",
                "per": 18.5,
                "forwardPer": 16.2,
                "pbv": 4.1,
                "roePct": 21.4,
                "derRatio": 0.45,
                "dividendYieldPct": 3.1,
                "npmPct": 41.2,
                "fcfYieldPct": 5.8,
                "marketCapIdr": 1_100_000_000_000_000.0,
            },
            db_path=self.db_path,
        )
        self.assertTrue(saved)

        row = get_conn(self.db_path).execute(
            "SELECT * FROM daily_fundamental_snapshots WHERE trade_date='2026-12-16' AND ticker='BBCA'"
        ).fetchone()
        self.assertIsNotNone(row)
        self.assertAlmostEqual(float(row["per"]), 18.5, places=3)
        self.assertAlmostEqual(float(row["roe_pct"]), 21.4, places=3)

        wh = get_warehouse_status(db_path=self.db_path)
        self.assertEqual(wh["fundamental_snapshots_rows"], 1)
        self.assertEqual(wh["latest_fundamental_date"], "2026-12-16")
        self.assertIsNotNone(wh["disk_health"])
        self.assertIn("usedPct", wh["disk_health"])

    def test_ops_health_and_consistent_sqlite_backup_gz(self) -> None:
        from alpha.db import init_db, tx
        from alpha.ops_health import create_consistent_sqlite_backup_gz, get_ops_health

        init_db(self.db_path)
        with tx(self.db_path) as cx:
            cx.execute(
                "INSERT INTO prices (ticker, date, open, high, low, close, volume) VALUES ('BBCA', '2026-12-16', 9000, 9100, 8950, 9050, 123456)"
            )

        health = get_ops_health(db_path=self.db_path)
        self.assertEqual(health["status"], "OK")
        self.assertIn(health["overallStatus"], ("OK", "WARN", "DEGRADED"))
        self.assertIn("alpha", health["diskHealth"]["dbSizesMb"])

        # Non-whitelisted DB targets must be rejected
        for forbidden in ("stockbit_cron_session", "cache", "../etc/passwd"):
            with self.assertRaises(ValueError):
                create_consistent_sqlite_backup_gz(forbidden, db_path=self.db_path)

        gz_path, dl_name = create_consistent_sqlite_backup_gz("alpha", db_path=self.db_path)
        try:
            self.assertTrue(dl_name.startswith("sahambot-alpha-"))
            self.assertTrue(dl_name.endswith(".db.gz"))
            raw_db = Path(self._tmp.name) / "restored.db"
            with gzip.open(gz_path, "rb") as f_in:
                raw_db.write_bytes(f_in.read())
            c = sqlite3.connect(str(raw_db))
            try:
                self.assertEqual(c.execute("PRAGMA integrity_check").fetchone()[0], "ok")
                cnt = c.execute("SELECT COUNT(*) FROM prices WHERE ticker='BBCA'").fetchone()[0]
                self.assertEqual(cnt, 1)
            finally:
                c.close()
        finally:
            gz_path.unlink(missing_ok=True)

    def test_admin_ops_health_and_backup_db_endpoints(self) -> None:
        from alpha.db import init_db
        from main import create_app

        init_db(self.db_path)
        with mock.patch.dict(
            os.environ,
            {
                "SAHAMBOT_API_KEY": "user-key",
                "SAHAMBOT_ADMIN_API_KEY": "admin-key",
                "ALPHA_DB_PATH": str(self.db_path),
            },
            clear=False,
        ):
            app = create_app()
            client = TestClient(app)

            # User key rejected -> 403
            self.assertEqual(client.get("/admin/ops-health", headers={"X-API-Key": "user-key"}).status_code, 403)
            self.assertEqual(client.get("/admin/backup-db?name=alpha", headers={"X-API-Key": "user-key"}).status_code, 403)

            # Admin key -> 200
            r_health = client.get("/admin/ops-health", headers={"X-Admin-Key": "admin-key"})
            self.assertEqual(r_health.status_code, 200)
            self.assertEqual(r_health.json()["status"], "OK")
            self.assertIn("diskHealth", r_health.json())

            # Invalid DB name -> 400
            r_bad = client.get("/admin/backup-db?name=stockbit_cron_session", headers={"X-Admin-Key": "admin-key"})
            self.assertEqual(r_bad.status_code, 400)

            # Valid DB backup -> 200 gzipped SQLite
            r_bak = client.get("/admin/backup-db?name=alpha", headers={"X-Admin-Key": "admin-key"})
            self.assertEqual(r_bak.status_code, 200)
            raw_bytes = gzip.decompress(r_bak.content)
            self.assertTrue(raw_bytes.startswith(b"SQLite format 3\x00"))

    def test_fcm_ops_health_push_dedup(self) -> None:
        import routers.fcm as fcm_mod

        sent: list[dict] = []

        class _FakeFcm:
            def is_configured(self) -> bool:
                return True

            def send_to_all(self, *, title: str, body: str, data: dict) -> dict:
                sent.append({"title": title, "body": body, "data": data})
                return {"sent": 1}

        fcm_mod._OPS_HEALTH_ALERT_DAY = None
        with mock.patch(
            "alpha.ops_health.get_volume_disk_health",
            return_value={"diskWarning": True, "usedPct": 86.2, "freeMb": 140.0},
        ):
            fcm_mod._maybe_send_ops_health_push(_FakeFcm(), "2026-12-26T08:30:00+07:00")
            fcm_mod._maybe_send_ops_health_push(_FakeFcm(), "2026-12-26T17:30:00+07:00")
        self.assertEqual(len(sent), 1)
        self.assertIn("86%", sent[0]["body"])
        self.assertIn("ARB 7%", sent[0]["body"])

    def test_server_env_stockbit_auto_refresh_persists_across_restarts_without_leaking_tokens(self) -> None:
        import httpx
        from cache import TTLCache
        from main import create_app
        from stockbit_provider import StockbitProvider
        from alpha.stockbit_cron_session import get_cron_stockbit_session_status

        now = int(time.time())
        expired_env_acc = _jwt_with_exp(now - 3600, "env_acc_old")
        valid_env_ref = _jwt_with_exp(now + 5 * 86400, "env_ref_old")
        rotated_acc = _jwt_with_exp(now + 24 * 3600, "env_acc_rotated")
        rotated_ref = _jwt_with_exp(now + 7 * 86400, "env_ref_rotated")
        client_expired_acc = _jwt_with_exp(now - 600, "client_only_exp")

        refresh_calls = 0
        seen_auth_headers: list[str] = []

        def handler(request: httpx.Request) -> httpx.Response:
            nonlocal refresh_calls
            if request.url.path == "/login/refresh":
                refresh_calls += 1
                self.assertEqual(request.headers.get("Authorization"), f"Bearer {valid_env_ref}")
                return httpx.Response(
                    200,
                    json={"access_token": rotated_acc, "refresh_token": rotated_ref},
                )
            seen_auth_headers.append(str(request.headers.get("Authorization") or ""))
            if request.url.path.startswith("/marketdetectors/"):
                return httpx.Response(200, json={"data": {"bandar_detector": {"broker_accdist": "Acc", "top3": {"accdist": "Acc"}}}})
            if request.url.path.startswith("/company-price-feed/v2/orderbook/companies/"):
                return httpx.Response(200, json={"data": {"bid": [{"price": "9000", "volume": "100"}], "offer": [{"price": "9025", "volume": "80"}]}})
            if request.url.path.startswith("/keystats/ratio/v1/"):
                return httpx.Response(200, json={"data": {"closure_fin_items_results": []}})
            return httpx.Response(404)

        with mock.patch.dict(
            os.environ,
            {
                "SAHAMBOT_API_KEY": "user-key",
                "STOCKBIT_ACCESS_TOKEN": expired_env_acc,
                "STOCKBIT_REFRESH_TOKEN": valid_env_ref,
                "ALPHA_DB_PATH": str(self.db_path),
            },
            clear=False,
        ):
            # 1) First boot: GET /api/stockbit/status auto-refreshes expired env token silently (zero raw token leak)
            prov1 = StockbitProvider(
                cache=TTLCache(default_ttl=900.0),
                http_client=httpx.Client(transport=httpx.MockTransport(handler), base_url="https://exodus.stockbit.com"),
                min_interval_sec=0.0,
            )
            client1 = TestClient(create_app(stockbit_provider=prov1, api_key="user-key"))
            r_st = client1.get("/api/stockbit/status", headers={"X-API-Key": "user-key"})
            self.assertEqual(r_st.status_code, 200)
            st_json = r_st.json()
            self.assertTrue(st_json["valid"])
            self.assertEqual(st_json["source"], "env")
            self.assertIsNone(st_json.get("refreshedTokens"))
            self.assertNotIn(rotated_acc, r_st.text)
            self.assertNotIn(rotated_ref, r_st.text)
            self.assertEqual(refresh_calls, 1)

            # Cron session status reflects persisted rotated token immediately
            cron_st = get_cron_stockbit_session_status(db_path=self.db_path)
            self.assertTrue(cron_st["persisted"])
            self.assertTrue(cron_st["accessValid"])
            self.assertTrue(cron_st["refreshValid"])
            self.assertFalse(cron_st["revoked"])

            # 2) Simulated Fly.io restart (brand new StockbitProvider instance):
            #    uses persisted rotated token directly with ZERO extra /login/refresh calls!
            prov2 = StockbitProvider(
                cache=TTLCache(default_ttl=900.0),
                http_client=httpx.Client(transport=httpx.MockTransport(handler), base_url="https://exodus.stockbit.com"),
                min_interval_sec=0.0,
            )
            client2 = TestClient(create_app(stockbit_provider=prov2, api_key="user-key"))
            r_enr = client2.get("/api/stocks/BBCA/stockbit", headers={"X-API-Key": "user-key"})
            self.assertEqual(r_enr.status_code, 200)
            self.assertTrue(r_enr.json()["available"])
            self.assertIsNone(r_enr.json().get("refreshedTokens"))
            self.assertNotIn(rotated_acc, r_enr.text)
            self.assertEqual(refresh_calls, 1)
            self.assertTrue(all(h == f"Bearer {rotated_acc}" for h in seen_auth_headers))

            # 3) Strict client isolation: caller with own expired X-Stockbit-Token never uses server refresh token
            r_cli = client2.get(
                "/api/stockbit/status",
                headers={"X-API-Key": "user-key", "X-Stockbit-Token": client_expired_acc},
            )
            self.assertEqual(r_cli.status_code, 200)
            self.assertFalse(r_cli.json()["valid"])
            self.assertEqual(r_cli.json()["source"], "header")
            self.assertEqual(refresh_calls, 1)




class ReactiveRefreshAndShadowV2HardeningTests(unittest.TestCase):
    def test_apply_reactive_refresh_keeps_active_token_when_sqlite_save_fails(self):
        from unittest.mock import patch
        from stockbit_provider import StockbitProvider

        provider = StockbitProvider()
        rotated = {"accessToken": "fresh-rotated-jwt", "refreshToken": "new-ref", "expiresAt": 9999999999}
        with patch("alpha.stockbit_cron_session.save_cron_stockbit_tokens", return_value=False):
            refreshed_out, fallback_tok = provider._apply_reactive_refresh(
                rotated,
                effective_refresh="old-ref",
                caller_explicit_refresh=False,
                server_mode=False,
                dev_id="",
                env_seed_key="env-seed-1",
            )
        self.assertIsNone(refreshed_out)
        self.assertEqual(fallback_tok, "fresh-rotated-jwt")

    def test_apply_reactive_refresh_returns_none_when_sqlite_save_succeeds(self):
        from unittest.mock import patch
        from stockbit_provider import StockbitProvider

        provider = StockbitProvider()
        rotated = {"accessToken": "fresh-rotated-jwt", "refreshToken": "new-ref", "expiresAt": 9999999999}
        with patch("alpha.stockbit_cron_session.save_cron_stockbit_tokens", return_value=True):
            refreshed_out, fallback_tok = provider._apply_reactive_refresh(
                rotated,
                effective_refresh="old-ref",
                caller_explicit_refresh=False,
                server_mode=False,
                dev_id="",
                env_seed_key="env-seed-1",
            )
        self.assertIsNone(refreshed_out)
        self.assertIsNone(fallback_tok)

    def test_reactive_refresh_records_revocation_error_for_env_seed_key(self):
        from unittest.mock import patch
        from stockbit_provider import CIRCUIT_TOKEN_EXPIRED, StockbitProvider

        provider = StockbitProvider()
        recorded = []
        with patch.object(provider, "refresh_access_token", return_value=(None, CIRCUIT_TOKEN_EXPIRED)), patch(
            "alpha.stockbit_cron_session.record_cron_stockbit_error",
            side_effect=lambda seed, err: recorded.append((seed, err)),
        ):
            refreshed_out, did_refresh = provider._try_reactive_refresh(
                CIRCUIT_TOKEN_EXPIRED,
                "stale-refresh",
                False,
                can_refresh=True,
                env_seed_key="env-seed-revoked",
            )
        self.assertIsNone(refreshed_out)
        self.assertTrue(did_refresh)
        self.assertEqual(recorded, [("env-seed-revoked", CIRCUIT_TOKEN_EXPIRED)])


if __name__ == "__main__":
    unittest.main()
