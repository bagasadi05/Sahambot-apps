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
import threading
import time
import uuid
from typing import Any, Dict, List, Optional

from fastapi import BackgroundTasks, Body, Depends, FastAPI, Header, HTTPException, Query, Request, Response, status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse, StreamingResponse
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
    create_forensic_router,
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

class HealthResponse(BaseModel):
    status: Optional[str] = None
    service: Optional[str] = None
    version: Optional[str] = None
    syariahCount: Optional[int] = None
    serverTimeWib: Optional[str] = None


class AuthenticatedHealthResponse(HealthResponse):
    registeredDevices: int = 0
    prewarm: Dict[str, Any] = Field(default_factory=dict)
    fcmConfigured: bool = False
    geminiConfigured: bool = False
    geminiModel: Optional[str] = None
    overlayFlags: Dict[str, bool] = Field(default_factory=dict)
    ohlcvBackup: Dict[str, Any] = Field(default_factory=dict)


class RegimeResponse(BaseModel):
    status: Optional[str] = None
    label: Optional[str] = None
    exposureScale: Optional[float] = None
    close: Optional[float] = None
    sma50: Optional[float] = None
    sma200: Optional[float] = None
    gapPct: Optional[float] = None
    vol20Pct: Optional[float] = None
    asOf: Optional[str] = None
    reason: Optional[str] = None


class ScreenerItemDto(BaseModel):
    ticker: str
    name: Optional[str] = None
    sector: Optional[str] = None
    board: Optional[str] = None
    isSyariah: bool = False
    price: Optional[float] = None
    changePercent: Optional[float] = None
    asOf: Optional[str] = None
    isIntradayBar: bool = False
    verdict: Optional[str] = None
    powerScore: Optional[int] = None
    rawPower: Optional[int] = None
    vetoCapped: bool = False
    vetoReasons: List[str] = Field(default_factory=list)
    entryPrice: Optional[float] = None
    stopLoss: Optional[float] = None
    takeProfit1: Optional[float] = None
    rsIhsg20d: Optional[float] = None
    netRiskReward: Optional[float] = None
    candlePattern: Optional[str] = None


class ScreenerResponse(BaseModel):
    updatedAt: Optional[str] = None
    regime: Optional[str] = None
    items: List[ScreenerItemDto] = Field(default_factory=list)


class PowerScoreDto(BaseModel):
    pct: Optional[int] = None
    rawPower: Optional[int] = None
    rating: Optional[str] = None
    vetoCapped: bool = False
    vetoReasons: List[str] = Field(default_factory=list)


class PillarScoresDto(BaseModel):
    trendMtf: int
    momentum: int
    bandarmologi: int
    fundamental: Optional[int] = None
    riskReward: int
    profileName: str = "SWING"
    dominantSignal: Optional[str] = None


class CekDto(BaseModel):
    verdict: Optional[str] = None
    points: Optional[int] = None
    bullPoints: List[str] = Field(default_factory=list)
    bearPoints: List[str] = Field(default_factory=list)
    warnings: List[str] = Field(default_factory=list)


class EntryFillOddsDto(BaseModel):
    targetEntry: Optional[float] = None
    distAtr: Optional[float] = None
    probability: Optional[str] = None
    expiryDays: Optional[int] = None


class LevelsDto(BaseModel):
    swingSupport: Optional[float] = None
    swingResistance: Optional[float] = None
    poc60d: Optional[float] = None
    entryPullbackMa20: Optional[float] = None
    sl1xAtr: Optional[float] = None
    tp1: Optional[float] = None
    tp2: Optional[float] = None
    bepAfterTp1: Optional[float] = None
    trailingStopChandelier: Optional[float] = None
    netRiskRewardRatio: Optional[float] = None
    arbLimitPct: Optional[float] = None
    arbGapRisk: bool = False
    entryFillOdds: Optional[EntryFillOddsDto] = None


class BankRatiosDto(BaseModel):
    nimPct: Optional[float] = None
    npfGrossPct: Optional[float] = None
    carPct: Optional[float] = None
    casaPct: Optional[float] = None


class QuarterlyMetricDto(BaseModel):
    period: Optional[str] = None
    revenueGrowthPct: Optional[float] = None
    netIncomeGrowthPct: Optional[float] = None
    npmPct: Optional[float] = None


