"""Resilient free-tier OHLCV backup & persistent stale-while-error layer.

Wraps ``YahooFinanceProvider`` without modifying ``providers.py`` (preserving the
``LIVE_EVAL_V1.1`` freeze). Provides a 3-layer fallback chain when Yahoo Finance
fails or rate-limits:

1. **Primary (Live Yahoo Finance)**: Unchanged live OHLCV fetch. Successful
   fetches persist snapshots into a WAL-mode SQLite store (``ohlcv_backup.db``)
   with write-coalescing and throttled pruning so hot TTL cache hits do not
   trigger redundant disk writes.
2. **Optional Free Backup APIs (Fallback-Only)**: Only invoked *after* Yahoo
   Finance fails — never before — with strict daily call budgets and 60-minute
   quota circuit breakers:
   - ``EODHD_BACKUP_API_KEY`` (Free Starter: 20 calls/day, default budget 18/day)
   - ``ALPHAVANTAGE_API_KEY`` (Free Tier: 25 calls/day, default budget 22/day)
3. **Persistent Stale-While-Error Snapshot**: If Yahoo and optional backup APIs
   fail, serves the last known good OHLCV snapshot from SQLite (default max age
   7 days) and briefly caches it to prevent thundering-herd retries.
"""

from __future__ import annotations

import contextvars
import copy
import json
import logging
import os
import sqlite3
import threading
import time
from datetime import datetime, timedelta, timezone
from typing import Any, Optional

import httpx

from cache import BaseTTLCache, _sanitize_json_value
from providers import (
    DEFAULT_USER_AGENT,
    EodhdProvider,
    YahooFinanceProvider,
    normalize_ticker,
    safe_float,
    safe_int,
    to_yahoo_symbol,
)

logger = logging.getLogger("sahambot.ohlcv_backup")
WIB = timezone(timedelta(hours=7))

# Mutable per-request fallback metadata dict populated across FastAPI middleware
# and sync threadpool endpoints (Starlette copies ContextVar references).
_REQUEST_FALLBACK_CTX: contextvars.ContextVar[Optional[dict[str, Any]]] = contextvars.ContextVar(
    "sahambot_ohlcv_fallback_ctx",
    default=None,
)


def begin_request_fallback_tracking() -> tuple[contextvars.Token[Optional[dict[str, Any]]], dict[str, Any]]:
    """Attach a fresh mutable fallback tracker dict to the current request context."""
    tracker: dict[str, Any] = {}
    token = _REQUEST_FALLBACK_CTX.set(tracker)
    return token, tracker


def end_request_fallback_tracking(token: contextvars.Token[Optional[dict[str, Any]]]) -> None:
    """Restore previous fallback tracking context."""
    _REQUEST_FALLBACK_CTX.reset(token)


def _record_request_fallback(mode: str, source: str, symbol: str, age_seconds: Optional[float] = None) -> None:
    tracker = _REQUEST_FALLBACK_CTX.get()
    if tracker is None:
        return
    tracker["mode"] = mode
    tracker["source"] = source
    tracker["symbol"] = symbol
    if age_seconds is not None:
        tracker["ageSeconds"] = int(round(age_seconds))


def _wib_date_str() -> str:
    return datetime.now(WIB).strftime("%Y-%m-%d")


def _wib_iso_now() -> str:
    return datetime.now(WIB).isoformat(timespec="seconds")


