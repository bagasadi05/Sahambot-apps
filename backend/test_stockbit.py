"""Unit tests for Stockbit hardened on-demand provider and FastAPI endpoints."""

from __future__ import annotations

import base64
import json
import os
import unittest
from unittest import mock
from typing import Any

import httpx
from fastapi.testclient import TestClient

from cache import TTLCache
from main import SERVICE_VERSION, create_app
from stockbit_provider import (
    CIRCUIT_CLOSED,
    CIRCUIT_CLOUDFLARE_CHALLENGE,
    CIRCUIT_PAYMENT_REQUIRED,
    CIRCUIT_RATE_LIMITED,
    CIRCUIT_TOKEN_EXPIRED,
    COOLDOWN_CLOUDFLARE_SEC,
    COOLDOWN_PAYMENT_REQUIRED_SEC,
    COOLDOWN_RATE_LIMIT_SEC,
    TTL_BANDAR,
    TTL_KEYSTATS,
    TTL_ORDERBOOK_CLOSED,
    TTL_ORDERBOOK_LIVE,
    StockbitProvider,
    _parse_strict_number,
    compute_overlay_warning,
    decode_jwt_exp,
    parse_keystats,
    parse_market_detectors,
    parse_orderbook,
    parse_refresh_response,
    redact_token,
)



def _with_peer_host(asgi_app: Any, peer_host: str) -> Any:
    """Wrap an ASGI app to simulate a specific TCP peer IP (request.client.host) in TestClient."""
    async def _wrapped(scope, receive, send):
        if scope.get("type") in {"http", "websocket"}:
            scope = dict(scope)
            scope["client"] = (peer_host, 50000)
        await asgi_app(scope, receive, send)
    return _wrapped


def _make_jwt(payload: dict[str, Any]) -> str:
    header = {"alg": "HS256", "typ": "JWT"}
    h_b64 = base64.urlsafe_b64encode(json.dumps(header).encode()).rstrip(b"=").decode()
    p_b64 = base64.urlsafe_b64encode(json.dumps(payload).encode()).rstrip(b"=").decode()
    sig = base64.urlsafe_b64encode(b"fake-signature-bytes").rstrip(b"=").decode()
    return f"{h_b64}.{p_b64}.{sig}"


def _sample_market_detectors_payload(broker_accdist: str = "Big Dist") -> dict[str, Any]:
    # 12 buy brokers and 12 sell brokers to verify top-10 slicing AND full-list Asing net sum
    brokers_buy = []
    brokers_sell = []
    for i in range(12):
        brokers_buy.append(
            {
                "netbs_broker_code": f"B{i:02d}",
                "blot": str(1000 - i * 50),
                "bval": str((1000 - i * 50) * 100 * 4200),
                "netbs_buy_avg_price": "4200.5",
                "type": "Asing" if i in {0, 11} else "Lokal",
            }
        )
        brokers_sell.append(
            {
                "netbs_broker_code": f"S{i:02d}",
                "slot": str(-(900 - i * 40)),
                "sval": str(-((900 - i * 40) * 100 * 4190)),
                "netbs_sell_avg_price": "4190.0",
                "type": "Asing" if i in {0, 11} else "Lokal",
            }
        )
    return {
        "data": {
            "from": "2026-12-01",
            "to": "2026-12-01",
            "broker_summary": {
                "brokers_buy": brokers_buy,
                "brokers_sell": brokers_sell,
            },
            "bandar_detector": {
                "broker_accdist": broker_accdist,
                "top1": {"accdist": "Big Dist", "amount": -12000000000, "percent": -18.5},
                "top3": {"accdist": "Dist", "amount": -9000000000, "percent": -12.1},
                "top5": {"accdist": "Normal Dist", "amount": -5000000000, "percent": -6.3},
                "total_buyer": 34,
                "total_seller": 28,
                "average": 4195.25,
            },
        }
    }


def _sample_orderbook_payload(empty_after_hours: bool = False) -> dict[str, Any]:
    bids = (
        []
        if empty_after_hours
        else [
            {"price": str(4200 - i * 10), "volume": str(1500 + i * 100), "que_num": str(12 + i)}
            for i in range(12)
        ]
    )
    offers = (
        []
        if empty_after_hours
        else [
            {"price": str(4210 + i * 10), "volume": str(1200 + i * 80), "que_num": str(9 + i)}
            for i in range(12)
        ]
    )
    return {
        "data": {
            "lastprice": "4,200",
            "ara": {"value": "5,250", "visible": True},
            "arb": {"value": "3,150", "visible": True},
            "fbuy": 789081065000,
            "fsell": 282200351000,
            "fnet": 506880714000,
            "bid": bids,
            "offer": offers,
        }
    }


def _sample_keystats_payload() -> dict[str, Any]:
    return {
        "data": {
            "closure_fin_items_results": [
                {
                    "keystats_name": "Valuation",
                    "fin_name_results": [
                        {"fitem": {"name": "Current PE Ratio (TTM)", "value": "11.45"}},
                        {"fitem": {"name": "Current Price to Book Value", "value": "2.15x"}},
                        {"fitem": {"name": "Current EPS (TTM)", "value": "395.50"}},
                    ],
                },
                {
                    "keystats_name": "Profitability & Solvency",
                    "fin_name_results": [
                        {"fitem": {"name": "Return on Equity (TTM)", "value": "19.8%"}},
                        {"fitem": {"name": "Debt to Equity Ratio (Quarter)", "value": "N/A"}},
                        {"fitem": {"name": "Net Profit Margin (Quarter)", "value": "28.40%"}},
                        {"fitem": {"name": "Dividend Yield", "value": "-"}},
                    ],
                },
            ]
        }
    }


class TestJwtAndRedaction(unittest.TestCase):
    def test_decode_jwt_exp_valid_and_bearer_prefix(self) -> None:
        now = 1_760_000_000.0
        tok = _make_jwt({"sub": "user1", "exp": int(now) + 3600})
        info = decode_jwt_exp(f"Bearer {tok}", now=now)
        self.assertTrue(info["parseable"])
        self.assertFalse(info["expired"])
        self.assertEqual(info["expiresInSeconds"], 3600)
        self.assertTrue(info["expiresAt"].endswith("Z"))

    def test_decode_jwt_exp_expired_and_malformed(self) -> None:
        now = 1_760_000_000.0
        expired_tok = _make_jwt({"exp": int(now) - 120})
        info = decode_jwt_exp(expired_tok, now=now)
        self.assertTrue(info["parseable"])
        self.assertTrue(info["expired"])
        self.assertEqual(info["expiresInSeconds"], 0)

        bad = decode_jwt_exp("not-a-jwt", now=now)
        self.assertFalse(bad["parseable"])
        self.assertTrue(bad["expired"])
        self.assertIsNone(bad["expiresAt"])

        no_exp = decode_jwt_exp(_make_jwt({"sub": "no-exp"}), now=now)
        self.assertFalse(no_exp["parseable"])
        self.assertTrue(no_exp["expired"])

    def test_redact_token_scrubs_jwt_bearer_and_header(self) -> None:
        tok = _make_jwt({"exp": 1_900_000_000})
        raw = f"Failed request with Authorization: Bearer {tok} and X-Stockbit-Token: {tok}"
        redacted = redact_token(raw, tok)
        self.assertNotIn(tok, redacted)
        self.assertIn("[REDACTED]", redacted)
        # Also scrubs without explicit token argument
        redacted_auto = redact_token(raw)
        self.assertNotIn(tok, redacted_auto)


class TestParsersAndOverlay(unittest.TestCase):
    def test_parse_market_detectors_top10_net_foreign_and_overlay(self) -> None:
        payload = _sample_market_detectors_payload("Big Dist")
        parsed = parse_market_detectors(payload)

        self.assertEqual(len(parsed["brokersBuy"]), 10)
        self.assertEqual(len(parsed["brokersSell"]), 10)
        self.assertEqual(parsed["brokersBuy"][0]["code"], "B00")
        self.assertEqual(parsed["brokersBuy"][0]["lots"], 1000.0)
        self.assertEqual(parsed["brokersSell"][0]["code"], "S00")
        self.assertEqual(parsed["brokersSell"][0]["lots"], 900.0)
        self.assertEqual(parsed["brokerAccDist"], "Big Dist")
        self.assertEqual(parsed["top1AccDist"], "Big Dist")
        self.assertEqual(parsed["top3AccDist"], "Dist")
        self.assertEqual(parsed["top5AccDist"], "Normal Dist")
        self.assertEqual(parsed["totalBuyer"], 34)
        self.assertEqual(parsed["totalSeller"], 28)
        self.assertEqual(parsed["average"], 4195.25)
        self.assertEqual(parsed["sessionDate"], "2026-12-01")

        # Asing buy includes row 0 (1000 lots) AND row 11 (450 lots, beyond top 10!)
        expected_fbuy = (1000 * 100 * 4200) + (450 * 100 * 4200)
        expected_fsell = (900 * 100 * 4190) + (460 * 100 * 4190)
        self.assertAlmostEqual(parsed["netForeignValue"], expected_fbuy - expected_fsell, places=2)

        warning = compute_overlay_warning(parsed)
        self.assertIsNotNone(warning)
        self.assertIn("Big Dist", warning)

        acc_parsed = parse_market_detectors(_sample_market_detectors_payload("Big Acc"))
        self.assertIsNone(compute_overlay_warning(acc_parsed))

    def test_parse_orderbook_live_and_after_hours_empty(self) -> None:
        live = parse_orderbook(_sample_orderbook_payload(empty_after_hours=False))
        self.assertFalse(live["marketClosed"])
        self.assertEqual(len(live["bids"]), 10)
        self.assertEqual(len(live["offers"]), 10)
        self.assertEqual(live["lastPrice"], 4200.0)
        self.assertEqual(live["ara"], 5250.0)
        self.assertEqual(live["arb"], 3150.0)
        self.assertEqual(live["foreignBuy"], 789081065000.0)
        self.assertEqual(live["foreignSell"], 282200351000.0)
        self.assertEqual(live["netForeign"], 506880714000.0)

        closed = parse_orderbook(_sample_orderbook_payload(empty_after_hours=True))
        self.assertTrue(closed["marketClosed"])
        self.assertEqual(closed["bids"], [])
        self.assertEqual(closed["offers"], [])

    def test_parse_keystats_strict_numeric_never_crashes(self) -> None:
        ks = parse_keystats(_sample_keystats_payload())
        self.assertEqual(ks["peRatio"], 11.45)
        self.assertEqual(ks["pbv"], 2.15)
        self.assertEqual(ks["eps"], 395.5)
        self.assertEqual(ks["roe"], 19.8)
        self.assertIsNone(ks["der"])
        self.assertEqual(ks["netMargin"], 28.4)
        self.assertIsNone(ks["dividendYield"])

        # Garbage / corrupted payload must never crash
        corrupt = parse_keystats({"data": {"pe_ratio": True, "pbv": "NaN", "roe": "abc", "eps": float("inf")}})
        for key in ("peRatio", "pbv", "roe", "der", "eps", "netMargin", "dividendYield"):
            self.assertIsNone(corrupt[key])


