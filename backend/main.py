"""SahamBot IDX Backend Proxy — FastAPI Application.

Matches Android Retrofit/Moshi contracts in SahamBotApi.kt and SahamBotDtos.kt (camelCase),
plus extended IDX v1 endpoints for corporate actions, multi-year fundamentals,
FCM device registration, and scheduled cron push notifications.
"""

from __future__ import annotations

from collections import OrderedDict, deque
from contextlib import asynccontextmanager
import hmac
import inspect
import json
import logging
import os
import queue
import re
import tempfile
import threading
import time
import uuid
from typing import Any, Dict, List, Optional

try:
    import fcntl  # type: ignore[import-not-found]
except ImportError:  # pragma: no cover - Windows fallback
    fcntl = None  # type: ignore[assignment]

from pathlib import Path
from fastapi import BackgroundTasks, Body, Depends, FastAPI, Header, HTTPException, Query, Request, Response, status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.middleware.gzip import GZipMiddleware
from fastapi.responses import JSONResponse, RedirectResponse, StreamingResponse
from fastapi.staticfiles import StaticFiles
import pydantic
from pydantic import BaseModel, Field

from cache import create_cache
from fcm import FcmPushClient
from ohlcv_backup import (
    begin_request_fallback_tracking,
    create_resilient_yahoo_provider,
    end_request_fallback_tracking,
)
from gemini_ai import (
    GeminiApiError,
    GeminiNotConfiguredError,
    GeminiRestClient,
    UNCONFIGURED_GEMINI_MESSAGE,
)
from webpush import WebPushClient
from firebase_auth import (
    FirebaseAuthError,
    FirebaseTokenVerifier,
    extract_bearer_token,
    get_firebase_auth_mode,
    is_firebase_app_check_required,
)
from providers import (
    IDX_UNIVERSE,
    IDXMarketDataService,
    normalize_ticker,
    now_wib_iso,
    safe_float,
    syariah_universe_count,
)
from stockbit_provider import (
    CIRCUIT_CLOSED,
    StockbitProvider,
    compute_overlay_warning,
    is_server_session_mode,
    normalize_device_id,
    normalize_stockbit_symbol,
    redact_token,
)
from routers import (
    create_ai_router,
    create_cron_alpha_router,
    create_forensic_router,
    create_ml_shadow_router,
    create_shadow_v2_router,
    create_tracker_router,
    AlphaBackfillRequest,
    AlphaRefreshRequest,
    CronPushResponse,
    DeviceRegisterRequest,
    DeviceRegisterResponse,
    StockbitBandarAliasResponse,
    StockbitBandarDto,
    StockbitBrokerRowDto,
    StockbitEnrichmentResponse,
    StockbitKeystatsDto,
    StockbitOrderbookAliasResponse,
    StockbitOrderbookDto,
    StockbitOrderbookLevelDto,
    StockbitRefreshRequest,
    StockbitRefreshResponse,
    StockbitRefreshedTokensDto,
    StockbitStatusResponse,
    StockbitTokenRequest,
    _MAX_ADMIN_TICKERS,
    _VALID_ADMIN_PERIODS,
    _compose_closing_brief,
    _compose_morning_brief,
    _fmt_price,
    _validate_admin_tickers,
    create_admin_job_locks,
    create_admin_router,
    create_fcm_router,
    create_stockbit_router,
)

logging.basicConfig(
    level=os.getenv("LOG_LEVEL", "INFO").upper(),
    format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
)
logger = logging.getLogger("sahambot.api")

SERVICE_NAME = "sahambot-idx-proxy"
SERVICE_VERSION = "2.0.0"
_PYDANTIC_V2 = int(getattr(pydantic, "__version__", "1").split(".")[0]) >= 2
_HISTORY_LIST_KW = {"max_length": 50} if _PYDANTIC_V2 else {"max_items": 50}

_TICKER_RE = re.compile(r"^[A-Za-z0-9^.\-]{2,12}$")
_VALID_PERIODS = {"1mo", "3mo", "6mo", "1y", "2y", "5y"}
_VALID_INTERVALS = {"1d", "1wk", "1mo", "60m", "15m"}


# ---------------------------------------------------------------------------
# Pydantic Schemas (1:1 camelCase match with SahamBotDtos.kt)
# ---------------------------------------------------------------------------

from schemas import (  # noqa: F401
    AiChatRequest,
    AiChatResponse,
    AiChatTurnDto,
    AiGenerateRequest,
    AiGenerateResponse,
    AuthenticatedHealthResponse,
    BacktestSummaryDto,
    BandarmologiProxyDto,
    BankRatiosDto,
    CandleDto,
    CekDto,
    CorporateActionDividendDto,
    CorporateActionSplitDto,
    CorporateActionsResponse,
    EntryFillOddsDto,
    FundamentalDto,
    HealthResponse,
    LevelsDto,
    MultiTimeframeDto,
    MultiYearFinancialDto,
    MultiYearFundamentalsResponse,
    MultiYearSummaryDto,
    PillarScoresDto,
    PowerScoreDto,
    ProOscillatorsDto,
    QuarterlyMetricDto,
    RegimeBreakdownDto,
    RegimeResponse,
    ScreenerItemDto,
    ScreenerResponse,
    StockDetailResponse,
    TrackerActionResponse,
    TrackerOverlaySummaryResponse,
    TrackerRecordRequest,
    TrackerRecordsResponse,
    TrackerReportResponse,
    TrackerSignalRecordDto,
)

# ---------------------------------------------------------------------------
# FastAPI App Factory & Dependencies
# ---------------------------------------------------------------------------

def _validate_ticker(ticker: str) -> str:
    cleaned = ticker.strip()
    if not _TICKER_RE.match(cleaned):
        raise HTTPException(
            status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
            detail=f"Ticker tidak valid: {ticker}",
        )
    return normalize_ticker(cleaned)


DEFAULT_TRUSTED_PROXY_IPS = (
    "127.0.0.1,::1,10.,"
    "172.16.,172.17.,172.18.,172.19.,172.20.,172.21.,172.22.,172.23.,"
    "172.24.,172.25.,172.26.,172.27.,172.28.,172.29.,172.30.,172.31.,"
    "192.168."
)