class _DailyBudgetGate:
    """Thread-safe per-WIB-day request budget + cooldown circuit breaker."""

    def __init__(self, daily_limit: int, cooldown_seconds: float = 3600.0) -> None:
        self.daily_limit = max(0, int(daily_limit))
        self.cooldown_seconds = max(60.0, float(cooldown_seconds))
        self._lock = threading.Lock()
        self._day: str = _wib_date_str()
        self._used: int = 0
        self._blocked_until: float = 0.0

    def _roll_day_locked(self) -> None:
        today = _wib_date_str()
        if today != self._day:
            self._day = today
            self._used = 0

    def can_consume(self) -> bool:
        with self._lock:
            self._roll_day_locked()
            if self.daily_limit <= 0:
                return False
            if time.monotonic() < self._blocked_until:
                return False
            return self._used < self.daily_limit

    def try_acquire(self) -> bool:
        with self._lock:
            self._roll_day_locked()
            if self.daily_limit <= 0 or time.monotonic() < self._blocked_until:
                return False
            if self._used >= self.daily_limit:
                return False
            self._used += 1
            return True

    def trip_breaker(self) -> None:
        with self._lock:
            self._blocked_until = time.monotonic() + self.cooldown_seconds

    def status(self) -> dict[str, Any]:
        with self._lock:
            self._roll_day_locked()
            return {
                "dailyLimit": self.daily_limit,
                "usedToday": self._used,
                "circuitBlocked": time.monotonic() < self._blocked_until,
            }


