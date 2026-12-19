"""Tests for Wave 1 & Wave 2 operational, alpha, security, and tooling improvements."""

from __future__ import annotations

import base64
import json
import os
import sys
import tempfile
import threading
import time
import unittest
from pathlib import Path
from unittest import mock

import httpx
from fastapi.testclient import TestClient

REPO_ROOT = Path(__file__).resolve().parent.parent
BACKEND_DIR = REPO_ROOT / "backend"
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))
if str(REPO_ROOT / "scripts") not in sys.path:
    sys.path.insert(0, str(REPO_ROOT / "scripts"))


def _b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def _int_to_b64url(val: int) -> str:
    length = (val.bit_length() + 7) // 8 or 1
    return _b64url(val.to_bytes(length, "big"))


class TestBeiRules2027Overrides(unittest.TestCase):
    def test_symmetric_override_matches_ara_tiers(self) -> None:
        from alpha.bei_rules import arb_limit_pct, describe_active_arb_rule

        with mock.patch.dict(os.environ, {"BEI_ARB_PCT_OVERRIDE": "SYMMETRIC"}, clear=False):
            self.assertEqual(arb_limit_pct(150.0, trade_date="2027-01-04"), 35.0)
            self.assertEqual(arb_limit_pct(1000.0, trade_date="2027-01-04"), 25.0)
            self.assertEqual(arb_limit_pct(9000.0, trade_date="2027-01-04"), 20.0)
            meta = describe_active_arb_rule("2027-01-04")
            self.assertEqual(meta["mode"], "SYMMETRIC")
            self.assertEqual(meta["rule"], "ENV_OVERRIDE_SYMMETRIC")

    def test_arb7_end_date_override_extends_window(self) -> None:
        from alpha.bei_rules import arb_limit_pct, describe_active_arb_rule

        env = {"BEI_ARB_PCT_OVERRIDE": "", "BEI_ARB_7_END_DATE_OVERRIDE": "2027-03-31"}
        with mock.patch.dict(os.environ, env, clear=False):
            self.assertEqual(arb_limit_pct(1000.0, trade_date="2027-01-15"), 7.0)
            meta = describe_active_arb_rule("2027-01-15")
            self.assertEqual(meta["arb_pct"], 7.0)
            self.assertEqual(meta["effective_window"], "2026-10-19..2027-03-31")
            self.assertGreater(meta["days_remaining"], 60)


class TestGeminiTransientRetryAndCatalystReaudit(unittest.TestCase):
    def test_gemini_retries_503_with_backoff_then_succeeds(self) -> None:
        from gemini_ai import GeminiRestClient

        calls = {"n": 0}
        sleeps: list[float] = []

        def handler(request: httpx.Request) -> httpx.Response:
            calls["n"] += 1
            if calls["n"] <= 2:
                return httpx.Response(503, json={"error": {"message": "Service unavailable"}})
            return httpx.Response(
                200,
                json={"candidates": [{"content": {"parts": [{"text": '{"ok": true}'}]}}]},
            )

        http = httpx.Client(transport=httpx.MockTransport(handler))
        try:
            client = GeminiRestClient(
                api_key="test-key",
                http_client=http,
                max_retries_per_model=2,
                retry_base_delay_sec=0.5,
                sleeper=sleeps.append,
            )
            res = client.generate("sys", "usr", expect_json=True)
            self.assertEqual(res["text"], '{"ok": true}')
            self.assertEqual(calls["n"], 3)
            self.assertEqual(sleeps, [0.5])
        finally:
            http.close()

    def test_catalyst_reaudit_upgrades_fallback_rows(self) -> None:
        from alpha.catalyst_auditor import (
            audit_ticker_catalyst,
            get_cached_catalyst_audit,
            reaudit_fallback_catalyst_audits,
        )
        from alpha.db import init_db

        with tempfile.TemporaryDirectory() as tmp:
            db_path = Path(tmp) / "alpha.db"
            init_db(db_path)

            # First audit without Gemini -> heuristic fallback
            first = audit_ticker_catalyst("BBCA", gemini_client=None, db_path=db_path)
            self.assertEqual(first["auditSource"], "heuristic_fallback")

            class _FakeGemini:
                def is_configured(self) -> bool:
                    return True

                def generate(self, **kwargs):
                    return {
                        "model": "gemini-3.8-flash",
                        "text": json.dumps(
                            {
                                "verdict": "SUPPORTIVE",
                                "confidencePct": 78,
                                "sentimentBias": "BULLISH",
                                "bullPoints": ["Arus dana asing positif"],
                                "bearPoints": ["Valuasi premium"],
                                "riskFlags": [],
                                "catalystSummary": "Katalis mendukung tren akumulasi.",
                            }
                        ),
                    }

            res = reaudit_fallback_catalyst_audits(
                gemini_client=_FakeGemini(),
                lookback_days=7,
                limit=10,
                db_path=db_path,
            )
            self.assertEqual(res["status"], "OK")
            self.assertEqual(res["upgraded"], 1)
            self.assertEqual(res["stillFallback"], 0)

            upgraded = get_cached_catalyst_audit("BBCA", db_path=db_path)
            self.assertIsNotNone(upgraded)
            self.assertEqual(upgraded["auditSource"], "gemini")
            self.assertEqual(upgraded["verdict"], "SUPPORTIVE")