def _is_trusted_proxy(host: Optional[str]) -> bool:
    """Return True if peer host matches TRUSTED_PROXY_IPS env (or default private/loopback prefixes)."""
    if not host:
        return False
    raw = os.getenv("TRUSTED_PROXY_IPS")
    if raw is None:
        raw = DEFAULT_TRUSTED_PROXY_IPS
    cleaned = raw.strip()
    if not cleaned or cleaned.lower() == "none":
        return False
    for entry in cleaned.split(","):
        token = entry.strip()
        if not token:
            continue
        if token == "*":
            return True
        if token.endswith(".") or token.endswith(":"):
            if host.startswith(token):
                return True
        elif host == token:
            return True
    return False


_URL_QUERY_RE = re.compile(r"(https?://[^\s'\"\)\]]+?)\?[^\s'\"\)\]]+")
_SECRET_KV_RE = re.compile(
    r"(?i)(\b(?:api_token|api_key|apikey|access_token|refresh_token|token|secret|password|x-goog-api-key|x-api-key)\s*[:=]\s*)([^\s&;,\"'\)\]]+)"
)
_GOOGLE_KEY_RE = re.compile(r"\bAIza[0-9A-Za-z\-_]{10,}\b")


def _safe_int_env(
    name: str,
    default: int,
    *,
    minimum: Optional[int] = None,
    maximum: Optional[int] = None,
) -> int:
    """Safely parse an integer environment variable with optional min/max clamping."""
    raw = os.getenv(name)
    if raw is None or not raw.strip():
        val = default
    else:
        try:
            val = int(raw.strip())
        except ValueError:
            logger.warning("Invalid integer env %s=%r; using default %d", name, raw, default)
            val = default
    if minimum is not None:
        val = max(minimum, val)
    if maximum is not None:
        val = min(maximum, val)
    return val


_OVERLAY_EVENTS_RETENTION_DAYS = 180
_SHADOW_ENFORCEMENT_MIN_N = 30


def _env_bool_flag(name: str, default: bool = True) -> bool:
    raw = os.getenv(name)
    if raw is None or not raw.strip():
        return default
    norm = raw.strip().lower()
    if norm in {"false", "0", "no", "off"}:
        return False
    if norm in {"true", "1", "yes", "on"}:
        return True
    return default


def _get_overlay_flags() -> Dict[str, bool]:
    return {
        "overlayBandar": _env_bool_flag("ENABLE_OVERLAY_BANDAR", True),
        "overlayForensic": _env_bool_flag("ENABLE_OVERLAY_FORENSIC", True),
        "overlayLiquidity": _env_bool_flag("ENABLE_OVERLAY_LIQUIDITY", True),
        "overlayShadowMode": _env_bool_flag("ENABLE_OVERLAY_SHADOW_MODE", True),
        "overlaySectorRegime": _env_bool_flag("ENABLE_OVERLAY_SECTOR_REGIME", True),
        "overlayCalendar": _env_bool_flag("ENABLE_OVERLAY_CALENDAR", True),
        "overlayPortfolioRisk": _env_bool_flag("ENABLE_OVERLAY_PORTFOLIO_RISK", True),
    }


def _prune_overlay_events(tracker: object, retention_days: int = _OVERLAY_EVENTS_RETENTION_DAYS) -> int:
    """Auto-prune counterfactual overlay_events older than `retention_days` (default 180d)."""
    conn = getattr(tracker, "_conn", None)
    lock = getattr(tracker, "_lock", None)
    if conn is None or lock is None:
        return 0
    days = max(1, int(retention_days))
    with lock:
        cur = conn.execute(
            "DELETE FROM overlay_events WHERE created_at < datetime('now', ?)",
            (f"-{days} days",),
        )
        conn.commit()
        return int(cur.rowcount or 0)


def _sanitize_error_detail(exc: BaseException | str, max_len: int = 160) -> str:
    """Strip URL query strings, tokens/secrets, and stack traces from error strings."""
    raw = str(exc or "").strip()
    if not raw:
        return "upstream error"
    first_line = next((ln.strip() for ln in raw.splitlines() if ln.strip()), "")
    if first_line.lower().startswith("traceback (most recent call last)"):
        return "internal upstream error"
    text = redact_token(first_line)
    text = _URL_QUERY_RE.sub(r"\1", text)
    text = _SECRET_KV_RE.sub(r"\1[REDACTED]", text)
    text = _GOOGLE_KEY_RE.sub("[REDACTED]", text)
    text = re.sub(r"\s+", " ", text).strip()
    if len(text) > max_len:
        text = text[: max_len - 3].rstrip() + "..."
    return text or "upstream error"


def _extract_client_ip(request: Request) -> str:
    """Extract client IP, walking X-Forwarded-For from RIGHT to LEFT when peer is a trusted proxy.

    Returns the rightmost IP that is NOT in trusted proxies (falling back to leftmost only if all
    entries in X-Forwarded-For are trusted proxies), preventing leftmost header spoofing.
    """
    peer_host = (request.client.host if request.client else None) or "unknown"
    if _is_trusted_proxy(peer_host):
        xff = request.headers.get("x-forwarded-for") or request.headers.get("X-Forwarded-For")
        if xff:
            parts = [p.strip() for p in xff.split(",") if p.strip()]
            if parts:
                for ip in reversed(parts):
                    if not _is_trusted_proxy(ip):
                        return ip
                return parts[0]
    return peer_host