class TestProviderHardening(unittest.TestCase):
    def setUp(self) -> None:
        self.now = 1_760_000_000.0
        self.mono = 100.0
        self.sleeps: list[float] = []
        self.valid_token = _make_jwt({"exp": int(self.now) + 7200})
        self.other_valid_token = _make_jwt({"sub": "fresh", "exp": int(self.now) + 10800})
        self._old_env_token = os.environ.pop("STOCKBIT_ACCESS_TOKEN", None)

    def tearDown(self) -> None:
        if self._old_env_token is not None:
            os.environ["STOCKBIT_ACCESS_TOKEN"] = self._old_env_token
        else:
            os.environ.pop("STOCKBIT_ACCESS_TOKEN", None)

    def _sleep(self, sec: float) -> None:
        self.sleeps.append(sec)
        self.mono += sec

    def _make_provider(self, handler) -> StockbitProvider:
        transport = httpx.MockTransport(handler)
        client = httpx.Client(transport=transport, base_url="https://exodus.stockbit.com")
        return StockbitProvider(
            cache=TTLCache(default_ttl=900.0),
            http_client=client,
            min_interval_sec=1.0,
            clock=lambda: self.now,
            mono_clock=lambda: self.mono,
            sleeper=self._sleep,
        )

    def test_marketdetectors_params_rate_limit_and_cache(self) -> None:
        captured: list[httpx.Request] = []

        def handler(request: httpx.Request) -> httpx.Response:
            captured.append(request)
            path = request.url.path
            if path == "/marketdetectors/BBRI":
                return httpx.Response(200, json=_sample_market_detectors_payload("Big Dist"))
            if path == "/company-price-feed/v2/orderbook/companies/BBRI":
                return httpx.Response(200, json=_sample_orderbook_payload(empty_after_hours=True))
            if path == "/keystats/ratio/v1/BBRI":
                return httpx.Response(200, json=_sample_keystats_payload())
            return httpx.Response(404)

        provider = self._make_provider(handler)
        res = provider.get_enrichment("BBRI.JK", header_token=self.valid_token)

        self.assertTrue(res["available"])
        self.assertEqual(res["ticker"], "BBRI")
        self.assertIn("Big Dist", res["overlayWarning"])
        self.assertTrue(res["orderbook"]["marketClosed"])
        self.assertEqual(res["keystats"]["peRatio"], 11.45)

        # Verify exact 3 routes called (NEVER /findata-view)
        paths = [r.url.path for r in captured]
        self.assertEqual(
            paths,
            [
                "/marketdetectors/BBRI",
                "/company-price-feed/v2/orderbook/companies/BBRI",
                "/keystats/ratio/v1/BBRI",
            ],
        )
        self.assertFalse(any("findata-view" in p for p in paths))

        # Verify marketdetectors query params
        md_params = dict(captured[0].url.params)
        self.assertEqual(md_params["transaction_type"], "TRANSACTION_TYPE_NET")
        self.assertEqual(md_params["market_board"], "MARKET_BOARD_REGULER")
        self.assertEqual(md_params["investor_type"], "INVESTOR_TYPE_ALL")
        self.assertEqual(md_params["limit"], "100")
        self.assertEqual(md_params["period"], "BROKER_SUMMARY_PERIOD_LATEST")

        # Rate limiter slept >= 1.0s between the 3 live calls (2 sleeps)
        self.assertEqual(len(self.sleeps), 2)
        self.assertTrue(all(s >= 1.0 for s in self.sleeps))

        # Second call hits cache: zero additional HTTP calls
        res2 = provider.get_enrichment("BBRI", header_token=self.valid_token)
        self.assertTrue(res2["available"])
        self.assertEqual(len(captured), 3)

    def test_after_hours_empty_orderbook_uses_900s_ttl(self) -> None:
        recorded_ttls: list[tuple[str, float]] = []

        class _SpyCache(TTLCache):
            def set(self, key: str, value: Any, ttl=None) -> None:
                recorded_ttls.append((key, float(ttl or 0.0)))
                super().set(key, value, ttl=ttl)

        def handler_closed(request: httpx.Request) -> httpx.Response:
            return httpx.Response(200, json=_sample_orderbook_payload(empty_after_hours=True))

        def handler_live(request: httpx.Request) -> httpx.Response:
            return httpx.Response(200, json=_sample_orderbook_payload(empty_after_hours=False))

        p_closed = StockbitProvider(
            cache=_SpyCache(),
            http_client=httpx.Client(transport=httpx.MockTransport(handler_closed), base_url="https://exodus.stockbit.com"),
            min_interval_sec=0.0,
            clock=lambda: self.now,
            mono_clock=lambda: self.mono,
            sleeper=self._sleep,
        )
        ob_closed, err = p_closed.fetch_orderbook("BBRI", header_token=self.valid_token)
        self.assertIsNone(err)
        self.assertTrue(ob_closed["marketClosed"])
        self.assertEqual(recorded_ttls[-1], ("stockbit:orderbook:BBRI", TTL_ORDERBOOK_CLOSED))

        p_live = StockbitProvider(
            cache=_SpyCache(),
            http_client=httpx.Client(transport=httpx.MockTransport(handler_live), base_url="https://exodus.stockbit.com"),
            min_interval_sec=0.0,
            clock=lambda: self.now,
            mono_clock=lambda: self.mono,
            sleeper=self._sleep,
        )
        ob_live, err = p_live.fetch_orderbook("BBCA", header_token=self.valid_token)
        self.assertIsNone(err)
        self.assertFalse(ob_live["marketClosed"])
        self.assertEqual(recorded_ttls[-1], ("stockbit:orderbook:BBCA", TTL_ORDERBOOK_LIVE))

    def test_circuit_breaker_401_token_expired_no_retry(self) -> None:
        calls = 0

        def handler(request: httpx.Request) -> httpx.Response:
            nonlocal calls
            calls += 1
            if calls == 1:
                return httpx.Response(401, json={"message": "Unauthorized"})
            return httpx.Response(200, json=_sample_market_detectors_payload("Acc"))

        provider = self._make_provider(handler)
        res = provider.get_enrichment("BBRI", header_token=self.valid_token)
        self.assertFalse(res["available"])
        self.assertEqual(res["reason"], CIRCUIT_TOKEN_EXPIRED)
        self.assertEqual(res["status"]["circuitState"], CIRCUIT_TOKEN_EXPIRED)
        # Only 1 live HTTP call made (no retry, short-circuited orderbook & keystats)
        self.assertEqual(calls, 1)

        # Subsequent call with same token is short-circuited (still 1 call)
        res2 = provider.get_enrichment("BBCA", header_token=self.valid_token)
        self.assertFalse(res2["available"])
        self.assertEqual(calls, 1)

        # Providing a fresh different token allows requests again
        st_fresh = provider.get_status(header_token=self.other_valid_token)
        self.assertEqual(st_fresh["circuitState"], CIRCUIT_CLOSED)
        self.assertTrue(st_fresh["valid"])

    def test_circuit_breaker_403_cloudflare_30m(self) -> None:
        calls = 0

        def handler(request: httpx.Request) -> httpx.Response:
            nonlocal calls
            calls += 1
            if calls == 1:
                return httpx.Response(403, headers={"cf-mitigated": "challenge"}, text="Just a moment...")
            return httpx.Response(200, json=_sample_market_detectors_payload("Acc"))

        provider = self._make_provider(handler)
        res = provider.get_enrichment("BBRI", header_token=self.valid_token)
        self.assertFalse(res["available"])
        self.assertEqual(res["reason"], CIRCUIT_CLOUDFLARE_CHALLENGE)
        self.assertEqual(res["status"]["circuitState"], CIRCUIT_CLOUDFLARE_CHALLENGE)
        self.assertGreaterEqual(res["status"]["retryAfterSeconds"], int(COOLDOWN_CLOUDFLARE_SEC) - 2)
        self.assertEqual(calls, 1)

        # Still blocked after 10 minutes
        self.mono += 600.0
        st_mid = provider.get_status(header_token=self.valid_token)
        self.assertEqual(st_mid["circuitState"], CIRCUIT_CLOUDFLARE_CHALLENGE)

        # Recovers after 30 minutes
        self.mono += COOLDOWN_CLOUDFLARE_SEC
        st_recovered = provider.get_status(header_token=self.valid_token)
        self.assertEqual(st_recovered["circuitState"], CIRCUIT_CLOSED)

    def test_circuit_breaker_429_rate_limited_10m(self) -> None:
        calls = 0

        def handler(request: httpx.Request) -> httpx.Response:
            nonlocal calls
            calls += 1
            return httpx.Response(429, text="Too Many Requests")

        provider = self._make_provider(handler)
        res = provider.get_enrichment("BBRI", header_token=self.valid_token)
        self.assertFalse(res["available"])
        self.assertEqual(res["reason"], CIRCUIT_RATE_LIMITED)
        self.assertEqual(res["status"]["circuitState"], CIRCUIT_RATE_LIMITED)
        self.assertGreaterEqual(res["status"]["retryAfterSeconds"], int(COOLDOWN_RATE_LIMIT_SEC) - 2)
        self.assertEqual(calls, 1)

        # Recovers after 10m
        self.mono += COOLDOWN_RATE_LIMIT_SEC + 1.0
        st = provider.get_status(header_token=self.valid_token)
        self.assertEqual(st["circuitState"], CIRCUIT_CLOSED)

    def test_circuit_breaker_402_payment_required_per_token_no_refresh(self) -> None:
        calls: list[str] = []

        def handler(request: httpx.Request) -> httpx.Response:
            calls.append(f"{request.method} {request.url.path}")
            if request.url.path == "/login/refresh":
                raise AssertionError("HTTP 402 must not trigger /login/refresh")
            auth = request.headers.get("Authorization", "")
            if self.valid_token in auth:
                return httpx.Response(
                    402,
                    json={
                        "error_type": "PAYMENT_REQUIRED",
                        "message": f"Subscription required for token {self.valid_token}",
                    },
                )
            return httpx.Response(200, json=_sample_market_detectors_payload("Acc"))

        provider = self._make_provider(handler)
        refresh_tok = _make_jwt({"exp": int(self.now) + 86400 * 7, "sub": "ref"})
        res = provider.get_enrichment(
            "BBTN",
            header_token=self.valid_token,
            refresh_token=refresh_tok,
        )
        self.assertFalse(res["available"])
        self.assertEqual(res["status"]["circuitState"], CIRCUIT_PAYMENT_REQUIRED)
        self.assertGreaterEqual(
            res["status"]["retryAfterSeconds"],
            int(COOLDOWN_PAYMENT_REQUIRED_SEC) - 2,
        )
        # Upstream message surfaced and raw token strictly redacted
        self.assertIn("Subscription required", res["status"]["message"])
        self.assertNotIn(self.valid_token, res["status"]["message"])
        self.assertIn("Subscription required", res["reason"])
        self.assertNotIn(self.valid_token, res["reason"])
        # Only 1 live HTTP call made (orderbook & keystats short-circuited, no refresh)
        self.assertEqual(len(calls), 1)

        # Subsequent call with same token is short-circuited and does NOT refresh
        res2 = provider.get_enrichment(
            "BBCA",
            header_token=self.valid_token,
            refresh_token=refresh_tok,
        )
        self.assertFalse(res2["available"])
        self.assertEqual(res2["status"]["circuitState"], CIRCUIT_PAYMENT_REQUIRED)
        self.assertEqual(len(calls), 1)

        # Status check reports PAYMENT_REQUIRED + message (does NOT falsely report healthy)
        st_402 = provider.get_status(header_token=self.valid_token, refresh_token=refresh_tok)
        self.assertEqual(st_402["circuitState"], CIRCUIT_PAYMENT_REQUIRED)
        self.assertIn("Subscription required", st_402["message"])
        self.assertEqual(len(calls), 1)

        # Per-token isolation: a different user's token stays CLOSED
        st_other = provider.get_status(header_token=self.other_valid_token)
        self.assertEqual(st_other["circuitState"], CIRCUIT_CLOSED)
        self.assertIsNone(st_other["message"])

        # Recovers after 15m cooldown
        self.mono += COOLDOWN_PAYMENT_REQUIRED_SEC + 1.0
        st_recovered = provider.get_status(header_token=self.valid_token)
        self.assertEqual(st_recovered["circuitState"], CIRCUIT_CLOSED)
        self.assertIsNone(st_recovered["message"])