class TestIpotFastFailAndCooldown(unittest.TestCase):
    def test_ipot_fast_fail_502_single_attempt(self) -> None:
        from alpha.ipot_collector import fetch_ipot_broker_summary

        calls = {"n": 0}

        def handler(request: httpx.Request) -> httpx.Response:
            calls["n"] += 1
            return httpx.Response(502, text="Bad Gateway")

        with httpx.Client(transport=httpx.MockTransport(handler)) as http:
            res = fetch_ipot_broker_summary(
                "BBCA",
                "2026-12-18",
                max_attempts=3,
                fast_fail_on_5xx=True,
                client=http,
            )
        self.assertIsNone(res)
        self.assertEqual(calls["n"], 1)

    def test_warehouse_ipot_cooldown_skips_second_run(self) -> None:
        from alpha.db import init_db
        from alpha.market_data import cache_prices
        from alpha.warehouse import capture_daily_warehouse, reset_ipot_cooldown

        reset_ipot_cooldown()
        with tempfile.TemporaryDirectory() as tmp:
            db_path = Path(tmp) / "alpha.db"
            init_db(db_path)
            for tk in ("BBCA", "TLKM", "ASII"):
                cache_prices(
                    tk,
                    [
                        {"timestamp": "2026-12-17", "open": 1000, "high": 1020, "low": 990, "close": 1000, "volume": 1000000},
                        {"timestamp": "2026-12-18", "open": 1005, "high": 1030, "low": 995, "close": 1015, "volume": 1100000},
                    ],
                    db_path=db_path,
                )
            with mock.patch("alpha.warehouse.fetch_ipot_broker_summary", return_value=None) as m_ipot:
                s1 = capture_daily_warehouse(
                    ["BBCA", "TLKM", "ASII"],
                    db_path=db_path,
                    capture_ipot=True,
                    capture_macro=False,
                    capture_news=False,
                )
                self.assertTrue(s1["ipot_circuit_broken"])
                self.assertEqual(m_ipot.call_count, 2)  # tripped at 2 consecutive failures

                # Second call immediately skips due to active process cooldown
                m_ipot.reset_mock()
                s2 = capture_daily_warehouse(
                    ["BBCA", "TLKM", "ASII"],
                    db_path=db_path,
                    capture_ipot=True,
                    capture_macro=False,
                    capture_news=False,
                )
                self.assertTrue(s2["ipot_circuit_broken"])
                self.assertEqual(m_ipot.call_count, 0)
        reset_ipot_cooldown()


