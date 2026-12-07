"""Pluggable IDX market data providers, technical analytics engine, and signal tracker.

Provider priority (automatic fallback):
- Market data / OHLCV / Quotes: GoAPI.io (GOAPI_API_KEY) -> EODHD (EODHD_API_KEY) -> Yahoo Finance (built-in)
- Fundamentals / Multi-year / Corporate Actions: Sectors.app (SECTORS_API_KEY) -> EODHD (EODHD_API_KEY) -> Yahoo Finance (built-in)
"""

from __future__ import annotations

import concurrent.futures
import logging
import math
import os
import sqlite3
import threading
import time
from datetime import datetime, timedelta, timezone
from typing import Any, Optional

import httpx

from cache import BaseTTLCache, create_cache
from idx_universe import IDX_UNIVERSE

logger = logging.getLogger("sahambot.providers")

WIB = timezone(timedelta(hours=7))
DEFAULT_USER_AGENT = (
    "Mozilla/5.0 (compatible; SahamBot-IDX-Proxy/1.0; +https://github.com/sahambot)"
)
YAHOO_USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
)

_VERDICT_FILTER_ALIASES: dict[str, set[str]] = {
    "LAYAK": {"BUY", "ACCUMULATE", "LAYAK"},
    "TUNGGU": {"WAIT", "HOLD", "TUNGGU"},
    "HINDARI": {"AVOID", "SELL", "HINDARI"},
}


def now_wib_iso() -> str:
    return datetime.now(WIB).isoformat(timespec="seconds")


def safe_float(value: Any, digits: Optional[int] = 4) -> Optional[float]:
    """Sanitize numeric values into finite float or None (never NaN/Inf)."""
    if value is None or isinstance(value, bool):
        return None
    try:
        num = float(value)
    except (TypeError, ValueError):
        return None
    if not math.isfinite(num):
        return None
    return round(num, digits) if digits is not None else num


def safe_int(value: Any) -> Optional[int]:
    if value is None or isinstance(value, bool):
        return None
    try:
        num = float(value)
    except (TypeError, ValueError):
        return None
    if not math.isfinite(num):
        return None
    return int(round(num))


def normalize_ticker(raw_ticker: str) -> str:
    """Normalize an IDX ticker to uppercase 4-letter root (or ^JKSE for IHSG)."""
    cleaned = raw_ticker.strip().upper()
    if cleaned in {"^JKSE", "JKSE", "IHSG", "COMPOSITE"}:
        return "^JKSE"
    if cleaned.endswith(".JK"):
        cleaned = cleaned[:-3]
    return cleaned


def to_yahoo_symbol(ticker: str) -> str:
    norm = normalize_ticker(ticker)
    if norm.startswith("^") or "." in norm:
        return norm
    return f"{norm}.JK"


def syariah_universe_count() -> int:
    return sum(1 for meta in IDX_UNIVERSE.values() if meta.get("isSyariah"))


def is_idx_intraday_wib(dt: Optional[datetime] = None) -> bool:
    current = dt or datetime.now(WIB)
    if current.weekday() >= 5:
        return False
    hhmm = current.hour * 100 + current.minute
    return 900 <= hhmm <= 1615


# ---------------------------------------------------------------------------
# Pure-Python Technical Indicator Engine (zero pandas/numpy dependency)
# ---------------------------------------------------------------------------

def _sma_series(values: list[float], period: int) -> list[Optional[float]]:
    out: list[Optional[float]] = [None] * len(values)
    if period <= 0 or len(values) < period:
        return out
    window_sum = sum(values[:period])
    out[period - 1] = window_sum / period
    for i in range(period, len(values)):
        window_sum += values[i] - values[i - period]
        out[i] = window_sum / period
    return out


def _ema_series(values: list[float], period: int) -> list[Optional[float]]:
    out: list[Optional[float]] = [None] * len(values)
    if period <= 0 or len(values) < period:
        return out
    k = 2.0 / (period + 1.0)
    ema = sum(values[:period]) / period
    out[period - 1] = ema
    for i in range(period, len(values)):
        ema = values[i] * k + ema * (1.0 - k)
        out[i] = ema
    return out


def _rsi_series(closes: list[float], period: int = 14) -> list[Optional[float]]:
    n = len(closes)
    out: list[Optional[float]] = [None] * n
    if n <= period:
        return out
    gains: list[float] = []
    losses: list[float] = []
    for i in range(1, n):
        diff = closes[i] - closes[i - 1]
        gains.append(max(diff, 0.0))
        losses.append(max(-diff, 0.0))
    avg_gain = sum(gains[:period]) / period
    avg_loss = sum(losses[:period]) / period
    out[period] = 100.0 if avg_loss == 0 else 100.0 - (100.0 / (1.0 + avg_gain / avg_loss))
    for i in range(period, len(gains)):
        avg_gain = (avg_gain * (period - 1) + gains[i]) / period
        avg_loss = (avg_loss * (period - 1) + losses[i]) / period
        out[i + 1] = 100.0 if avg_loss == 0 else 100.0 - (100.0 / (1.0 + avg_gain / avg_loss))
    return out


def _macd_series(
    closes: list[float], fast: int = 12, slow: int = 26, signal: int = 9
) -> tuple[list[Optional[float]], list[Optional[float]], list[Optional[float]]]:
    n = len(closes)
    ema_fast = _ema_series(closes, fast)
    ema_slow = _ema_series(closes, slow)
    macd_line: list[Optional[float]] = [None] * n
    valid_macd: list[float] = []
    valid_indices: list[int] = []
    for i in range(n):
        if ema_fast[i] is not None and ema_slow[i] is not None:
            val = ema_fast[i] - ema_slow[i]
            macd_line[i] = val
            valid_macd.append(val)
            valid_indices.append(i)
    sig_line: list[Optional[float]] = [None] * n
    hist_line: list[Optional[float]] = [None] * n
    if len(valid_macd) >= signal:
        sig_valid = _ema_series(valid_macd, signal)
        for idx, s_val in zip(valid_indices, sig_valid):
            if s_val is not None and macd_line[idx] is not None:
                sig_line[idx] = s_val
                hist_line[idx] = macd_line[idx] - s_val
    return macd_line, sig_line, hist_line


def _bollinger_series(
    closes: list[float], period: int = 20, num_std: float = 2.0
) -> tuple[list[Optional[float]], list[Optional[float]], list[Optional[float]]]:
    n = len(closes)
    upper: list[Optional[float]] = [None] * n
    middle: list[Optional[float]] = [None] * n
    lower: list[Optional[float]] = [None] * n
    if n < period:
        return upper, middle, lower
    for i in range(period - 1, n):
        window = closes[i - period + 1 : i + 1]
        mean = sum(window) / period
        var = sum((x - mean) ** 2 for x in window) / period
        std = math.sqrt(var)
        middle[i] = mean
        upper[i] = mean + num_std * std
        lower[i] = mean - num_std * std
    return upper, middle, lower


def _stoch_series(
    highs: list[float], lows: list[float], closes: list[float], k_period: int = 14, d_period: int = 3
) -> tuple[list[Optional[float]], list[Optional[float]]]:
    n = len(closes)
    k_vals: list[Optional[float]] = [None] * n
    d_vals: list[Optional[float]] = [None] * n
    if n < k_period:
        return k_vals, d_vals
    for i in range(k_period - 1, n):
        hh = max(highs[i - k_period + 1 : i + 1])
        ll = min(lows[i - k_period + 1 : i + 1])
        k_vals[i] = 50.0 if hh == ll else ((closes[i] - ll) / (hh - ll)) * 100.0
    for i in range(k_period - 1 + d_period - 1, n):
        window = [k_vals[j] for j in range(i - d_period + 1, i + 1) if k_vals[j] is not None]
        if len(window) == d_period:
            d_vals[i] = sum(window) / d_period
    return k_vals, d_vals


def _atr_and_adx_series(
    highs: list[float], lows: list[float], closes: list[float], period: int = 14
) -> tuple[list[Optional[float]], list[Optional[float]], list[Optional[float]], list[Optional[float]]]:
    n = len(closes)
    atr: list[Optional[float]] = [None] * n
    adx: list[Optional[float]] = [None] * n
    plus_di: list[Optional[float]] = [None] * n
    minus_di: list[Optional[float]] = [None] * n
    if n <= period:
        return atr, adx, plus_di, minus_di

    tr_list: list[float] = [0.0] * n
    pdm_list: list[float] = [0.0] * n
    mdm_list: list[float] = [0.0] * n
    for i in range(1, n):
        tr = max(
            highs[i] - lows[i],
            abs(highs[i] - closes[i - 1]),
            abs(lows[i] - closes[i - 1]),
        )
        up_move = highs[i] - highs[i - 1]
        down_move = lows[i - 1] - lows[i]
        tr_list[i] = tr
        pdm_list[i] = up_move if (up_move > down_move and up_move > 0) else 0.0
        mdm_list[i] = down_move if (down_move > up_move and down_move > 0) else 0.0

    tr_s = sum(tr_list[1 : period + 1])
    pdm_s = sum(pdm_list[1 : period + 1])
    mdm_s = sum(mdm_list[1 : period + 1])
    dx_values: list[tuple[int, float]] = []

    for i in range(period, n):
        if i > period:
            tr_s = tr_s - (tr_s / period) + tr_list[i]
            pdm_s = pdm_s - (pdm_s / period) + pdm_list[i]
            mdm_s = mdm_s - (mdm_s / period) + mdm_list[i]
        atr[i] = tr_s / period
        if tr_s > 0:
            pdi = 100.0 * (pdm_s / tr_s)
            mdi = 100.0 * (mdm_s / tr_s)
            plus_di[i] = pdi
            minus_di[i] = mdi
            di_sum = pdi + mdi
            dx = 100.0 * abs(pdi - mdi) / di_sum if di_sum > 0 else 0.0
            dx_values.append((i, dx))

    if len(dx_values) >= period:
        adx_val = sum(v for _, v in dx_values[:period]) / period
        adx[dx_values[period - 1][0]] = adx_val
        for idx, dx in dx_values[period:]:
            adx_val = ((adx_val * (period - 1)) + dx) / period
            adx[idx] = adx_val

    return atr, adx, plus_di, minus_di


def _obv_series(closes: list[float], volumes: list[int]) -> list[float]:
    n = len(closes)
    if n == 0:
        return []
    obv = [0.0] * n
    for i in range(1, n):
        if closes[i] > closes[i - 1]:
            obv[i] = obv[i - 1] + volumes[i]
        elif closes[i] < closes[i - 1]:
            obv[i] = obv[i - 1] - volumes[i]
        else:
            obv[i] = obv[i - 1]
    return obv