class TestStockbitFastApiEndpoints(unittest.TestCase):
    def setUp(self) -> None:
        self._old_env_token = os.environ.pop("STOCKBIT_ACCESS_TOKEN", None)
        self.now = 1_760_000_000.0
        self.valid_token = _make_jwt({"exp": int(self.now) + 7200})
        self.expired_token = _make_jwt({"exp": int(self.now) - 60})

        def handler(request: httpx.Request) -> httpx.Response:
            path = request.url.path
            if path.startswith("/marketdetectors/"):
                return httpx.Response(200, json=_sample_market_detectors_payload("Big Dist"))
            if path.startswith("/company-price-feed/v2/orderbook/companies/"):
                return httpx.Response(200, json=_sample_orderbook_payload(empty_after_hours=False))
            if path.startswith("/keystats/ratio/v1/"):
                return httpx.Response(200, json=_sample_keystats_payload())
            return httpx.Response(404)

        self.provider = StockbitProvider(
            cache=TTLCache(default_ttl=900.0),
            http_client=httpx.Client(
                transport=httpx.MockTransport(handler),
                base_url="https://exodus.stockbit.com",
            ),
            min_interval_sec=0.0,
            clock=lambda: self.now,
        )
        self.app = create_app(stockbit_provider=self.provider, api_key="test-key")
        self.client = TestClient(self.app)
        self.auth_headers = {"X-API-Key": "test-key"}

    def tearDown(self) -> None:
        if self._old_env_token is not None:
            os.environ["STOCKBIT_ACCESS_TOKEN"] = self._old_env_token
        else:
            os.environ.pop("STOCKBIT_ACCESS_TOKEN", None)

    def test_service_version_is_1_8_0(self) -> None:
        self.assertEqual(SERVICE_VERSION, "2.0.0")
        resp = self.client.get("/health")
        self.assertEqual(resp.status_code, 200)
        self.assertEqual(resp.json()["version"], "2.0.0")

    def test_status_and_runtime_token_lifecycle_never_echoes_token(self) -> None:
        # Initially unconfigured
        r0 = self.client.get("/api/stockbit/status", headers=self.auth_headers)
        self.assertEqual(r0.status_code, 200)
        d0 = r0.json()
        self.assertFalse(d0["configured"])
        self.assertFalse(d0["valid"])

        # Per-request header status
        r_hdr = self.client.get(
            "/api/stockbit/status",
            headers={**self.auth_headers, "X-Stockbit-Token": self.valid_token},
        )
        self.assertEqual(r_hdr.status_code, 200)
        self.assertNotIn(self.valid_token, r_hdr.text)
        dh = r_hdr.json()
        self.assertTrue(dh["configured"])
        self.assertTrue(dh["valid"])
        self.assertEqual(dh["source"], "header")

        # POST /api/stockbit/token is guarded by ALLOW_SHARED_STOCKBIT_TOKEN (default false -> 403)
        os.environ.pop("ALLOW_SHARED_STOCKBIT_TOKEN", None)
        r_forbidden = self.client.post(
            "/api/stockbit/token",
            headers=self.auth_headers,
            json={"accessToken": self.valid_token},
        )
        self.assertEqual(r_forbidden.status_code, 403)
        self.assertIn("X-Stockbit-Token", r_forbidden.json()["detail"])

        # Enabling ALLOW_SHARED_STOCKBIT_TOKEN=true allows RAM-only runtime token storage
        os.environ["ALLOW_SHARED_STOCKBIT_TOKEN"] = "true"
        try:
            r_post = self.client.post(
                "/api/stockbit/token",
                headers=self.auth_headers,
                json={"accessToken": self.valid_token},
            )
            self.assertEqual(r_post.status_code, 200)
            self.assertNotIn(self.valid_token, r_post.text)
            dp = r_post.json()
            self.assertTrue(dp["configured"])
            self.assertTrue(dp["valid"])
            self.assertTrue(dp["ephemeral"])
            self.assertEqual(dp["source"], "runtime")
            # DELETE /api/stockbit/token clears RAM token while ALLOW_SHARED_STOCKBIT_TOKEN=true
            r_del = self.client.delete("/api/stockbit/token", headers=self.auth_headers)
            self.assertEqual(r_del.status_code, 200)
            self.assertFalse(r_del.json()["configured"])
        finally:
            os.environ.pop("ALLOW_SHARED_STOCKBIT_TOKEN", None)

        # DELETE /api/stockbit/token is also guarded by ALLOW_SHARED_STOCKBIT_TOKEN (default false -> 403)
        r_del_forbidden = self.client.delete("/api/stockbit/token", headers=self.auth_headers)
        self.assertEqual(r_del_forbidden.status_code, 403)

    def test_stockbit_enrichment_always_200_missing_expired_and_live(self) -> None:
        # Missing token -> HTTP 200, available=False
        r_missing = self.client.get("/api/stocks/BBRI/stockbit", headers=self.auth_headers)
        self.assertEqual(r_missing.status_code, 200)
        dm = r_missing.json()
        self.assertEqual(dm["ticker"], "BBRI")
        self.assertFalse(dm["available"])
        self.assertEqual(dm["reason"], "TOKEN_MISSING")

        # Expired token -> HTTP 200, available=False
        r_exp = self.client.get(
            "/api/stocks/BBRI/stockbit",
            headers={**self.auth_headers, "X-Stockbit-Token": self.expired_token},
        )
        self.assertEqual(r_exp.status_code, 200)
        de = r_exp.json()
        self.assertFalse(de["available"])
        self.assertEqual(de["reason"], CIRCUIT_TOKEN_EXPIRED)

        # Valid token -> HTTP 200, available=True with full enrichment + overlayWarning
        r_ok = self.client.get(
            "/api/stocks/BBRI/stockbit",
            headers={**self.auth_headers, "X-Stockbit-Token": self.valid_token},
        )
        self.assertEqual(r_ok.status_code, 200)
        self.assertNotIn(self.valid_token, r_ok.text)
        dok = r_ok.json()
        self.assertTrue(dok["available"])
        self.assertEqual(dok["ticker"], "BBRI")
        self.assertIsNotNone(dok["bandar"])
        self.assertIsNotNone(dok["orderbook"])
        self.assertIsNotNone(dok["keystats"])
        self.assertIn("Big Dist", dok["overlayWarning"])

        # Thin aliases /bandar and /orderbook
        r_b = self.client.get(
            "/api/stocks/BBRI/bandar",
            headers={**self.auth_headers, "X-Stockbit-Token": self.valid_token},
        )
        self.assertEqual(r_b.status_code, 200)
        self.assertTrue(r_b.json()["available"])
        self.assertEqual(r_b.json()["bandar"]["brokerAccDist"], "Big Dist")

        r_o = self.client.get(
            "/api/stocks/BBRI/orderbook",
            headers={**self.auth_headers, "X-Stockbit-Token": self.valid_token},
        )
        self.assertEqual(r_o.status_code, 200)
        self.assertTrue(r_o.json()["available"])
        self.assertEqual(r_o.json()["orderbook"]["lastPrice"], 4200.0)