class TestHold20dAndStockbitBackfill(unittest.TestCase):
    def test_exit_replay_hold_20d_and_hold_20d_sl10(self) -> None:
        from alpha.exit_replay import simulate_exit_detailed

        bars = [
            {"timestamp": f"2026-11-{i + 1:02d}", "open": 1000, "high": 1050, "low": 920, "close": 1020 + i * 5}
            for i in range(20)
        ]
        # Intraday low dipped below 950 SL, but hold_20d ignores intraday SL and holds to day 20
        h20 = simulate_exit_detailed("hold_20d", 1000.0, 950.0, 1080.0, 30.0, bars)
        self.assertTrue(h20["closed"])
        self.assertEqual(h20["holding_days"], 20)
        self.assertEqual(h20["close_reason"], "HOLD_20D_MATURED")
        self.assertGreater(h20["net_return_pct"], 0.0)

        # Close-confirmed SL -10% triggers when close <= 900
        sl_bars = [
            {"timestamp": "2026-11-01", "open": 1000, "high": 1010, "low": 880, "close": 950},  # intraday only -> hold
            {"timestamp": "2026-11-02", "open": 950, "high": 960, "low": 890, "close": 895},   # close <= 900 -> exit
        ]
        sl10 = simulate_exit_detailed("hold_20d_sl10", 1000.0, 950.0, 1080.0, 30.0, sl_bars)
        self.assertTrue(sl10["closed"])
        self.assertEqual(sl10["holding_days"], 2)
        self.assertEqual(sl10["close_reason"], "CLOSE_SL_10PCT")

    def test_backfill_missing_stockbit_snapshots(self) -> None:
        from alpha.daily_live_scan import backfill_missing_stockbit_snapshots
        from alpha.db import get_conn, init_db, tx

        with tempfile.TemporaryDirectory() as tmp:
            db_path = Path(tmp) / "alpha.db"
            init_db(db_path)
            with tx(db_path) as cx:
                cx.execute(
                    """
                    INSERT INTO signal_log (signal_date, ticker, source, engine_version, decision, score_final)
                    VALUES ('2026-12-18', 'BBCA', 'LIVE', 'v1', 'BUY', 82.0),
                           ('2026-12-18', 'TLKM', 'LIVE', 'v1', 'HOLD', 65.0)
                    """
                )
                bbca_id = cx.execute("SELECT id FROM signal_log WHERE ticker='BBCA'").fetchone()[0]
                cx.execute(
                    "INSERT INTO broker_snapshot (signal_id, ticker, signal_date, snapshot_json) VALUES (?,?,?,?)",
                    (bbca_id, "BBCA", "2026-12-18", '{"available": true}'),
                )

            class _FakeStockbit:
                def __init__(self) -> None:
                    self.seen: list[str] = []

                def get_enrichment(self, ticker: str, **kwargs):
                    self.seen.append(ticker)
                    return {"available": True, "bandar": {"status": "ACCUM"}}

            sb = _FakeStockbit()
            res = backfill_missing_stockbit_snapshots(sb, signal_date="2026-12-18", db_path=db_path)
            self.assertEqual(res["status"], "OK")
            self.assertEqual(res["missingFound"], 1)
            self.assertEqual(res["saved"], 1)
            self.assertEqual(sb.seen, ["TLKM"])
            cnt = get_conn(db_path).execute("SELECT COUNT(*) FROM broker_snapshot").fetchone()[0]
            self.assertEqual(cnt, 2)