class FundamentalDto(BaseModel):
    currency: Optional[str] = None
    per: Optional[float] = None
    forwardPer: Optional[float] = None
    pbv: Optional[float] = None
    roePct: Optional[float] = None
    derRatio: Optional[float] = None
    dividendYieldPct: Optional[float] = None
    npmPct: Optional[float] = None
    fcfYieldPct: Optional[float] = None
    marketCapIdr: Optional[float] = None
    scorePct: Optional[int] = None
    forensicPenalty: Optional[int] = None
    filingNote: Optional[str] = None
    highlights: List[str] = Field(default_factory=list)
    bankRatios: Optional[BankRatiosDto] = None
    quarterly: List[QuarterlyMetricDto] = Field(default_factory=list)


class MultiTimeframeDto(BaseModel):
    weeklyTrend: Optional[str] = None
    weeklyRsi14: Optional[float] = None
    weeklyMacdHist: Optional[float] = None
    dailyTrend: Optional[str] = None
    alignment: Optional[str] = None
    alignmentLabel: Optional[str] = None
    divergence: Optional[str] = None
    divergenceNote: Optional[str] = None


class ProOscillatorsDto(BaseModel):
    adx14: Optional[float] = None
    plusDi14: Optional[float] = None
    minusDi14: Optional[float] = None
    trendStrength: Optional[str] = None
    stochK: Optional[float] = None
    stochD: Optional[float] = None
    stochZone: Optional[str] = None
    bbUpper: Optional[float] = None
    bbMiddle: Optional[float] = None
    bbLower: Optional[float] = None
    bbWidthPct: Optional[float] = None
    bbPositionPct: Optional[float] = None
    obvTrend: Optional[str] = None
    isBollingerSqueeze: bool = False
    candlePattern: Optional[str] = None
    candlePatternBias: Optional[str] = None


class BandarmologiProxyDto(BaseModel):
    phase: Optional[str] = None
    vwap20: Optional[float] = None
    vwap60: Optional[float] = None
    priceVsVwapPct: Optional[float] = None
    cmf20: Optional[float] = None
    volumeSpikeRatio: Optional[float] = None
    upDownVolRatio: Optional[float] = None
    obvTrend: Optional[str] = None
    summaryNote: Optional[str] = None


class BacktestSummaryDto(BaseModel):
    totalTrades: int = 0
    wins: int = 0
    losses: int = 0
    winRatePct: Optional[float] = None
    profitFactor: Optional[float] = None
    avgReturnNetPct: Optional[float] = None
    cumulativeReturnPct: Optional[float] = None
    maxDrawdownPct: Optional[float] = None
    expectancyPct: Optional[float] = None
    sampleDays: int = 0
    strategyNote: Optional[str] = None


class CandleDto(BaseModel):
    timestamp: str
    open: Optional[float] = None
    high: Optional[float] = None
    low: Optional[float] = None
    close: Optional[float] = None
    volume: Optional[int] = None
    sma20: Optional[float] = None
    sma50: Optional[float] = None
    sma200: Optional[float] = None
    rsi14: Optional[float] = None
    macd: Optional[float] = None
    macdSignal: Optional[float] = None
    macdHist: Optional[float] = None
    bbUpper: Optional[float] = None
    bbMiddle: Optional[float] = None
    bbLower: Optional[float] = None
    vwap20: Optional[float] = None
    stochK: Optional[float] = None
    stochD: Optional[float] = None
    adx14: Optional[float] = None
    plusDi14: Optional[float] = None
    minusDi14: Optional[float] = None
    obv: Optional[float] = None


class StockDetailResponse(BaseModel):
    ticker: str
    name: Optional[str] = None
    sector: Optional[str] = None
    board: Optional[str] = None
    isSyariah: bool = False
    asOf: Optional[str] = None
    isIntradayBar: bool = False
    price: Optional[float] = None
    changePercent: Optional[float] = None
    powerScore: Optional[PowerScoreDto] = None
    pillarScores: Optional[PillarScoresDto] = None
    fiftyTwoWeekHigh: Optional[float] = None
    fiftyTwoWeekLow: Optional[float] = None
    distFrom52wHighPct: Optional[float] = None
    cek: Optional[CekDto] = None
    levels: Optional[LevelsDto] = None
    fundamental: Optional[FundamentalDto] = None
    multiTimeframe: Optional[MultiTimeframeDto] = None
    oscillators: Optional[ProOscillatorsDto] = None
    bandarmologi: Optional[BandarmologiProxyDto] = None
    backtest: Optional[BacktestSummaryDto] = None
    candles: List[CandleDto] = Field(default_factory=list)