class TestStockbitAutoRefresh(unittest.TestCase):
    def setUp(self) -> None:
        self._old_env_token = os.environ.pop("STOCKBIT_ACCESS_TOKEN", None)
        self.now = 1_760_000_000.0
        self.mono = 200.0
        self.expired_access = _make_jwt({"sub": "u1", "exp": int(self.now) - 120})
        self.expiring_soon_access = _make_jwt({"sub": "u1", "exp": int(self.now) + 900})
        self.valid_access = _make_jwt({"sub": "u1", "exp": int(self.now) + 7200})
        self.rotated_access = _make_jwt({"sub": "u1", "ver": 2, "exp": int(self.now) + 86400})
        self.refresh_tok = _make_jwt({"sub": "u1", "typ": "refresh", "exp": int(self.now) + 7 * 86400})
        self.rotated_refresh = _make_jwt({"sub": "u1", "typ": "refresh", "ver": 2, "exp": int(self.now) + 7 * 86400})

    def tearDown(self) -> None:
        if self._old_env_token is not None:
            os.environ["STOCKBIT_ACCESS_TOKEN"] = self._old_env_token
        else:
            os.environ.pop("STOCKBIT_ACCESS_TOKEN", None)

    def test_parse_refresh_response_nested_flat_recursive_and_missing(self) -> None:
        # 1) Nested {data: {data: {token_data: {access, refresh}}}}
        nested_body = {
            "data": {
                "data": {
                    "token_data": {
                        "access": {
                            "token": self.rotated_access,
                            "expired_at": int(self.now) + 86400,
                        },
                        "refresh": {
                            "token": self.rotated_refresh,
                            "expired_at": int(self.now) + 7 * 86400,
                        },
                    }
                }
            }
        }
        p1 = parse_refresh_response(nested_body, now=self.now)
        self.assertEqual(p1["accessToken"], self.rotated_access)
        self.assertEqual(p1["refreshToken"], self.rotated_refresh)
        self.assertEqual(p1["expiresInSeconds"], 86400)
        self.assertTrue(p1["expiresAt"].endswith("Z"))

        # 2) Flat {access_token, refresh_token} falling back to JWT exp
        flat_body = {
            "access_token": f"Bearer {self.rotated_access}",
            "refresh_token": self.rotated_refresh,
        }
        p2 = parse_refresh_response(flat_body, now=self.now)
        self.assertEqual(p2["accessToken"], self.rotated_access)
        self.assertEqual(p2["refreshToken"], self.rotated_refresh)
        self.assertEqual(p2["expiresInSeconds"], 86400)

        # 3) Deeply nested recursive search
        deep_body = {
            "result": {
                "session": {
                    "access": {"token": self.rotated_access},
                    "refresh": {"token": self.rotated_refresh},
                }
            }
        }
        p3 = parse_refresh_response(deep_body, now=self.now)
        self.assertEqual(p3["accessToken"], self.rotated_access)
        self.assertEqual(p3["refreshToken"], self.rotated_refresh)

        # 4) Missing access token raises ValueError
        with self.assertRaises(ValueError):
            parse_refresh_response({"data": {"data": {"token_data": {"refresh": {"token": self.rotated_refresh}}}}})
        with self.assertRaises(ValueError):
            parse_refresh_response({})

    def test_auto_refresh_on_expired_and_expiring_soon_access_token(self) -> None:
        refresh_calls: list[httpx.Request] = []

        def handler(request: httpx.Request) -> httpx.Response:
            path = request.url.path
            if path == "/login/refresh":
                refresh_calls.append(request)
                self.assertEqual(request.method, "POST")
                self.assertEqual(request.headers.get("Authorization"), f"Bearer {self.refresh_tok}")
                self.assertEqual(request.content, b"")
                return httpx.Response(
                    200,
                    json={
                        "data": {
                            "data": {
                                "token_data": {
                                    "access": {"token": self.rotated_access},
                                    "refresh": {"token": self.rotated_refresh},
                                }
                            }
                        }
                    },
                )
            if path.startswith("/marketdetectors/"):
                self.assertEqual(request.headers.get("Authorization"), f"Bearer {self.rotated_access}")
                return httpx.Response(200, json=_sample_market_detectors_payload("Big Acc"))
            if path.startswith("/company-price-feed/v2/orderbook/companies/"):
                return httpx.Response(200, json=_sample_orderbook_payload(empty_after_hours=False))
            if path.startswith("/keystats/ratio/v1/"):
                return httpx.Response(200, json=_sample_keystats_payload())
            return httpx.Response(404)

        provider = StockbitProvider(
            cache=TTLCache(default_ttl=900.0),
            http_client=httpx.Client(transport=httpx.MockTransport(handler), base_url="https://exodus.stockbit.com"),
            min_interval_sec=0.0,
            clock=lambda: self.now,
            mono_clock=lambda: self.mono,
        )

        # Expiring within 1800s -> proactively refreshes and returns refreshedTokens
        res = provider.get_enrichment(
            "BBRI",
            access_token=self.expiring_soon_access,
            refresh_token=self.refresh_tok,
        )
        self.assertTrue(res["available"])
        self.assertEqual(len(refresh_calls), 1)
        self.assertIn("refreshedTokens", res)
        self.assertEqual(res["refreshedTokens"]["accessToken"], self.rotated_access)
        self.assertEqual(res["refreshedTokens"]["refreshToken"], self.rotated_refresh)
        self.assertEqual(res["refreshedTokens"]["expiresInSeconds"], 86400)
        self.assertTrue(res["status"]["valid"])

        # Subsequent call with fresh rotated_access does NOT refresh and omits refreshedTokens
        res2 = provider.get_enrichment(
            "BBCA",
            access_token=self.rotated_access,
            refresh_token=self.rotated_refresh,
        )
        self.assertTrue(res2["available"])
        self.assertEqual(len(refresh_calls), 1)
        self.assertNotIn("refreshedTokens", res2)

    def test_auto_refresh_on_upstream_401_retries_once(self) -> None:
        refresh_calls = 0
        md_calls = 0

        def handler(request: httpx.Request) -> httpx.Response:
            nonlocal refresh_calls, md_calls
            path = request.url.path
            if path == "/login/refresh":
                refresh_calls += 1
                return httpx.Response(
                    200,
                    json={"access_token": self.rotated_access, "refresh_token": self.rotated_refresh},
                )
            if path == "/marketdetectors/BBRI":
                md_calls += 1
                if request.headers.get("Authorization") == f"Bearer {self.valid_access}":
                    return httpx.Response(401, json={"message": "Token revoked"})
                return httpx.Response(200, json=_sample_market_detectors_payload("Big Dist"))
            if path == "/company-price-feed/v2/orderbook/companies/BBRI":
                return httpx.Response(200, json=_sample_orderbook_payload(empty_after_hours=False))
            if path == "/keystats/ratio/v1/BBRI":
                return httpx.Response(200, json=_sample_keystats_payload())
            return httpx.Response(404)

        provider = StockbitProvider(
            cache=TTLCache(default_ttl=900.0),
            http_client=httpx.Client(transport=httpx.MockTransport(handler), base_url="https://exodus.stockbit.com"),
            min_interval_sec=0.0,
            clock=lambda: self.now,
            mono_clock=lambda: self.mono,
        )

        # valid_access is not locally expired (>1800s left), but upstream returns 401 -> reactive refresh once
        res = provider.get_enrichment(
            "BBRI",
            access_token=self.valid_access,
            refresh_token=self.refresh_tok,
        )
        self.assertTrue(res["available"])
        self.assertEqual(refresh_calls, 1)
        self.assertEqual(md_calls, 2)
        self.assertEqual(res["refreshedTokens"]["accessToken"], self.rotated_access)
        self.assertEqual(res["refreshedTokens"]["refreshToken"], self.rotated_refresh)

    def test_single_flight_refresh_lock_coalesces_concurrent_requests(self) -> None:
        import threading
        import time as _time

        refresh_calls = 0
        lock = threading.Lock()

        def handler(request: httpx.Request) -> httpx.Response:
            nonlocal refresh_calls
            if request.url.path == "/login/refresh":
                _time.sleep(0.05)
                with lock:
                    refresh_calls += 1
                return httpx.Response(
                    200,
                    json={"access_token": self.rotated_access, "refresh_token": self.rotated_refresh},
                )
            return httpx.Response(404)

        provider = StockbitProvider(
            cache=TTLCache(default_ttl=900.0),
            http_client=httpx.Client(transport=httpx.MockTransport(handler), base_url="https://exodus.stockbit.com"),
            min_interval_sec=0.0,
            clock=lambda: self.now,
            mono_clock=lambda: self.mono,
        )

        results: list[tuple[Any, Any]] = []
        errors: list[Exception] = []

        def worker() -> None:
            try:
                results.append(provider.refresh_access_token(self.refresh_tok))
            except Exception as exc:
                errors.append(exc)

        threads = [threading.Thread(target=worker) for _ in range(5)]
        for t in threads:
            t.start()
        for t in threads:
            t.join()

        self.assertEqual(errors, [])
        self.assertEqual(len(results), 5)
        self.assertEqual(refresh_calls, 1)
        for parsed, err in results:
            self.assertIsNone(err)
            self.assertEqual(parsed["accessToken"], self.rotated_access)

    def test_post_stockbit_refresh_endpoint_and_header_redaction(self) -> None:
        def handler(request: httpx.Request) -> httpx.Response:
            path = request.url.path
            if path == "/login/refresh":
                if request.headers.get("Authorization") == f"Bearer {self.refresh_tok}":
                    return httpx.Response(
                        200,
                        json={
                            "data": {
                                "data": {
                                    "token_data": {
                                        "access": {"token": self.rotated_access},
                                        "refresh": {"token": self.rotated_refresh},
                                    }
                                }
                            }
                        },
                    )
                return httpx.Response(401, json={"message": "Invalid refresh token"})
            if path.startswith("/marketdetectors/"):
                return httpx.Response(200, json=_sample_market_detectors_payload("Big Acc"))
            if path.startswith("/company-price-feed/v2/orderbook/companies/"):
                return httpx.Response(200, json=_sample_orderbook_payload(empty_after_hours=False))
            return httpx.Response(404)

        provider = StockbitProvider(
            cache=TTLCache(default_ttl=900.0),
            http_client=httpx.Client(transport=httpx.MockTransport(handler), base_url="https://exodus.stockbit.com"),
            min_interval_sec=0.0,
            clock=lambda: self.now,
            mono_clock=lambda: self.mono,
        )
        app = create_app(stockbit_provider=provider, api_key="test-key")
        client = TestClient(app)
        auth = {"X-API-Key": "test-key"}

        # 1) POST /api/stockbit/refresh via X-Stockbit-Refresh-Token header
        r_hdr = client.post(
            "/api/stockbit/refresh",
            headers={**auth, "X-Stockbit-Refresh-Token": self.refresh_tok},
        )
        self.assertEqual(r_hdr.status_code, 200)
        dh = r_hdr.json()
        self.assertTrue(dh["refreshed"])
        self.assertEqual(dh["accessToken"], self.rotated_access)
        self.assertEqual(dh["refreshToken"], self.rotated_refresh)
        self.assertEqual(dh["expiresInSeconds"], 86400)
        self.assertTrue(dh["status"]["valid"])
        self.assertIsNotNone(dh["message"])

        # 2) POST /api/stockbit/refresh via JSON body {refreshToken}
        r_body = client.post(
            "/api/stockbit/refresh",
            headers=auth,
            json={"refreshToken": self.refresh_tok},
        )
        self.assertEqual(r_body.status_code, 200)
        self.assertTrue(r_body.json()["refreshed"])

        # 3) Missing refresh token returns refreshed=False cleanly
        r_missing = client.post("/api/stockbit/refresh", headers=auth)
        self.assertEqual(r_missing.status_code, 200)
        self.assertFalse(r_missing.json()["refreshed"])

        # 4) GET /api/stockbit/status with expired access + valid refresh header auto-refreshes
        r_st = client.get(
            "/api/stockbit/status",
            headers={
                **auth,
                "X-Stockbit-Token": self.expired_access,
                "X-Stockbit-Refresh-Token": self.refresh_tok,
            },
        )
        self.assertEqual(r_st.status_code, 200)
        dst = r_st.json()
        self.assertTrue(dst["valid"])
        self.assertEqual(dst["refreshedTokens"]["accessToken"], self.rotated_access)
        self.assertEqual(dst["refreshedTokens"]["refreshToken"], self.rotated_refresh)

        # 5) /bandar and /orderbook accept X-Stockbit-Refresh-Token and return refreshedTokens
        r_b = client.get(
            "/api/stocks/BBRI/bandar",
            headers={
                **auth,
                "X-Stockbit-Token": self.expired_access,
                "X-Stockbit-Refresh-Token": self.refresh_tok,
            },
        )
        self.assertEqual(r_b.status_code, 200)
        self.assertTrue(r_b.json()["available"])
        self.assertEqual(r_b.json()["refreshedTokens"]["accessToken"], self.rotated_access)

        r_o = client.get(
            "/api/stocks/BBRI/orderbook",
            headers={
                **auth,
                "X-Stockbit-Token": self.expired_access,
                "X-Stockbit-Refresh-Token": self.refresh_tok,
            },
        )
        self.assertEqual(r_o.status_code, 200)
        self.assertTrue(r_o.json()["available"])
        self.assertEqual(r_o.json()["refreshedTokens"]["accessToken"], self.rotated_access)

        # 6) Redaction scrubs X-Stockbit-Refresh-Token and raw refresh token
        raw_log = (
            f"Error with X-Stockbit-Refresh-Token: {self.refresh_tok} "
            f"and Authorization: Bearer {self.rotated_refresh}"
        )
        redacted = redact_token(raw_log, self.refresh_tok, self.rotated_refresh)
        self.assertNotIn(self.refresh_tok, redacted)
        self.assertNotIn(self.rotated_refresh, redacted)
        self.assertIn("[REDACTED]", redacted)
        # Also scrubs via regex even without explicit token args
        redacted_auto = redact_token("X-Stockbit-Refresh-Token: opaque-secret-token-12345")
        self.assertNotIn("opaque-secret-token-12345", redacted_auto)
        self.assertIn("[REDACTED]", redacted_auto)