class TestPostFreezeAndMlV3Pipeline(unittest.TestCase):
    def test_veto_to_position_sizing(self) -> None:
        from alpha.post_freeze_gate import compute_veto_position_sizing

        blocked = compute_veto_position_sizing(10_000_000, hard_vetoes=["ILLIQUID"])
        self.assertTrue(blocked["blocked"])
        self.assertEqual(blocked["exposureMultiplier"], 0.0)
        self.assertEqual(blocked["recommendedAllocationIdr"], 0.0)

        sized = compute_veto_position_sizing(
            10_000_000,
            regime_ihsg="BEARISH",
            soft_risk_flags=["OVERBOUGHT_RSI"],
        )
        self.assertFalse(sized["blocked"])
        self.assertAlmostEqual(sized["exposureMultiplier"], 0.40, places=3)
        self.assertAlmostEqual(sized["recommendedAllocationIdr"], 4_000_000.0, places=1)

    def test_ml_v3_pit_features_and_readiness(self) -> None:
        from alpha.db import init_db, tx
        from alpha.ml_v3_pipeline import (
            build_ml_v3_dataset,
            export_ml_v3_dataset_csv,
            extract_pit_warehouse_features,
            get_ml_v3_readiness,
        )
        from alpha.ml_shadow import init_ml_shadow_tables
        from alpha.warehouse import init_warehouse_tables, save_fundamental_snapshot

        with tempfile.TemporaryDirectory() as tmp:
            db_path = Path(tmp) / "alpha.db"
            init_db(db_path)
            init_warehouse_tables(db_path)
            init_ml_shadow_tables(db_path)

            save_fundamental_snapshot(
                "2026-12-15",
                "BBCA",
                {"provider": "yahoo", "per": 20.0, "pbv": 4.0, "roePct": 21.5, "derRatio": 0.4},
                db_path=db_path,
            )
            # Future snapshot that MUST NOT leak into 2026-12-16 PIT features
            save_fundamental_snapshot(
                "2026-12-20",
                "BBCA",
                {"provider": "yahoo", "per": 5.0, "pbv": 1.0, "roePct": 99.0},
                db_path=db_path,
            )
            with tx(db_path) as cx:
                cx.execute(
                    """
                    INSERT INTO daily_broker_flow
                    (trade_date, ticker, total_value, foreign_net, top3_concentration, foreign_net_ratio,
                     foreign_broker_net, retail_broker_net, source)
                    VALUES ('2026-12-16', 'BBCA', 1000000, 200000, 0.25, 0.20, 300000, -100000, 'stockbit')
                    """
                )
                cx.execute(
                    """
                    INSERT INTO ml_shadow_predictions
                    (signal_date, ticker, model_version, model_sha256, raw_rank_score, cs_rank_pct,
                     calibrated_beat_prob, conformal_p10_pct, conformal_p90_pct, shadow_tier,
                     outcome_20d, excess_20d, outcome_status)
                    VALUES ('2026-12-16', 'BBCA', 'v2.1', 'sha256-test', 0.85, 0.95, 0.68, -4.0, 12.0,
                            'TOP_ALPHA', 6.5, 4.2, 'DONE')
                    """
                )

            feats = extract_pit_warehouse_features("BBCA", "2026-12-16", db_path=db_path)
            self.assertAlmostEqual(feats["wh_per_inv"], 0.05, places=4)
            self.assertAlmostEqual(feats["wh_roe_pct"], 21.5, places=2)  # NOT 99.0 from future!
            self.assertAlmostEqual(feats["wh_top3_conc_1d"], 0.25, places=4)
            self.assertAlmostEqual(feats["wh_foreign_vs_retail_div"], 0.40, places=4)

            readiness = get_ml_v3_readiness(db_path=db_path)
            self.assertFalse(readiness["readyToTrain"])
            self.assertEqual(readiness["status"], "COLLECTING")
            self.assertEqual(readiness["coverageDays"]["fundamentals"], 2)

            ds = build_ml_v3_dataset(db_path=db_path, only_mature=True)
            self.assertEqual(len(ds), 1)
            csv_out = Path(tmp) / "ml_v3.csv"
            exp = export_ml_v3_dataset_csv(csv_out, db_path=db_path)
            self.assertEqual(exp["rows"], 1)
            self.assertTrue(csv_out.is_file())