def _rolling_vwap(
    highs: list[float], lows: list[float], closes: list[float], volumes: list[int], period: int = 20
) -> list[Optional[float]]:
    n = len(closes)
    out: list[Optional[float]] = [None] * n
    if n < period:
        return out
    for i in range(period - 1, n):
        tp_vol = 0.0
        vol_sum = 0.0
        for j in range(i - period + 1, i + 1):
            tp = (highs[j] + lows[j] + closes[j]) / 3.0
            v = float(max(volumes[j], 0))
            tp_vol += tp * v
            vol_sum += v
        out[i] = (tp_vol / vol_sum) if vol_sum > 0 else closes[i]
    return out


def _detect_candle_pattern(bars: list[dict[str, Any]]) -> tuple[Optional[str], Optional[str]]:
    if len(bars) < 2:
        return None, None
    curr = bars[-1]
    prev = bars[-2]
    o, h, l, c = curr["open"], curr["high"], curr["low"], curr["close"]
    po, pc = prev["open"], prev["close"]
    body = abs(c - o)
    rng = max(h - l, 1e-9)
    upper_wick = h - max(o, c)
    lower_wick = min(o, c) - l

    if pc < po and c > o and c >= po and o <= pc:
        return "Bullish Engulfing", "BULLISH"
    if pc > po and c < o and c <= po and o >= pc:
        return "Bearish Engulfing", "BEARISH"
    if body / rng < 0.12:
        return "Doji", "NEUTRAL"
    if lower_wick > body * 2.0 and upper_wick < body * 0.6:
        return "Hammer", "BULLISH"
    if upper_wick > body * 2.0 and lower_wick < body * 0.6:
        return "Shooting Star", "BEARISH"
    return "Normal", "NEUTRAL"


def _idx_arb_limit_pct(price: float) -> float:
    """IDX asymmetric ARB limit (7.0% across all price fractions, valid through 31 Dec 2026)."""
    return 7.0


def _idx_tick_size(price: float) -> int:
    """IDX (BEI) price fraction tick size per Peraturan BEI II-A."""
    if price < 200.0:
        return 1
    if price < 500.0:
        return 2
    if price < 2000.0:
        return 5
    if price < 5000.0:
        return 10
    return 25


def _round_idx_tick(price: Optional[float]) -> Optional[float]:
    """Round a positive IDR price to the nearest valid IDX (BEI) tick fraction."""
    if price is None or not math.isfinite(price):
        return None
    if price <= 0.0:
        return safe_float(price, 2)
    tick = _idx_tick_size(price)
    rounded = max(float(tick), round(price / tick) * tick)
    return float(int(round(rounded)))


# ---------------------------------------------------------------------------
# Pluggable Data Providers
# ---------------------------------------------------------------------------

class YahooFinanceProvider:
    """Built-in zero-key Yahoo Finance v8 chart + v10 quoteSummary provider with TTL caching."""

    name = "yahoo_finance"

    def __init__(self, cache: BaseTTLCache, timeout: float = 15.0, client: Optional[httpx.Client] = None) -> None:
        self.cache = cache
        self.timeout = timeout
        self._client = client or httpx.Client(
            timeout=timeout,
            headers={"User-Agent": YAHOO_USER_AGENT, "Accept": "application/json,text/plain,*/*"},
            follow_redirects=True,
            trust_env=False,
        )
        self._crumb_lock = threading.Lock()
        self._crumb: Optional[str] = None
        self._crumb_expires_at: float = 0.0
        self._crumb_ttl: float = 1800.0  # 30 minutes

    def _ensure_crumb(self, force: bool = False) -> Optional[str]:
        """Thread-safe Yahoo Finance cookie + crumb acquisition with 30-min TTL."""
        with self._crumb_lock:
            now = time.monotonic()
            if not force and self._crumb and now < self._crumb_expires_at:
                return self._crumb

            # Step 1: Collect Yahoo cookies from fc.yahoo.com (404 is expected and ignored)
            try:
                self._client.get("https://fc.yahoo.com")
            except Exception as exc:
                logger.debug("Yahoo fc.yahoo.com cookie warmup error (ignored): %s", exc)

            # Step 2: Fetch crumb from query1 (fallback to query2)
            crumb_urls = (
                "https://query1.finance.yahoo.com/v1/test/getcrumb",
                "https://query2.finance.yahoo.com/v1/test/getcrumb",
            )
            for crumb_url in crumb_urls:
                try:
                    resp = self._client.get(crumb_url)
                    if resp.status_code == 200:
                        candidate = resp.text.strip()
                        if candidate and not candidate.startswith("<"):
                            self._crumb = candidate
                            self._crumb_expires_at = time.monotonic() + self._crumb_ttl
                            return self._crumb
                except Exception as exc:
                    logger.warning("Yahoo getcrumb failed on %s: %s", crumb_url, exc)

            self._crumb = None
            self._crumb_expires_at = 0.0
            return None

    def fetch_ohlcv(
        self, ticker: str, period: str = "1y", interval: str = "1d", ttl: float = 120.0
    ) -> list[dict[str, Any]]:
        symbol = to_yahoo_symbol(ticker)
        cache_key = f"yf:ohlcv:{symbol}:{period}:{interval}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached

        url = f"https://query1.finance.yahoo.com/v8/finance/chart/{symbol}"
        params = {"range": period, "interval": interval, "events": "div,splits"}
        resp = self._client.get(url, params=params)
        resp.raise_for_status()
        payload = resp.json()

        chart = payload.get("chart") or {}
        results = chart.get("result") or []
        if not results:
            raise ValueError(f"Yahoo Finance returned no chart result for {symbol}")
        res = results[0]
        timestamps = res.get("timestamp") or []
        quote = ((res.get("indicators") or {}).get("quote") or [{}])[0]
        opens = quote.get("open") or []
        highs = quote.get("high") or []
        lows = quote.get("low") or []
        closes = quote.get("close") or []
        volumes = quote.get("volume") or []

        bars: list[dict[str, Any]] = []
        for idx, ts in enumerate(timestamps):
            c = safe_float(closes[idx] if idx < len(closes) else None)
            if c is None:
                continue
            o = safe_float(opens[idx] if idx < len(opens) else c) or c
            h = safe_float(highs[idx] if idx < len(highs) else max(o, c)) or max(o, c)
            l = safe_float(lows[idx] if idx < len(lows) else min(o, c)) or min(o, c)
            v = safe_int(volumes[idx] if idx < len(volumes) else 0) or 0
            dt = datetime.fromtimestamp(ts, tz=WIB)
            ts_str = dt.strftime("%Y-%m-%d") if interval in {"1d", "1wk", "1mo"} else dt.isoformat(timespec="seconds")
            bars.append({"timestamp": ts_str, "open": o, "high": h, "low": l, "close": c, "volume": v})

        if not bars:
            raise ValueError(f"Yahoo Finance returned empty bars for {symbol}")

        # Also cache corporate action events extracted from the chart payload
        events = res.get("events") or {}
        self.cache.set(f"yf:events:{symbol}", events, ttl=3600.0)
        self.cache.set(cache_key, bars, ttl=ttl)
        return bars

    def fetch_corporate_actions(self, ticker: str, ttl: float = 3600.0) -> dict[str, Any]:
        symbol = to_yahoo_symbol(ticker)
        norm = normalize_ticker(ticker)
        cache_key = f"yf:ca:{norm}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached

        url = f"https://query1.finance.yahoo.com/v8/finance/chart/{symbol}"
        resp = self._client.get(url, params={"range": "5y", "interval": "1mo", "events": "div,splits"})
        resp.raise_for_status()
        payload = resp.json()
        results = (payload.get("chart") or {}).get("result") or []
        events = (results[0].get("events") or {}) if results else {}

        dividends: list[dict[str, Any]] = []
        for _, div in sorted((events.get("dividends") or {}).items()):
            ts = div.get("date")
            amount = safe_float(div.get("amount"), 4)
            if ts is not None and amount is not None:
                dividends.append(
                    {
                        "type": "DIVIDEND",
                        "exDate": datetime.fromtimestamp(ts, tz=WIB).strftime("%Y-%m-%d"),
                        "amountIdr": amount,
                        "currency": "IDR",
                        "description": f"Cash dividend Rp {amount:,.2f}/share",
                    }
                )

        splits: list[dict[str, Any]] = []
        for _, sp in sorted((events.get("splits") or {}).items()):
            ts = sp.get("date")
            ratio = sp.get("splitRatio") or f"{sp.get('numerator', 1)}:{sp.get('denominator', 1)}"
            if ts is not None:
                splits.append(
                    {
                        "type": "STOCK_SPLIT",
                        "exDate": datetime.fromtimestamp(ts, tz=WIB).strftime("%Y-%m-%d"),
                        "ratio": str(ratio),
                        "description": f"Stock split {ratio}",
                    }
                )

        result = {
            "ticker": norm,
            "provider": self.name,
            "asOf": now_wib_iso(),
            "dividends": list(reversed(dividends)),
            "splits": list(reversed(splits)),
            "rightsIssues": [],
        }
        self.cache.set(cache_key, result, ttl=ttl)
        return result

    def fetch_fundamentals(self, ticker: str, ttl: float = 1800.0) -> dict[str, Any]:
        symbol = to_yahoo_symbol(ticker)
        norm = normalize_ticker(ticker)
        cache_key = f"yf:fund:{norm}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached

        url = f"https://query1.finance.yahoo.com/v10/finance/quoteSummary/{symbol}"
        params: dict[str, str] = {
            "modules": "summaryDetail,defaultKeyStatistics,financialData,incomeStatementHistory,incomeStatementHistoryQuarterly"
        }
        crumb = self._ensure_crumb(force=False)
        if crumb:
            params["crumb"] = crumb

        resp = self._client.get(url, params=params)
        if resp.status_code == 401:
            logger.info("Yahoo quoteSummary 401 for %s; refreshing crumb and retrying once", symbol)
            crumb = self._ensure_crumb(force=True)
            if crumb:
                params["crumb"] = crumb
            else:
                params.pop("crumb", None)
            resp = self._client.get(url, params=params)
        resp.raise_for_status()
        payload = resp.json()
        res_list = (payload.get("quoteSummary") or {}).get("result") or []
        if not res_list:
            raise ValueError(f"Yahoo quoteSummary empty for {symbol}")
        res = res_list[0]
        sd = res.get("summaryDetail") or {}
        ks = res.get("defaultKeyStatistics") or {}
        fd = res.get("financialData") or {}

        def _raw(d: dict[str, Any], k: str) -> Optional[float]:
            val = d.get(k)
            if isinstance(val, dict):
                return safe_float(val.get("raw"))
            return safe_float(val)

        roe = _raw(fd, "returnOnEquity")
        npm = _raw(fd, "profitMargins")
        div_y = _raw(sd, "dividendYield")
        der = _raw(fd, "debtToEquity")
        fcf = _raw(fd, "freeCashflow")
        mcap = _raw(sd, "marketCap")
        fcf_yield = safe_float((fcf / mcap) * 100.0, 2) if (fcf is not None and mcap and mcap > 0) else None

        annual_hist = ((res.get("incomeStatementHistory") or {}).get("incomeStatementHistory") or [])
        multi_year: list[dict[str, Any]] = []
        for item in annual_hist[:5]:
            end_date = (item.get("endDate") or {}).get("fmt") or ""
            year = int(end_date[:4]) if len(end_date) >= 4 and end_date[:4].isdigit() else None
            rev = _raw(item, "totalRevenue")
            ni = _raw(item, "netIncome")
            npm_y = safe_float((ni / rev) * 100.0, 2) if (rev and rev > 0 and ni is not None) else None
            if year is not None:
                multi_year.append(
                    {
                        "year": year,
                        "revenueIdr": rev,
                        "netIncomeIdr": ni,
                        "epsIdr": None,
                        "roePct": safe_float(roe * 100.0, 2) if roe is not None else None,
                        "per": _raw(sd, "trailingPE"),
                        "pbv": _raw(ks, "priceToBook"),
                        "derRatio": safe_float(der / 100.0, 2) if der is not None else None,
                        "npmPct": npm_y,
                        "dividendYieldPct": safe_float(div_y * 100.0, 2) if div_y is not None else None,
                        "fcfIdr": fcf,
                    }
                )

        quarterly_hist = ((res.get("incomeStatementHistoryQuarterly") or {}).get("incomeStatementHistory") or [])
        quarterly: list[dict[str, Any]] = []
        for idx, item in enumerate(quarterly_hist[:4]):
            period_label = (item.get("endDate") or {}).get("fmt") or f"Q{idx + 1}"
            rev = _raw(item, "totalRevenue")
            ni = _raw(item, "netIncome")
            npm_q = safe_float((ni / rev) * 100.0, 2) if (rev and rev > 0 and ni is not None) else None
            quarterly.append(
                {
                    "period": period_label,
                    "revenueGrowthPct": safe_float((_raw(fd, "revenueGrowth") or 0.0) * 100.0, 2)
                    if _raw(fd, "revenueGrowth") is not None
                    else None,
                    "netIncomeGrowthPct": safe_float((_raw(fd, "earningsGrowth") or 0.0) * 100.0, 2)
                    if _raw(fd, "earningsGrowth") is not None
                    else None,
                    "npmPct": npm_q,
                }
            )

        data = {
            "provider": self.name,
            "currency": fd.get("financialCurrency") or "IDR",
            "per": _raw(sd, "trailingPE"),
            "forwardPer": _raw(sd, "forwardPE"),
            "pbv": _raw(ks, "priceToBook"),
            "roePct": safe_float(roe * 100.0, 2) if roe is not None else None,
            "derRatio": safe_float(der / 100.0, 2) if der is not None else None,
            "dividendYieldPct": safe_float(div_y * 100.0, 2) if div_y is not None else None,
            "npmPct": safe_float(npm * 100.0, 2) if npm is not None else None,
            "fcfYieldPct": fcf_yield,
            "marketCapIdr": mcap,
            "quarterly": quarterly,
            "multiYear": multi_year,
        }
        self.cache.set(cache_key, data, ttl=ttl)
        return data