class _SlidingWindowRateLimiter:
    """Thread-safe sliding-window rate limiter keyed by client identifier with bounded buckets."""

    def __init__(
        self,
        window_seconds: float = 60.0,
        evict_interval_checks: int = 100,
        max_buckets: int = 10_000,
    ) -> None:
        self._window = float(window_seconds)
        self._evict_interval = max(1, int(evict_interval_checks))
        self._max_buckets = max(1, int(max_buckets))
        self._lock = threading.Lock()
        self._buckets: OrderedDict[str, deque[float]] = OrderedDict()
        self._checks = 0
        self._last_evict = time.monotonic()

    def _evict_stale_locked(self, cutoff: float, now: float) -> int:
        stale_keys: list[str] = []
        for k, bucket in self._buckets.items():
            while bucket and bucket[0] <= cutoff:
                bucket.popleft()
            if not bucket:
                stale_keys.append(k)
        for k in stale_keys:
            del self._buckets[k]
        self._last_evict = now
        return len(stale_keys)

    def evict_stale(self, now: Optional[float] = None) -> int:
        """Remove stale empty buckets whose timestamps have all expired."""
        ts = time.monotonic() if now is None else float(now)
        cutoff = ts - self._window
        with self._lock:
            return self._evict_stale_locked(cutoff, ts)

    def check(self, key: str, limit: int) -> bool:
        if limit <= 0:
            return True
        now = time.monotonic()
        cutoff = now - self._window
        with self._lock:
            self._checks += 1
            evicted = False
            if self._checks >= self._evict_interval or (now - self._last_evict) >= self._window:
                self._checks = 0
                self._evict_stale_locked(cutoff, now)
                evicted = True

            bucket = self._buckets.get(key)
            if bucket is None:
                if len(self._buckets) >= self._max_buckets:
                    if not evicted:
                        self._evict_stale_locked(cutoff, now)
                    while len(self._buckets) >= self._max_buckets:
                        self._buckets.popitem(last=False)
                bucket = deque()
                self._buckets[key] = bucket
            else:
                self._buckets.move_to_end(key)

            while bucket and bucket[0] <= cutoff:
                bucket.popleft()
            if len(bucket) >= limit:
                return False
            bucket.append(now)
            return True


class _LiveScanSchedulerState:
    """Deterministic scheduler state for daily paper-fill and live-scan loops."""

    def __init__(self, max_daily_retries: int = 3, base_backoff_sec: float = 600.0) -> None:
        self.max_daily_retries = max(1, int(max_daily_retries))
        self.base_backoff_sec = max(1.0, float(base_backoff_sec))
        self.last_done_day: Optional[str] = None
        self.last_fill_day: Optional[str] = None
        self.scan_fail_day: Optional[str] = None
        self.scan_fail_count: int = 0
        self.scan_next_retry_mono: float = 0.0

    def step(
        self,
        now_w,
        mono_now: float,
        *,
        run_paper_fills,
        get_status_fn,
        run_scan_fn,
    ) -> None:
        today_s = now_w.strftime("%Y-%m-%d")
        if self.scan_fail_day != today_s:
            self.scan_fail_day = today_s
            self.scan_fail_count = 0
            self.scan_next_retry_mono = 0.0

        after_open = now_w.weekday() < 5 and (now_w.hour > 9 or (now_w.hour == 9 and now_w.minute >= 10))
        if after_open and self.last_fill_day != today_s:
            try:
                fill_res = run_paper_fills()
                if not (isinstance(fill_res, dict) and fill_res.get("skipped")):
                    waiting = int(fill_res.get("waiting", 0)) if isinstance(fill_res, dict) else 0
                    before_1130 = now_w.hour < 11 or (now_w.hour == 11 and now_w.minute < 30)
                    if not (waiting > 0 and before_1130):
                        self.last_fill_day = today_s
            except Exception as exc:
                logger.error("Scheduled PAPER_FILL error: %s", _sanitize_error_detail(exc))

        after_close = now_w.weekday() < 5 and (now_w.hour > 17 or (now_w.hour == 17 and now_w.minute >= 30))
        if after_close and self.last_done_day != today_s:
            if self.scan_fail_count >= self.max_daily_retries:
                self.last_done_day = today_s
                return
            if mono_now < self.scan_next_retry_mono:
                return
            try:
                st = get_status_fn()
                if (st.get("lastRunAtWib") or "")[:10] != today_s or st.get("lastRunType") != "LIVE_SCAN":
                    scan_res = run_scan_fn()
                    if isinstance(scan_res, dict) and scan_res.get("status") == "OK":
                        self.last_done_day = today_s
                        self.scan_fail_count = 0
                        self.scan_next_retry_mono = 0.0
                    elif isinstance(scan_res, dict) and scan_res.get("skipped"):
                        pass
                    else:
                        self._record_scan_failure(today_s, mono_now, f"non-OK status: {scan_res}")
                else:
                    self.last_done_day = today_s
            except Exception as exc:
                self._record_scan_failure(today_s, mono_now, _sanitize_error_detail(exc))

    def _record_scan_failure(self, today_s: str, mono_now: float, reason: str) -> None:
        self.scan_fail_count += 1
        backoff = self.base_backoff_sec * (2 ** (self.scan_fail_count - 1))
        self.scan_next_retry_mono = mono_now + backoff
        logger.error(
            "Scheduled LIVE_SCAN error (attempt %d/%d for %s): %s",
            self.scan_fail_count,
            self.max_daily_retries,
            today_s,
            reason,
        )
        if self.scan_fail_count >= self.max_daily_retries:
            logger.error(
                "Scheduled LIVE_SCAN reached max daily retries (%d) for %s; pausing until next day",
                self.max_daily_retries,
                today_s,
            )
            self.last_done_day = today_s


def _run_with_nonblocking_lock(lock: threading.Lock, job_name: str, fn):
    """Run fn while holding lock non-blockingly; skip cleanly if already held."""
    if not lock.acquire(blocking=False):
        logger.info("Scheduled %s skipped: job lock already held", job_name)
        return {"status": "SKIPPED_LOCKED", "skipped": True}
    try:
        return fn()
    finally:
        lock.release()


def _safe_close_resource(obj: Any) -> None:
    if obj is None:
        return
    close_fn = getattr(obj, "close", None)
    if callable(close_fn):
        try:
            close_fn()
        except Exception as exc:
            logger.debug("Ignoring close() error on %s: %s", type(obj).__name__, exc)