class RegimeBreakdownDto(BaseModel):
    total: int = 0
    filled: int = 0
    tp1: int = 0
    sl: int = 0


class TrackerSignalRecordDto(BaseModel):
    id: int
    ticker: str
    verdict: Optional[str] = None
    powerScore: Optional[int] = None
    currentPrice: Optional[float] = None
    entryPrice: Optional[float] = None
    stopLoss: Optional[float] = None
    takeProfit1: Optional[float] = None
    regime: Optional[str] = None
    status: str = "PENDING"
    signalTime: Optional[str] = None
    priceTime: Optional[str] = None
    rawPower: Optional[int] = None
    vetoReasons: Optional[List[str]] = None
    appRegime: Optional[str] = None
    schemaVersion: Optional[str] = None


class TrackerRecordsResponse(BaseModel):
    records: List[TrackerSignalRecordDto] = Field(default_factory=list)


class TrackerOverlaySummaryResponse(BaseModel):
    schemaVersion: str = "1.0"
    totalEvents: int = 0
    uniqueTickerDayEvents: int = 0
    shadowEnforcementMinN: int = 30
    isReadyForEnforcement: bool = False
    retentionDays: int = 180


class TrackerReportResponse(BaseModel):
    totalRecords: int = 0
    pending: int = 0
    open: int = 0
    expiredUnfilled: int = 0
    filledCount: int = 0
    closedCount: int = 0
    fillRatePct: Optional[float] = None
    tp1HitCount: int = 0
    slHitCount: int = 0
    winRatePct: Optional[float] = None
    slRatePct: Optional[float] = None
    avgClosedReturnPct: Optional[float] = None
    byRegime: Dict[str, RegimeBreakdownDto] = Field(default_factory=dict)


_MAX_VETO_REASONS = 32
_MAX_VETO_REASON_LEN = 160


class TrackerRecordRequest(BaseModel):
    ticker: str
    verdict: Optional[str] = Field(default=None, max_length=64)
    powerScore: Optional[int] = None
    currentPrice: Optional[float] = None
    entryPrice: Optional[float] = None
    stopLoss: Optional[float] = None
    takeProfit1: Optional[float] = None
    regime: Optional[str] = Field(default=None, max_length=64)
    signalTime: Optional[str] = Field(default=None, max_length=64)
    priceTime: Optional[str] = Field(default=None, max_length=64)
    rawPower: Optional[int] = None
    vetoReasons: Optional[List[str]] = None
    appRegime: Optional[str] = Field(default=None, max_length=64)
    schemaVersion: Optional[str] = Field(default="1.1", max_length=16)
    overlaySnapshot: Optional[str] = Field(default=None, max_length=2048)

    @pydantic.validator("vetoReasons")
    def _validate_veto_reasons(cls, v: Optional[List[str]]) -> Optional[List[str]]:
        if v is None:
            return None
        if len(v) > _MAX_VETO_REASONS:
            raise ValueError(f"vetoReasons maksimal {_MAX_VETO_REASONS} item")
        for item in v:
            if len(item) > _MAX_VETO_REASON_LEN:
                raise ValueError(f"Setiap item vetoReasons maksimal {_MAX_VETO_REASON_LEN} karakter")
        return v


class TrackerActionResponse(BaseModel):
    status: Optional[str] = None
    message: Optional[str] = None
    updatedCount: Optional[int] = None


# Extended v1 Schemas (Corporate Actions & Multi-Year Fundamentals)

class CorporateActionDividendDto(BaseModel):
    type: str = "DIVIDEND"
    exDate: str
    amountIdr: Optional[float] = None
    currency: str = "IDR"
    description: Optional[str] = None


class CorporateActionSplitDto(BaseModel):
    type: str = "STOCK_SPLIT"
    exDate: str
    ratio: str
    description: Optional[str] = None