class TestStockbitV17Hardening(unittest.TestCase):
    def setUp(self) -> None:
        os.environ.pop("STOCKBIT_RATE_LIMIT_PER_MIN", None)
        os.environ.pop("ALLOW_SHARED_STOCKBIT_TOKEN", None)
        self.now = 1_760_000_000.0
        self.expired_access = _make_jwt({"sub": "u1", "exp": int(self.now) - 120})
        self.rotated_access = _make_jwt({"sub": "u1", "ver": 2, "exp": int(self.now) + 86400})
        self.refresh_tok = _make_jwt({"sub": "u1", "typ": "refresh", "exp": int(self.now) + 7 * 86400})
        self.rotated_refresh = _make_jwt({"sub": "u1", "typ": "refresh", "ver": 2, "exp": int(self.now) + 7 * 86400})

    def tearDown(self) -> None:
        os.environ.pop("STOCKBIT_RATE_LIMIT_PER_MIN", None)
        os.environ.pop("ALLOW_SHARED_STOCKBIT_TOKEN", None)

    def test_parse_strict_number_kmbt_and_indonesian_locale(self) -> None:
        self.assertEqual(_parse_strict_number("12.5B"), 12_500_000_000.0)
        self.assertEqual(_parse_strict_number("1.2T"), 1_200_000_000_000.0)
        self.assertEqual(_parse_strict_number("450M"), 450_000_000.0)
        self.assertEqual(_parse_strict_number("250K"), 250_000.0)
        self.assertEqual(_parse_strict_number("12,5B"), 12_500_000_000.0)
        self.assertEqual(_parse_strict_number("(12.5M)"), -12_500_000.0)
        self.assertEqual(_parse_strict_number("Rp 4.500"), 4500.0)
        self.assertEqual(_parse_strict_number("Rp 1.250.000"), 1_250_000.0)
        self.assertEqual(_parse_strict_number("1.500,25"), 1500.25)
        self.assertEqual(_parse_strict_number("12.5"), 12.5)
        self.assertEqual(_parse_strict_number("4,200"), 4200.0)
        self.assertEqual(_parse_strict_number("0.854"), 0.854)

    def test_parse_keystats_der_pct_dividend_ttm_annualized_and_dash_duplicate(self) -> None:
        payload = {
            "data": {
                "closure_fin_items_results": [
                    {
                        "keystats_name": "Valuation",
                        "fin_name_results": [
                            {"fitem": {"name": "Current PE Ratio (Annualized)", "value": "-"}},
                            {"fitem": {"name": "Current PE Ratio (Annualized)", "value": "14.25"}},
                            {"fitem": {"name": "Return on Equity (Annualized)", "value": "18.5%"}},
                            {"fitem": {"name": "Debt to Equity Ratio (Quarter)", "value": "85.4%"}},
                            {"fitem": {"name": "Dividend Yield (TTM)", "value": "4.75%"}},
                        ],
                    }
                ]
            }
        }
        ks = parse_keystats(payload)
        self.assertEqual(ks["peRatio"], 14.25)
        self.assertEqual(ks["roe"], 18.5)
        self.assertAlmostEqual(ks["der"], 0.854, places=4)
        self.assertEqual(ks["dividendYield"], 4.75)

    def test_parse_market_detectors_foreign_english_type(self) -> None:
        payload = {
            "data": {
                "broker_summary": {
                    "brokers_buy": [
                        {"netbs_broker_code": "AK", "blot": "100", "bval": "1000000000", "type": "Foreign"},
                        {"netbs_broker_code": "ZP", "blot": "50", "bval": "500000000", "type": "Asing"},
                        {"netbs_broker_code": "YP", "blot": "200", "bval": "2000000000", "type": "Lokal"},
                    ],
                    "brokers_sell": [
                        {"netbs_broker_code": "BK", "slot": "-40", "sval": "-400000000", "type": "FOREIGN"},
                    ],
                },
                "bandar_detector": {"broker_accdist": "Big Acc"},
            }
        }
        parsed = parse_market_detectors(payload)
        self.assertAlmostEqual(parsed["netForeignValue"], 1_100_000_000.0, places=2)

    def test_parse_refresh_response_relative_expires_in(self) -> None:
        body = {
            "data": {
                "access_token": "opaque-non-jwt-access-token",
                "refresh_token": "opaque-non-jwt-refresh-token",
                "expires_in": 3600,
            }
        }
        parsed = parse_refresh_response(body, now=self.now)
        self.assertEqual(parsed["accessToken"], "opaque-non-jwt-access-token")
        self.assertEqual(parsed["refreshToken"], "opaque-non-jwt-refresh-token")
        self.assertEqual(parsed["expiresInSeconds"], 3600)
        self.assertTrue(parsed["expiresAt"].endswith("Z"))

    def test_stockbit_rate_limit_and_cache_control_no_store(self) -> None:
        def handler(request: httpx.Request) -> httpx.Response:
            path = request.url.path
            if path == "/login/refresh":
                return httpx.Response(
                    200,
                    json={"access_token": self.rotated_access, "refresh_token": self.rotated_refresh},
                )
            if path.startswith("/marketdetectors/"):
                return httpx.Response(200, json=_sample_market_detectors_payload("Big Acc"))
            if path.startswith("/company-price-feed/v2/orderbook/companies/"):
                return httpx.Response(200, json=_sample_orderbook_payload(empty_after_hours=False))
            if path.startswith("/keystats/ratio/v1/"):
                return httpx.Response(200, json=_sample_keystats_payload())
            return httpx.Response(404)

        provider = StockbitProvider(
            cache=TTLCache(default_ttl=900.0),
            http_client=httpx.Client(transport=httpx.MockTransport(handler), base_url="https://exodus.stockbit.com"),
            min_interval_sec=0.0,
            clock=lambda: self.now,
        )
        os.environ["STOCKBIT_RATE_LIMIT_PER_MIN"] = "3"
        app = create_app(stockbit_provider=provider, api_key="test-key")
        client = TestClient(_with_peer_host(app, "127.0.0.1"))
        auth = {"X-API-Key": "test-key"}

        # 1) /api/stockbit/refresh sets Cache-Control: no-store
        r_ref = client.post(
            "/api/stockbit/refresh",
            headers={**auth, "X-Stockbit-Refresh-Token": self.refresh_tok, "X-Forwarded-For": "198.51.100.1"},
        )
        self.assertEqual(r_ref.status_code, 200)
        self.assertEqual(r_ref.headers.get("cache-control"), "no-store")

        # 2) /api/stockbit/status returning refreshedTokens sets Cache-Control: no-store
        r_st = client.get(
            "/api/stockbit/status",
            headers={
                **auth,
                "X-Stockbit-Token": self.expired_access,
                "X-Stockbit-Refresh-Token": self.refresh_tok,
                "X-Forwarded-For": "198.51.100.1",
            },
        )
        self.assertEqual(r_st.status_code, 200)
        self.assertIsNotNone(r_st.json().get("refreshedTokens"))
        self.assertEqual(r_st.headers.get("cache-control"), "no-store")

        # 3) /api/stocks/BBRI/stockbit returning refreshedTokens sets Cache-Control: no-store
        r_enr = client.get(
            "/api/stocks/BBRI/stockbit",
            headers={
                **auth,
                "X-Stockbit-Token": self.expired_access,
                "X-Stockbit-Refresh-Token": self.refresh_tok,
                "X-Forwarded-For": "198.51.100.1",
            },
        )
        self.assertEqual(r_enr.status_code, 200)
        self.assertIsNotNone(r_enr.json().get("refreshedTokens"))
        self.assertEqual(r_enr.headers.get("cache-control"), "no-store")

        # 4) 4th request from same X-Forwarded-For IP hits 429 rate limit
        r_429 = client.get(
            "/api/stockbit/status",
            headers={**auth, "X-Forwarded-For": "198.51.100.1"},
        )
        self.assertEqual(r_429.status_code, 429)

        # 5) Different IP still allowed
        r_other = client.get(
            "/api/stockbit/status",
            headers={**auth, "X-Forwarded-For": "198.51.100.2"},
        )
        self.assertEqual(r_other.status_code, 200)


