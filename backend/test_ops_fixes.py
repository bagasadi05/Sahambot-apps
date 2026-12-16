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


if __name__ == "__main__":
    unittest.main()
