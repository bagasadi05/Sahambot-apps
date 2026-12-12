"""Unit & API integration tests for Fase 4: Gemini Bull-vs-Bear Catalyst Auditor."""

from __future__ import annotations

import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from fastapi.testclient import TestClient


class _FakeGeminiClient:
    def __init__(self, response_text: str | None = None, *, raise_exc: Exception | None = None, configured: bool = True) -> None:
        self._text = response_text
        self._raise_exc = raise_exc
        self._configured = configured
        self.calls: list[tuple[str, str]] = []

    def is_configured(self) -> bool:
        return self._configured

    def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        expect_json: bool = True,
        temperature: float = 0.25,
    ) -> dict[str, str]:
        self.calls.append((system_prompt, user_prompt))
        if self._raise_exc is not None:
            raise self._raise_exc
        return {"text": self._text or "{}", "model": "gemini-test-flash"}


def _seed_sample_alpha_db(db_path: Path) -> None:
    from alpha.catalyst_auditor import init_catalyst_audit_tables
    from alpha.db import tx

    init_catalyst_audit_tables(db_path)
    with tx(db_path) as cx:
        cx.execute(
            """
            INSERT INTO ml_shadow_predictions (
                signal_date, ticker, model_version, model_sha256, raw_rank_score, cs_rank_pct,
                calibrated_beat_prob, conformal_p10_pct, conformal_p90_pct, shadow_tier,
                exposure_multiplier, regime_ihsg, entry_ref, close_sl10_ref, top_drivers_json,
                v1_decision, v1_score_final, outcome_status
            ) VALUES (
                '2026-12-11', 'ABMM', 'shadow_mono_lgb_v2.1', 'abc123', 0.85, 0.99,
                0.54, -11.2, 17.3, 'TOP_ALPHA_DEFENSIVE',
                0.25, 'BEARISH', 3850.0, 3465.0, ?, 'WAIT', 58.0, 'PENDING'
            )
            """,
            (
                json.dumps(
                    [
                        {"feature": "atr14_pct", "label": "Volatilitas ATR rendah (stabil)", "direction": "positive", "z_score": 1.6},
                        {"feature": "drawdown_60d", "label": "Dekat puncak 60 hari", "direction": "positive", "z_score": 1.1},
                        {"feature": "ret_20d", "label": "Momentum 20 hari negatif", "direction": "negative", "z_score": -0.5},
                    ]
                ),
            ),
        )
        cx.execute(
            """
            INSERT INTO ml_shadow_predictions (
                signal_date, ticker, model_version, model_sha256, raw_rank_score, cs_rank_pct,
                calibrated_beat_prob, conformal_p10_pct, conformal_p90_pct, shadow_tier,
                exposure_multiplier, regime_ihsg, entry_ref, close_sl10_ref, top_drivers_json,
                v1_decision, v1_score_final, outcome_status
            ) VALUES (
                '2026-12-11', 'TLKM', 'shadow_mono_lgb_v2.1', 'abc123', 0.40, 0.78,
                0.52, -11.2, 17.3, 'WATCH',
                0.25, 'BEARISH', 2100.0, 1890.0, '[]', 'WAIT', 52.0, 'PENDING'
            )
            """
        )
        cx.execute(
            """
            INSERT INTO daily_news_sentiment (
                trade_date, ticker, news_count, sentiment_score, pos_count, neg_count,
                event_tags_json, headlines_json, source
            ) VALUES (
                '2026-12-11', 'ABMM', 2, 0.65, 2, 0,
                '["DIVIDEND","EARNINGS"]', '["ABMM catat laba kuat dan siap tebar dividen"]', 'rss_lexicon_v1'
            )
            """
        )
        cx.execute(
            """
            INSERT INTO daily_broker_flow (
                trade_date, ticker, total_value, foreign_net, foreign_net_ratio,
                top3_buy_val, top3_sell_val, top3_net_val, top3_concentration,
                top5_concentration, foreign_broker_net, retail_broker_net,
                top_buyer_avg_price, source, raw_json
            ) VALUES (
                '2026-12-11', 'ABMM', 80000000000, 12500000000, 0.156,
                35000000000, 18000000000, 17000000000, 0.2125,
                0.25, 11000000000, -4000000000, 3840.0, 'stockbit',
                '{"brokerAccDist":"Big Acc"}'
            )
            """
        )
        cx.execute(
            """
            INSERT INTO daily_news_sentiment (
                trade_date, ticker, news_count, sentiment_score, pos_count, neg_count,
                event_tags_json, headlines_json, source
            ) VALUES (
                '2026-12-11', 'TLKM', 1, -0.75, 0, 1,
                '["DISTRESS_LEGAL"]', '["TLKM hadapi gugatan hukum besar"]', 'rss_lexicon_v1'
            )
            """
        )


