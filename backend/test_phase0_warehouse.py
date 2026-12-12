"""Unit & integration tests for Fase 0: BEI ARB 7% rules, IPOT collector, Macro/News RSS, and Warehouse v2."""

from __future__ import annotations

import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import httpx
from fastapi.testclient import TestClient


_SAMPLE_IPOT_HTML = """
<div>
  <input id="startDateBrokerSummary" value="12/10/2026" />
  <input id="endDateBrokerSummary" value="12/10/2026" />
  <table>
    <tbody>
      <tr>
        <td><span class="text-foreign">RX</span></td><td>120,000</td><td>95.4 B</td><td>7,950</td>
        <td>1</td>
        <td><span class="text-local">YP</span></td><td>85,000</td><td>67.2 B</td><td>7,905</td>
      </tr>
      <tr>
        <td><span class="text-foreign">KZ</span></td><td>80,000</td><td>63.2 B</td><td>7,900</td>
        <td>2</td>
        <td><span class="text-local">PD</span></td><td>50,000</td><td>39.5 B</td><td>7,900</td>
      </tr>
      <tr>
        <td><span class="text-bumn">CC</span></td><td>40,000</td><td>31.6 B</td><td>7,900</td>
        <td>3</td>
        <td><span class="text-foreign">BK</span></td><td>25,000</td><td>19.8 B</td><td>7,920</td>
      </tr>
    </tbody>
  </table>
  <div>T. Val : 420.5 B</div>
  <div>F. NVal : +84.2 B</div>
  <div>T.Lot : 532,000</div>
  <div>Avg : 7,904</div>
</div>
"""

_SAMPLE_RSS_XML = """<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0">
  <channel>
    <title>CNBC Indonesia Market</title>
    <item>
      <title>Laba Bersih Naik 18%, Asing Borong Saham BBCA dan (AUTO)</title>
      <description><![CDATA[<img src="x.jpg"/>Bank sentral dan kinerja BBCA melonjak kuartal ini, siap tebar dividen.]]></description>
      <link>https://example.com/1</link>
      <pubDate>Thu, 10 Dec 2026 10:15:00 +0700</pubDate>
    </item>
    <item>
      <title>Waspada! IHSG Ambrol, Emiten X Terancam Suspensi dan PKPU</title>
      <description>Tekanan jual di bank lokal meningkat, tapi bukan saham BANK.</description>
      <link>https://example.com/2</link>
      <pubDate>Thu, 10 Dec 2026 11:30:00 +0700</pubDate>
    </item>
    <item>
      <title>Saham TLKM Umumkan Buyback Rp 1 Triliun</title>
      <description>Aksi korporasi buyback saham TLKM didukung arus kas kuat.</description>
      <link>https://example.com/3</link>
      <pubDate>Thu, 10 Dec 2026 14:00:00 +0700</pubDate>
    </item>
  </channel>
</rss>
"""


class TestBeiMicrostructureRules(unittest.TestCase):
    def test_arb_7_percent_oct_dec_2026_and_rp14_floor(self) -> None:
        from alpha.bei_rules import arb_limit_pct, describe_active_arb_rule, is_arb_hit

        # Effective Oct 19 .. Dec 31 2026 -> 7% for price > Rp14
        self.assertEqual(arb_limit_pct(1000.0, trade_date="2026-10-19"), 7.0)
        self.assertEqual(arb_limit_pct(5000.0, trade_date="2026-12-10"), 7.0)
        # Oct 20 adjustment (Kep-00158): Rp11..Rp14 uses Rp1 floor
        self.assertAlmostEqual(arb_limit_pct(12.0, trade_date="2026-10-20"), round(100.0 / 12.0, 2))
        self.assertEqual(arb_limit_pct(12.0, trade_date="2026-10-19"), 7.0)
        # Pre-Oct 19 and post-Dec 31 default to 15%
        self.assertEqual(arb_limit_pct(1000.0, trade_date="2026-10-16"), 15.0)
        self.assertEqual(arb_limit_pct(1000.0, trade_date="2027-01-04"), 15.0)

        # -6.9% drop on 2026-12-10 IS an ARB hit under 7% rule, NOT under 15% rule
        self.assertTrue(is_arb_hit(1000.0, 930.0, trade_date="2026-12-10"))
        self.assertFalse(is_arb_hit(1000.0, 930.0, trade_date="2026-10-16"))

        rule = describe_active_arb_rule("2026-12-10")
        self.assertEqual(rule["arb_pct"], 7.0)
        self.assertEqual(rule["rule"], "SK_BEI_Kep-00158_10-2026")

    def test_arb_env_override_and_fca_board(self) -> None:
        from alpha.bei_rules import ara_limit_pct, arb_limit_pct, is_fca_or_special_risk

        self.assertEqual(arb_limit_pct(500.0, trade_date="2026-12-10", board="FCA"), 10.0)
        self.assertEqual(ara_limit_pct(500.0, board="FCA"), 10.0)

        with mock.patch.dict(os.environ, {"BEI_ARB_PCT_OVERRIDE": "10.0"}):
            self.assertEqual(arb_limit_pct(2000.0, trade_date="2027-02-01"), 10.0)

        risky, flags = is_fca_or_special_risk(board="FCA", notations=["X", "e"])
        self.assertTrue(risky)
        self.assertIn("BOARD_FCA", flags)
        self.assertIn("NOTATION_X", flags)
        self.assertIn("NOTATION_E", flags)