class GoApiProvider:
    """GoAPI.io IDX real-time quotes, historical OHLCV, and broker summary provider."""

    name = "goapi"
    BASE_URL = "https://api.goapi.io/stock/idx"

    def __init__(self, api_key: str, cache: BaseTTLCache, timeout: float = 12.0, client: Optional[httpx.Client] = None) -> None:
        self.api_key = api_key.strip()
        self.cache = cache
        self.timeout = timeout
        self._client = client or httpx.Client(
            timeout=timeout,
            headers={"X-API-KEY": self.api_key, "Accept": "application/json", "User-Agent": DEFAULT_USER_AGENT},
            trust_env=False,
        )

    @property
    def enabled(self) -> bool:
        return bool(self.api_key)

    def fetch_ohlcv(self, ticker: str, period: str = "1y", interval: str = "1d", ttl: float = 60.0) -> list[dict[str, Any]]:
        if not self.enabled:
            raise RuntimeError("GOAPI_API_KEY not configured")
        norm = normalize_ticker(ticker)
        if norm == "^JKSE":
            raise ValueError("GoAPI stock endpoint does not serve ^JKSE index")
        cache_key = f"goapi:ohlcv:{norm}:{period}:{interval}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached

        days = {"1mo": 35, "3mo": 95, "6mo": 185, "1y": 370, "2y": 740, "5y": 1830}.get(period, 370)
        to_date = datetime.now(WIB).strftime("%Y-%m-%d")
        from_date = (datetime.now(WIB) - timedelta(days=days)).strftime("%Y-%m-%d")
        url = f"{self.BASE_URL}/{norm}/historical"
        resp = self._client.get(url, params={"from": from_date, "to": to_date})
        resp.raise_for_status()
        payload = resp.json()
        rows = ((payload.get("data") or {}).get("results") or payload.get("results") or [])
        bars: list[dict[str, Any]] = []
        for row in rows:
            c = safe_float(row.get("close"))
            if c is None:
                continue
            bars.append(
                {
                    "timestamp": str(row.get("date") or row.get("timestamp") or "")[:10],
                    "open": safe_float(row.get("open")) or c,
                    "high": safe_float(row.get("high")) or c,
                    "low": safe_float(row.get("low")) or c,
                    "close": c,
                    "volume": safe_int(row.get("volume")) or 0,
                }
            )
        bars.sort(key=lambda b: b["timestamp"])
        if not bars:
            raise ValueError(f"GoAPI returned empty historical bars for {norm}")
        self.cache.set(cache_key, bars, ttl=ttl)
        return bars

    def fetch_broker_summary(self, ticker: str, ttl: float = 120.0) -> Optional[dict[str, Any]]:
        if not self.enabled:
            return None
        norm = normalize_ticker(ticker)
        cache_key = f"goapi:broker:{norm}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached
        today = datetime.now(WIB).strftime("%Y-%m-%d")
        url = f"{self.BASE_URL}/{norm}/broker_summary"
        resp = self._client.get(url, params={"date": today, "investor": "ALL"})
        resp.raise_for_status()
        data = (resp.json() or {}).get("data") or {}
        self.cache.set(cache_key, data, ttl=ttl)
        return data


class SectorsProvider:
    """Sectors.app IDX fundamentals, multi-year financials, and corporate actions provider."""

    name = "sectors"
    BASE_URL = "https://api.sectors.app/v1"

    def __init__(self, api_key: str, cache: BaseTTLCache, timeout: float = 12.0, client: Optional[httpx.Client] = None) -> None:
        self.api_key = api_key.strip()
        self.cache = cache
        self.timeout = timeout
        self._client = client or httpx.Client(
            timeout=timeout,
            headers={"Authorization": self.api_key, "Accept": "application/json", "User-Agent": DEFAULT_USER_AGENT},
            trust_env=False,
        )

    @property
    def enabled(self) -> bool:
        return bool(self.api_key)

    def fetch_fundamentals(self, ticker: str, ttl: float = 1800.0) -> dict[str, Any]:
        if not self.enabled:
            raise RuntimeError("SECTORS_API_KEY not configured")
        norm = normalize_ticker(ticker)
        cache_key = f"sectors:fund:{norm}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached

        url = f"{self.BASE_URL}/company/report/{norm}/"
        resp = self._client.get(url, params={"sections": "overview,valuation,financials,dividend"})
        resp.raise_for_status()
        payload = resp.json() or {}
        val = payload.get("valuation") or {}
        fin = payload.get("financials") or {}
        div = payload.get("dividend") or {}
        hist = fin.get("historical_financials") or payload.get("historical_financials") or []

        multi_year: list[dict[str, Any]] = []
        for row in hist[:5]:
            yr = safe_int(row.get("year"))
            if yr is None:
                continue
            multi_year.append(
                {
                    "year": yr,
                    "revenueIdr": safe_float(row.get("revenue")),
                    "netIncomeIdr": safe_float(row.get("earnings") or row.get("net_income")),
                    "epsIdr": safe_float(row.get("eps")),
                    "roePct": safe_float(row.get("roe"), 2),
                    "per": safe_float(row.get("pe"), 2),
                    "pbv": safe_float(row.get("pb"), 2),
                    "derRatio": safe_float(row.get("der"), 2),
                    "npmPct": safe_float(row.get("npm"), 2),
                    "dividendYieldPct": safe_float(row.get("dividend_yield"), 2),
                    "fcfIdr": safe_float(row.get("free_cash_flow")),
                }
            )

        data = {
            "provider": self.name,
            "currency": "IDR",
            "per": safe_float(val.get("pe") or payload.get("pe"), 2),
            "forwardPer": safe_float(val.get("forward_pe"), 2),
            "pbv": safe_float(val.get("pb") or payload.get("pb"), 2),
            "roePct": safe_float(fin.get("roe"), 2),
            "derRatio": safe_float(fin.get("der"), 2),
            "dividendYieldPct": safe_float(div.get("yield_ttm") or div.get("yield"), 2),
            "npmPct": safe_float(fin.get("npm"), 2),
            "fcfYieldPct": safe_float(fin.get("fcf_yield"), 2),
            "marketCapIdr": safe_float((payload.get("overview") or {}).get("market_cap")),
            "quarterly": [],
            "multiYear": multi_year,
        }
        self.cache.set(cache_key, data, ttl=ttl)
        return data

    def fetch_corporate_actions(self, ticker: str, ttl: float = 3600.0) -> dict[str, Any]:
        if not self.enabled:
            raise RuntimeError("SECTORS_API_KEY not configured")
        norm = normalize_ticker(ticker)
        cache_key = f"sectors:ca:{norm}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached

        url = f"{self.BASE_URL}/company/report/{norm}/"
        resp = self._client.get(url, params={"sections": "dividend,corporate_actions"})
        resp.raise_for_status()
        payload = resp.json() or {}
        div_hist = (payload.get("dividend") or {}).get("historical_dividends") or []
        dividends = [
            {
                "type": "DIVIDEND",
                "exDate": str(item.get("ex_date") or item.get("date") or ""),
                "amountIdr": safe_float(item.get("amount"), 4),
                "currency": "IDR",
                "description": item.get("description") or "Cash dividend",
            }
            for item in div_hist
        ]
        result = {
            "ticker": norm,
            "provider": self.name,
            "asOf": now_wib_iso(),
            "dividends": dividends,
            "splits": payload.get("splits") or [],
            "rightsIssues": payload.get("rights_issues") or [],
        }
        self.cache.set(cache_key, result, ttl=ttl)
        return result