class TestFirebaseAuthAndAsyncCronEndpoints(unittest.TestCase):
    def _make_rsa_keypair_and_jwt(self, payload: dict, kid: str = "test-kid-1") -> tuple[str, dict]:
        from cryptography.hazmat.primitives import hashes
        from cryptography.hazmat.primitives.asymmetric import padding, rsa

        priv = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        pub_nums = priv.public_key().public_numbers()
        jwks = {
            "keys": [
                {
                    "kty": "RSA",
                    "alg": "RS256",
                    "use": "sig",
                    "kid": kid,
                    "n": _int_to_b64url(pub_nums.n),
                    "e": _int_to_b64url(pub_nums.e),
                }
            ]
        }
        header_b64 = _b64url(json.dumps({"alg": "RS256", "typ": "JWT", "kid": kid}).encode("utf-8"))
        payload_b64 = _b64url(json.dumps(payload).encode("utf-8"))
        signing_input = f"{header_b64}.{payload_b64}".encode("ascii")
        sig = priv.sign(signing_input, padding.PKCS1v15(), hashes.SHA256())
        token = f"{header_b64}.{payload_b64}.{_b64url(sig)}"
        return token, jwks

    def test_firebase_app_check_rs256_verification(self) -> None:
        from firebase_auth import FirebaseAuthError, FirebaseTokenVerifier

        now = int(time.time())
        valid_jwt, jwks = self._make_rsa_keypair_and_jwt(
            {
                "iss": "https://firebaseappcheck.googleapis.com/123456789",
                "aud": ["projects/123456789", "projects/sahambot-test"],
                "sub": "1:123456789:android:abcdef",
                "iat": now - 10,
                "exp": now + 3600,
            }
        )
        expired_jwt, _ = self._make_rsa_keypair_and_jwt(
            {
                "iss": "https://firebaseappcheck.googleapis.com/123456789",
                "aud": ["projects/123456789"],
                "sub": "1:123456789:android:abcdef",
                "iat": now - 7200,
                "exp": now - 3600,
            }
        )

        http = httpx.Client(transport=httpx.MockTransport(lambda req: httpx.Response(200, json=jwks)))
        try:
            verifier = FirebaseTokenVerifier(
                project_id="sahambot-test",
                project_number="123456789",
                http_client=http,
            )
            claims = verifier.verify_app_check_token(valid_jwt)
            self.assertEqual(claims["sub"], "1:123456789:android:abcdef")

            with self.assertRaises(FirebaseAuthError):
                verifier.verify_app_check_token(expired_jwt)
        finally:
            http.close()

    def test_app_check_and_async_cron_live_scan(self) -> None:
        from firebase_auth import FirebaseAuthError, FirebaseTokenVerifier
        from main import create_app

        class _StubVerifier(FirebaseTokenVerifier):
            def verify_app_check_token(self, token: str):
                if token == "good-appcheck":
                    return {"sub": "app-1"}
                raise FirebaseAuthError("bad appcheck")

            def verify_id_token(self, token: str):
                if token == "good-id-token":
                    return {"sub": "user-1"}
                raise FirebaseAuthError("bad id token")

        app = create_app(api_key="test-api-key", firebase_verifier=_StubVerifier())
        client = TestClient(app)

        env = {
            "FIREBASE_APP_CHECK_REQUIRED": "true",
            "FIREBASE_AUTH_MODE": "required",
            "SAHAMBOT_ADMIN_API_KEY": "secret-admin",
        }
        with mock.patch.dict(os.environ, env, clear=False):
            # Missing App Check -> 401
            r1 = client.get("/api/shadow-v2/promotion-readiness", headers={"X-API-Key": "test-api-key"})
            self.assertEqual(r1.status_code, 401)

            # Valid App Check + Valid Firebase ID Token -> 200
            r2 = client.get(
                "/api/shadow-v2/promotion-readiness",
                headers={
                    "X-Firebase-AppCheck": "good-appcheck",
                    "Authorization": "Bearer good-id-token",
                },
            )
            self.assertEqual(r2.status_code, 200)
            self.assertIn("mlV3WarehouseReadiness", r2.json())

            # Async cron live-scan with admin key bypasses client App Check and returns 202
            done_evt = threading.Event()

            def _fake_scan(*args, **kwargs):
                done_evt.set()
                return {"status": "OK"}

            with mock.patch("alpha.daily_live_scan.run_daily_live_scan", side_effect=_fake_scan):
                r3 = client.post(
                    "/api/cron/live-scan?force=true&async_mode=true&limit=5",
                    headers={"X-Admin-Key": "secret-admin"},
                )
                self.assertEqual(r3.status_code, 202)
                self.assertEqual(r3.json()["status"], "accepted")
                self.assertEqual(r3.json()["statusUrl"], "/admin/live-scan-status")
                self.assertTrue(done_evt.wait(timeout=3.0))

    def test_cron_live_scan_idempotency_matches_camel_case_status(self) -> None:
        from routers.cron_alpha import _is_live_scan_already_done_today

        self.assertTrue(
            _is_live_scan_already_done_today(
                {"status": "OK", "latestLiveSignalDate": "2026-12-18"},
                "2026-12-18",
            )
        )
        self.assertTrue(
            _is_live_scan_already_done_today(
                {"status": "ok", "last_scan_date": "2026-12-18"},
                "2026-12-18",
            )
        )
        self.assertFalse(
            _is_live_scan_already_done_today(
                {"status": "ALERT", "latestLiveSignalDate": "2026-12-18"},
                "2026-12-18",
            )
        )