class TestStockbitV18SessionIsolation(unittest.TestCase):
    def setUp(self) -> None:
        for k in (
            "STOCKBIT_ACCESS_TOKEN",
            "STOCKBIT_SERVER_SESSION_MODE",
            "STOCKBIT_SESSION_SQLITE_PATH",
            "STOCKBIT_RATE_LIMIT_PER_MIN",
            "ALLOW_SHARED_STOCKBIT_TOKEN",
        ):
            os.environ.pop(k, None)
        self.now = 1_760_000_000.0
        self.mono = 300.0
        self.env_expired_access = _make_jwt({"sub": "env-global", "exp": int(self.now) - 60})
        self.runtime_valid_access = _make_jwt({"sub": "runtime-global", "exp": int(self.now) + 7200})
        self.user_expired_access = _make_jwt({"sub": "device-a", "exp": int(self.now) - 120})
        self.rotated_access = _make_jwt({"sub": "device-a", "ver": 2, "exp": int(self.now) + 86400})
        self.refresh_tok = _make_jwt({"sub": "device-a", "typ": "refresh", "exp": int(self.now) + 7 * 86400})
        self.rotated_refresh = _make_jwt({"sub": "device-a", "typ": "refresh", "ver": 2, "exp": int(self.now) + 7 * 86400})

    def tearDown(self) -> None:
        for k in (
            "STOCKBIT_ACCESS_TOKEN",
            "STOCKBIT_SERVER_SESSION_MODE",
            "STOCKBIT_SESSION_SQLITE_PATH",
            "STOCKBIT_RATE_LIMIT_PER_MIN",
            "ALLOW_SHARED_STOCKBIT_TOKEN",
        ):
            os.environ.pop(k, None)

    def test_b1_no_env_or_runtime_fallback_token_leak_in_refresh(self) -> None:
        refresh_calls = 0

        def handler(request: httpx.Request) -> httpx.Response:
            nonlocal refresh_calls
            if request.url.path == "/login/refresh":
                refresh_calls += 1
                return httpx.Response(
                    200,
                    json={"access_token": self.rotated_access, "refresh_token": self.rotated_refresh},
                )
            return httpx.Response(404)

        os.environ["STOCKBIT_ACCESS_TOKEN"] = self.env_expired_access
        provider = StockbitProvider(
            cache=TTLCache(default_ttl=900.0),
            http_client=httpx.Client(transport=httpx.MockTransport(handler), base_url="https://exodus.stockbit.com"),
            min_interval_sec=0.0,
            clock=lambda: self.now,
            mono_clock=lambda: self.mono,
        )
        provider._runtime_token = self.runtime_valid_access

        app = create_app(stockbit_provider=provider, api_key="test-key")
        client = TestClient(app)
        auth = {"X-API-Key": "test-key"}

        # 1) GET /api/stockbit/status without X-Stockbit-Refresh-Token never refreshes or returns refreshedTokens
        r_st = client.get("/api/stockbit/status", headers=auth)
        self.assertEqual(r_st.status_code, 200)
        self.assertIsNone(r_st.json().get("refreshedTokens"))
        self.assertNotIn(self.runtime_valid_access, r_st.text)
        self.assertNotIn(self.env_expired_access, r_st.text)
        self.assertEqual(refresh_calls, 0)

        # 2) POST /api/stockbit/refresh without explicit refresh token never returns env/global tokens
        r_ref_empty = client.post("/api/stockbit/refresh", headers=auth)
        self.assertEqual(r_ref_empty.status_code, 200)
        d_empty = r_ref_empty.json()
        self.assertFalse(d_empty["refreshed"])
        self.assertIsNone(d_empty.get("accessToken"))
        self.assertIsNone(d_empty.get("refreshToken"))
        self.assertNotIn(self.runtime_valid_access, r_ref_empty.text)
        self.assertEqual(refresh_calls, 0)

        # 3) Caller explicitly passes X-Stockbit-Refresh-Token without X-Stockbit-Token:
        #    refreshes ONLY caller's session and does NOT mutate global _runtime_token
        r_ref_hdr = client.get(
            "/api/stockbit/status",
            headers={**auth, "X-Stockbit-Refresh-Token": self.refresh_tok},
        )
        self.assertEqual(r_ref_hdr.status_code, 200)
        d_hdr = r_ref_hdr.json()
        self.assertEqual(refresh_calls, 1)
        self.assertEqual(d_hdr["refreshedTokens"]["accessToken"], self.rotated_access)
        self.assertEqual(provider._runtime_token, self.runtime_valid_access)

    def test_b1_server_session_mode_device_isolation_and_no_raw_tokens_in_json(self) -> None:
        import tempfile

        refresh_calls = 0

        def handler(request: httpx.Request) -> httpx.Response:
            nonlocal refresh_calls
            path = request.url.path
            if path == "/login/refresh":
                refresh_calls += 1
                return httpx.Response(
                    200,
                    json={"access_token": self.rotated_access, "refresh_token": self.rotated_refresh},
                )
            if path.startswith("/marketdetectors/"):
                self.assertEqual(request.headers.get("Authorization"), f"Bearer {self.rotated_access}")
                return httpx.Response(200, json=_sample_market_detectors_payload("Big Acc"))
            if path.startswith("/company-price-feed/v2/orderbook/companies/"):
                return httpx.Response(200, json=_sample_orderbook_payload(empty_after_hours=False))
            if path.startswith("/keystats/ratio/v1/"):
                return httpx.Response(200, json=_sample_keystats_payload())
            return httpx.Response(404)

        os.environ["STOCKBIT_SERVER_SESSION_MODE"] = "true"
        os.environ["STOCKBIT_ACCESS_TOKEN"] = self.runtime_valid_access

        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "sb_sessions.db")
            provider = StockbitProvider(
                cache=TTLCache(default_ttl=900.0),
                http_client=httpx.Client(transport=httpx.MockTransport(handler), base_url="https://exodus.stockbit.com"),
                min_interval_sec=0.0,
                clock=lambda: self.now,
                mono_clock=lambda: self.mono,
                session_sqlite_path=db_path,
            )
            app = create_app(stockbit_provider=provider, api_key="test-key")
            client = TestClient(app)
            auth = {"X-API-Key": "test-key"}

            # 1) Missing X-Device-Id on POST /api/stockbit/token -> 422
            r_no_dev = client.post(
                "/api/stockbit/token",
                headers=auth,
                json={"accessToken": self.user_expired_access, "refreshToken": self.refresh_tok},
            )
            self.assertEqual(r_no_dev.status_code, 422)

            # 2) Device A binds session (expired access + valid refresh) -> never echoes raw tokens
            r_bind = client.post(
                "/api/stockbit/token",
                headers={**auth, "X-Device-Id": "device-A"},
                json={"accessToken": self.user_expired_access, "refreshToken": self.refresh_tok},
            )
            self.assertEqual(r_bind.status_code, 200)
            self.assertNotIn(self.user_expired_access, r_bind.text)
            self.assertNotIn(self.refresh_tok, r_bind.text)
            self.assertEqual(r_bind.json()["source"], "device_session")
            self.assertFalse(r_bind.json()["ephemeral"])

            # 3) Device B is completely isolated from Device A and env STOCKBIT_ACCESS_TOKEN
            r_dev_b = client.get(
                "/api/stockbit/status",
                headers={**auth, "X-Device-Id": "device-B"},
            )
            self.assertEqual(r_dev_b.status_code, 200)
            self.assertFalse(r_dev_b.json()["configured"])
            self.assertFalse(r_dev_b.json()["valid"])
            self.assertEqual(r_dev_b.json()["source"], "none")

            # 4) Device A fetches enrichment using only X-Device-Id -> server auto-refreshes,
            #    saves rotated token in SQLite, and OMITS raw tokens from JSON response
            r_enr = client.get(
                "/api/stocks/BBRI/stockbit",
                headers={**auth, "X-Device-Id": "device-A"},
            )
            self.assertEqual(r_enr.status_code, 200)
            de = r_enr.json()
            self.assertTrue(de["available"])
            self.assertEqual(refresh_calls, 1)
            self.assertIsNone(de.get("refreshedTokens"))
            self.assertNotIn(self.rotated_access, r_enr.text)
            self.assertNotIn(self.rotated_refresh, r_enr.text)

            # 5) POST /api/stockbit/refresh with X-Device-Id refreshes server-side and omits raw tokens
            r_ref = client.post(
                "/api/stockbit/refresh",
                headers={**auth, "X-Device-Id": "device-A"},
            )
            self.assertEqual(r_ref.status_code, 200)
            dr = r_ref.json()
            self.assertTrue(dr["refreshed"])
            self.assertIsNone(dr.get("accessToken"))
            self.assertIsNone(dr.get("refreshToken"))
            self.assertNotIn(self.rotated_access, r_ref.text)
            self.assertNotIn(self.rotated_refresh, r_ref.text)

            # 6) DELETE /api/stockbit/token clears ONLY Device A's session
            r_del = client.delete(
                "/api/stockbit/token",
                headers={**auth, "X-Device-Id": "device-A"},
            )
            self.assertEqual(r_del.status_code, 200)
            self.assertFalse(r_del.json()["configured"])
            provider.close()

    def test_parse_strict_number_three_decimal_ratio_not_thousands(self) -> None:
        self.assertEqual(_parse_strict_number("1.250"), 1.25)
        self.assertEqual(_parse_strict_number("12.345"), 12.345)
        self.assertEqual(_parse_strict_number("0.750x"), 0.75)
        # Explicit IDR/Rp prefix and multi-dot Indonesian thousands remain supported
        self.assertEqual(_parse_strict_number("Rp 4.500"), 4500.0)
        self.assertEqual(_parse_strict_number("1.250.000"), 1250000.0)
        self.assertEqual(_parse_strict_number("1.500,25"), 1500.25)

    def test_server_session_refresh_without_device_id_returns_422_without_burning_token(self) -> None:
        import tempfile

        refresh_calls = 0

        def handler(request: httpx.Request) -> httpx.Response:
            nonlocal refresh_calls
            if request.url.path == "/login/refresh":
                refresh_calls += 1
                return httpx.Response(
                    200,
                    json={"access_token": self.rotated_access, "refresh_token": self.rotated_refresh},
                )
            return httpx.Response(404)

        os.environ["STOCKBIT_SERVER_SESSION_MODE"] = "true"
        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "sb_sessions_422.db")
            provider = StockbitProvider(
                cache=TTLCache(default_ttl=900.0),
                http_client=httpx.Client(transport=httpx.MockTransport(handler), base_url="https://exodus.stockbit.com"),
                min_interval_sec=0.0,
                clock=lambda: self.now,
                mono_clock=lambda: self.mono,
                session_sqlite_path=db_path,
            )
            try:
                app = create_app(stockbit_provider=provider, api_key="test-key")
                client = TestClient(app)
                auth = {"X-API-Key": "test-key"}

                # Even when an explicit refresh token is passed in header or body,
                # missing X-Device-Id in server-session mode MUST fail with 422 BEFORE hitting /login/refresh
                r_hdr = client.post(
                    "/api/stockbit/refresh",
                    headers={**auth, "X-Stockbit-Refresh-Token": self.refresh_tok},
                )
                self.assertEqual(r_hdr.status_code, 422)
                self.assertEqual(refresh_calls, 0)

                r_body = client.post(
                    "/api/stockbit/refresh",
                    headers=auth,
                    json={"refreshToken": self.refresh_tok},
                )
                self.assertEqual(r_body.status_code, 422)
                self.assertEqual(refresh_calls, 0)

                # DELETE /api/stockbit/token without X-Device-Id in server-session mode -> 422
                r_del_no_dev = client.delete("/api/stockbit/token", headers=auth)
                self.assertEqual(r_del_no_dev.status_code, 422)
            finally:
                provider.close()



    def test_v22_2_stockbit_token_request_max_length_and_device_session_lru_cap(self) -> None:
        """[P2 #14] StockbitTokenRequest caps length at 4096, _DeviceSessionStore caps at 500 LRU, and tightens WAL/SHM perms."""
        import stat
        import tempfile
        from stockbit_provider import _DeviceSessionStore

        # 1. Request length bounds (4096)
        os.environ["STOCKBIT_SERVER_SESSION_MODE"] = "true"
        provider = StockbitProvider(cache=TTLCache(default_ttl=900.0), min_interval_sec=0.0)
        try:
            app = create_app(stockbit_provider=provider, api_key="sb-len-key")
            client = TestClient(app)
            hdrs = {"X-API-Key": "sb-len-key", "X-Device-Id": "dev-1"}

            r_big_acc = client.post("/api/stockbit/token", headers=hdrs, json={"accessToken": "a" * 4097})
            self.assertEqual(r_big_acc.status_code, 422)

            r_big_ref = client.post(
                "/api/stockbit/token",
                headers=hdrs,
                json={"accessToken": "valid-token", "refreshToken": "r" * 4097},
            )
            self.assertEqual(r_big_ref.status_code, 422)
        finally:
            provider.close()

        # 2. Default cap is 500
        self.assertEqual(_DeviceSessionStore.DEFAULT_MAX_SESSIONS, 500)

        # 3. RAM mode LRU eviction
        ram_store = _DeviceSessionStore(max_sessions=3)
        ram_store.save("d1", access_token="t1", now=1.0)
        ram_store.save("d2", access_token="t2", now=2.0)
        ram_store.save("d3", access_token="t3", now=3.0)
        # Touch d1 so d2 becomes LRU
        self.assertIsNotNone(ram_store.get("d1"))
        ram_store.save("d4", access_token="t4", now=4.0)
        self.assertIsNotNone(ram_store.get("d1"))
        self.assertIsNone(ram_store.get("d2"))
        self.assertIsNotNone(ram_store.get("d3"))
        self.assertIsNotNone(ram_store.get("d4"))

        # 4. SQLite mode LRU eviction + 0600 permissions on db/-wal/-shm
        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "sb_lru.db")
            sql_store = _DeviceSessionStore(sqlite_path=db_path, max_sessions=3)
            try:
                for idx in range(5):
                    sql_store.save(f"dev-{idx}", access_token=f"tok-{idx}", now=float(idx + 1))
                self.assertIsNone(sql_store.get("dev-0"))
                self.assertIsNone(sql_store.get("dev-1"))
                self.assertIsNotNone(sql_store.get("dev-2"))
                self.assertIsNotNone(sql_store.get("dev-3"))
                self.assertIsNotNone(sql_store.get("dev-4"))

                for suffix in ("", "-wal", "-shm"):
                    p = f"{db_path}{suffix}"
                    if os.path.exists(p):
                        mode = stat.S_IMODE(os.stat(p).st_mode)
                        self.assertEqual(mode, 0o600, f"Expected 0600 on {p}, got {oct(mode)}")
            finally:
                sql_store.close()

    def test_v22_5_p3_14_sqlite_device_session_index_and_throttled_lru_touch(self) -> None:
        """[P3 #14] SQLite session store indexes updated_at and touches updated_at on get() (>60s) for true LRU."""
        import tempfile
        from stockbit_provider import _DeviceSessionStore

        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "sb_true_lru.db")
            store = _DeviceSessionStore(sqlite_path=db_path, max_sessions=2)
            try:
                # 1. Verify idx_stockbit_sessions_updated index exists
                idx_row = store._conn.execute(
                    "SELECT name FROM sqlite_master WHERE type='index' AND name='idx_stockbit_sessions_updated'"
                ).fetchone()
                self.assertIsNotNone(idx_row)

                # 2. Save dev-a (t=1000) and dev-b (t=1050)
                store.save("dev-a", access_token="tok-a", now=1000.0)
                store.save("dev-b", access_token="tok-b", now=1050.0)

                # 3. Throttled get within 60s does NOT update updated_at
                got_throttled = store.get("dev-a", now=1030.0)
                self.assertIsNotNone(got_throttled)
                self.assertEqual(got_throttled["updatedAt"], 1000.0)

                # 4. Get after >60s touches updated_at to 1100.0
                got_touched = store.get("dev-a", now=1100.0)
                self.assertIsNotNone(got_touched)
                self.assertEqual(got_touched["updatedAt"], 1100.0)

                # 5. Inserting dev-c evicts dev-b (1050.0) instead of dev-a (1100.0) -> true LRU
                store.save("dev-c", access_token="tok-c", now=1110.0)
                self.assertIsNotNone(store.get("dev-a", now=1115.0))
                self.assertIsNone(store.get("dev-b", now=1115.0))
                self.assertIsNotNone(store.get("dev-c", now=1115.0))
            finally:
                store.close()




