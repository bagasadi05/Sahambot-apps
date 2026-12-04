"""3-year OHLCV market data layer with SQLite cache-first and rate-limit safety."""

from __future__ import annotations

import logging
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

import httpx

from alpha.db import get_conn, init_db, tx

log = logging.getLogger("alpha.market")

IHSG_TICKER = "^JKSE"
WIB_TZ = timezone(timedelta(hours=7))
YAHOO_CHART_URL = "https://query1.finance.yahoo.com/v8/finance/chart/{symbol}"
USER_AGENT = "Mozilla/5.0 (compatible; Google-Agent; +https://developers.google.com/crawling/docs/crawlers-fetchers/google-agent)"


def normalize_symbol(ticker: str) -> str:
    clean = ticker.strip().upper()
    if clean in {"^JKSE", "JKSE", "IHSG"}:
        return IHSG_TICKER
    return clean[:-3] if clean.endswith(".JK") else clean


def to_yahoo_symbol(ticker: str) -> str:
    norm = normalize_symbol(ticker)
    return norm if norm.startswith("^") else f"{norm}.JK"


def fetch_ohlcv(
    ticker: str,
    period: str = "3y",
    retries: int = 3,
    timeout: float = 20.0,
    min_bars: int = 250,
) -> Optional[list[dict[str, Any]]]:
    """Fetch 3-year daily OHLCV bars from Yahoo Finance with 3x retry & backoff."""
    symbol = to_yahoo_symbol(ticker)
    url = YAHOO_CHART_URL.format(symbol=symbol)
    headers = {"User-Agent": USER_AGENT, "Accept": "application/json"}
    params = {"range": period, "interval": "1d", "events": "div,splits"}

    for attempt in range(retries):
        try:
            with httpx.Client(timeout=timeout, follow_redirects=True) as client:
                resp = client.get(url, params=params, headers=headers)
            if resp.status_code != 200:
                raise RuntimeError(f"HTTP {resp.status_code}")
            payload = resp.json()
            results = (payload.get("chart") or {}).get("result") or []
            if not results:
                return None
            res = results[0]
            timestamps = res.get("timestamp") or []
            quote = ((res.get("indicators") or {}).get("quote") or [{}])[0]
            opens = quote.get("open") or []
            highs = quote.get("high") or []
            lows = quote.get("low") or []
            closes = quote.get("close") or []
            volumes = quote.get("volume") or []

            by_date: dict[str, dict[str, Any]] = {}
            for idx, ts in enumerate(timestamps):
                c = closes[idx] if idx < len(closes) else None
                if c is None or c <= 0:
                    continue
                o = opens[idx] if idx < len(opens) and opens[idx] is not None else c
                h = highs[idx] if idx < len(highs) and highs[idx] is not None else max(o, c)
                l = lows[idx] if idx < len(lows) and lows[idx] is not None else min(o, c)
                v = volumes[idx] if idx < len(volumes) and volumes[idx] is not None else 0
                d_str = datetime.fromtimestamp(ts, tz=WIB_TZ).strftime("%Y-%m-%d")
                by_date[d_str] = {
                    "timestamp": d_str,
                    "open": float(o),
                    "high": float(h),
                    "low": float(l),
                    "close": float(c),
                    "volume": int(v),
                }
            bars = [by_date[d] for d in sorted(by_date.keys())]
            return bars if len(bars) >= min_bars else None
        except Exception as exc:
            log.warning("fetch %s attempt %d failed: %s", symbol, attempt + 1, exc)
            if attempt + 1 < retries:
                time.sleep(1.5 * (attempt + 1))
    return None


def cache_prices(ticker: str, bars: list[dict[str, Any]], db_path: Optional[Path | str] = None) -> int:
    norm = normalize_symbol(ticker)
    rows = [
        (
            norm,
            str(b["timestamp"])[:10],
            float(b["open"]),
            float(b["high"]),
            float(b["low"]),
            float(b["close"]),
            float(b.get("volume") or 0),
        )
        for b in bars
    ]
    with tx(db_path) as conn:
        conn.executemany(
            "INSERT OR REPLACE INTO prices (ticker, date, open, high, low, close, volume) VALUES (?,?,?,?,?,?,?)",
            rows,
        )
    return len(rows)


def load_cached(ticker: str, db_path: Optional[Path | str] = None) -> Optional[list[dict[str, Any]]]:
    norm = normalize_symbol(ticker)
    rows = get_conn(db_path).execute(
        "SELECT date, open, high, low, close, volume FROM prices WHERE ticker=? ORDER BY date ASC",
        (norm,),
    ).fetchall()
    if len(rows) < 250:
        return None
    return [
        {
            "timestamp": str(r["date"]),
            "open": float(r["open"]),
            "high": float(r["high"]),
            "low": float(r["low"]),
            "close": float(r["close"]),
            "volume": int(r["volume"] or 0),
        }
        for r in rows
    ]


def get_ohlcv(
    ticker: str,
    max_age_days: int = 7,
    period: str = "3y",
    db_path: Optional[Path | str] = None,
) -> Optional[list[dict[str, Any]]]:
    """Cache-first OHLCV loader; refreshes from Yahoo only if cache missing or stale > max_age_days."""
    init_db(db_path)
    cached = load_cached(ticker, db_path=db_path)
    if cached:
        try:
            last_dt = datetime.strptime(cached[-1]["timestamp"][:10], "%Y-%m-%d").replace(tzinfo=WIB_TZ)
            age_days = (datetime.now(WIB_TZ) - last_dt).days
            if age_days <= max_age_days:
                return cached
        except ValueError:
            pass

    fresh = fetch_ohlcv(ticker, period=period)
    if fresh:
        cache_prices(ticker, fresh, db_path=db_path)
        return fresh
    return cached


def refresh_universe(
    tickers: list[str],
    sleep_s: float = 0.6,
    period: str = "3y",
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    """Safely refresh 3y OHLCV cache for a ticker list (+ ^JKSE) with rate-limit spacing."""
    init_db(db_path)
    unique = []
    seen = set()
    for t in [IHSG_TICKER, *tickers]:
        norm = normalize_symbol(t)
        if norm not in seen:
            seen.add(norm)
            unique.append(norm)

    stats: dict[str, Any] = {"ok": 0, "fail": [], "total": len(unique)}
    for idx, norm in enumerate(unique):
        bars = fetch_ohlcv(norm, period=period)
        if bars:
            cache_prices(norm, bars, db_path=db_path)
            stats["ok"] += 1
        else:
            stats["fail"].append(norm)
        if sleep_s > 0 and idx + 1 < len(unique):
            time.sleep(sleep_s)
    return stats