class CorporateActionsResponse(BaseModel):
    ticker: str
    provider: str
    asOf: str
    dividends: List[CorporateActionDividendDto] = Field(default_factory=list)
    splits: List[CorporateActionSplitDto] = Field(default_factory=list)
    rightsIssues: List[dict] = Field(default_factory=list)


class MultiYearSummaryDto(BaseModel):
    per: Optional[float] = None
    forwardPer: Optional[float] = None
    pbv: Optional[float] = None
    roePct: Optional[float] = None
    derRatio: Optional[float] = None
    dividendYieldPct: Optional[float] = None
    npmPct: Optional[float] = None
    fcfYieldPct: Optional[float] = None
    marketCapIdr: Optional[float] = None


class MultiYearFinancialDto(BaseModel):
    year: int
    revenueIdr: Optional[float] = None
    netIncomeIdr: Optional[float] = None
    epsIdr: Optional[float] = None
    roePct: Optional[float] = None
    per: Optional[float] = None
    pbv: Optional[float] = None
    derRatio: Optional[float] = None
    npmPct: Optional[float] = None
    dividendYieldPct: Optional[float] = None
    fcfIdr: Optional[float] = None


class MultiYearFundamentalsResponse(BaseModel):
    ticker: str
    name: Optional[str] = None
    sector: Optional[str] = None
    currency: str = "IDR"
    provider: str
    asOf: str
    summary: MultiYearSummaryDto
    years: List[MultiYearFinancialDto] = Field(default_factory=list)


# Gemini AI Proxy Schemas (1:1 camelCase match with SahamBotDtos.kt)

class AiGenerateRequest(BaseModel):
    systemPrompt: str = Field(..., max_length=20000)
    userPrompt: str = Field(..., max_length=40000)
    expectJson: bool = True
    temperature: float = Field(default=0.25, ge=0.0, le=2.0)


class AiGenerateResponse(BaseModel):
    status: str = "ok"
    text: str
    model: str
    geminiConfigured: bool = True


class AiChatTurnDto(BaseModel):
    role: str = Field(..., max_length=32)
    text: str = Field(..., max_length=20000)


class AiChatRequest(BaseModel):
    systemPrompt: str = Field(..., max_length=20000)
    history: List[AiChatTurnDto] = Field(default_factory=list, **_HISTORY_LIST_KW)
    message: str = Field(..., max_length=20000)
    temperature: float = Field(default=0.35, ge=0.0, le=2.0)


class AiChatResponse(BaseModel):
    status: str = "ok"
    reply: str
    model: str
    geminiConfigured: bool = True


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