class TestSyncSyariahUniverseScript(unittest.TestCase):
    def test_sync_syariah_dry_run_and_apply(self) -> None:
        import sync_syariah_universe as ssu

        sample_universe = (
            '"""Header.\nContains 1 Syariah (DES OJK / ISSI / JII) and 1 Non-Syariah liquid.\n"""\n'
            "IDX_UNIVERSE = {\n"
            '    "BBCA": {"name": "BCA", "sector": "Financial Services", "board": "Utama", "isSyariah": False},\n'
            '    "TLKM": {"name": "Telkom", "sector": "Communication Services", "board": "Utama", "isSyariah": True},\n'
            '    "ASII": {"name": "Astra", "sector": "Industrials", "board": "Utama", "isSyariah": False},\n'
            "}\n"
        )
        with tempfile.TemporaryDirectory() as tmp:
            u_path = Path(tmp) / "idx_universe.py"
            csv_path = Path(tmp) / "des.csv"
            u_path.write_text(sample_universe, encoding="utf-8")
            csv_path.write_text("Kode,Nama\nASII,Astra\nBRIS,BSI\n", encoding="utf-8")

            loaded = ssu.load_syariah_tickers_from_file(csv_path)
            self.assertEqual(loaded, {"ASII", "BRIS"})

            dry = ssu.sync_idx_universe_file(loaded, universe_path=u_path, apply=False)
            self.assertEqual(dry["status"], "DRY_RUN")
            self.assertEqual(dry["promotedToSyariah"], ["ASII"])
            self.assertEqual(dry["demotedToNonSyariah"], ["TLKM"])
            self.assertEqual(dry["untrackedSyariahSample"], ["BRIS"])

            applied = ssu.sync_idx_universe_file(loaded, universe_path=u_path, apply=True)
            self.assertEqual(applied["status"], "APPLIED")
            new_text = u_path.read_text(encoding="utf-8")
            self.assertIn('"ASII": {"name": "Astra", "sector": "Industrials", "board": "Utama", "isSyariah": True}', new_text)
            self.assertIn('"TLKM": {"name": "Telkom", "sector": "Communication Services", "board": "Utama", "isSyariah": False}', new_text)
            self.assertIn("Contains 1 Syariah (DES OJK / ISSI / JII) and 2 Non-Syariah", new_text)


if __name__ == "__main__":
    unittest.main()