class BrokerTrendV231Test(unittest.TestCase):
    """v23.1 Workstream 1A regression tests for GET /api/stockbit/broker-trend/{ticker}."""

    def _seed_alpha_db(
        self,
        db_path: str,
        snapshots: list[tuple[str, str, dict]],
        foreign_flows: list[tuple[str, str, float]] | None = None,
    ) -> None:
        from alpha.db import init_db, tx
        from alpha.warehouse import init_warehouse_tables

        init_db(db_path)
        init_warehouse_tables(db_path)
        with tx(db_path) as cx:
            for idx, (ticker, sdate, snap_dict) in enumerate(snapshots, start=1):
                cx.execute(
                    """
                    INSERT INTO signal_log (signal_date, ticker, source, engine_version, decision)
                    VALUES (?, ?, 'LIVE', 'v1', 'WAIT')
                    """,
                    (sdate, ticker),
                )
                sig_id = cx.execute("SELECT last_insert_rowid()").fetchone()[0]
                cx.execute(
                    """
                    INSERT INTO broker_snapshot (signal_id, ticker, signal_date, snapshot_json)
                    VALUES (?, ?, ?, ?)
                    """,
                    (sig_id, ticker, sdate, json.dumps(snap_dict)),
                )
            for ticker, tdate, fnet in (foreign_flows or []):
                cx.execute(
                    """
                    INSERT INTO daily_foreign_flow (trade_date, ticker, foreign_buy, foreign_sell, foreign_net, source)
                    VALUES (?, ?, ?, ?, ?, 'stockbit')
                    """,
                    (tdate, ticker, max(fnet, 0.0), max(-fnet, 0.0), fnet),
                )

    def test_broker_trend_auth_and_strict_ticker_validation(self) -> None:
        import tempfile

        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "empty_alpha.db")
            with mock.patch.dict(os.environ, {"ALPHA_DB_PATH": db_path}, clear=False):
                app = create_app(api_key="trend-key")
                client = TestClient(app)

                # Missing API key -> 401
                r_unauth = client.get("/api/stockbit/broker-trend/BBCA")
                self.assertEqual(r_unauth.status_code, 401)

                # Invalid tickers -> 422
                for bad in ("^JKSE", "AB", "TOOLONG12", "BB-CA"):
                    r_bad = client.get(
                        f"/api/stockbit/broker-trend/{bad}",
                        headers={"X-API-Key": "trend-key"},
                    )
                    self.assertEqual(r_bad.status_code, 422, f"Expected 422 for {bad}")

                # Valid 4-char & 5-char tickers -> 200 UNAVAILABLE
                for good in ("BBCA", "BBCAW"):
                    r_ok = client.get(
                        f"/api/stockbit/broker-trend/{good}",
                        headers={"X-API-Key": "trend-key"},
                    )
                    self.assertEqual(r_ok.status_code, 200)
                    body = r_ok.json()
                    self.assertEqual(body["schemaVersion"], "1.0")
                    self.assertEqual(body["ticker"], good)
                    self.assertEqual(body["dataStatus"], "UNAVAILABLE")
                    self.assertEqual(body["sessionsAvailable"], 0)
                    self.assertEqual(body["trendLabel"], "NETRAL")

    def test_broker_trend_insufficient_history_and_big_dist_override(self) -> None:
        import tempfile

        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "alpha_insuff.db")
            self._seed_alpha_db(
                db_path,
                [
                    ("BBCA", "2026-12-08", {"bandar": {"brokerAccDist": "Normal Acc", "average": 9850.0, "netForeignValue": 5e9, "brokersBuy": [{"code": "ZP"}, {"code": "AK"}, {"code": "BK"}]}}),
                    ("BBCA", "2026-12-07", {"bandar": {"brokerAccDist": "Normal Acc", "average": 9800.0, "netForeignValue": 4e9, "brokersBuy": [{"code": "ZP"}, {"code": "AK"}, {"code": "BK"}]}}),
                    ("BBRI", "2026-12-08", {"bandar": {"brokerAccDist": "Big Dist", "average": 4500.0, "netForeignValue": -12e9, "brokersBuy": [{"code": "YP"}]}}),
                ],
            )
            with mock.patch.dict(os.environ, {"ALPHA_DB_PATH": db_path}, clear=False):
                app = create_app(api_key="trend-key")
                client = TestClient(app)

                r_bbca = client.get("/api/stockbit/broker-trend/BBCA?days=5", headers={"X-API-Key": "trend-key"})
                self.assertEqual(r_bbca.status_code, 200)
                b = r_bbca.json()
                self.assertEqual(b["dataStatus"], "INSUFFICIENT_HISTORY")
                self.assertEqual(b["sessionsAvailable"], 2)
                self.assertEqual(b["trendLabel"], "NETRAL")
                self.assertIn("2/3", b["summaryNote"])

                r_bbri = client.get("/api/stockbit/broker-trend/BBRI?days=5", headers={"X-API-Key": "trend-key"})
                self.assertEqual(r_bbri.status_code, 200)
                b2 = r_bbri.json()
                self.assertEqual(b2["dataStatus"], "INSUFFICIENT_HISTORY")
                self.assertEqual(b2["trendLabel"], "DISTRIBUSI_BERAT")

    def test_broker_trend_section_4_1_thresholds_and_foreign_flow_fallback(self) -> None:
        import tempfile

        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "alpha_thresh.db")
            # 1) TLKM: 4/5 Acc, consistent top-3 (ZP, AK, BK), foreign flow sourced from daily_foreign_flow fallback
            tlkm_snaps = [
                ("TLKM.JK", f"2026-12-0{d}", {
                    "bandar": {
                        "brokerAccDist": "Normal Acc" if d >= 4 else "Neutral",
                        "average": 3100.0 + d * 10,
                        "brokersBuy": [{"code": "ZP", "avgPrice": 3120, "value": 5e9}, {"code": "AK", "avgPrice": 3110, "value": 4e9}, {"code": "BK", "avgPrice": 3105, "value": 3e9}],
                    }
                })
                for d in (3, 4, 5, 6, 7)
            ]
            tlkm_ff = [("TLKM.JK", f"2026-12-0{d}", 3_000_000_000.0) for d in (3, 4, 5, 6, 7)]

            # 2) ASII: 3/5 Dist + negative net foreign -> DISTRIBUSI_BERAT
            asii_snaps = [
                ("ASII", f"2026-12-0{d}", {
                    "bandar": {
                        "brokerAccDist": "Normal Dist" if d in (5, 6, 7) else "Small Acc",
                        "average": 5100.0,
                        "netForeignValue": -6_000_000_000.0 if d in (5, 6, 7) else 1_000_000_000.0,
                        "brokersBuy": [{"code": f"B{d}"}],
                    }
                })
                for d in (3, 4, 5, 6, 7)
            ]

            # 3) ADRO: 3/5 Acc, 1 Dist, 1 Neutral, rotating brokers -> AKUMULASI_AWAL
            adro_snaps = [
                ("ADRO", f"2026-12-0{d}", {
                    "bandar": {
                        "brokerAccDist": "Small Acc" if d in (5, 6, 7) else ("Small Dist" if d == 4 else "Neutral"),
                        "average": 2650.0,
                        "netForeignValue": 2_000_000_000.0,
                        "brokersBuy": [{"code": f"X{d}"}, {"code": f"Y{d}"}, {"code": f"Z{d}"}],
                    }
                })
                for d in (3, 4, 5, 6, 7)
            ]

            self._seed_alpha_db(db_path, tlkm_snaps + asii_snaps + adro_snaps, foreign_flows=tlkm_ff)

            with mock.patch.dict(os.environ, {"ALPHA_DB_PATH": db_path}, clear=False):
                app = create_app(api_key="trend-key")
                client = TestClient(app)

                r1 = client.get("/api/stockbit/broker-trend/TLKM?days=5", headers={"X-API-Key": "trend-key"})
                self.assertEqual(r1.status_code, 200)
                b1 = r1.json()
                self.assertEqual(b1["dataStatus"], "COMPLETE")
                self.assertEqual(b1["sessionsAvailable"], 5)
                self.assertEqual(b1["accSessionsCount"], 4)
                self.assertEqual(b1["trendLabel"], "AKUMULASI_KONSISTEN")
                self.assertEqual(b1["cumulativeNetForeignIdr"], 15_000_000_000.0)
                self.assertGreaterEqual(b1["top3ConsistencyPct"], 60.0)
                self.assertEqual(b1["latestBrokerAvgPrice"], 3170.0)

                r2 = client.get("/api/stockbit/broker-trend/ASII?days=5", headers={"X-API-Key": "trend-key"})
                self.assertEqual(r2.status_code, 200)
                b2 = r2.json()
                self.assertEqual(b2["trendLabel"], "DISTRIBUSI_BERAT")
                self.assertEqual(b2["distSessionsCount"], 3)
                self.assertLess(b2["cumulativeNetForeignIdr"], 0.0)

                r3 = client.get("/api/stockbit/broker-trend/ADRO?days=5", headers={"X-API-Key": "trend-key"})
                self.assertEqual(r3.status_code, 200)
                b3 = r3.json()
                self.assertEqual(b3["trendLabel"], "AKUMULASI_AWAL")

    def test_broker_trend_cache_ttl_and_rate_limit(self) -> None:
        import tempfile
        from datetime import datetime, timedelta, timezone
        from routers.stockbit import (
            BROKER_TREND_TTL_MARKET_HOURS,
            BROKER_TREND_TTL_OFF_HOURS,
            _broker_trend_cache_ttl,
        )

        wib = timezone(timedelta(hours=7))
        # Wednesday 10:15 WIB -> 15m (900s)
        self.assertEqual(
            _broker_trend_cache_ttl(datetime(2026, 12, 9, 10, 15, tzinfo=wib)),
            BROKER_TREND_TTL_MARKET_HOURS,
        )
        # Wednesday 20:00 WIB -> 6h (21600s)
        self.assertEqual(
            _broker_trend_cache_ttl(datetime(2026, 12, 9, 20, 0, tzinfo=wib)),
            BROKER_TREND_TTL_OFF_HOURS,
        )
        # Saturday 11:00 WIB -> 6h (21600s)
        self.assertEqual(
            _broker_trend_cache_ttl(datetime(2026, 12, 12, 11, 0, tzinfo=wib)),
            BROKER_TREND_TTL_OFF_HOURS,
        )

        with tempfile.TemporaryDirectory() as tmpdir:
            db_path = os.path.join(tmpdir, "alpha_ttl.db")
            self._seed_alpha_db(
                db_path,
                [("BBCA", "2026-12-08", {"bandar": {"brokerAccDist": "Normal Acc", "netForeignValue": 1e9}})],
            )
            with mock.patch.dict(
                os.environ,
                {"ALPHA_DB_PATH": db_path, "OVERLAY_RATE_LIMIT_PER_MIN": "2"},
                clear=False,
            ):
                app = create_app(api_key="trend-key")
                client = TestClient(app)

                r1 = client.get("/api/stockbit/broker-trend/BBCA", headers={"X-API-Key": "trend-key"})
                self.assertEqual(r1.status_code, 200)
                self.assertEqual(r1.json()["sessionsAvailable"], 1)

                # Even if underlying DB is removed, 2nd call serves from TTL cache
                os.remove(db_path)
                r2 = client.get("/api/stockbit/broker-trend/BBCA", headers={"X-API-Key": "trend-key"})
                self.assertEqual(r2.status_code, 200)
                self.assertEqual(r2.json()["sessionsAvailable"], 1)

                # 3rd call hits OVERLAY_RATE_LIMIT_PER_MIN=2 -> 429
                r3 = client.get("/api/stockbit/broker-trend/BBCA", headers={"X-API-Key": "trend-key"})
                self.assertEqual(r3.status_code, 429)

    def test_broker_trend_25_ticker_lq45_smoke_calibration(self) -> None:
        """Appendix #4 smoke calibration: 25 LQ45 tickers on a normal market week must have <= 40% DISTRIBUSI_BERAT."""
        from routers.stockbit import evaluate_broker_trend_sessions

        lq45_25 = [
            "BBCA", "BBRI", "BMRI", "BBNI", "TLKM",
            "ASII", "ADRO", "PTBA", "ITMG", "UNTR",
            "INDF", "ICBP", "UNVR", "CPIN", "KLBF",
            "ANTM", "INCO", "MDKA", "PGAS", "AKRA",
            "MEDC", "EXCL", "ISAT", "AMRT", "BRIS",
        ]
        self.assertEqual(len(lq45_25), 25)

        # Deterministic normal-market-week profiles across 25 LQ45 stocks:
        # 6 strong acc, 6 early acc, 8 neutral/mixed, 5 heavy distribution (20% <= 40% cap)
        label_counts: dict[str, int] = {
            "AKUMULASI_KONSISTEN": 0,
            "AKUMULASI_AWAL": 0,
            "NETRAL": 0,
            "DISTRIBUSI_BERAT": 0,
        }

        for idx, ticker in enumerate(lq45_25):
            if idx < 6:
                # Consistent accumulation (4/5 Acc, positive foreign, consistent top-3)
                sessions = [
                    {
                        "brokerAccDist": "Normal Acc" if s < 4 else "Neutral",
                        "netForeignValue": 4e9,
                        "average": 5000.0,
                        "brokersBuy": [{"code": "ZP"}, {"code": "AK"}, {"code": "BK"}],
                    }
                    for s in range(5)
                ]
            elif idx < 12:
                # Early accumulation (3/5 Acc, 1 Dist, 1 Neutral, rotating brokers)
                sessions = [
                    {
                        "brokerAccDist": "Small Acc" if s < 3 else ("Small Dist" if s == 3 else "Neutral"),
                        "netForeignValue": 1.5e9,
                        "average": 3200.0,
                        "brokersBuy": [{"code": f"A{s}"}, {"code": f"B{s}"}, {"code": f"C{s}"}],
                    }
                    for s in range(5)
                ]
            elif idx < 20:
                # Normal choppy/neutral sessions (2 Acc, 2 Dist, 1 Neutral)
                labels_seq = ["Neutral", "Small Acc", "Small Dist", "Small Acc", "Small Dist"]
                sessions = [
                    {
                        "brokerAccDist": labels_seq[s],
                        "netForeignValue": 0.5e9 if s % 2 == 0 else -0.4e9,
                        "average": 2500.0,
                        "brokersBuy": [{"code": f"N{s}"}, {"code": "YP"}, {"code": "PD"}],
                    }
                    for s in range(5)
                ]
            else:
                # Heavy distribution (3/5 or 4/5 Dist + negative foreign)
                sessions = [
                    {
                        "brokerAccDist": "Normal Dist" if s < 4 else "Neutral",
                        "netForeignValue": -8e9,
                        "average": 1900.0,
                        "brokersBuy": [{"code": "YP"}, {"code": "PD"}, {"code": "XC"}],
                    }
                    for s in range(5)
                ]

            res = evaluate_broker_trend_sessions(ticker, days_requested=5, sessions=sessions)
            self.assertEqual(res.dataStatus, "COMPLETE")
            self.assertEqual(res.sessionsAvailable, 5)
            label_counts[res.trendLabel] += 1

        dist_ratio = label_counts["DISTRIBUSI_BERAT"] / len(lq45_25)
        self.assertLessEqual(
            dist_ratio,
            0.40,
            f"DISTRIBUSI_BERAT ratio {dist_ratio:.2%} exceeded 40% cap: {label_counts}",
        )
        self.assertEqual(label_counts["AKUMULASI_KONSISTEN"], 6)
        self.assertEqual(label_counts["AKUMULASI_AWAL"], 6)
        self.assertEqual(label_counts["NETRAL"], 8)
        self.assertEqual(label_counts["DISTRIBUSI_BERAT"], 5)


    def test_normalize_stockbit_token_strips_quotes_auth_and_newlines(self):
        from stockbit_parsers import normalize_stockbit_token

        raw = '  "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.\neyJzdWIiOiIxMjM0NSJ9.\n  c2lnbmF0dXJl"  '
        self.assertEqual(
            normalize_stockbit_token(raw),
            "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NSJ9.c2lnbmF0dXJl",
        )
        self.assertEqual(normalize_stockbit_token("'Bearer abc.def.ghi'"), "abc.def.ghi")
        self.assertEqual(normalize_stockbit_token("   "), "")


if __name__ == "__main__":
    unittest.main()