def create_app(
    service: Optional[IDXMarketDataService] = None,
    fcm_client: Optional[FcmPushClient] = None,
    gemini_client: Optional[GeminiRestClient] = None,
    stockbit_provider: Optional[StockbitProvider] = None,
    api_key: Optional[str] = None,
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
    ai_client = gemini_client or GeminiRestClient()
    sb_provider = stockbit_provider or StockbitProvider()

    prewarm_enabled = os.getenv("PREWARM_ENABLED", "false").strip().lower() == "true"
    live_scan_enabled = os.getenv("LIVE_SCAN_ENABLED", "false").strip().lower() == "true"
    prewarm_lock = threading.Lock()
    admin_job_locks = create_admin_job_locks()
    tracker_evaluate_lock = threading.Lock()
    stop_event = threading.Event()
    bg_threads: List[threading.Thread] = []

    @asynccontextmanager
    async def lifespan(fastapi_app: FastAPI):
        stop_event.clear()
        if prewarm_enabled and service is None:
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
                            scr = market_service.get_screener(
                                syariah_only=True, signal="ALL", query="", bypass_cache=True
                            )
                            with prewarm_lock:
                                fastapi_app.state.prewarm_state.update({
                                    "lastRunWib": now_wib_iso(),
                                    "lastCount": len(scr.get("items") or []),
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

    cors_origins = [
        o.strip() for o in os.getenv("CORS_ALLOW_ORIGINS", "").split(",") if o.strip()
    ]
    app.add_middleware(
        CORSMiddleware,
        allow_origins=cors_origins,
        allow_credentials=False,
        allow_methods=["*"],
        allow_headers=["*"],
    )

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
        return response

    app.state.market_service = market_service
    app.state.fcm_client = push_client
    app.state.gemini_client = ai_client
    app.state.stockbit_provider = sb_provider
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

    def verify_api_key(x_api_key: Optional[str] = Header(default=None, alias="X-API-Key")) -> None:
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

    def verify_admin_key(
        x_admin_key: Optional[str] = Header(default=None, alias="X-Admin-Key"),
        x_api_key: Optional[str] = Header(default=None, alias="X-API-Key"),
    ) -> None:
        """Require SAHAMBOT_ADMIN_API_KEY when configured; fall back to verify_api_key otherwise."""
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
        verify_api_key(x_api_key=x_api_key)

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

    _tracker_muse_lock = threading.Lock()
    _migrated_tracker_conn_ids: set[int] = set()

    def _ensure_tracker_muse_columns(tracker: object) -> None:
        conn = getattr(tracker, "_conn", None)
        lock = getattr(tracker, "_lock", None)
        if conn is None or lock is None:
            return
        conn_id = id(conn)
        if conn_id in _migrated_tracker_conn_ids:
            return
        with lock:
            if conn_id in _migrated_tracker_conn_ids:
                return
            cols = {
                row[1]
                for row in conn.execute("PRAGMA table_info(signal_records)").fetchall()
            }
            if "signal_time" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN signal_time TEXT")
            if "price_time" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN price_time TEXT")
            if "current_price" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN current_price REAL")
            if "raw_power" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN raw_power INTEGER")
            if "veto_reasons" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN veto_reasons TEXT")
            if "app_regime" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN app_regime TEXT")
            if "schema_version" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN schema_version TEXT")
            conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_signal_records_ticker_id ON signal_records(ticker, id DESC)"
            )
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS overlay_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    signal_record_id INTEGER,
                    ticker TEXT NOT NULL,
                    event_time TEXT NOT NULL,
                    verdict TEXT,
                    overlay_snapshot TEXT NOT NULL,
                    created_at TEXT DEFAULT (datetime('now'))
                )
                """
            )
            conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_overlay_events_created ON overlay_events(created_at)"
            )
            conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_overlay_events_ticker ON overlay_events(ticker, id DESC)"
            )
            conn.commit()
            _migrated_tracker_conn_ids.add(conn_id)

    def _parse_veto_reasons_json(raw: object) -> Optional[List[str]]:
        if raw is None:
            return None
        if isinstance(raw, list):
            return [str(x) for x in raw]
        if isinstance(raw, str):
            text = raw.strip()
            if not text:
                return None
            try:
                parsed = json.loads(text)
                if isinstance(parsed, list):
                    return [str(x) for x in parsed]
            except Exception:
                return None
        return None

    def _record_tracker_signal_with_meta(
        tracker: object,
        payload: dict,
    ) -> tuple[int, bool]:
        """Record signal using frozen SignalTrackerStore plus Muse metadata & idempotent dedup.

        Returns (record_id, deduped). Never modifies providers.py.
        """
        ticker = normalize_ticker(payload["ticker"])
        raw_verdict = payload.get("verdict")
        verdict_norm = str(raw_verdict).strip().upper()[:64] if raw_verdict is not None else ""
        raw_sig_time = payload.get("signalTime")
        signal_time = (
            str(raw_sig_time).strip()[:64]
            if isinstance(raw_sig_time, str) and raw_sig_time.strip()
            else now_wib_iso()
        )
        raw_price_time = payload.get("priceTime")
        price_time = (
            str(raw_price_time).strip()[:64]
            if isinstance(raw_price_time, str) and raw_price_time.strip()
            else None
        )
        current_price = safe_float(payload.get("currentPrice"))
        raw_power_val = payload.get("rawPower")
        raw_power = int(raw_power_val) if raw_power_val is not None else None
        raw_veto_reasons = payload.get("vetoReasons")
        veto_reasons_json = (
            json.dumps(
                [str(x)[:_MAX_VETO_REASON_LEN] for x in raw_veto_reasons[:_MAX_VETO_REASONS]],
                ensure_ascii=False,
            )
            if isinstance(raw_veto_reasons, list)
            else None
        )
        raw_app_regime = payload.get("appRegime")
        if not (isinstance(raw_app_regime, str) and raw_app_regime.strip()):
            raw_app_regime = payload.get("regime")
        app_regime = (
            str(raw_app_regime).strip()[:64]
            if isinstance(raw_app_regime, str) and raw_app_regime.strip()
            else None
        )
        raw_schema_version = payload.get("schemaVersion")
        schema_version = (
            str(raw_schema_version).strip()[:16]
            if isinstance(raw_schema_version, str) and raw_schema_version.strip()
            else "1.1"
        )

        conn = getattr(tracker, "_conn", None)
        lock = getattr(tracker, "_lock", None)
        with _tracker_muse_lock:
            _ensure_tracker_muse_columns(tracker)
            if conn is not None and lock is not None and price_time is not None:
                with lock:
                    latest = conn.execute(
                        """
                        SELECT id, COALESCE(UPPER(TRIM(verdict)), ''), COALESCE(price_time, '')
                        FROM signal_records
                        WHERE ticker = ?
                        ORDER BY id DESC
                        LIMIT 1
                        """,
                        (ticker,),
                    ).fetchone()
                    if latest is not None and latest[1] == verdict_norm and latest[2] == price_time:
                        return int(latest[0]), True

            rec_id = tracker.record(payload)  # type: ignore[attr-defined]
            if conn is not None and lock is not None:
                with lock:
                    conn.execute(
                        """
                        UPDATE signal_records
                        SET signal_time = ?,
                            price_time = ?,
                            current_price = ?,
                            raw_power = ?,
                            veto_reasons = ?,
                            app_regime = ?,
                            schema_version = ?
                        WHERE id = ?
                        """,
                        (
                            signal_time,
                            price_time,
                            current_price,
                            raw_power,
                            veto_reasons_json,
                            app_regime,
                            schema_version,
                            rec_id,
                        ),
                    )
                    raw_overlay = payload.get("overlaySnapshot")
                    if isinstance(raw_overlay, str) and raw_overlay.strip():
                        conn.execute(
                            """
                            INSERT INTO overlay_events
                            (signal_record_id, ticker, event_time, verdict, overlay_snapshot)
                            VALUES (?, ?, ?, ?, ?)
                            """,
                            (
                                int(rec_id),
                                ticker,
                                signal_time,
                                verdict_norm or None,
                                raw_overlay.strip()[:2048],
                            ),
                        )
                        conn.execute(
                            "DELETE FROM overlay_events WHERE created_at < datetime('now', ?)",
                            (f"-{_OVERLAY_EVENTS_RETENTION_DAYS} days",),
                        )
                    conn.commit()
            return int(rec_id), False

    def _list_tracker_signal_records(
        tracker: object,
        *,
        limit: int = 50,
        since: Optional[str] = None,
        status_filter: Optional[str] = None,
    ) -> List[TrackerSignalRecordDto]:
        conn = getattr(tracker, "_conn", None)
        lock = getattr(tracker, "_lock", None)
        if conn is None or lock is None:
            return []

        clauses: List[str] = []
        params: List[object] = []
        if since and since.strip():
            clauses.append("COALESCE(signal_time, created_at) >= ?")
            params.append(since.strip())
        if status_filter and status_filter.strip():
            clauses.append("UPPER(status) = ?")
            params.append(status_filter.strip().upper())

        where_sql = f"WHERE {' AND '.join(clauses)}" if clauses else ""
        sql = f"""
            SELECT
                id,
                ticker,
                verdict,
                power_score,
                current_price,
                entry_price,
                stop_loss,
                take_profit1,
                regime,
                status,
                COALESCE(signal_time, created_at) AS signal_time,
                price_time,
                raw_power,
                veto_reasons,
                app_regime,
                schema_version
            FROM signal_records
            {where_sql}
            ORDER BY id DESC
            LIMIT ?
        """
        params.append(limit)
        with _tracker_muse_lock:
            _ensure_tracker_muse_columns(tracker)
            with lock:
                rows = conn.execute(sql, tuple(params)).fetchall()

        return [
            TrackerSignalRecordDto(
                id=int(r[0]),
                ticker=str(r[1]),
                verdict=r[2],
                powerScore=int(r[3]) if r[3] is not None else None,
                currentPrice=safe_float(r[4]),
                entryPrice=safe_float(r[5]),
                stopLoss=safe_float(r[6]),
                takeProfit1=safe_float(r[7]),
                regime=r[8],
                status=str(r[9] or "PENDING"),
                signalTime=r[10],
                priceTime=r[11],
                rawPower=int(r[12]) if r[12] is not None else None,
                vetoReasons=_parse_veto_reasons_json(r[13]),
                appRegime=r[14],
                schemaVersion=r[15],
            )
            for r in rows
        ]

    @app.get(
        "/api/tracker/report",
        response_model=TrackerReportResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Tracker"],
    )
    def get_tracker_report(svc: IDXMarketDataService = Depends(get_service)) -> TrackerReportResponse:
        return TrackerReportResponse(**svc.tracker.report())

    @app.get(
        "/api/tracker/records",
        response_model=TrackerRecordsResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Tracker"],
    )
    def get_tracker_records(
        limit: int = Query(default=50, ge=1, le=500),
        since: Optional[str] = Query(default=None, max_length=64),
        status_filter: Optional[str] = Query(default=None, alias="status", max_length=32),
        svc: IDXMarketDataService = Depends(get_service),
    ) -> TrackerRecordsResponse:
        records = _list_tracker_signal_records(
            svc.tracker,
            limit=limit,
            since=since,
            status_filter=status_filter,
        )
        return TrackerRecordsResponse(records=records)

    def _get_tracker_overlay_summary(tracker: object) -> TrackerOverlaySummaryResponse:
        conn = getattr(tracker, "_conn", None)
        lock = getattr(tracker, "_lock", None)
        if conn is None or lock is None:
            return TrackerOverlaySummaryResponse(
                schemaVersion="1.0",
                totalEvents=0,
                uniqueTickerDayEvents=0,
                shadowEnforcementMinN=_SHADOW_ENFORCEMENT_MIN_N,
                isReadyForEnforcement=False,
                retentionDays=_OVERLAY_EVENTS_RETENTION_DAYS,
            )

        with _tracker_muse_lock:
            _ensure_tracker_muse_columns(tracker)
            with lock:
                row = conn.execute(
                    """
                    SELECT
                        COUNT(*),
                        COUNT(
                            DISTINCT UPPER(TRIM(ticker)) || '|' || substr(
                                COALESCE(NULLIF(TRIM(event_time), ''), created_at),
                                1,
                                10
                            )
                        )
                    FROM overlay_events
                    """
                ).fetchone()
        total_events = int(row[0] or 0) if row is not None else 0
        unique_ticker_day = int(row[1] or 0) if row is not None else 0
        return TrackerOverlaySummaryResponse(
            schemaVersion="1.0",
            totalEvents=total_events,
            uniqueTickerDayEvents=unique_ticker_day,
            shadowEnforcementMinN=_SHADOW_ENFORCEMENT_MIN_N,
            isReadyForEnforcement=total_events >= _SHADOW_ENFORCEMENT_MIN_N,
            retentionDays=_OVERLAY_EVENTS_RETENTION_DAYS,
        )

    @app.get(
        "/api/tracker/overlay-summary",
        response_model=TrackerOverlaySummaryResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_overlay_rate_limit)],
        tags=["Tracker"],
    )
    def get_tracker_overlay_summary(
        svc: IDXMarketDataService = Depends(get_service),
    ) -> TrackerOverlaySummaryResponse:
        return _get_tracker_overlay_summary(svc.tracker)

    @app.post(
        "/api/tracker/record",
        response_model=TrackerActionResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Tracker"],
    )
    def record_tracker(
        request: TrackerRecordRequest,
        svc: IDXMarketDataService = Depends(get_service),
    ) -> TrackerActionResponse:
        _validate_ticker(request.ticker)
        payload = request.model_dump() if hasattr(request, "model_dump") else request.dict()
        rec_id, deduped = _record_tracker_signal_with_meta(svc.tracker, payload)
        norm_ticker = normalize_ticker(request.ticker)
        if deduped:
            return TrackerActionResponse(
                status="ok",
                message=f"Sinyal {norm_ticker} sudah tercatat (#{rec_id}, duplikat dilewati).",
                updatedCount=0,
            )
        return TrackerActionResponse(
            status="ok",
            message=f"Sinyal {norm_ticker} tersimpan (#{rec_id}).",
            updatedCount=1,
        )

    @app.post(
        "/api/tracker/evaluate",
        response_model=TrackerActionResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Tracker"],
    )
    def evaluate_tracker(svc: IDXMarketDataService = Depends(get_service)) -> TrackerActionResponse:
        if not tracker_evaluate_lock.acquire(blocking=False):
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail="Evaluasi tracker sedang berjalan. Coba lagi setelah selesai.",
            )
        try:
            updated = svc.tracker.evaluate(svc.get_latest_price)
        finally:
            tracker_evaluate_lock.release()
        return TrackerActionResponse(
            status="ok",
            message=f"Evaluasi selesai ({updated} sinyal diperbarui).",
            updatedCount=updated,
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
            verify_api_key=verify_api_key,
            verify_admin_key=verify_admin_key,
            enforce_api_rate_limit=enforce_api_rate_limit,
            sanitize_error_detail=_sanitize_error_detail,
        )
    )

    @app.post(
        "/api/ai/generate",
        response_model=AiGenerateResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_ai_rate_limit)],
        tags=["Gemini AI"],
    )
    def ai_generate(
        request: AiGenerateRequest,
        gemini: GeminiRestClient = Depends(get_gemini),
    ) -> AiGenerateResponse:
        if not gemini.is_configured():
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail=UNCONFIGURED_GEMINI_MESSAGE,
            )
        if not (request.userPrompt or "").strip():
            raise HTTPException(
                status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
                detail="userPrompt tidak boleh kosong",
            )
        try:
            res = gemini.generate(
                system_prompt=request.systemPrompt,
                user_prompt=request.userPrompt,
                expect_json=request.expectJson,
                temperature=request.temperature,
            )
        except GeminiNotConfiguredError as exc:
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail=str(exc),
            )
        except GeminiApiError as exc:
            logger.warning("Gemini generate failed: %s", _sanitize_error_detail(exc))
            raise HTTPException(
                status_code=status.HTTP_502_BAD_GATEWAY,
                detail=f"Gagal memanggil Gemini API: {_sanitize_error_detail(exc)}",
            )
        except Exception as exc:
            logger.exception("Unexpected error during Gemini generate")
            raise HTTPException(
                status_code=status.HTTP_502_BAD_GATEWAY,
                detail=f"Gagal memanggil Gemini API: {_sanitize_error_detail(exc)}",
            )
        return AiGenerateResponse(
            status="ok",
            text=res["text"],
            model=res["model"],
            geminiConfigured=True,
        )

    @app.post(
        "/api/ai/chat",
        response_model=AiChatResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_ai_rate_limit)],
        tags=["Gemini AI"],
    )
    def ai_chat(
        request: AiChatRequest,
        gemini: GeminiRestClient = Depends(get_gemini),
    ) -> AiChatResponse:
        if not gemini.is_configured():
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail=UNCONFIGURED_GEMINI_MESSAGE,
            )
        if not (request.message or "").strip():
            raise HTTPException(
                status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
                detail="message tidak boleh kosong",
            )
        history_dicts = [{"role": t.role, "text": t.text} for t in request.history]
        try:
            res = gemini.chat(
                system_prompt=request.systemPrompt,
                history=history_dicts,
                message=request.message,
                temperature=request.temperature,
            )
        except GeminiNotConfiguredError as exc:
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail=str(exc),
            )
        except GeminiApiError as exc:
            logger.warning("Gemini chat failed: %s", _sanitize_error_detail(exc))
            raise HTTPException(
                status_code=status.HTTP_502_BAD_GATEWAY,
                detail=f"Gagal memanggil Gemini API: {_sanitize_error_detail(exc)}",
            )
        except Exception as exc:
            logger.exception("Unexpected error during Gemini chat")
            raise HTTPException(
                status_code=status.HTTP_502_BAD_GATEWAY,
                detail=f"Gagal memanggil Gemini API: {_sanitize_error_detail(exc)}",
            )
        return AiChatResponse(
            status="ok",
            reply=res["reply"],
            model=res["model"],
            geminiConfigured=True,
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

    return app


app = create_app()

if __name__ == "__main__":
    import uvicorn

    port = int(os.getenv("PORT", "8000"))
    uvicorn.run("main:app", host="0.0.0.0", port=port, reload=False)