class TestIpotCollector(unittest.TestCase):
    def test_parse_valid_ipot_html_and_bandar_metrics(self) -> None:
        from alpha.ipot_collector import parse_abbreviated_number, parse_ipot_broker_summary_html

        self.assertEqual(parse_abbreviated_number("1.6 M"), 1_600_000.0)
        self.assertEqual(parse_abbreviated_number("-2.3 T"), -2_300_000_000_000.0)
        self.assertEqual(parse_abbreviated_number("687,067"), 687_067.0)

        parsed = parse_ipot_broker_summary_html(_SAMPLE_IPOT_HTML, ticker="BBCA", trade_date="2026-12-10")
        self.assertIsNotNone(parsed)
        assert parsed is not None
        self.assertTrue(parsed["traded"])
        self.assertEqual(parsed["trade_date"], "2026-12-10")
        self.assertEqual(parsed["total_value"], 420.5e9)
        self.assertEqual(parsed["foreign_net_value"], 84.2e9)
        self.assertEqual(len(parsed["buyers"]), 3)
        self.assertEqual(parsed["buyers"][0]["code"], "RX")
        self.assertEqual(parsed["buyers"][0]["kind"], "foreign")

        m = parsed["metrics"]
        self.assertGreater(m["top3_net_val"], 0)
        self.assertGreater(m["foreign_broker_net"], 0)
        self.assertLess(m["retail_broker_net"], 0)  # YP & PD selling > CC buying
        self.assertAlmostEqual(m["foreign_net_ratio"], round(84.2e9 / 420.5e9, 6))
        self.assertIsNotNone(m["top_buyer_avg_price"])
        self.assertTrue(7900.0 <= m["top_buyer_avg_price"] <= 7950.0)

    def test_ipot_invalid_and_retry_404(self) -> None:
        from alpha.ipot_collector import fetch_ipot_broker_summary, parse_ipot_broker_summary_html

        self.assertIsNone(parse_ipot_broker_summary_html("Invalid stock code!", ticker="ZZZZ"))

        calls = {"n": 0}

        def _handler(req: httpx.Request) -> httpx.Response:
            calls["n"] += 1
            if calls["n"] == 1:
                return httpx.Response(404, text="nginx 404")
            return httpx.Response(200, text=_SAMPLE_IPOT_HTML)

        transport = httpx.MockTransport(_handler)
        with httpx.Client(transport=transport) as client:
            with mock.patch("alpha.ipot_collector.time.sleep", return_value=None):
                res = fetch_ipot_broker_summary("BBCA", "2026-12-10", client=client)
        self.assertEqual(calls["n"], 2)
        self.assertIsNotNone(res)
        assert res is not None
        self.assertEqual(res["foreign_net_value"], 84.2e9)