class OhlcvSnapshotStore:
    """Thread-safe SQLite store for last-known-good OHLCV snapshots.

    Uses in-memory write-coalescing (``min_save_interval_seconds``) and throttled
    eviction (``prune_interval``) to avoid redundant disk writes on TTL cache hits.
    """

    def __init__(
        self,
        db_path: str = "./data/ohlcv_backup.db",
        max_age_seconds: float = 7 * 86400.0,
        max_entries: int = 2048,
        min_save_interval_seconds: float = 600.0,
        prune_interval: int = 50,
    ) -> None:
        self.db_path = db_path
        self.max_age_seconds = max(60.0, float(max_age_seconds))
        self.max_entries = max(1, int(max_entries))
        self.min_save_interval_seconds = max(0.0, float(min_save_interval_seconds))
        self._prune_interval = max(1, int(prune_interval))
        self._writes_since_prune = 0
        self._write_count = 0
        self._coalesced_skips = 0
        self._last_saved: dict[str, tuple[float, str, int]] = {}
        self._lock = threading.RLock()
        self._closed = False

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
                CREATE TABLE IF NOT EXISTS ohlcv_snapshots (
                    snapshot_key TEXT PRIMARY KEY,
                    symbol TEXT NOT NULL,
                    period TEXT NOT NULL,
                    interval TEXT NOT NULL,
                    source TEXT NOT NULL,
                    payload TEXT NOT NULL,
                    bar_count INTEGER NOT NULL,
                    updated_at REAL NOT NULL
                )
                """
            )
            self._conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_ohlcv_snapshots_updated ON ohlcv_snapshots(updated_at)"
            )
            self._conn.commit()
            row = self._conn.execute("SELECT COUNT(*) FROM ohlcv_snapshots").fetchone()
            self._approx_entries = int(row[0]) if row else 0

    @property
    def write_count(self) -> int:
        with self._lock:
            return self._write_count

    @property
    def coalesced_skips(self) -> int:
        with self._lock:
            return self._coalesced_skips

    def save(
        self,
        snapshot_key: str,
        symbol: str,
        period: str,
        interval: str,
        source: str,
        bars: list[dict[str, Any]],
        force: bool = False,
    ) -> bool:
        """Persist snapshot bars; returns True if written to SQLite, False if skipped/coalesced."""
        if not bars or self._closed:
            return False
        now_mono = time.monotonic()
        bar_count = len(bars)
        with self._lock:
            if self._closed:
                return False
            if not force and self.min_save_interval_seconds > 0:
                prev = self._last_saved.get(snapshot_key)
                if (
                    prev is not None
                    and prev[1] == source
                    and prev[2] == bar_count
                    and (now_mono - prev[0]) < self.min_save_interval_seconds
                ):
                    self._coalesced_skips += 1
                    return False

        now = time.time()
        try:
            payload = json.dumps(bars, ensure_ascii=False, allow_nan=False)
        except ValueError:
            payload = json.dumps(_sanitize_json_value(bars), ensure_ascii=False, allow_nan=False)

        with self._lock:
            if self._closed:
                return False
            self._conn.execute(
                """
                INSERT INTO ohlcv_snapshots (
                    snapshot_key, symbol, period, interval, source, payload, bar_count, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(snapshot_key) DO UPDATE SET
                    symbol = excluded.symbol,
                    period = excluded.period,
                    interval = excluded.interval,
                    source = excluded.source,
                    payload = excluded.payload,
                    bar_count = excluded.bar_count,
                    updated_at = excluded.updated_at
                """,
                (snapshot_key, symbol, period, interval, source, payload, bar_count, now),
            )
            self._write_count += 1
            self._writes_since_prune += 1
            self._approx_entries += 1
            self._last_saved[snapshot_key] = (now_mono, source, bar_count)

            should_prune = (
                self._writes_since_prune >= self._prune_interval
                or (
                    self.max_entries < self._prune_interval
                    and self._approx_entries > self.max_entries
                )
            )
            if should_prune:
                self._writes_since_prune = 0
                row = self._conn.execute("SELECT COUNT(*) FROM ohlcv_snapshots").fetchone()
                count = int(row[0]) if row else 0
                if count > self.max_entries:
                    overflow = count - self.max_entries
                    self._conn.execute(
                        """
                        DELETE FROM ohlcv_snapshots
                        WHERE snapshot_key IN (
                            SELECT snapshot_key FROM ohlcv_snapshots
                            ORDER BY updated_at ASC
                            LIMIT ?
                        )
                        """,
                        (overflow,),
                    )
                    count = self.max_entries
                self._approx_entries = count
            self._conn.commit()
            return True

    def load(
        self,
        snapshot_key: str,
        max_age_seconds: Optional[float] = None,
    ) -> Optional[tuple[list[dict[str, Any]], str, float]]:
        """Return ``(bars, source, age_seconds)`` if fresh enough, else ``None``."""
        if self._closed:
            return None
        limit = self.max_age_seconds if max_age_seconds is None else float(max_age_seconds)
        now = time.time()
        with self._lock:
            if self._closed:
                return None
            row = self._conn.execute(
                "SELECT payload, source, updated_at FROM ohlcv_snapshots WHERE snapshot_key = ?",
                (snapshot_key,),
            ).fetchone()
            if row is None:
                return None
            payload, source, updated_at = row
            age = max(0.0, now - float(updated_at))
            if age > limit:
                return None
            bars = json.loads(payload)
            if not isinstance(bars, list) or not bars:
                return None
            return bars, str(source), age

    def count(self) -> int:
        if self._closed:
            return 0
        with self._lock:
            if self._closed:
                return 0
            row = self._conn.execute("SELECT COUNT(*) FROM ohlcv_snapshots").fetchone()
            return int(row[0]) if row else 0

    def close(self) -> None:
        with self._lock:
            if not self._closed:
                self._closed = True
                self._conn.close()


class AlphaVantageFallbackClient:
    """Fallback-only Alpha Vantage daily OHLCV client for IDX (.JK) equities."""

    name = "alphavantage_backup"
    BASE_URL = "https://www.alphavantage.co/query"

    def __init__(
        self,
        api_key: str,
        daily_limit: int = 22,
        timeout: float = 12.0,
        client: Optional[httpx.Client] = None,
    ) -> None:
        self.api_key = api_key.strip()
        self.timeout = timeout
        self._budget = _DailyBudgetGate(daily_limit=daily_limit, cooldown_seconds=3600.0)
        self._client = client or httpx.Client(
            timeout=timeout,
            headers={"Accept": "application/json", "User-Agent": DEFAULT_USER_AGENT},
            trust_env=False,
        )

    @property
    def configured(self) -> bool:
        return bool(self.api_key)

    @property
    def available(self) -> bool:
        return self.configured and self._budget.can_consume()

    def fetch_ohlcv(
        self, ticker: str, period: str = "1y", interval: str = "1d"
    ) -> list[dict[str, Any]]:
        if not self.configured:
            raise RuntimeError("ALPHAVANTAGE_API_KEY not configured")
        norm = normalize_ticker(ticker)
        if norm == "^JKSE" or interval != "1d":
            raise ValueError("Alpha Vantage fallback supports daily IDX equities only")
        if not self._budget.try_acquire():
            raise RuntimeError("Alpha Vantage daily fallback budget exhausted or circuit open")

        symbol = f"{norm}.JK"
        resp = self._client.get(
            self.BASE_URL,
            params={
                "function": "TIME_SERIES_DAILY",
                "symbol": symbol,
                "outputsize": "compact",
                "apikey": self.api_key,
            },
        )
        if resp.status_code in {402, 429}:
            self._budget.trip_breaker()
        resp.raise_for_status()
        payload = resp.json() or {}
        if any(k in payload for k in ("Note", "Information")):
            self._budget.trip_breaker()
            raise RuntimeError("Alpha Vantage rate limit/quota notice received")
        series = payload.get("Time Series (Daily)")
        if not isinstance(series, dict) or not series:
            raise ValueError(f"Alpha Vantage returned empty series for {symbol}")

        bars: list[dict[str, Any]] = []
        for date_str in sorted(series.keys()):
            row = series.get(date_str) or {}
            c = safe_float(row.get("4. close"))
            if c is None:
                continue
            bars.append(
                {
                    "timestamp": str(date_str)[:10],
                    "open": safe_float(row.get("1. open")) or c,
                    "high": safe_float(row.get("2. high")) or c,
                    "low": safe_float(row.get("3. low")) or c,
                    "close": c,
                    "volume": safe_int(row.get("5. volume")) or 0,
                }
            )
        if not bars:
            raise ValueError(f"Alpha Vantage returned zero valid bars for {symbol}")
        return bars

    def status(self) -> dict[str, Any]:
        return {"configured": self.configured, **self._budget.status()}

    def close(self) -> None:
        self._client.close()


class EodhdFallbackClient:
    """Fallback-only EODHD OHLCV wrapper with strict free-tier daily budget."""

    name = "eodhd_backup"

    def __init__(
        self,
        api_key: str,
        cache: BaseTTLCache,
        daily_limit: int = 18,
        timeout: float = 12.0,
        client: Optional[httpx.Client] = None,
    ) -> None:
        self.api_key = api_key.strip()
        self._provider = EodhdProvider(self.api_key, cache=cache, timeout=timeout, client=client)
        self._budget = _DailyBudgetGate(daily_limit=daily_limit, cooldown_seconds=3600.0)

    @property
    def configured(self) -> bool:
        return bool(self.api_key)

    @property
    def available(self) -> bool:
        return self.configured and self._provider.enabled and self._budget.can_consume()

    def fetch_ohlcv(
        self, ticker: str, period: str = "1y", interval: str = "1d"
    ) -> list[dict[str, Any]]:
        if not self.configured:
            raise RuntimeError("EODHD_BACKUP_API_KEY not configured")
        if interval not in {"1d", "1wk", "1mo"}:
            raise ValueError(f"EODHD fallback does not support interval {interval}")
        if self._provider.is_quota_blocked or not self._budget.try_acquire():
            raise RuntimeError("EODHD fallback daily budget exhausted or circuit open")
        try:
            return self._provider.fetch_ohlcv(ticker, period=period, interval=interval, ttl=300.0)
        except Exception:
            if self._provider.is_quota_blocked:
                self._budget.trip_breaker()
            raise

    def status(self) -> dict[str, Any]:
        st = self._budget.status()
        st["circuitBlocked"] = st["circuitBlocked"] or self._provider.is_quota_blocked
        return {"configured": self.configured, **st}

    def close(self) -> None:
        self._provider._client.close()


class ResilientYahooProvider:
    """Transparent drop-in wrapper around ``YahooFinanceProvider`` with OHLCV backup."""

    name = "yahoo_finance"

    def __init__(
        self,
        yahoo: YahooFinanceProvider,
        snapshot_store: Optional[OhlcvSnapshotStore] = None,
        eodhd_backup: Optional[EodhdFallbackClient] = None,
        alphavantage_backup: Optional[AlphaVantageFallbackClient] = None,
        stale_cache_ttl: float = 60.0,
    ) -> None:
        self._yahoo = yahoo
        self.cache = yahoo.cache
        self._snapshot_store = snapshot_store
        self._eodhd_backup = eodhd_backup
        self._alphavantage_backup = alphavantage_backup
        self._stale_cache_ttl = max(5.0, float(stale_cache_ttl))
        self._stats_lock = threading.Lock()
        self._live_hits = 0
        self._backup_api_hits = 0
        self._snapshot_fallback_hits = 0
        self._failures = 0
        self._last_fallback_symbol: Optional[str] = None
        self._last_fallback_origin: Optional[str] = None
        self._last_fallback_at_wib: Optional[str] = None

    def __getattr__(self, item: str) -> Any:
        # Delegate _client, _ensure_crumb, fetch_fundamentals, fetch_corporate_actions, etc.
        return getattr(self._yahoo, item)

    def fetch_ohlcv(
        self,
        ticker: str,
        period: str = "1y",
        interval: str = "1d",
        ttl: float = 60.0,
    ) -> list[dict[str, Any]]:
        symbol = to_yahoo_symbol(ticker)
        cache_key = f"yf:ohlcv:{symbol}:{period}:{interval}"

        # 1. Primary: Yahoo Finance (serves fresh TTL cache or fetches live)
        try:
            bars = self._yahoo.fetch_ohlcv(ticker, period=period, interval=interval, ttl=ttl)
            if bars:
                with self._stats_lock:
                    self._live_hits += 1
                if self._snapshot_store is not None:
                    try:
                        self._snapshot_store.save(
                            snapshot_key=cache_key,
                            symbol=symbol,
                            period=period,
                            interval=interval,
                            source="yahoo_finance",
                            bars=bars,
                        )
                    except Exception as snap_exc:
                        logger.debug("Ignoring snapshot save error for %s: %s", symbol, snap_exc)
                return bars
            primary_err: Exception = ValueError(f"Yahoo returned empty OHLCV for {symbol}")
        except Exception as exc:
            primary_err = exc
            logger.warning(
                "Primary Yahoo Finance OHLCV failed for %s (%s/%s): %s",
                symbol,
                period,
                interval,
                exc,
            )

        # 2. Optional Free Backup APIs (fallback-only, budget-capped)
        for backup_client in (self._eodhd_backup, self._alphavantage_backup):
            if backup_client is None or not backup_client.available:
                continue
            try:
                backup_bars = backup_client.fetch_ohlcv(ticker, period=period, interval=interval)
                if backup_bars:
                    with self._stats_lock:
                        self._backup_api_hits += 1
                        self._last_fallback_symbol = symbol
                        self._last_fallback_origin = backup_client.name
                        self._last_fallback_at_wib = _wib_iso_now()
                    _record_request_fallback("backup_api", backup_client.name, symbol)
                    self.cache.set(cache_key, backup_bars, ttl=max(ttl, 300.0))
                    if self._snapshot_store is not None:
                        try:
                            self._snapshot_store.save(
                                snapshot_key=cache_key,
                                symbol=symbol,
                                period=period,
                                interval=interval,
                                source=backup_client.name,
                                bars=backup_bars,
                                force=True,
                            )
                        except Exception as snap_exc:
                            logger.debug("Ignoring backup snapshot save error for %s: %s", symbol, snap_exc)
                    logger.info(
                        "Served OHLCV for %s from %s fallback (%d bars)",
                        symbol,
                        backup_client.name,
                        len(backup_bars),
                    )
                    return copy.deepcopy(backup_bars)
            except Exception as backup_exc:
                logger.warning(
                    "Backup API %s failed OHLCV for %s: %s",
                    backup_client.name,
                    symbol,
                    backup_exc,
                )

        # 3. Persistent Stale-While-Error Snapshot from SQLite
        if self._snapshot_store is not None:
            try:
                snap = self._snapshot_store.load(cache_key)
            except Exception as load_exc:
                logger.debug("Ignoring snapshot load error for %s: %s", symbol, load_exc)
                snap = None
            if snap is not None:
                snap_bars, snap_source, age_sec = snap
                with self._stats_lock:
                    self._snapshot_fallback_hits += 1
                    self._last_fallback_symbol = symbol
                    self._last_fallback_origin = f"snapshot:{snap_source}"
                    self._last_fallback_at_wib = _wib_iso_now()
                _record_request_fallback("snapshot", snap_source, symbol, age_seconds=age_sec)
                self.cache.set(cache_key, snap_bars, ttl=self._stale_cache_ttl)
                logger.warning(
                    "Serving stale-while-error OHLCV snapshot for %s (origin=%s, age=%.0fs, bars=%d)",
                    symbol,
                    snap_source,
                    age_sec,
                    len(snap_bars),
                )
                return copy.deepcopy(snap_bars)

        with self._stats_lock:
            self._failures += 1
        raise primary_err

    def backup_stats(self) -> dict[str, Any]:
        with self._stats_lock:
            stats: dict[str, Any] = {
                "enabled": self._snapshot_store is not None
                or (self._eodhd_backup is not None and self._eodhd_backup.configured)
                or (self._alphavantage_backup is not None and self._alphavantage_backup.configured),
                "liveHits": self._live_hits,
                "backupApiHits": self._backup_api_hits,
                "snapshotFallbackHits": self._snapshot_fallback_hits,
                "failures": self._failures,
                "storedSnapshots": self._snapshot_store.count() if self._snapshot_store else 0,
                "snapshotWrites": self._snapshot_store.write_count if self._snapshot_store else 0,
                "coalescedSkips": self._snapshot_store.coalesced_skips if self._snapshot_store else 0,
                "lastFallbackSymbol": self._last_fallback_symbol,
                "lastFallbackOrigin": self._last_fallback_origin,
                "lastFallbackAtWib": self._last_fallback_at_wib,
            }
        if self._eodhd_backup is not None:
            stats["eodhdBackup"] = self._eodhd_backup.status()
        if self._alphavantage_backup is not None:
            stats["alphaVantageBackup"] = self._alphavantage_backup.status()
        return stats

    def close(self) -> None:
        if self._snapshot_store is not None:
            try:
                self._snapshot_store.close()
            except Exception:
                pass
        if self._eodhd_backup is not None:
            try:
                self._eodhd_backup.close()
            except Exception:
                pass
        if self._alphavantage_backup is not None:
            try:
                self._alphavantage_backup.close()
            except Exception:
                pass
        try:
            self._yahoo._client.close()
        except Exception:
            pass


def create_resilient_yahoo_provider(cache: BaseTTLCache) -> YahooFinanceProvider | ResilientYahooProvider:
    """Factory wired from environment variables; never modifies ``providers.py``."""
    base_yahoo = YahooFinanceProvider(cache)
    enabled = os.getenv("OHLCV_BACKUP_ENABLED", "true").strip().lower() not in {
        "0",
        "false",
        "no",
        "off",
    }
    if not enabled:
        return base_yahoo

    db_path = os.getenv("OHLCV_BACKUP_SQLITE_PATH", "./data/ohlcv_backup.db").strip()
    try:
        max_age = float(os.getenv("OHLCV_BACKUP_MAX_AGE_SECONDS", str(7 * 86400)))
    except ValueError:
        max_age = float(7 * 86400)

    snapshot_store = OhlcvSnapshotStore(db_path=db_path, max_age_seconds=max_age)

    eodhd_backup_key = os.getenv("EODHD_BACKUP_API_KEY", "").strip()
    try:
        eodhd_daily_limit = int(os.getenv("EODHD_BACKUP_DAILY_LIMIT", "18"))
    except ValueError:
        eodhd_daily_limit = 18
    eodhd_backup = (
        EodhdFallbackClient(eodhd_backup_key, cache=cache, daily_limit=eodhd_daily_limit)
        if eodhd_backup_key
        else None
    )

    av_key = os.getenv("ALPHAVANTAGE_API_KEY", "").strip()
    try:
        av_daily_limit = int(os.getenv("ALPHAVANTAGE_DAILY_LIMIT", "22"))
    except ValueError:
        av_daily_limit = 22
    av_backup = (
        AlphaVantageFallbackClient(av_key, daily_limit=av_daily_limit)
        if av_key
        else None
    )

    return ResilientYahooProvider(
        yahoo=base_yahoo,
        snapshot_store=snapshot_store,
        eodhd_backup=eodhd_backup,
        alphavantage_backup=av_backup,
    )