class EodhdProvider:
    """EODHD IDX (.JK) historical OHLCV, fundamentals, and corporate actions provider."""

    name = "eodhd"
    BASE_URL = "https://eodhd.com/api"
    QUOTA_COOLDOWN_SECONDS = 3600.0  # 60-minute circuit breaker on HTTP 402/429

    def __init__(self, api_key: str, cache: BaseTTLCache, timeout: float = 12.0, client: Optional[httpx.Client] = None) -> None:
        self.api_key = api_key.strip()
        self.cache = cache
        self.timeout = timeout
        self._client = client or httpx.Client(
            timeout=timeout,
            headers={"Accept": "application/json", "User-Agent": DEFAULT_USER_AGENT},
            trust_env=False,
        )
        self._circuit_lock = threading.Lock()
        self._quota_blocked_until: float = 0.0

    @property
    def is_quota_blocked(self) -> bool:
        with self._circuit_lock:
            return time.monotonic() < self._quota_blocked_until

    @property
    def enabled(self) -> bool:
        return bool(self.api_key) and not self.is_quota_blocked

    def _trip_quota_breaker(self, status_code: int) -> None:
        with self._circuit_lock:
            self._quota_blocked_until = time.monotonic() + self.QUOTA_COOLDOWN_SECONDS
        logger.warning(
            "EODHD returned HTTP %d; tripping %.0f-minute quota circuit breaker",
            status_code,
            self.QUOTA_COOLDOWN_SECONDS / 60.0,
        )

    def _check_response(self, resp: httpx.Response) -> None:
        if resp.status_code in {402, 429}:
            self._trip_quota_breaker(resp.status_code)
        resp.raise_for_status()

    def fetch_ohlcv(self, ticker: str, period: str = "1y", interval: str = "1d", ttl: float = 120.0) -> list[dict[str, Any]]:
        if not self.api_key:
            raise RuntimeError("EODHD_API_KEY not configured")
        if self.is_quota_blocked:
            raise RuntimeError("EODHD quota circuit breaker active")
        norm = normalize_ticker(ticker)
        symbol = "JKSE.INDX" if norm == "^JKSE" else f"{norm}.JK"
        cache_key = f"eodhd:ohlcv:{symbol}:{period}:{interval}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached

        days = {"1mo": 35, "3mo": 95, "6mo": 185, "1y": 370, "2y": 740, "5y": 1830}.get(period, 370)
        from_date = (datetime.now(WIB) - timedelta(days=days)).strftime("%Y-%m-%d")
        eod_period = "w" if interval == "1wk" else ("m" if interval == "1mo" else "d")
        url = f"{self.BASE_URL}/eod/{symbol}"
        resp = self._client.get(
            url,
            params={"api_token": self.api_key, "fmt": "json", "from": from_date, "period": eod_period},
        )
        self._check_response(resp)
        rows = resp.json() or []
        bars: list[dict[str, Any]] = []
        for row in rows:
            c = safe_float(row.get("close"))
            if c is None:
                continue
            bars.append(
                {
                    "timestamp": str(row.get("date") or "")[:10],
                    "open": safe_float(row.get("open")) or c,
                    "high": safe_float(row.get("high")) or c,
                    "low": safe_float(row.get("low")) or c,
                    "close": c,
                    "volume": safe_int(row.get("volume")) or 0,
                }
            )
        if not bars:
            raise ValueError(f"EODHD returned empty OHLCV for {symbol}")
        self.cache.set(cache_key, bars, ttl=ttl)
        return bars

    def fetch_corporate_actions(self, ticker: str, ttl: float = 3600.0) -> dict[str, Any]:
        if not self.api_key:
            raise RuntimeError("EODHD_API_KEY not configured")
        if self.is_quota_blocked:
            raise RuntimeError("EODHD quota circuit breaker active")
        norm = normalize_ticker(ticker)
        symbol = f"{norm}.JK"
        cache_key = f"eodhd:ca:{norm}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached

        div_resp = self._client.get(
            f"{self.BASE_URL}/div/{symbol}", params={"api_token": self.api_key, "fmt": "json"}
        )
        self._check_response(div_resp)
        div_rows = div_resp.json() or []

        split_resp = self._client.get(
            f"{self.BASE_URL}/splits/{symbol}", params={"api_token": self.api_key, "fmt": "json"}
        )
        self._check_response(split_resp)
        split_rows = split_resp.json() or []

        result = {
            "ticker": norm,
            "provider": self.name,
            "asOf": now_wib_iso(),
            "dividends": [
                {
                    "type": "DIVIDEND",
                    "exDate": str(r.get("date") or ""),
                    "amountIdr": safe_float(r.get("value"), 4),
                    "currency": str(r.get("currency") or "IDR"),
                    "description": f"Cash dividend {r.get('value')}",
                }
                for r in reversed(div_rows[-20:])
            ],
            "splits": [
                {
                    "type": "STOCK_SPLIT",
                    "exDate": str(r.get("date") or ""),
                    "ratio": str(r.get("split") or ""),
                    "description": f"Stock split {r.get('split')}",
                }
                for r in reversed(split_rows[-10:])
            ],
            "rightsIssues": [],
        }
        self.cache.set(cache_key, result, ttl=ttl)
        return result

    def fetch_fundamentals(self, ticker: str, ttl: float = 1800.0) -> dict[str, Any]:
        if not self.api_key:
            raise RuntimeError("EODHD_API_KEY not configured")
        if self.is_quota_blocked:
            raise RuntimeError("EODHD quota circuit breaker active")
        norm = normalize_ticker(ticker)
        symbol = f"{norm}.JK"
        cache_key = f"eodhd:fund:{norm}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached

        resp = self._client.get(
            f"{self.BASE_URL}/fundamentals/{symbol}",
            params={"api_token": self.api_key, "fmt": "json"},
        )
        self._check_response(resp)
        payload = resp.json() or {}
        hl = payload.get("Highlights") or {}
        val = payload.get("Valuation") or {}
        income_yearly = ((payload.get("Financials") or {}).get("Income_Statement") or {}).get("yearly") or {}

        multi_year: list[dict[str, Any]] = []
        for date_key in sorted(income_yearly.keys(), reverse=True)[:5]:
            row = income_yearly[date_key] or {}
            yr = int(date_key[:4]) if len(date_key) >= 4 and date_key[:4].isdigit() else None
            rev = safe_float(row.get("totalRevenue"))
            ni = safe_float(row.get("netIncome"))
            npm_y = safe_float((ni / rev) * 100.0, 2) if (rev and rev > 0 and ni is not None) else None
            if yr is not None:
                multi_year.append(
                    {
                        "year": yr,
                        "revenueIdr": rev,
                        "netIncomeIdr": ni,
                        "epsIdr": safe_float(hl.get("EarningsShare"), 2),
                        "roePct": safe_float((hl.get("ReturnOnEquityTTM") or 0) * 100.0, 2)
                        if hl.get("ReturnOnEquityTTM") is not None
                        else None,
                        "per": safe_float(hl.get("PERatio"), 2),
                        "pbv": safe_float(val.get("PriceBookMRQ"), 2),
                        "derRatio": None,
                        "npmPct": npm_y,
                        "dividendYieldPct": safe_float((hl.get("DividendYield") or 0) * 100.0, 2)
                        if hl.get("DividendYield") is not None
                        else None,
                        "fcfIdr": None,
                    }
                )

        data = {
            "provider": self.name,
            "currency": (payload.get("General") or {}).get("CurrencyCode") or "IDR",
            "per": safe_float(hl.get("PERatio"), 2),
            "forwardPer": safe_float(val.get("ForwardPE"), 2),
            "pbv": safe_float(val.get("PriceBookMRQ"), 2),
            "roePct": safe_float((hl.get("ReturnOnEquityTTM") or 0) * 100.0, 2)
            if hl.get("ReturnOnEquityTTM") is not None
            else None,
            "derRatio": None,
            "dividendYieldPct": safe_float((hl.get("DividendYield") or 0) * 100.0, 2)
            if hl.get("DividendYield") is not None
            else None,
            "npmPct": safe_float((hl.get("ProfitMargin") or 0) * 100.0, 2)
            if hl.get("ProfitMargin") is not None
            else None,
            "fcfYieldPct": None,
            "marketCapIdr": safe_float(hl.get("MarketCapitalization")),
            "quarterly": [],
            "multiYear": multi_year,
        }
        self.cache.set(cache_key, data, ttl=ttl)
        return data


# ---------------------------------------------------------------------------
# Signal Tracker SQLite Store
# ---------------------------------------------------------------------------

class SignalTrackerStore:
    """Thread-safe SQLite store for SahamBot signal tracking and evaluation."""

    def __init__(self, db_path: str = "./data/tracker.db") -> None:
        self.db_path = db_path
        self._lock = threading.RLock()
        if db_path != ":memory:":
            parent = os.path.dirname(os.path.abspath(db_path))
            if parent:
                os.makedirs(parent, exist_ok=True)
        self._conn = sqlite3.connect(db_path, check_same_thread=False)
        with self._lock:
            self._conn.execute("PRAGMA journal_mode=WAL;")
            self._conn.execute("PRAGMA busy_timeout = 5000;")
            self._conn.execute(
                """
                CREATE TABLE IF NOT EXISTS signal_records (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    ticker TEXT NOT NULL,
                    verdict TEXT,
                    power_score INTEGER,
                    entry_price REAL,
                    stop_loss REAL,
                    take_profit1 REAL,
                    regime TEXT,
                    status TEXT NOT NULL DEFAULT 'PENDING',
                    closed_return_pct REAL,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                )
                """
            )
            self._conn.commit()

    def record(self, payload: dict[str, Any]) -> int:
        now = now_wib_iso()
        ticker = normalize_ticker(payload["ticker"])
        regime = (payload.get("regime") or "NEUTRAL").upper()
        with self._lock:
            cur = self._conn.execute(
                """
                INSERT INTO signal_records
                (ticker, verdict, power_score, entry_price, stop_loss, take_profit1, regime, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?)
                """,
                (
                    ticker,
                    payload.get("verdict"),
                    payload.get("powerScore"),
                    safe_float(payload.get("entryPrice")),
                    safe_float(payload.get("stopLoss")),
                    safe_float(payload.get("takeProfit1")),
                    regime,
                    now,
                    now,
                ),
            )
            self._conn.commit()
            return int(cur.lastrowid)

    def evaluate(self, price_lookup: Any) -> int:
        """Evaluate PENDING and OPEN signals against latest market prices."""
        updated = 0
        now_dt = datetime.now(WIB)
        now = now_dt.isoformat(timespec="seconds")
        with self._lock:
            rows = self._conn.execute(
                """
                SELECT id, ticker, entry_price, stop_loss, take_profit1, status, created_at
                FROM signal_records
                WHERE status IN ('PENDING', 'OPEN')
                """
            ).fetchall()

            for rec_id, ticker, entry, sl, tp1, status, created_at in rows:
                if status == "PENDING" and created_at:
                    try:
                        created_dt = datetime.fromisoformat(created_at)
                        if created_dt.tzinfo is None:
                            created_dt = created_dt.replace(tzinfo=WIB)
                        if (now_dt - created_dt) > timedelta(days=7):
                            self._conn.execute(
                                """
                                UPDATE signal_records
                                SET status = 'EXPIRED', updated_at = ?
                                WHERE id = ?
                                """,
                                (now, rec_id),
                            )
                            updated += 1
                            continue
                    except ValueError:
                        pass

                try:
                    latest_price = price_lookup(ticker)
                except Exception:
                    latest_price = None
                if latest_price is None or entry is None or entry <= 0:
                    continue

                new_status = status
                ret_pct: Optional[float] = None
                if status == "PENDING" and latest_price <= entry * 1.02:
                    new_status = "OPEN"
                if new_status == "OPEN":
                    if tp1 is not None and latest_price >= tp1:
                        new_status = "TP1_HIT"
                        ret_pct = safe_float(((tp1 - entry) / entry) * 100.0, 2)
                    elif sl is not None and latest_price <= sl:
                        new_status = "SL_HIT"
                        ret_pct = safe_float(((sl - entry) / entry) * 100.0, 2)

                if new_status != status:
                    self._conn.execute(
                        """
                        UPDATE signal_records
                        SET status = ?, closed_return_pct = ?, updated_at = ?
                        WHERE id = ?
                        """,
                        (new_status, ret_pct, now, rec_id),
                    )
                    updated += 1
            self._conn.commit()
        return updated

    def report(self) -> dict[str, Any]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT status, regime, closed_return_pct FROM signal_records"
            ).fetchall()

        total = len(rows)
        pending = sum(1 for r in rows if r[0] == "PENDING")
        open_cnt = sum(1 for r in rows if r[0] == "OPEN")
        expired = sum(1 for r in rows if r[0] == "EXPIRED")
        tp1_cnt = sum(1 for r in rows if r[0] == "TP1_HIT")
        sl_cnt = sum(1 for r in rows if r[0] == "SL_HIT")
        closed_cnt = tp1_cnt + sl_cnt
        filled_cnt = sum(1 for r in rows if r[0] in {"FILLED", "TP1_HIT", "SL_HIT"})

        closed_returns = [float(r[2]) for r in rows if r[2] is not None]
        fill_rate = safe_float((filled_cnt / total) * 100.0, 2) if total > 0 else None
        win_rate = safe_float((tp1_cnt / closed_cnt) * 100.0, 2) if closed_cnt > 0 else None
        sl_rate = safe_float((sl_cnt / closed_cnt) * 100.0, 2) if closed_cnt > 0 else None
        avg_ret = safe_float(sum(closed_returns) / len(closed_returns), 2) if closed_returns else None

        by_regime: dict[str, dict[str, int]] = {}
        for status, regime, _ in rows:
            reg = regime or "UNKNOWN"
            bucket = by_regime.setdefault(reg, {"total": 0, "filled": 0, "tp1": 0, "sl": 0})
            bucket["total"] += 1
            if status in {"FILLED", "TP1_HIT", "SL_HIT"}:
                bucket["filled"] += 1
            if status == "TP1_HIT":
                bucket["tp1"] += 1
            elif status == "SL_HIT":
                bucket["sl"] += 1

        return {
            "totalRecords": total,
            "pending": pending,
            "open": open_cnt,
            "expiredUnfilled": expired,
            "filledCount": filled_cnt,
            "closedCount": closed_cnt,
            "fillRatePct": fill_rate,
            "tp1HitCount": tp1_cnt,
            "slHitCount": sl_cnt,
            "winRatePct": win_rate,
            "slRatePct": sl_rate,
            "avgClosedReturnPct": avg_ret,
            "byRegime": by_regime,
        }