class TestCatalystAuditor(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self._tmp.name) / "alpha_cat.db"
        _seed_sample_alpha_db(self.db_path)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_gemini_audit_parses_persists_and_caches_without_duplicate_calls(self) -> None:
        from alpha.catalyst_auditor import audit_ticker_catalyst, list_catalyst_audits
        from alpha.ml_shadow import get_ml_shadow_rankings, get_ml_shadow_ticker

        payload = json.dumps(
            {
                "verdict": "SUPPORTIVE",
                "sentimentBias": "BULLISH",
                "confidencePct": 76.4,
                "bullPoints": [
                    "Peringkat ML Shadow persentil 99% dengan volatilitas ATR rendah.",
                    "Arus asing net buy +Rp12,5M didukung akumulasi bandar (Big Acc).",
                    "Berita terbaru positif terkait laba dan potensi dividen.",
                ],
                "bearPoints": [
                    "Rezim IHSG masih BEARISH sehingga ukuran posisi wajib defensif 0.25x.",
                    "Rentang 20 hari tetap lebar (-11.2% s/d +17.3%).",
                ],
                "riskFlags": ["BEARISH_REGIME"],
                "catalystSummary": "ABMM unggul secara kuantitatif dan didukung akumulasi asing, namun wajib dibatasi ukuran posisinya karena IHSG BEARISH.",
            }
        )
        fake_gem = _FakeGeminiClient(payload)

        res1 = audit_ticker_catalyst("ABMM", gemini_client=fake_gem, db_path=self.db_path)
        self.assertEqual(res1["ticker"], "ABMM")
        self.assertEqual(res1["verdict"], "SUPPORTIVE")
        self.assertEqual(res1["sentimentBias"], "BULLISH")
        self.assertEqual(res1["auditSource"], "gemini")
        self.assertEqual(res1["geminiModel"], "gemini-test-flash")
        self.assertEqual(len(res1["bullPoints"]), 3)
        self.assertEqual(len(res1["bearPoints"]), 2)
        self.assertEqual(res1["riskFlags"], ["BEARISH_REGIME"])
        self.assertEqual(len(fake_gem.calls), 1)

        # Second call with force=False hits SQLite cache -> 0 extra Gemini calls!
        res2 = audit_ticker_catalyst("ABMM", gemini_client=fake_gem, force=False, db_path=self.db_path)
        self.assertEqual(len(fake_gem.calls), 1)
        self.assertEqual(res2["verdict"], "SUPPORTIVE")

        # Verify ML shadow ticker & rankings join cached catalyst audit cleanly
        tk_payload = get_ml_shadow_ticker("ABMM", db_path=self.db_path)
        self.assertIsNotNone(tk_payload["catalystAudit"])
        self.assertEqual(tk_payload["catalystAudit"]["verdict"], "SUPPORTIVE")

        rankings = get_ml_shadow_rankings(db_path=self.db_path)
        abmm_row = next(x for x in rankings["rankings"] if x["ticker"] == "ABMM")
        self.assertEqual(abmm_row["catalystVerdict"], "SUPPORTIVE")
        self.assertEqual(abmm_row["catalystBias"], "BULLISH")

        listed = list_catalyst_audits(db_path=self.db_path)
        self.assertEqual(listed["count"], 1)
        self.assertEqual(listed["audits"][0]["ticker"], "ABMM")

    def test_heuristic_fallback_on_gemini_failure_and_distress_avoid_verdict(self) -> None:
        from alpha.catalyst_auditor import audit_ticker_catalyst, run_top_catalyst_audits

        broken_gem = _FakeGeminiClient(raise_exc=RuntimeError("429 quota exceeded"))
        res_tlkm = audit_ticker_catalyst("TLKM", gemini_client=broken_gem, db_path=self.db_path)
        self.assertEqual(res_tlkm["auditSource"], "heuristic_fallback")
        self.assertEqual(res_tlkm["verdict"], "AVOID_CATALYST")
        self.assertIn("DISTRESS_LEGAL", res_tlkm["riskFlags"])
        self.assertTrue(len(res_tlkm["bearPoints"]) >= 1)

        # Batch Top-N runner audits remaining uncached top tickers cleanly
        batch = run_top_catalyst_audits(gemini_client=None, limit=5, db_path=self.db_path)
        self.assertEqual(batch["status"], "OK")
        self.assertEqual(batch["auditDate"], "2026-12-11")
        self.assertEqual(batch["audited"] + batch["skippedCached"], 2)

    def test_api_endpoints_auth_and_on_demand_catalyst_audit(self) -> None:
        from main import create_app

        fake_gem = _FakeGeminiClient(
            json.dumps(
                {
                    "verdict": "MIXED",
                    "sentimentBias": "NEUTRAL",
                    "confidencePct": 62.0,
                    "bullPoints": ["Skor ML kuat di top decile."],
                    "bearPoints": ["IHSG sedang BEARISH."],
                    "riskFlags": ["BEARISH_REGIME"],
                    "catalystSummary": "Sinyal berimbang dengan risiko pasar makro.",
                }
            )
        )
        with mock.patch.dict(
            os.environ,
            {
                "ALPHA_DB_PATH": str(self.db_path),
                "SAHAMBOT_ADMIN_API_KEY": "secret-admin",
            },
            clear=False,
        ):
            app = create_app(api_key="client-key", gemini_client=fake_gem)
            client = TestClient(app)

            # Unauth rejected
            self.assertEqual(client.get("/api/ml-shadow/catalysts").status_code, 401)
            self.assertEqual(
                client.post("/api/cron/catalyst-audit", headers={"X-API-Key": "client-key"}).status_code,
                403,
            )

            # Cron catalyst-audit runs with admin key
            r_cron = client.post(
                "/api/cron/catalyst-audit?limit=5",
                headers={"X-Admin-Key": "secret-admin"},
            )
            self.assertEqual(r_cron.status_code, 200)
            body_cron = r_cron.json()
            self.assertEqual(body_cron["status"], "ok")
            self.assertEqual(body_cron["result"]["geminiCount"], 2)

            # GET /api/ml-shadow/catalysts & /api/ml-shadow/catalyst/ABMM return cached audits
            r_list = client.get("/api/ml-shadow/catalysts", headers={"X-API-Key": "client-key"})
            self.assertEqual(r_list.status_code, 200)
            self.assertEqual(r_list.json()["count"], 2)

            r_tk = client.get("/api/ml-shadow/catalyst/ABMM", headers={"X-API-Key": "client-key"})
            self.assertEqual(r_tk.status_code, 200)
            self.assertEqual(r_tk.json()["audit"]["verdict"], "MIXED")

            # POST /api/ml-shadow/catalyst/ABMM/audit?force=true refreshes on-demand
            r_post = client.post(
                "/api/ml-shadow/catalyst/ABMM/audit?force=true",
                headers={"X-API-Key": "client-key"},
            )
            self.assertEqual(r_post.status_code, 200)
            self.assertEqual(r_post.json()["audit"]["auditSource"], "gemini")

            # GET /api/ml-shadow/ticker/ABMM embeds catalystAudit in 1 roundtrip
            r_shadow = client.get("/api/ml-shadow/ticker/ABMM", headers={"X-API-Key": "client-key"})
            self.assertEqual(r_shadow.status_code, 200)
            self.assertEqual(r_shadow.json()["catalystAudit"]["verdict"], "MIXED")


    def test_v23_8_normalize_gemini_audit_snake_case_risk_flags_and_nan_confidence(self) -> None:
        from alpha.catalyst_auditor import _normalize_gemini_audit

        fallback = {
            "verdict": "MIXED",
            "sentimentBias": "NEUTRAL",
            "confidencePct": 55.0,
            "bullPoints": ["Bull fallback"],
            "bearPoints": ["Bear fallback"],
            "riskFlags": ["FALLBACK_FLAG"],
            "catalystSummary": "Fallback summary",
        }
        parsed = {
            "verdict": "CAUTION",
            "sentiment_bias": "BEARISH",
            "confidence_pct": float("nan"),
            "bull_points": ["Valuasi murah"],
            "bear_points": ["Arus asing keluar"],
            "risk_flags": ["FOREIGN_OUTFLOW", "BEARISH_REGIME"],
            "catalyst_summary": "Waspada tekanan jual asing.",
        }
        norm = _normalize_gemini_audit(parsed, fallback, "gemini-2.5-flash")
        self.assertEqual(norm["verdict"], "CAUTION")
        self.assertEqual(norm["sentimentBias"], "BEARISH")
        self.assertEqual(norm["confidencePct"], 55.0)
        self.assertEqual(norm["riskFlags"], ["FOREIGN_OUTFLOW", "BEARISH_REGIME"])


if __name__ == "__main__":
    unittest.main()