class TestMacroNewsAndWarehouseV2(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self._tmp.name) / "alpha_phase0.db"

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_news_matching_avoids_ambiguous_false_positives(self) -> None:
        from alpha.macro_news import match_tickers_in_headline, parse_rss_items, score_indonesian_headline

        items = parse_rss_items(_SAMPLE_RSS_XML, "cnbcindonesia/market")
        self.assertEqual(len(items), 3)

        universe = {"BBCA", "TLKM", "AUTO", "BANK"}
        # Headline 1 mentions BBCA directly and (AUTO) explicitly -> both match
        m1 = match_tickers_in_headline(items[0]["title"], universe)
        self.assertEqual(m1, ["AUTO", "BBCA"])
        s1, tags1 = score_indonesian_headline(items[0]["title"], items[0]["description"])
        self.assertGreater(s1, 0.3)
        self.assertIn("EARNINGS", tags1)
        self.assertIn("DIVIDEND", tags1)

        # Headline 2 has prose word "bank" and bare "BANK" only in description, NOT explicit ticker in title
        m2 = match_tickers_in_headline(items[1]["title"], universe)
        self.assertEqual(m2, [])
        s2, tags2 = score_indonesian_headline(items[1]["title"], items[1]["description"])
        self.assertLess(s2, -0.5)
        self.assertIn("REGULATORY_RISK", tags2)
        self.assertIn("DISTRESS_LEGAL", tags2)

    def test_warehouse_v2_arb7_ipot_macro_news_end_to_end(self) -> None:
        from alpha.db import get_conn, init_db
        from alpha.market_data import cache_prices
        from alpha.warehouse import capture_daily_warehouse, get_warehouse_status

        init_db(self.db_path)
        # Seed 2-day bars on 2026-12-10 where BBCA hits -7.0% ARB (1000 -> 930)
        cache_prices(
            "BBCA",
            [
                {"timestamp": "2026-12-09", "open": 1000, "high": 1010, "low": 990, "close": 1000, "volume": 1_000_000},
                {"timestamp": "2026-12-10", "open": 950, "high": 960, "low": 930, "close": 930, "volume": 2_000_000},
            ],
            db_path=self.db_path,
        )
        cache_prices(
            "TLKM",
            [
                {"timestamp": "2026-12-09", "open": 2000, "high": 2020, "low": 1990, "close": 2000, "volume": 1_000_000},
                {"timestamp": "2026-12-10", "open": 2050, "high": 2500, "low": 2050, "close": 2500, "volume": 3_000_000},
            ],
            db_path=self.db_path,
        )

        fake_macro = {"symbols_ok": ["USDIDR", "EIDO"], "symbols_failed": [], "rows_upserted": 2}
        fake_news = {
            "feeds_ok": ["cnbcindonesia/market"],
            "feeds_failed": [],
            "items_fetched": 3,
            "items_ticker_matched": 2,
            "sentiment_rows_saved": 3,
        }

        with (
            mock.patch("alpha.warehouse.fetch_ipot_broker_summary") as m_ipot,
            mock.patch("alpha.warehouse.capture_daily_macro", return_value=fake_macro),
            mock.patch("alpha.warehouse.capture_daily_news_sentiment", return_value=fake_news),
        ):
            from alpha.ipot_collector import parse_ipot_broker_summary_html

            m_ipot.side_effect = lambda tk, td, **kw: parse_ipot_broker_summary_html(_SAMPLE_IPOT_HTML, tk, td)
            stats = capture_daily_warehouse(
                ["BBCA", "TLKM"],
                db_path=self.db_path,
                capture_ipot=True,
                capture_macro=True,
                capture_news=True,
                ipot_max_tickers=5,
            )

        self.assertEqual(stats["arb_count"], 1)  # BBCA -7% caught under 7% ARB rule!
        self.assertEqual(stats["ara_count"], 1)  # TLKM +25% caught under 25% ARA rule!
        self.assertEqual(stats["arb_rule"]["arb_pct"], 7.0)
        self.assertEqual(stats["ipot_broker_flow_saved"], 2)
        self.assertEqual(stats["foreign_flow_saved"], 2)

        conn = get_conn(self.db_path)
        ms_rows = conn.execute("SELECT ticker, is_ara_hit, is_arb_hit, arb_limit_pct FROM daily_microstructure_flags ORDER BY ticker").fetchall()
        self.assertEqual(len(ms_rows), 2)
        self.assertEqual((ms_rows[0]["ticker"], ms_rows[0]["is_arb_hit"], ms_rows[0]["arb_limit_pct"]), ("BBCA", 1, 7.0))
        self.assertEqual((ms_rows[1]["ticker"], ms_rows[1]["is_ara_hit"]), ("TLKM", 1))

        st = get_warehouse_status(db_path=self.db_path)
        self.assertEqual(st["broker_flow_rows"], 2)
        self.assertEqual(st["foreign_flow_rows"], 2)
        self.assertEqual(st["microstructure_flags_rows"], 2)
        self.assertIn("active_arb_rule", st)

    def test_cron_warehouse_sync_endpoint_auth_and_execution(self) -> None:
        from main import create_app

        with mock.patch.dict(os.environ, {"SAHAMBOT_API_KEY": "user-key", "SAHAMBOT_ADMIN_API_KEY": "admin-key"}):
            app = create_app()
            client = TestClient(app)

            r_unauth = client.post("/api/cron/warehouse-sync", headers={"X-API-Key": "user-key"})
            self.assertEqual(r_unauth.status_code, 403)

            with mock.patch(
                "alpha.warehouse.capture_daily_warehouse",
                return_value={"trade_date": "2026-12-10", "ara_count": 1, "arb_count": 2, "ipot_broker_flow_saved": 10},
            ):
                r_ok = client.post(
                    "/api/cron/warehouse-sync?limit=20&ipot_max=10",
                    headers={"X-Admin-Key": "admin-key"},
                )
            self.assertEqual(r_ok.status_code, 200)
            body = r_ok.json()
            self.assertEqual(body["status"], "ok")
            self.assertEqual(body["job"], "warehouse-sync")
            self.assertEqual(body["result"]["ipot_broker_flow_saved"], 10)


    def test_v23_8_regression_word_boundary_rss_td_class_and_arb_tick(self) -> None:
        from alpha.bei_rules import is_arb_hit
        from alpha.ipot_collector import parse_ipot_broker_summary_html
        from alpha.macro_news import parse_rss_items, score_indonesian_headline

        # 1. Word-boundary lexicon must NOT false-positive "uma" in "rumah" or "arb" in "karbon"
        s_rumah, _ = score_indonesian_headline("Penjualan perumahan meningkat, proyek kredit karbon ekspansi")
        self.assertGreaterEqual(s_rumah, 0.0)
        s_arb, _ = score_indonesian_headline("Saham terancam UMA dan ARB beruntun")
        self.assertLess(s_arb, -0.5)

        # 2. RSS XML entity rejection & oversized payload guard
        xxe_xml = '<?xml version="1.0"?><!DOCTYPE foo [<!ENTITY xxe "boom">]><rss><channel><item><title>&xxe;</title></item></channel></rss>'
        self.assertEqual(parse_rss_items(xxe_xml, "test"), [])

        # 3. IPOT broker class placed directly on <td class="..."> is preserved
        td_class_html = """
        <div>
          <input id="startDateBrokerSummary" value="12/10/2026" />
          <input id="endDateBrokerSummary" value="12/10/2026" />
          <table><tbody><tr>
            <td class="text-foreign">RX</td><td>10,000</td><td>50 B</td><td>5,000</td>
            <td>1</td>
            <td class="text-local">YP</td><td>8,000</td><td>40 B</td><td>5,000</td>
          </tr></tbody></table>
          <div>T. Val : 100 B</div><div>F. NVal : +10 B</div>
        </div>
        """
        parsed = parse_ipot_broker_summary_html(td_class_html, "BBCA", "2026-12-10")
        self.assertIsNotNone(parsed)
        self.assertEqual(parsed["buyers"][0]["kind"], "foreign")
        self.assertEqual(parsed["sellers"][0]["kind"], "local")

        # 4. is_arb_hit uses close-price tick band (prev=202 tick 2 vs close=190 tick 1 -> -5.94% is NOT 7% ARB)
        self.assertFalse(is_arb_hit(202.0, 190.0, trade_date="2026-12-10"))


if __name__ == "__main__":
    unittest.main()