# ---------------------------------------------------------------------------
# Main Orchestrator Service
# ---------------------------------------------------------------------------

class IDXMarketDataService:
    """Orchestrates pluggable IDX providers with caching, fallback, and analytics."""

    def __init__(
        self,
        cache: Optional[BaseTTLCache] = None,
        goapi: Optional[GoApiProvider] = None,
        sectors: Optional[SectorsProvider] = None,
        eodhd: Optional[EodhdProvider] = None,
        yahoo: Optional[YahooFinanceProvider] = None,
        tracker: Optional[SignalTrackerStore] = None,
    ) -> None:
        self.cache = cache or create_cache()
        self.goapi = goapi or GoApiProvider(os.getenv("GOAPI_API_KEY", ""), self.cache)
        self.sectors = sectors or SectorsProvider(os.getenv("SECTORS_API_KEY", ""), self.cache)
        self.eodhd = eodhd or EodhdProvider(os.getenv("EODHD_API_KEY", ""), self.cache)
        self.yahoo = yahoo or YahooFinanceProvider(self.cache)
        self.tracker = tracker or SignalTrackerStore(
            os.getenv("TRACKER_SQLITE_PATH", "./data/tracker.db")
        )

    def active_providers(self) -> list[str]:
        active: list[str] = []
        if self.goapi.enabled:
            active.append("goapi")
        if self.sectors.enabled:
            active.append("sectors")
        if self.eodhd.enabled:
            active.append("eodhd")
        active.append("yahoo_finance")
        return active

    def get_ohlcv_with_fallback(
        self, ticker: str, period: str = "1y", interval: str = "1d"
    ) -> tuple[list[dict[str, Any]], str]:
        """Try GoAPI -> EODHD -> Yahoo Finance for OHLCV bars."""
        norm = normalize_ticker(ticker)
        chain: list[Any] = []
        if norm != "^JKSE" and self.goapi.enabled and interval == "1d":
            chain.append(self.goapi)
        if self.eodhd.enabled and interval in {"1d", "1wk", "1mo"}:
            chain.append(self.eodhd)
        chain.append(self.yahoo)

        last_err: Optional[Exception] = None
        for provider in chain:
            try:
                bars = provider.fetch_ohlcv(norm, period=period, interval=interval)
                if bars:
                    return bars, provider.name
            except Exception as exc:
                logger.warning("Provider %s failed OHLCV for %s: %s", provider.name, norm, exc)
                last_err = exc
        raise RuntimeError(f"All providers failed to fetch OHLCV for {norm}: {last_err}")

    def get_cached_fundamentals(self, ticker: str) -> Optional[dict[str, Any]]:
        """Return cached fundamental payload if already warm in cache (zero live HTTP)."""
        norm = normalize_ticker(ticker)
        for key in (f"sectors:fund:{norm}", f"eodhd:fund:{norm}", f"yf:fund:{norm}"):
            cached = self.cache.get(key)
            if isinstance(cached, dict):
                return cached
        return None

    def get_fundamentals_with_fallback(self, ticker: str) -> dict[str, Any]:
        """Try Sectors.app -> EODHD -> Yahoo Finance for fundamentals."""
        norm = normalize_ticker(ticker)
        chain: list[Any] = []
        if self.sectors.enabled:
            chain.append(self.sectors)
        if self.eodhd.enabled:
            chain.append(self.eodhd)
        chain.append(self.yahoo)

        for provider in chain:
            try:
                data = provider.fetch_fundamentals(norm)
                if data:
                    return data
            except Exception as exc:
                logger.warning("Provider %s failed fundamentals for %s: %s", provider.name, norm, exc)

        return {
            "provider": "fallback_empty",
            "currency": "IDR",
            "per": None,
            "forwardPer": None,
            "pbv": None,
            "roePct": None,
            "derRatio": None,
            "dividendYieldPct": None,
            "npmPct": None,
            "fcfYieldPct": None,
            "marketCapIdr": None,
            "quarterly": [],
            "multiYear": [],
        }

    def get_corporate_actions(self, ticker: str) -> dict[str, Any]:
        """Try Sectors.app -> EODHD -> Yahoo Finance for IDX corporate actions."""
        norm = normalize_ticker(ticker)
        chain: list[Any] = []
        if self.sectors.enabled:
            chain.append(self.sectors)
        if self.eodhd.enabled:
            chain.append(self.eodhd)
        chain.append(self.yahoo)

        last_err: Optional[Exception] = None
        for provider in chain:
            try:
                return provider.fetch_corporate_actions(norm)
            except Exception as exc:
                logger.warning("Provider %s failed corporate actions for %s: %s", provider.name, norm, exc)
                last_err = exc
        raise RuntimeError(f"Failed to fetch corporate actions for {norm}: {last_err}")

    def get_multi_year_fundamentals(self, ticker: str) -> dict[str, Any]:
        """Return multi-year fundamental series for /api/v1/fundamentals/multi-year/{ticker}."""
        norm = normalize_ticker(ticker)
        meta = IDX_UNIVERSE.get(norm, {})
        fund = self.get_fundamentals_with_fallback(norm)
        years = fund.get("multiYear") or []
        return {
            "ticker": norm,
            "name": meta.get("name") or norm,
            "sector": meta.get("sector"),
            "currency": fund.get("currency") or "IDR",
            "provider": fund.get("provider") or "yahoo_finance",
            "asOf": now_wib_iso(),
            "summary": {
                "per": fund.get("per"),
                "forwardPer": fund.get("forwardPer"),
                "pbv": fund.get("pbv"),
                "roePct": fund.get("roePct"),
                "derRatio": fund.get("derRatio"),
                "dividendYieldPct": fund.get("dividendYieldPct"),
                "npmPct": fund.get("npmPct"),
                "fcfYieldPct": fund.get("fcfYieldPct"),
                "marketCapIdr": fund.get("marketCapIdr"),
            },
            "years": years,
        }

    def get_regime(self) -> dict[str, Any]:
        """Compute IHSG (^JKSE) market regime matching RegimeResponse DTO."""
        cache_key = "service:regime:v1"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached

        bars, _ = self.get_ohlcv_with_fallback("^JKSE", period="1y", interval="1d")
        closes = [b["close"] for b in bars]
        last_close = closes[-1]
        sma50_s = _sma_series(closes, 50)
        sma200_s = _sma_series(closes, 200)
        sma50 = sma50_s[-1]
        sma200 = sma200_s[-1]

        gap_pct = (
            safe_float(((last_close - sma50) / sma50) * 100.0, 2)
            if sma50 and sma50 > 0
            else None
        )

        # 20-day annualized volatility %
        vol20_pct: Optional[float] = None
        if len(closes) >= 21:
            rets = [
                (closes[i] - closes[i - 1]) / closes[i - 1]
                for i in range(len(closes) - 20, len(closes))
                if closes[i - 1] > 0
            ]
            if rets:
                mean_r = sum(rets) / len(rets)
                var_r = sum((r - mean_r) ** 2 for r in rets) / len(rets)
                vol20_pct = safe_float(math.sqrt(var_r) * math.sqrt(252.0) * 100.0, 2)

        if sma50 is not None and sma200 is not None:
            if last_close > sma50 and sma50 > sma200:
                status, label, scale = "BULLISH", "Uptrend / Risk-On", 1.0
                reason = "IHSG berada di atas SMA50 dan SMA50 > SMA200."
            elif last_close < sma50 and sma50 < sma200:
                status, label, scale = "BEARISH", "Downtrend / Risk-Off", 0.35
                reason = "IHSG di bawah SMA50 dan SMA200; prioritaskan defensif."
            else:
                status, label, scale = "NEUTRAL", "Konsolidasi / Selective", 0.65
                reason = "IHSG dalam fase transisi di sekitar SMA50/SMA200."
        elif sma50 is not None:
            if last_close >= sma50:
                status, label, scale = "BULLISH", "Uptrend Jangka Menengah", 0.85
                reason = "IHSG di atas SMA50."
            else:
                status, label, scale = "BEARISH", "Tekanan Jangka Menengah", 0.45
                reason = "IHSG di bawah SMA50."
        else:
            status, label, scale = "NEUTRAL", "Data Historis Terbatas", 0.5
            reason = "Jumlah bar IHSG belum mencukupi SMA50/SMA200."

        if vol20_pct is not None and vol20_pct > 25.0:
            scale = round(max(0.25, scale * 0.75), 2)
            reason += f" Volatilitas 20h tinggi ({vol20_pct:.1f}%)."

        result = {
            "status": status,
            "label": label,
            "exposureScale": scale,
            "close": safe_float(last_close, 2),
            "sma50": safe_float(sma50, 2),
            "sma200": safe_float(sma200, 2),
            "gapPct": gap_pct,
            "vol20Pct": vol20_pct,
            "asOf": bars[-1]["timestamp"],
            "reason": reason,
        }
        self.cache.set(cache_key, result, ttl=180.0)
        return result

    def _analyze_stock(
        self,
        ticker: str,
        bars: list[dict[str, Any]],
        fund: Optional[dict[str, Any]] = None,
        ihsg_ret20: Optional[float] = None,
        regime_status: Optional[str] = None,
    ) -> dict[str, Any]:
        """Compute full StockDetailResponse payload from OHLCV bars and optional fundamentals."""
        norm = normalize_ticker(ticker)
        meta = IDX_UNIVERSE.get(
            norm,
            {"name": norm, "sector": "Unknown", "board": "Main", "isSyariah": False},
        )
        closes = [b["close"] for b in bars]
        highs = [b["high"] for b in bars]
        lows = [b["low"] for b in bars]
        volumes = [int(b["volume"]) for b in bars]
        n = len(bars)

        sma20_s = _sma_series(closes, 20)
        sma50_s = _sma_series(closes, 50)
        sma200_s = _sma_series(closes, 200)
        rsi14_s = _rsi_series(closes, 14)
        macd_s, macd_sig_s, macd_hist_s = _macd_series(closes)
        bb_u_s, bb_m_s, bb_l_s = _bollinger_series(closes, 20, 2.0)
        vwap20_s = _rolling_vwap(highs, lows, closes, volumes, 20)
        vwap60_s = _rolling_vwap(highs, lows, closes, volumes, 60)
        stoch_k_s, stoch_d_s = _stoch_series(highs, lows, closes, 14, 3)
        atr14_s, adx14_s, pdi_s, mdi_s = _atr_and_adx_series(highs, lows, closes, 14)
        obv_s = _obv_series(closes, volumes)

        last_c = closes[-1]
        prev_c = closes[-2] if n >= 2 else last_c
        change_pct = safe_float(((last_c - prev_c) / prev_c) * 100.0, 2) if prev_c > 0 else 0.0

        # 52-week high/low (~252 trading days)
        w52_high = max(highs[-252:])
        w52_low = min(lows[-252:])
        dist_52w_high = safe_float(((last_c - w52_high) / w52_high) * 100.0, 2) if w52_high > 0 else None

        # Oscillators & Bandarmologi proxy
        adx_last = adx14_s[-1]
        pdi_last = pdi_s[-1]
        mdi_last = mdi_s[-1]
        trend_strength = (
            "STRONG" if (adx_last or 0) >= 25 else ("MODERATE" if (adx_last or 0) >= 18 else "WEAK")
        )
        sk_last = stoch_k_s[-1]
        sd_last = stoch_d_s[-1]
        stoch_zone = (
            "OVERBOUGHT" if (sk_last or 50) >= 80 else ("OVERSOLD" if (sk_last or 50) <= 20 else "NEUTRAL")
        )
        bb_u, bb_m, bb_l = bb_u_s[-1], bb_m_s[-1], bb_l_s[-1]
        bb_width = safe_float(((bb_u - bb_l) / bb_m) * 100.0, 2) if (bb_u and bb_l and bb_m and bb_m > 0) else None
        bb_pos = (
            safe_float(((last_c - bb_l) / (bb_u - bb_l)) * 100.0, 2)
            if (bb_u is not None and bb_l is not None and bb_u > bb_l)
            else None
        )
        is_squeeze = bool(bb_width is not None and bb_width < 8.0)
        obv_trend = "UP" if (n >= 10 and obv_s[-1] > obv_s[-10]) else ("DOWN" if (n >= 10 and obv_s[-1] < obv_s[-10]) else "FLAT")
        pattern, pattern_bias = _detect_candle_pattern(bars)

        # CMF(20), Volume spike, Up/Down vol ratio
        cmf_window = bars[-20:] if n >= 20 else bars
        mfv_sum = 0.0
        v_sum = 0.0
        up_vol = 0.0
        down_vol = 0.0
        for b in cmf_window:
            rng = b["high"] - b["low"]
            mfm = ((b["close"] - b["low"]) - (b["high"] - b["close"])) / rng if rng > 0 else 0.0
            mfv_sum += mfm * b["volume"]
            v_sum += b["volume"]
            if b["close"] >= b["open"]:
                up_vol += b["volume"]
            else:
                down_vol += b["volume"]
        cmf20 = safe_float(mfv_sum / v_sum, 3) if v_sum > 0 else 0.0
        avg_vol20 = v_sum / len(cmf_window) if cmf_window else 0.0
        vol_spike = safe_float(volumes[-1] / avg_vol20, 2) if avg_vol20 > 0 else 1.0
        up_down_ratio = safe_float(up_vol / max(down_vol, 1.0), 2)
        vwap20 = vwap20_s[-1]
        vwap60 = vwap60_s[-1]
        price_vs_vwap = safe_float(((last_c - vwap20) / vwap20) * 100.0, 2) if (vwap20 and vwap20 > 0) else None

        if (cmf20 or 0) > 0.05 and (up_down_ratio or 1.0) >= 1.15:
            bandar_phase = "ACCUMULATION"
            bandar_note = "Arus uang positif (CMF20 > 0.05) dengan dominasi volume beli."
        elif (cmf20 or 0) < -0.05 and (up_down_ratio or 1.0) < 0.9:
            bandar_phase = "DISTRIBUTION"
            bandar_note = "Tekanan jual dominan (CMF20 negatif); waspadai distribusi."
        else:
            bandar_phase = "NEUTRAL"
            bandar_note = "Aliran volume seimbang tanpa sinyal akumulasi/distribusi ekstrem."

        # Levels & Risk-Reward (snapped to IDX BEI tick fractions)
        atr = atr14_s[-1] or max(last_c * 0.02, 1.0)
        swing_support = safe_float(min(lows[-20:]), 2)
        swing_resistance = safe_float(max(highs[-20:]), 2)
        entry_ma20 = _round_idx_tick(sma20_s[-1] or last_c)
        entry_ref = min(last_c, entry_ma20) if entry_ma20 else last_c
        sl_1x_atr = _round_idx_tick(max(entry_ref - 1.5 * atr, 1.0))
        risk = max(entry_ref - (sl_1x_atr or (entry_ref * 0.95)), 1.0)
        tp1 = _round_idx_tick(entry_ref + 2.0 * risk)
        tp2 = _round_idx_tick(entry_ref + 3.2 * risk)
        bep_after_tp1 = _round_idx_tick(entry_ref * 1.005)
        chandelier = safe_float(max(highs[-22:]) - 3.0 * atr, 2)
        # Net R:R computed from current price last_c with 0.40% all-in BEI fees
        sl_price = sl_1x_atr if sl_1x_atr is not None else (entry_ref * 0.95)
        tp1_price = tp1 if tp1 is not None else (entry_ref + 2.0 * risk)
        if last_c >= tp1_price or last_c <= sl_price:
            net_rr_now = 0.0
        else:
            fee_all_in = last_c * 0.004
            net_reward_now = (tp1_price - last_c) - fee_all_in
            net_risk_now = (last_c - sl_price) + fee_all_in
            net_rr_now = safe_float(max(0.0, net_reward_now / max(net_risk_now, 1e-6)), 2) or 0.0
        net_rr = net_rr_now
        arb_pct = _idx_arb_limit_pct(last_c)
        dist_atr = safe_float(abs(last_c - (entry_ma20 or last_c)) / max(atr, 1e-6), 2)
        fill_prob = "HIGH" if (dist_atr or 0) <= 0.75 else ("MEDIUM" if (dist_atr or 0) <= 1.5 else "LOW")

        # Multi-Timeframe (weekly resampled from daily bars: every 5 bars)
        weekly_closes = closes[::5]
        if weekly_closes[-1] != closes[-1]:
            weekly_closes.append(closes[-1])
        w_sma10 = _sma_series(weekly_closes, 10)[-1]
        w_rsi = _rsi_series(weekly_closes, 14)[-1]
        _, _, w_macd_h = _macd_series(weekly_closes)
        w_trend = "UPTREND" if (w_sma10 and weekly_closes[-1] > w_sma10) else "DOWNTREND"
        d_trend = "UPTREND" if (sma50_s[-1] and last_c > sma50_s[-1]) else "DOWNTREND"
        if w_trend == "UPTREND" and d_trend == "UPTREND":
            alignment, align_label = "ALIGNED_BULL", "Weekly & Daily Bullish"
        elif w_trend == "DOWNTREND" and d_trend == "DOWNTREND":
            alignment, align_label = "ALIGNED_BEAR", "Weekly & Daily Bearish"
        else:
            alignment, align_label = "MIXED", "Timeframe Divergen"

        # Scoring (5 pillars, 0-100)
        trend_score = 75 if alignment == "ALIGNED_BULL" else (50 if alignment == "MIXED" else 25)
        if sma20_s[-1] and last_c > sma20_s[-1]:
            trend_score = min(100, trend_score + 15)

        rsi_val = rsi14_s[-1] or 50.0
        mom_score = 75 if 45 <= rsi_val <= 68 else (55 if 35 <= rsi_val < 45 else 40)
        if (macd_hist_s[-1] or 0) > 0:
            mom_score = min(100, mom_score + 15)

        bandar_score = 80 if bandar_phase == "ACCUMULATION" else (55 if bandar_phase == "NEUTRAL" else 30)

        fund_data = fund or {}
        has_fund_data = bool(fund) and any(
            fund_data.get(k) is not None
            for k in ("roePct", "per", "pbv", "dividendYieldPct", "npmPct", "derRatio", "fcfYieldPct")
        )
        highlights: list[str] = []
        fund_score: Optional[int]
        if has_fund_data:
            score_f = 50
            roe_val = fund_data.get("roePct")
            if roe_val is not None:
                if roe_val < 0:
                    score_f -= 18
                elif roe_val < 5:
                    score_f -= 5
                elif roe_val >= 20:
                    score_f += 18
                    highlights.append(f"ROE sangat kuat ({roe_val:.1f}%)")
                elif roe_val >= 12:
                    score_f += 12
                    highlights.append(f"ROE solid ({roe_val:.1f}%)")

            per_val = fund_data.get("per")
            if per_val is not None:
                if per_val < 0:
                    score_f -= 15
                elif per_val > 40:
                    score_f -= 12
                elif per_val > 25:
                    score_f -= 5
                elif 0 < per_val <= 15:
                    score_f += 14
                    highlights.append(f"Valuasi menarik (PER {per_val:.1f}x)")
                elif 15 < per_val <= 20:
                    score_f += 5

            pbv_val = fund_data.get("pbv")
            if pbv_val is not None:
                if pbv_val > 5.0:
                    score_f -= 10
                elif 0 < pbv_val <= 1.5:
                    score_f += 10
                    highlights.append(f"PBV atraktif ({pbv_val:.2f}x)")
                elif 1.5 < pbv_val <= 2.5:
                    score_f += 4

            der_val = fund_data.get("derRatio")
            if der_val is not None:
                if der_val > 2.0:
                    score_f -= 10
                elif 0 <= der_val <= 0.8:
                    score_f += 8
                    highlights.append(f"DER sehat ({der_val:.2f}x)")

            div_val = fund_data.get("dividendYieldPct")
            if div_val is not None:
                if div_val >= 5.0:
                    score_f += 10
                    highlights.append(f"Dividend yield tinggi ({div_val:.1f}%)")
                elif div_val >= 3.0:
                    score_f += 7
                    highlights.append(f"Dividend yield {div_val:.1f}%")

            fund_score = max(20, min(100, int(score_f)))
        else:
            fund_score = None

        rr_score = 85 if net_rr_now >= 2.0 else (65 if net_rr_now >= 1.5 else 40)

        if has_fund_data and fund_score is not None:
            raw_power = int(
                round(
                    0.25 * trend_score
                    + 0.20 * mom_score
                    + 0.20 * bandar_score
                    + 0.15 * fund_score
                    + 0.20 * rr_score
                )
            )
        else:
            # Reweight the 4 available technical pillars proportionally (sum = 0.85)
            raw_power = int(
                round(
                    (0.25 * trend_score + 0.20 * mom_score + 0.20 * bandar_score + 0.20 * rr_score)
                    / 0.85
                )
            )

        veto_reasons: list[str] = []
        price_zone_violated = False
        if last_c >= tp1_price:
            price_zone_violated = True
            veto_reasons.append("Harga sudah mencapai/melewati TP1")
        elif last_c > entry_ref * 1.02:
            price_zone_violated = True
            veto_reasons.append("Harga di atas zona beli (>2% dari entry)")
        if net_rr_now < 1.2:
            price_zone_violated = True
            veto_reasons.append(f"Net Risk:Reward aktual ({net_rr_now:.2f}) < 1.2")
        if rsi_val >= 70.0:
            veto_reasons.append(f"RSI14 overbought ({rsi_val:.1f} >= 70)")

        sma50_last = sma50_s[-1]
        sma200_last = sma200_s[-1]
        falling_knife = bool(
            sma50_last is not None and sma200_last is not None and last_c < sma50_last < sma200_last
        )
        if falling_knife:
            veto_reasons.append("Falling Knife: harga < SMA50 < SMA200 (downtrend struktural)")

        avg_daily_value = (
            sum(b["close"] * b["volume"] for b in cmf_window) / len(cmf_window)
            if cmf_window
            else 0.0
        )
        low_liquidity = bool(v_sum > 0 and avg_daily_value < 500_000_000.0)
        if low_liquidity:
            veto_reasons.append(
                f"Likuiditas rendah (rata-rata nilai transaksi harian Rp {avg_daily_value / 1e6:.0f} jt < Rp 500 jt)"
            )

        reg_norm = (regime_status or "").strip().upper()
        defensive_regime = reg_norm in {"BEARISH", "DEFENSIVE"}
        if defensive_regime:
            veto_reasons.append(f"Regime IHSG {reg_norm}: mode defensif, tahan beli agresif")

        veto_capped = bool(veto_reasons)
        final_power = min(raw_power, 59) if veto_capped else raw_power

        if final_power >= 75:
            verdict, rating = "BUY", "STRONG"
        elif final_power >= 60:
            verdict, rating = "ACCUMULATE", "GOOD"
        elif final_power >= 45:
            verdict, rating = "WAIT", "NEUTRAL"
        else:
            verdict, rating = "AVOID", "WEAK"

        if veto_capped and verdict in {"BUY", "ACCUMULATE"}:
            verdict, rating = "WAIT", "NEUTRAL"

        bull_points: list[str] = []
        bear_points: list[str] = []
        warnings: list[str] = list(veto_reasons)
        if alignment == "ALIGNED_BULL":
            bull_points.append("Tren Weekly & Daily selaras naik.")
        if bandar_phase == "ACCUMULATION":
            bull_points.append("Indikasi akumulasi (CMF20 positif & volume beli dominan).")
        if (macd_hist_s[-1] or 0) > 0:
            bull_points.append("Momentum MACD histogram positif.")
        if d_trend == "DOWNTREND":
            bear_points.append("Harga berada di bawah SMA50 harian.")
        if bandar_phase == "DISTRIBUTION":
            bear_points.append("Tekanan distribusi volume terdeteksi.")

        # Lightweight walk-forward MA20 pullback backtest over available bars
        bt_wins = 0
        bt_losses = 0
        bt_returns: list[float] = []
        i = 25
        while i < n - 10:
            if sma20_s[i] and sma50_s[i] and closes[i] > sma20_s[i] and sma20_s[i] > sma50_s[i]:
                entry_bt = closes[i]
                sl_bt = entry_bt * 0.96
                tp_bt = entry_bt * 1.07
                outcome = (closes[min(i + 10, n - 1)] - entry_bt) / entry_bt
                for j in range(i + 1, min(i + 11, n)):
                    if lows[j] <= sl_bt:
                        outcome = -0.044
                        break
                    if highs[j] >= tp_bt:
                        outcome = 0.066
                        break
                bt_returns.append(outcome * 100.0)
                if outcome > 0:
                    bt_wins += 1
                else:
                    bt_losses += 1
                i += 10
            else:
                i += 1

        bt_total = bt_wins + bt_losses
        bt_win_rate = safe_float((bt_wins / bt_total) * 100.0, 2) if bt_total > 0 else None
        pos_sum = sum(r for r in bt_returns if r > 0)
        neg_sum = abs(sum(r for r in bt_returns if r < 0))
        bt_pf = safe_float(pos_sum / neg_sum, 2) if neg_sum > 0 else (safe_float(pos_sum, 2) if pos_sum > 0 else None)
        bt_avg = safe_float(sum(bt_returns) / bt_total, 2) if bt_total > 0 else None
        bt_cum = safe_float(sum(bt_returns), 2) if bt_total > 0 else None

        # Relative strength vs IHSG 20d
        stock_ret20 = (
            ((closes[-1] - closes[-21]) / closes[-21]) * 100.0
            if n >= 21 and closes[-21] > 0
            else None
        )
        rs_ihsg = (
            safe_float(stock_ret20 - ihsg_ret20, 2)
            if (stock_ret20 is not None and ihsg_ret20 is not None)
            else safe_float(stock_ret20, 2)
        )

        # Build CandleDto list (last 180 bars max to keep payload fast on mobile)
        start_idx = max(0, n - 180)
        candles_dto: list[dict[str, Any]] = []
        for idx in range(start_idx, n):
            b = bars[idx]
            candles_dto.append(
                {
                    "timestamp": b["timestamp"],
                    "open": safe_float(b["open"], 2),
                    "high": safe_float(b["high"], 2),
                    "low": safe_float(b["low"], 2),
                    "close": safe_float(b["close"], 2),
                    "volume": int(b["volume"]),
                    "sma20": safe_float(sma20_s[idx], 2),
                    "sma50": safe_float(sma50_s[idx], 2),
                    "sma200": safe_float(sma200_s[idx], 2),
                    "rsi14": safe_float(rsi14_s[idx], 2),
                    "macd": safe_float(macd_s[idx], 4),
                    "macdSignal": safe_float(macd_sig_s[idx], 4),
                    "macdHist": safe_float(macd_hist_s[idx], 4),
                    "bbUpper": safe_float(bb_u_s[idx], 2),
                    "bbMiddle": safe_float(bb_m_s[idx], 2),
                    "bbLower": safe_float(bb_l_s[idx], 2),
                    "vwap20": safe_float(vwap20_s[idx], 2),
                    "stochK": safe_float(stoch_k_s[idx], 2),
                    "stochD": safe_float(stoch_d_s[idx], 2),
                    "adx14": safe_float(adx14_s[idx], 2),
                    "plusDi14": safe_float(pdi_s[idx], 2),
                    "minusDi14": safe_float(mdi_s[idx], 2),
                    "obv": safe_float(obv_s[idx], 2),
                }
            )

        pillar_candidates = [
            ("Trend MTF", trend_score),
            ("Momentum", mom_score),
            ("Bandarmologi", bandar_score),
            ("Risk/Reward", rr_score),
        ]
        if has_fund_data and fund_score is not None:
            pillar_candidates.append(("Fundamental", fund_score))
        dominant_pillar = max(pillar_candidates, key=lambda x: x[1])[0]

        detail = {
            "ticker": norm,
            "name": meta["name"],
            "sector": meta["sector"],
            "board": meta["board"],
            "isSyariah": bool(meta["isSyariah"]),
            "asOf": bars[-1]["timestamp"],
            "isIntradayBar": is_idx_intraday_wib(),
            "price": safe_float(last_c, 2),
            "changePercent": change_pct,
            "powerScore": {
                "pct": final_power,
                "rawPower": raw_power,
                "rating": rating,
                "vetoCapped": veto_capped,
                "vetoReasons": veto_reasons,
            },
            "pillarScores": {
                "trendMtf": int(trend_score),
                "momentum": int(mom_score),
                "bandarmologi": int(bandar_score),
                "fundamental": int(fund_score) if fund_score is not None else None,
                "riskReward": int(rr_score),
                "profileName": "SWING",
                "dominantSignal": dominant_pillar,
            },
            "fiftyTwoWeekHigh": safe_float(w52_high, 2),
            "fiftyTwoWeekLow": safe_float(w52_low, 2),
            "distFrom52wHighPct": dist_52w_high,
            "cek": {
                "verdict": verdict,
                "points": final_power,
                "bullPoints": bull_points,
                "bearPoints": bear_points,
                "warnings": warnings,
            },
            "levels": {
                "swingSupport": swing_support,
                "swingResistance": swing_resistance,
                "poc60d": safe_float(vwap60 or vwap20 or last_c, 2),
                "entryPullbackMa20": entry_ma20,
                "sl1xAtr": sl_1x_atr,
                "tp1": tp1,
                "tp2": tp2,
                "bepAfterTp1": bep_after_tp1,
                "trailingStopChandelier": chandelier,
                "netRiskRewardRatio": net_rr,
                "arbLimitPct": arb_pct,
                "arbGapRisk": bool(change_pct is not None and change_pct <= -(arb_pct - 2.0)),
                "entryFillOdds": {
                    "targetEntry": entry_ma20,
                    "distAtr": dist_atr,
                    "probability": fill_prob,
                    "expiryDays": 5,
                },
            },
            "fundamental": {
                "currency": fund_data.get("currency") or "IDR",
                "per": fund_data.get("per"),
                "forwardPer": fund_data.get("forwardPer"),
                "pbv": fund_data.get("pbv"),
                "roePct": fund_data.get("roePct"),
                "derRatio": fund_data.get("derRatio"),
                "dividendYieldPct": fund_data.get("dividendYieldPct"),
                "npmPct": fund_data.get("npmPct"),
                "fcfYieldPct": fund_data.get("fcfYieldPct"),
                "marketCapIdr": fund_data.get("marketCapIdr"),
                "scorePct": int(fund_score) if fund_score is not None else None,
                "forensicPenalty": 0,
                "filingNote": (
                    f"Sumber fundamental: {fund_data.get('provider', 'yahoo_finance')}"
                    if has_fund_data
                    else "Data fundamental belum tersedia (skor dihitung ulang dari 4 pilar teknikal)"
                ),
                "highlights": highlights,
                "bankRatios": None,
                "quarterly": fund_data.get("quarterly") or [],
            },
            "multiTimeframe": {
                "weeklyTrend": w_trend,
                "weeklyRsi14": safe_float(w_rsi, 2),
                "weeklyMacdHist": safe_float(w_macd_h[-1] if w_macd_h else None, 4),
                "dailyTrend": d_trend,
                "alignment": alignment,
                "alignmentLabel": align_label,
                "divergence": "NONE",
                "divergenceNote": None,
            },
            "oscillators": {
                "adx14": safe_float(adx_last, 2),
                "plusDi14": safe_float(pdi_last, 2),
                "minusDi14": safe_float(mdi_last, 2),
                "trendStrength": trend_strength,
                "stochK": safe_float(sk_last, 2),
                "stochD": safe_float(sd_last, 2),
                "stochZone": stoch_zone,
                "bbUpper": safe_float(bb_u, 2),
                "bbMiddle": safe_float(bb_m, 2),
                "bbLower": safe_float(bb_l, 2),
                "bbWidthPct": bb_width,
                "bbPositionPct": bb_pos,
                "obvTrend": obv_trend,
                "isBollingerSqueeze": is_squeeze,
                "candlePattern": pattern,
                "candlePatternBias": pattern_bias,
            },
            "bandarmologi": {
                "phase": bandar_phase,
                "vwap20": safe_float(vwap20, 2),
                "vwap60": safe_float(vwap60, 2),
                "priceVsVwapPct": price_vs_vwap,
                "cmf20": cmf20,
                "volumeSpikeRatio": vol_spike,
                "upDownVolRatio": up_down_ratio,
                "obvTrend": obv_trend,
                "summaryNote": bandar_note,
            },
            "backtest": {
                "totalTrades": bt_total,
                "wins": bt_wins,
                "losses": bt_losses,
                "winRatePct": bt_win_rate,
                "profitFactor": bt_pf,
                "avgReturnNetPct": bt_avg,
                "cumulativeReturnPct": bt_cum,
                "maxDrawdownPct": safe_float(min(bt_returns), 2) if bt_returns else None,
                "expectancyPct": bt_avg,
                "sampleDays": n,
                "strategyNote": "Walk-forward MA20 pullback swing (SL -4%, TP1 +7%, fee 0.4%).",
            },
            "candles": candles_dto,
            "_rsIhsg20d": rs_ihsg,
        }
        return detail

    def get_stock_detail(self, ticker: str, period: str = "1y", interval: str = "1d") -> dict[str, Any]:
        norm = normalize_ticker(ticker)
        cache_key = f"service:detail:{norm}:{period}:{interval}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached

        bars, _ = self.get_ohlcv_with_fallback(norm, period=period, interval=interval)
        fund = self.get_fundamentals_with_fallback(norm)
        regime_status: Optional[str] = None
        try:
            reg = self.get_regime()
            regime_status = reg.get("status")
        except Exception as exc:
            logger.warning("Regime fetch failed during stock detail for %s: %s", norm, exc)
        detail = self._analyze_stock(norm, bars, fund=fund, regime_status=regime_status)
        detail.pop("_rsIhsg20d", None)
        self.cache.set(cache_key, detail, ttl=120.0)
        return detail

    def get_screener(self, syariah_only: bool = True, signal: str = "ALL", query: str = "", bypass_cache: bool = False) -> dict[str, Any]:
        q_clean = query.strip().upper()
        sig_clean = signal.strip().upper() or "ALL"
        allowed_verdicts: Optional[set[str]] = (
            None
            if sig_clean == "ALL"
            else _VERDICT_FILTER_ALIASES.get(sig_clean, {sig_clean})
        )
        screener_cache_key = f"service:screener:{int(syariah_only)}:{sig_clean}:{q_clean}"
        if not bypass_cache and not q_clean:
            cached_scr = self.cache.get(screener_cache_key)
            if cached_scr is not None:
                return cached_scr

        # Determine IHSG regime + 20d return
        regime_label = "NEUTRAL"
        ihsg_ret20: Optional[float] = None
        try:
            reg = self.get_regime()
            regime_label = reg.get("status") or "NEUTRAL"
            ihsg_bars, _ = self.get_ohlcv_with_fallback("^JKSE", period="3mo", interval="1d")
            if len(ihsg_bars) >= 21 and ihsg_bars[-21]["close"] > 0:
                ihsg_ret20 = ((ihsg_bars[-1]["close"] - ihsg_bars[-21]["close"]) / ihsg_bars[-21]["close"]) * 100.0
        except Exception as exc:
            logger.warning("Regime fetch failed during screener: %s", exc)

        candidates: list[str] = []
        for t, meta in IDX_UNIVERSE.items():
            if syariah_only and not meta.get("isSyariah"):
                continue
            if q_clean and (q_clean not in t and q_clean not in meta["name"].upper() and q_clean not in meta["sector"].upper()):
                continue
            candidates.append(t)

        # If user searched a custom IDX ticker not in curated universe
        if q_clean and not candidates and 3 <= len(q_clean) <= 5 and q_clean.isalpha():
            candidates.append(q_clean)

        try:
            scan_limit = max(1, int(os.getenv("SCREENER_SCAN_LIMIT", "60")))
        except ValueError:
            scan_limit = 60

        # When q is non-empty, search across all 290 tickers; when q is empty, cap to core liquid scan_limit
        target_tickers = candidates if q_clean else candidates[:scan_limit]

        def _scan_one(ticker_code: str) -> Optional[dict[str, Any]]:
            try:
                bars, _ = self.get_ohlcv_with_fallback(ticker_code, period="1y", interval="1d")
                cached_fund = self.get_cached_fundamentals(ticker_code)
                analyzed = self._analyze_stock(
                    ticker_code, bars, fund=cached_fund, ihsg_ret20=ihsg_ret20, regime_status=regime_label
                )
                verdict = (analyzed["cek"] or {}).get("verdict")
                if allowed_verdicts is not None and (verdict or "").upper() not in allowed_verdicts:
                    return None
                return {
                    "ticker": analyzed["ticker"],
                    "name": analyzed["name"],
                    "sector": analyzed["sector"],
                    "board": analyzed["board"],
                    "isSyariah": analyzed["isSyariah"],
                    "price": analyzed["price"],
                    "changePercent": analyzed["changePercent"],
                    "asOf": analyzed["asOf"],
                    "isIntradayBar": analyzed["isIntradayBar"],
                    "verdict": verdict,
                    "powerScore": (analyzed["powerScore"] or {}).get("pct"),
                    "rawPower": (analyzed["powerScore"] or {}).get("rawPower"),
                    "vetoCapped": bool((analyzed["powerScore"] or {}).get("vetoCapped")),
                    "vetoReasons": (analyzed["powerScore"] or {}).get("vetoReasons") or [],
                    "entryPrice": (analyzed["levels"] or {}).get("entryPullbackMa20"),
                    "stopLoss": (analyzed["levels"] or {}).get("sl1xAtr"),
                    "takeProfit1": (analyzed["levels"] or {}).get("tp1"),
                    "rsIhsg20d": analyzed.get("_rsIhsg20d"),
                    "netRiskReward": (analyzed["levels"] or {}).get("netRiskRewardRatio"),
                    "candlePattern": (analyzed["oscillators"] or {}).get("candlePattern"),
                }
            except Exception as exc:
                logger.warning("Screener skipped %s: %s", ticker_code, exc)
                return None

        items: list[dict[str, Any]] = []
        if target_tickers:
            max_workers = min(6, len(target_tickers))
            with concurrent.futures.ThreadPoolExecutor(max_workers=max_workers) as executor:
                futures = [executor.submit(_scan_one, t) for t in target_tickers]
                for future in concurrent.futures.as_completed(futures):
                    item = future.result()
                    if item is not None:
                        items.append(item)

        items.sort(
            key=lambda x: (
                -(x.get("powerScore") or 0),
                len(x.get("vetoReasons") or []),
                -(x.get("netRiskReward") or 0.0),
                x.get("ticker") or "",
            )
        )
        result = {
            "updatedAt": now_wib_iso(),
            "regime": regime_label,
            "items": items,
        }
        if not q_clean:
            self.cache.set(screener_cache_key, result, ttl=180.0)
        return result

    def get_daily_briefing(self, syariah_only: bool = True, top_n: int = 5) -> dict[str, Any]:
        regime = self.get_regime()
        screener = self.get_screener(syariah_only=syariah_only, signal="ALL", query="")
        items = screener.get("items") or []
        buys = [it for it in items if str(it.get("verdict") or "").upper() in ("BUY", "STRONG_BUY")]
        waits = [it for it in items if str(it.get("verdict") or "").upper() == "WAIT"]
        avoids = [it for it in items if str(it.get("verdict") or "").upper() == "AVOID"]

        def _is_falling_knife(it: dict[str, Any]) -> bool:
            return any("falling knife" in str(r).lower() for r in (it.get("vetoReasons") or []))

        clean_waits = [it for it in waits if not _is_falling_knife(it)]
        clean_waits.sort(
            key=lambda x: (
                len(x.get("vetoReasons") or []),
                -(x.get("powerScore") or 0),
                -(x.get("netRiskReward") or 0.0),
                x.get("ticker") or "",
            )
        )
        n = max(1, min(15, int(top_n)))
        return {
            "asOfWib": now_wib_iso(),
            "syariahOnly": syariah_only,
            "regime": regime,
            "counts": {
                "totalScanned": len(items),
                "buy": len(buys),
                "wait": len(waits),
                "avoid": len(avoids),
            },
            "topBuy": buys[:n],
            "topWatchlist": clean_waits[:n],
        }

    def get_latest_price(self, ticker: str) -> Optional[float]:
        bars, _ = self.get_ohlcv_with_fallback(ticker, period="1mo", interval="1d")
        return bars[-1]["close"] if bars else None