def _acquire_scheduler_file_lock(lock_name: str) -> Any:
    """Acquire a non-blocking OS-level advisory lock so multi-worker servers run one scheduler."""
    if fcntl is None:
        return True
    lock_dir = os.getenv("SAHAMBOT_LOCK_DIR", tempfile.gettempdir())
    lock_path = os.path.join(lock_dir, f"sahambot_{lock_name}.lock")
    fh = None
    try:
        fh = open(lock_path, "a+", encoding="utf-8")
        fcntl.flock(fh.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
        return fh
    except OSError:
        if fh is not None:
            _safe_close_resource(fh)
        return None


def _release_scheduler_file_lock(handle: Any) -> None:
    if handle is None or handle is True:
        return
    try:
        if fcntl is not None:
            fcntl.flock(handle.fileno(), fcntl.LOCK_UN)
    except OSError:
        pass
    finally:
        _safe_close_resource(handle)


def create_app(
    service: Optional[IDXMarketDataService] = None,
    fcm_client: Optional[FcmPushClient] = None,
    gemini_client: Optional[GeminiRestClient] = None,
    stockbit_provider: Optional[StockbitProvider] = None,
    api_key: Optional[str] = None,
    firebase_verifier: Optional[FirebaseTokenVerifier] = None,
    webpush_client: Optional[WebPushClient] = None,
) -> FastAPI:
    if service is not None:
        market_service = service
    else:
        shared_cache = create_cache()
        market_service = IDXMarketDataService(
            cache=shared_cache,
            yahoo=create_resilient_yahoo_provider(shared_cache),
        )
    push_client = fcm_client or FcmPushClient()
    wp_client = webpush_client or WebPushClient()
    ai_client = gemini_client or GeminiRestClient()
    sb_provider = stockbit_provider or StockbitProvider()
    fb_verifier = firebase_verifier or FirebaseTokenVerifier()

    prewarm_enabled = os.getenv("PREWARM_ENABLED", "false").strip().lower() == "true"
    live_scan_enabled = os.getenv("LIVE_SCAN_ENABLED", "false").strip().lower() == "true"
    prewarm_lock = threading.Lock()
    admin_job_locks = create_admin_job_locks()
    tracker_evaluate_lock = threading.Lock()
    stop_event = threading.Event()
    bg_threads: List[threading.Thread] = []
    scheduler_lock_handles: List[Any] = []

    @asynccontextmanager
    async def lifespan(fastapi_app: FastAPI):
        stop_event.clear()
        if prewarm_enabled and service is None:
            prewarm_lock_handle = _acquire_scheduler_file_lock("prewarm")
            if prewarm_lock_handle is None:
                logger.info("Skipping sahambot-prewarm scheduler in worker %s (owned by another worker)", os.getpid())
            else:
                scheduler_lock_handles.append(prewarm_lock_handle)
                from datetime import datetime as _dt, timedelta as _td, timezone as _tz
                _WIB_TZ = _tz(_td(hours=7))

                def _prewarm_loop() -> None:
                    interval = _safe_int_env("PREWARM_INTERVAL_SECONDS", 600, minimum=120)
                    first_run = True
                    while not stop_event.is_set():
                        try:
                            now_wib = _dt.now(_WIB_TZ)
                            in_market_window = (
                                now_wib.weekday() < 5
                                and ((now_wib.hour == 8 and now_wib.minute >= 30) or (9 <= now_wib.hour <= 16))
                            )
                            if first_run or in_market_window:
                                t0 = time.monotonic()
                                market_service.get_regime()
                                scr_all = market_service.get_screener(
                                    syariah_only=False, signal="ALL", query="", bypass_cache=True
                                )
                                scr_sy = market_service.get_screener(
                                    syariah_only=True, signal="ALL", query="", bypass_cache=True
                                )
                                with prewarm_lock:
                                    fastapi_app.state.prewarm_state.update({
                                        "lastRunWib": now_wib_iso(),
                                        "lastCount": len(scr_all.get("items") or []),
                                        "lastSyariahCount": len(scr_sy.get("items") or []),
                                        "lastDurationSec": round(time.monotonic() - t0, 2),
                                        "lastError": None,
                                    })
                                first_run = False
                        except Exception as exc:
                            with prewarm_lock:
                                fastapi_app.state.prewarm_state["lastError"] = _sanitize_error_detail(exc)
                        if stop_event.wait(interval):
                            break

                t_prewarm = threading.Thread(target=_prewarm_loop, name="sahambot-prewarm", daemon=True)
                t_prewarm.start()
                bg_threads.append(t_prewarm)

        if live_scan_enabled and service is None:
            live_scan_lock_handle = _acquire_scheduler_file_lock("live_scan")
            if live_scan_lock_handle is None:
                logger.info("Skipping sahambot-live-scan scheduler in worker %s (owned by another worker)", os.getpid())
            else:
                scheduler_lock_handles.append(live_scan_lock_handle)
                from datetime import datetime as _dt_live, timedelta as _td_live, timezone as _tz_live
                _WIB_LIVE = _tz_live(_td_live(hours=7))

                def _live_scan_loop() -> None:
                    from alpha.daily_live_scan import get_live_scan_status, run_daily_live_scan
                    from alpha.paper_fill_job import process_pending_paper_fills

                    scheduler = _LiveScanSchedulerState(max_daily_retries=3, base_backoff_sec=600.0)

                    def _do_paper_fills():
                        return _run_with_nonblocking_lock(
                            admin_job_locks["paper-fills"],
                            "PAPER_FILL",
                            process_pending_paper_fills,
                        )

                    def _do_scan():
                        def _invoke_scan():
                            scan_lim = _safe_int_env("LIVE_SCAN_LIMIT", 120, minimum=1, maximum=_MAX_ADMIN_TICKERS)
                            tickers_live = [t for t, meta in IDX_UNIVERSE.items() if meta.get("isSyariah")][:scan_lim]
                            return run_daily_live_scan(
                                tickers_live,
                                market_service,
                                engine_version="v1",
                                refresh_first=True,
                                stockbit_provider=sb_provider,
                            )

                        return _run_with_nonblocking_lock(
                            admin_job_locks["live-scan"],
                            "LIVE_SCAN",
                            _invoke_scan,
                        )

                    while not stop_event.is_set():
                        scheduler.step(
                            _dt_live.now(_WIB_LIVE),
                            time.monotonic(),
                            run_paper_fills=_do_paper_fills,
                            get_status_fn=get_live_scan_status,
                            run_scan_fn=_do_scan,
                        )
                        if stop_event.wait(300):
                            break

                t_live = threading.Thread(target=_live_scan_loop, name="sahambot-live-scan", daemon=True)
                t_live.start()
                bg_threads.append(t_live)

        try:
            yield
        finally:
            stop_event.set()
            for t in bg_threads:
                t.join(timeout=2.0)
            bg_threads.clear()
            for handle in scheduler_lock_handles:
                _release_scheduler_file_lock(handle)
            scheduler_lock_handles.clear()

            # Cleanly close HTTP & SQLite resources owned by app services
            for sub_name in ("goapi", "sectors", "eodhd", "yahoo"):
                sub = getattr(market_service, sub_name, None)
                if sub is not None:
                    _safe_close_resource(sub)
                    _safe_close_resource(getattr(sub, "_client", None))
            _safe_close_resource(getattr(market_service, "cache", None))
            tracker = getattr(market_service, "tracker", None)
            if tracker is not None:
                _safe_close_resource(tracker)
                _safe_close_resource(getattr(tracker, "_conn", None))
            _safe_close_resource(market_service)
            _safe_close_resource(push_client)
            _safe_close_resource(getattr(push_client, "token_store", None))
            _safe_close_resource(ai_client)
            _safe_close_resource(sb_provider)
            try:
                from alpha.db import close_thread_conns
                close_thread_conns()
            except Exception as exc:
                logger.debug("Ignoring close_thread_conns() error: %s", exc)

    enable_openapi_docs = (
        os.getenv("ENABLE_OPENAPI_DOCS", "").strip().lower() in {"1", "true", "yes"}
    )
    fastapi_kwargs: Dict[str, Any] = {
        "title": "SahamBot IDX Backend Proxy",
        "version": SERVICE_VERSION,
        "description": "Production-ready FastAPI IDX Backend Proxy for SahamBot Android.",
        "docs_url": "/docs" if enable_openapi_docs else None,
        "redoc_url": "/redoc" if enable_openapi_docs else None,
        "openapi_url": "/openapi.json" if enable_openapi_docs else None,
    }
    if "lifespan" in inspect.signature(FastAPI.__init__).parameters:
        fastapi_kwargs["lifespan"] = lifespan
    app = FastAPI(**fastapi_kwargs)
    if "lifespan" not in fastapi_kwargs:
        app.router.lifespan_context = lifespan

    cors_origins = list(
        dict.fromkeys(
            [
                "https://localhost",
                "capacitor://localhost",
                *(
                    o.strip()
                    for o in os.getenv("CORS_ALLOW_ORIGINS", "").split(",")
                    if o.strip() and o.strip() != "*"
                ),
            ]
        )
    )
    app.add_middleware(
        CORSMiddleware,
        allow_origins=cors_origins,
        allow_credentials=False,
        allow_methods=["GET", "POST", "PUT", "DELETE", "HEAD", "OPTIONS"],
        allow_headers=[
            "Accept",
            "Authorization",
            "Content-Type",
            "X-API-Key",
            "X-Admin-Key",
            "X-Firebase-AppCheck",
            "X-Stockbit-Token",
            "X-Stockbit-Refresh-Token",
        ],
    )

    app.add_middleware(GZipMiddleware, minimum_size=500)

    @app.middleware("http")
    async def _ohlcv_fallback_header_middleware(request: Request, call_next):
        token, tracker = begin_request_fallback_tracking()
        try:
            response = await call_next(request)
        finally:
            end_request_fallback_tracking(token)
        if tracker.get("mode"):
            response.headers["X-OHLCV-Fallback"] = str(tracker["mode"])
            if tracker.get("source"):
                response.headers["X-OHLCV-Fallback-Source"] = str(tracker["source"])
            if tracker.get("ageSeconds") is not None:
                response.headers["X-OHLCV-Fallback-Age"] = str(tracker["ageSeconds"])
        path = request.url.path
        if path.startswith("/lite/assets/"):
            response.headers["Cache-Control"] = "public, max-age=31536000, immutable"
        elif path == "/lite/sw.js":
            response.headers["Cache-Control"] = "no-cache"
            response.headers["Service-Worker-Allowed"] = "/lite/"
        elif path == "/lite/manifest.webmanifest":
            response.headers["Content-Type"] = "application/manifest+json; charset=utf-8"
            response.headers["Cache-Control"] = "no-cache"
        elif path in ("/lite/", "/lite/index.html"):
            response.headers["Cache-Control"] = "no-cache"
        return response

    app.state.market_service = market_service
    app.state.fcm_client = push_client
    app.state.webpush_client = wp_client
    app.state.gemini_client = ai_client
    app.state.stockbit_provider = sb_provider
    app.state.firebase_verifier = fb_verifier
    app.state.stop_event = stop_event
    app.state.prewarm_lock = prewarm_lock
    app.state.prewarm_state = {
        "enabled": prewarm_enabled,
        "lastRunWib": None,
        "lastCount": 0,
        "lastDurationSec": None,
        "lastError": None,
    }

    def get_service() -> IDXMarketDataService:
        return app.state.market_service

    def get_fcm() -> FcmPushClient:
        return app.state.fcm_client

    def get_webpush() -> WebPushClient:
        return app.state.webpush_client

    def get_gemini() -> GeminiRestClient:
        return app.state.gemini_client

    def get_stockbit() -> StockbitProvider:
        return app.state.stockbit_provider

    explicit_unauth_allowed = api_key == ""
    api_rate_limiter = _SlidingWindowRateLimiter(window_seconds=60.0)
    ai_rate_limiter = _SlidingWindowRateLimiter(window_seconds=60.0)
    stockbit_rate_limiter = _SlidingWindowRateLimiter(window_seconds=60.0)
    screener_rate_limiter = _SlidingWindowRateLimiter(window_seconds=60.0)
    overlay_rate_limiter = _SlidingWindowRateLimiter(window_seconds=60.0)
    app.state.api_rate_limiter = api_rate_limiter
    app.state.ai_rate_limiter = ai_rate_limiter
    app.state.stockbit_rate_limiter = stockbit_rate_limiter
    app.state.screener_rate_limiter = screener_rate_limiter
    app.state.overlay_rate_limiter = overlay_rate_limiter

    app.state.admin_job_locks = admin_job_locks
    app.state.tracker_evaluate_lock = tracker_evaluate_lock

    def _verify_static_api_key_only(x_api_key: Optional[str]) -> None:
        expected = (
            api_key.strip()
            if (api_key is not None and api_key.strip())
            else os.getenv("SAHAMBOT_API_KEY", "").strip()
        )
        if not expected:
            allow_unauth = os.getenv("ALLOW_UNAUTHENTICATED", "").strip().lower() == "true"
            if explicit_unauth_allowed or allow_unauth:
                return
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail="Server belum dikonfigurasi: SAHAMBOT_API_KEY kosong dan ALLOW_UNAUTHENTICATED tidak aktif",
            )
        if not x_api_key or not hmac.compare_digest(x_api_key.strip(), expected):
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Invalid or missing X-API-Key",
            )

    def verify_api_key(
        x_api_key: Optional[str] = Header(default=None, alias="X-API-Key"),
        authorization: Optional[str] = Header(default=None, alias="Authorization"),
        x_firebase_appcheck: Optional[str] = Header(default=None, alias="X-Firebase-AppCheck"),
    ) -> None:
        if is_firebase_app_check_required():
            if not x_firebase_appcheck or not x_firebase_appcheck.strip():
                raise HTTPException(
                    status_code=status.HTTP_401_UNAUTHORIZED,
                    detail="Missing X-Firebase-AppCheck token",
                )
            try:
                fb_verifier.verify_app_check_token(x_firebase_appcheck)
            except FirebaseAuthError as exc:
                raise HTTPException(
                    status_code=status.HTTP_401_UNAUTHORIZED,
                    detail=f"Invalid X-Firebase-AppCheck token: {exc}",
                )

        fb_mode = get_firebase_auth_mode()
        bearer = extract_bearer_token(authorization)
        if fb_mode == "required":
            if not bearer:
                raise HTTPException(
                    status_code=status.HTTP_401_UNAUTHORIZED,
                    detail="Missing Firebase Authorization Bearer token",
                )
            try:
                fb_verifier.verify_id_token(bearer)
            except FirebaseAuthError as exc:
                raise HTTPException(
                    status_code=status.HTTP_401_UNAUTHORIZED,
                    detail=f"Invalid Firebase ID token: {exc}",
                )
            return

        if fb_mode == "either" and bearer:
            try:
                fb_verifier.verify_id_token(bearer)
                return
            except FirebaseAuthError:
                pass

        _verify_static_api_key_only(x_api_key)

    def verify_admin_key(
        x_admin_key: Optional[str] = Header(default=None, alias="X-Admin-Key"),
        x_api_key: Optional[str] = Header(default=None, alias="X-API-Key"),
    ) -> None:
        """Require SAHAMBOT_ADMIN_API_KEY; never allow public unauthenticated access to admin routes."""
        admin_expected = os.getenv("SAHAMBOT_ADMIN_API_KEY", "").strip()
        if admin_expected:
            provided = (x_admin_key or x_api_key or "").strip()
            if not provided:
                raise HTTPException(
                    status_code=status.HTTP_401_UNAUTHORIZED,
                    detail="Missing admin API key",
                )
            if not hmac.compare_digest(provided, admin_expected):
                raise HTTPException(
                    status_code=status.HTTP_403_FORBIDDEN,
                    detail="Forbidden: valid admin API key required",
                )
            return
        if explicit_unauth_allowed:
            _verify_static_api_key_only(x_api_key)
            return
        regular_expected = (
            api_key.strip()
            if (api_key is not None and api_key.strip())
            else os.getenv("SAHAMBOT_API_KEY", "").strip()
        )
        if not regular_expected:
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail="Admin endpoint dinonaktifkan: SAHAMBOT_ADMIN_API_KEY wajib diisi di environment server",
            )
        logger.warning("SAHAMBOT_ADMIN_API_KEY belum diisi; fallback sementara ke SAHAMBOT_API_KEY untuk route admin")
        _verify_static_api_key_only(x_api_key)

    def enforce_api_rate_limit(request: Request) -> None:
        limit = _safe_int_env("API_RATE_LIMIT_PER_MIN", 120)
        client_ip = _extract_client_ip(request)
        if not api_rate_limiter.check(client_ip, limit):
            raise HTTPException(
                status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                detail=f"Terlalu banyak permintaan API (maksimal {limit} permintaan/menit). Coba lagi sebentar.",
            )

    def enforce_ai_rate_limit(request: Request) -> None:
        limit = _safe_int_env("AI_RATE_LIMIT_PER_MIN", 20)
        client_ip = _extract_client_ip(request)
        if not ai_rate_limiter.check(client_ip, limit):
            raise HTTPException(
                status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                detail=f"Terlalu banyak permintaan AI (maksimal {limit} permintaan/menit). Coba lagi sebentar.",
            )

    def enforce_stockbit_rate_limit(request: Request) -> None:
        limit = _safe_int_env("STOCKBIT_RATE_LIMIT_PER_MIN", 30)
        client_ip = _extract_client_ip(request)
        if not stockbit_rate_limiter.check(client_ip, limit):
            raise HTTPException(
                status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                detail=f"Terlalu banyak permintaan Stockbit (maksimal {limit} permintaan/menit). Coba lagi sebentar.",
            )

    def enforce_screener_rate_limit(request: Request) -> None:
        limit = _safe_int_env("SCREENER_RATE_LIMIT_PER_MIN", 20)
        client_ip = _extract_client_ip(request)
        if not screener_rate_limiter.check(client_ip, limit):
            raise HTTPException(
                status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                detail=f"Terlalu banyak permintaan Screener (maksimal {limit} permintaan/menit). Coba lagi sebentar.",
            )

    def enforce_overlay_rate_limit(request: Request) -> None:
        limit = _safe_int_env("OVERLAY_RATE_LIMIT_PER_MIN", 60)
        client_ip = _extract_client_ip(request)
        if not overlay_rate_limiter.check(client_ip, limit):
            raise HTTPException(
                status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                detail=f"Terlalu banyak permintaan Overlay (maksimal {limit} permintaan/menit). Coba lagi sebentar.",
            )

    @app.api_route("/", methods=["GET", "HEAD"], tags=["Health"])
    def root_index() -> dict:
        """Friendly root endpoint for Render, UptimeRobot, and browser GET/HEAD checks."""
        payload: Dict[str, Any] = {
            "status": "ok",
            "service": SERVICE_NAME,
            "version": SERVICE_VERSION,
            "health": "/health",
            "universeCount": len(IDX_UNIVERSE),
            "syariahCount": syariah_universe_count(),
        }
        if enable_openapi_docs:
            payload["docs"] = "/docs"
        return payload

    @app.api_route("/health", methods=["GET", "HEAD"], response_model=HealthResponse, tags=["Health"])
    def root_health() -> HealthResponse:
        """Unauthenticated liveness probe for Docker, Cloud Run, and Railway."""
        return HealthResponse(
            status="ok",
            service=SERVICE_NAME,
            version=SERVICE_VERSION,
            syariahCount=syariah_universe_count(),
            serverTimeWib=now_wib_iso(),
        )

    @app.api_route(
        "/api/health",
        methods=["GET", "HEAD"],
        response_model=AuthenticatedHealthResponse,
        dependencies=[Depends(verify_api_key)],
        tags=["Health"],
    )
    def api_health(
        fcm: FcmPushClient = Depends(get_fcm),
        gemini: GeminiRestClient = Depends(get_gemini),
    ) -> AuthenticatedHealthResponse:
        """Authenticated health check matching SahamBotApi.getHealth() plus internal telemetry."""
        with prewarm_lock:
            prewarm_snapshot = dict(getattr(app.state, "prewarm_state", {}))
        if prewarm_snapshot.get("lastError"):
            prewarm_snapshot["lastError"] = _sanitize_error_detail(str(prewarm_snapshot["lastError"]))
        return AuthenticatedHealthResponse(
            status="ok",
            service=SERVICE_NAME,
            version=SERVICE_VERSION,
            syariahCount=syariah_universe_count(),
            serverTimeWib=now_wib_iso(),
            registeredDevices=fcm.token_store.count(),
            prewarm=prewarm_snapshot,
            fcmConfigured=fcm.is_configured(),
            geminiConfigured=gemini.is_configured(),
            geminiModel=gemini.model,
            overlayFlags=_get_overlay_flags(),
            ohlcvBackup=(
                market_service.yahoo.backup_stats()
                if hasattr(market_service.yahoo, "backup_stats")
                else {}
            ),
        )

    @app.get(
        "/api/regime",
        response_model=RegimeResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Market"],
    )
    def get_regime(svc: IDXMarketDataService = Depends(get_service)) -> RegimeResponse:
        try:
            return RegimeResponse(**svc.get_regime())
        except Exception as exc:
            logger.exception("Failed to compute market regime")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal mengambil data regime IHSG: {_sanitize_error_detail(exc)}",
            )

    @app.get(
        "/api/screener",
        response_model=ScreenerResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_screener_rate_limit)],
        tags=["Market"],
    )
    def get_screener(
        syariah_only: bool = Query(default=True),
        signal: str = Query(default="ALL", max_length=32),
        q: str = Query(default="", max_length=64),
        svc: IDXMarketDataService = Depends(get_service),
    ) -> ScreenerResponse:
        try:
            return ScreenerResponse(**svc.get_screener(syariah_only=syariah_only, signal=signal, query=q))
        except Exception as exc:
            logger.exception("Screener failed")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal memproses screener: {_sanitize_error_detail(exc)}",
            )

    @app.get(
        "/api/briefing",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Market"],
    )
    def get_daily_briefing(
        syariah_only: bool = Query(default=True),
        top_n: int = Query(default=5, ge=1, le=15),
        svc: IDXMarketDataService = Depends(get_service),
    ) -> dict:
        try:
            return svc.get_daily_briefing(syariah_only=syariah_only, top_n=top_n)
        except Exception as exc:
            logger.exception("Daily briefing failed")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menyusun briefing harian: {_sanitize_error_detail(exc)}",
            )

    @app.get(
        "/api/stocks/{ticker}/detail",
        response_model=StockDetailResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Stocks"],
    )
    def get_stock_detail(
        ticker: str,
        period: str = Query(default="1y"),
        interval: str = Query(default="1d"),
        svc: IDXMarketDataService = Depends(get_service),
    ) -> StockDetailResponse:
        norm = _validate_ticker(ticker)
        if period not in _VALID_PERIODS:
            raise HTTPException(status_code=422, detail=f"period tidak didukung: {period}")
        if interval not in _VALID_INTERVALS:
            raise HTTPException(status_code=422, detail=f"interval tidak didukung: {interval}")
        try:
            return StockDetailResponse(**svc.get_stock_detail(norm, period=period, interval=interval))
        except Exception as exc:
            logger.exception("Failed stock detail for %s", norm)
            raise HTTPException(
                status_code=502,
                detail=f"Gagal mengambil detail saham {norm}: {_sanitize_error_detail(exc)}",
            )


    app.include_router(
        create_tracker_router(
            get_service=get_service,
            verify_api_key=verify_api_key,
            enforce_api_rate_limit=enforce_api_rate_limit,
            enforce_overlay_rate_limit=enforce_overlay_rate_limit,
            validate_ticker=_validate_ticker,
            tracker_evaluate_lock=tracker_evaluate_lock,
            prune_overlay_events=_prune_overlay_events,
            sanitize_error_detail=_sanitize_error_detail,
            overlay_events_retention_days=_OVERLAY_EVENTS_RETENTION_DAYS,
        )
    )
    @app.get(
        "/api/v1/corporate-actions/{ticker}",
        response_model=CorporateActionsResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["IDX v1"],
    )
    def get_corporate_actions(
        ticker: str,
        svc: IDXMarketDataService = Depends(get_service),
    ) -> CorporateActionsResponse:
        norm = _validate_ticker(ticker)
        try:
            return CorporateActionsResponse(**svc.get_corporate_actions(norm))
        except Exception as exc:
            logger.exception("Failed corporate actions for %s", norm)
            raise HTTPException(
                status_code=502,
                detail=f"Gagal mengambil aksi korporasi {norm}: {_sanitize_error_detail(exc)}",
            )

    @app.get(
        "/api/v1/fundamentals/multi-year/{ticker}",
        response_model=MultiYearFundamentalsResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["IDX v1"],
    )
    def get_multi_year_fundamentals(
        ticker: str,
        svc: IDXMarketDataService = Depends(get_service),
    ) -> MultiYearFundamentalsResponse:
        norm = _validate_ticker(ticker)
        try:
            return MultiYearFundamentalsResponse(**svc.get_multi_year_fundamentals(norm))
        except Exception as exc:
            logger.exception("Failed multi-year fundamentals for %s", norm)
            raise HTTPException(
                status_code=502,
                detail=f"Gagal mengambil fundamental multi-tahun {norm}: {_sanitize_error_detail(exc)}",
            )

    app.include_router(
        create_fcm_router(
            get_service=get_service,
            get_fcm=get_fcm,
            get_webpush=get_webpush,
            verify_api_key=verify_api_key,
            verify_admin_key=verify_admin_key,
            enforce_api_rate_limit=enforce_api_rate_limit,
            sanitize_error_detail=_sanitize_error_detail,
        )
    )


    app.include_router(
        create_ai_router(
            get_gemini=get_gemini,
            verify_api_key=verify_api_key,
            enforce_ai_rate_limit=enforce_ai_rate_limit,
            sanitize_error_detail=_sanitize_error_detail,
        )
    )

    app.include_router(
        create_cron_alpha_router(
            admin_job_locks=admin_job_locks,
            get_service=get_service,
            get_stockbit=get_stockbit,
            verify_admin_key=verify_admin_key,
            enforce_api_rate_limit=enforce_api_rate_limit,
            safe_int_env=_safe_int_env,
            sanitize_error_detail=_sanitize_error_detail,
            get_gemini=get_gemini,
        )
    )
    app.include_router(
        create_stockbit_router(
            get_stockbit=get_stockbit,
            verify_api_key=verify_api_key,
            enforce_stockbit_rate_limit=enforce_stockbit_rate_limit,
            validate_ticker=_validate_ticker,
            enforce_broker_trend_rate_limit=enforce_overlay_rate_limit,
        )
    )

    app.include_router(
        create_forensic_router(
            get_service=get_service,
            verify_api_key=verify_api_key,
            enforce_overlay_rate_limit=enforce_overlay_rate_limit,
        )
    )

    app.include_router(
        create_ml_shadow_router(
            verify_api_key=verify_api_key,
            enforce_api_rate_limit=enforce_api_rate_limit,
            validate_ticker=_validate_ticker,
            sanitize_error_detail=_sanitize_error_detail,
            get_gemini=get_gemini,
            enforce_ai_rate_limit=enforce_ai_rate_limit,
        )
    )

    app.include_router(
        create_shadow_v2_router(
            verify_api_key=verify_api_key,
            enforce_api_rate_limit=enforce_api_rate_limit,
            validate_ticker=_validate_ticker,
            sanitize_error_detail=_sanitize_error_detail,
        )
    )

    app.include_router(
        create_admin_router(
            admin_job_locks=admin_job_locks,
            get_service=get_service,
            get_stockbit=get_stockbit,
            verify_admin_key=verify_admin_key,
            enforce_api_rate_limit=enforce_api_rate_limit,
            safe_int_env=_safe_int_env,
            sanitize_error_detail=_sanitize_error_detail,
        )
    )

    @app.get(
        "/report/warehouse-status",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def report_alpha_warehouse_status() -> dict:
        from alpha.warehouse import get_warehouse_status

        return get_warehouse_status()

    @app.get(
        "/report/live-progress",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def report_alpha_live_progress(engine_version: str = Query(default="v1")) -> dict:
        from alpha.reports import get_live_progress_report

        return get_live_progress_report(engine_version=engine_version)

    @app.get(
        "/report/score-validity",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def report_alpha_score_validity(engine_version: Optional[str] = Query(default=None)) -> dict:
        from alpha.reports import get_score_validity_report

        return get_score_validity_report(engine_version=engine_version)

    @app.get(
        "/report/veto-postmortem",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def report_alpha_veto_postmortem(engine_version: Optional[str] = Query(default=None)) -> dict:
        from alpha.reports import get_veto_postmortem_report

        return get_veto_postmortem_report(engine_version=engine_version)

    @app.get(
        "/report/calibrate-weights",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def report_alpha_calibrate_weights(engine_version: Optional[str] = Query(default=None)) -> dict:
        from alpha.reports import get_weight_calibration_report

        return get_weight_calibration_report(log_proposal=False, engine_version=engine_version)

    static_lite_dir = Path(__file__).resolve().parent / "static_lite"
    if static_lite_dir.is_dir():
        @app.get("/lite", include_in_schema=False)
        def redirect_lite_root() -> RedirectResponse:
            return RedirectResponse(url="/lite/", status_code=307)

        app.mount(
            "/lite",
            StaticFiles(directory=str(static_lite_dir), html=True),
            name="sahambot_lite_pwa",
        )

    return app


app = create_app()

if __name__ == "__main__":
    import uvicorn

    port = int(os.getenv("PORT", "8000"))
    uvicorn.run("main:app", host="0.0.0.0", port=port, reload=False)
