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

from fcm import FcmPushClient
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
_VALID_ADMIN_PERIODS = {"1mo", "3mo", "6mo", "1y", "2y", "3y", "5y", "10y", "max"}
_MAX_ADMIN_TICKERS = 200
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


class TrackerRecordsResponse(BaseModel):
    records: List[TrackerSignalRecordDto] = Field(default_factory=list)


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


class TrackerRecordRequest(BaseModel):
    ticker: str
    verdict: Optional[str] = None
    powerScore: Optional[int] = None
    currentPrice: Optional[float] = None
    entryPrice: Optional[float] = None
    stopLoss: Optional[float] = None
    takeProfit1: Optional[float] = None
    regime: Optional[str] = None
    signalTime: Optional[str] = Field(default=None, max_length=64)
    priceTime: Optional[str] = Field(default=None, max_length=64)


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


# FCM Device Registration & Cron Push Schemas

class DeviceRegisterRequest(BaseModel):
    token: str = Field(..., min_length=1, max_length=512)
    platform: str = Field(default="android", max_length=32)
    appVersion: Optional[str] = Field(default=None, max_length=64)


class DeviceRegisterResponse(BaseModel):
    status: str = "ok"
    registeredDevices: int = 0
    fcmConfigured: bool = False


class CronPushResponse(BaseModel):
    status: str = "ok"
    briefType: str
    title: str
    body: str
    fcmConfigured: bool = False
    sent: int = 0
    failed: int = 0
    removedInvalid: int = 0
    registeredDevices: int = 0
    message: str = ""
    asOf: str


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


# Stockbit On-Demand Enrichment Schemas (1:1 camelCase match with SahamBotDtos.kt)

class StockbitRefreshedTokensDto(BaseModel):
    accessToken: str
    refreshToken: Optional[str] = None
    expiresAt: Optional[str] = None
    expiresInSeconds: Optional[int] = None


class StockbitStatusResponse(BaseModel):
    configured: bool = False
    valid: bool = False
    expiresAt: Optional[str] = None
    expiresInSeconds: Optional[int] = None
    circuitState: str = CIRCUIT_CLOSED
    retryAfterSeconds: Optional[int] = 0
    ephemeral: bool = True
    source: Optional[str] = "none"
    message: Optional[str] = None
    refreshedTokens: Optional[StockbitRefreshedTokensDto] = None


class StockbitTokenRequest(BaseModel):
    accessToken: str
    refreshToken: Optional[str] = None


class StockbitRefreshRequest(BaseModel):
    refreshToken: Optional[str] = None


class StockbitRefreshResponse(BaseModel):
    refreshed: bool = False
    accessToken: Optional[str] = None
    refreshToken: Optional[str] = None
    expiresAt: Optional[str] = None
    expiresInSeconds: Optional[int] = None
    status: Optional[StockbitStatusResponse] = None
    message: Optional[str] = None


class StockbitBrokerRowDto(BaseModel):
    code: str
    lots: float = 0.0
    value: float = 0.0
    avgPrice: Optional[float] = None
    type: Optional[str] = None


class StockbitBandarDto(BaseModel):
    brokersBuy: List[StockbitBrokerRowDto] = Field(default_factory=list)
    brokersSell: List[StockbitBrokerRowDto] = Field(default_factory=list)
    brokerAccDist: Optional[str] = None
    top1AccDist: Optional[str] = None
    top3AccDist: Optional[str] = None
    top5AccDist: Optional[str] = None
    totalBuyer: Optional[int] = None
    totalSeller: Optional[int] = None
    average: Optional[float] = None
    netForeignValue: Optional[float] = None
    sessionDate: Optional[str] = None


class StockbitOrderbookLevelDto(BaseModel):
    price: float
    volume: int = 0
    frequency: int = 0


class StockbitOrderbookDto(BaseModel):
    bids: List[StockbitOrderbookLevelDto] = Field(default_factory=list)
    offers: List[StockbitOrderbookLevelDto] = Field(default_factory=list)
    lastPrice: Optional[float] = None
    ara: Optional[float] = None
    arb: Optional[float] = None
    foreignBuy: Optional[float] = None
    foreignSell: Optional[float] = None
    netForeign: Optional[float] = None
    marketClosed: bool = False


class StockbitKeystatsDto(BaseModel):
    peRatio: Optional[float] = None
    pbv: Optional[float] = None
    roe: Optional[float] = None
    der: Optional[float] = None
    eps: Optional[float] = None
    netMargin: Optional[float] = None
    dividendYield: Optional[float] = None


class StockbitEnrichmentResponse(BaseModel):
    ticker: str
    available: bool = False
    reason: Optional[str] = None
    status: Optional[StockbitStatusResponse] = None
    bandar: Optional[StockbitBandarDto] = None
    orderbook: Optional[StockbitOrderbookDto] = None
    keystats: Optional[StockbitKeystatsDto] = None
    overlayWarning: Optional[str] = None
    refreshedTokens: Optional[StockbitRefreshedTokensDto] = None


class StockbitBandarAliasResponse(BaseModel):
    ticker: str
    available: bool = False
    reason: Optional[str] = None
    status: Optional[StockbitStatusResponse] = None
    bandar: Optional[StockbitBandarDto] = None
    overlayWarning: Optional[str] = None
    refreshedTokens: Optional[StockbitRefreshedTokensDto] = None


class StockbitOrderbookAliasResponse(BaseModel):
    ticker: str
    available: bool = False
    reason: Optional[str] = None
    status: Optional[StockbitStatusResponse] = None
    orderbook: Optional[StockbitOrderbookDto] = None
    refreshedTokens: Optional[StockbitRefreshedTokensDto] = None


# ---------------------------------------------------------------------------
# Helpers for Cron Push Brief Composition
# ---------------------------------------------------------------------------

def _fmt_price(val: Optional[float]) -> str:
    if val is None:
        return "-"
    return f"{val:,.0f}".replace(",", ".")


def _compose_morning_brief(svc: IDXMarketDataService) -> tuple[str, str, str]:
    regime = svc.get_regime()
    regime_status = str(regime.get("status") or "NEUTRAL")
    regime_label = str(regime.get("label") or regime_status)
    ihsg_close = _fmt_price(regime.get("close"))

    screener = svc.get_screener(syariah_only=True, signal="ALL", query="")
    items = list(screener.get("items") or [])
    items.sort(key=lambda x: (x.get("powerScore") or 0), reverse=True)
    top_items = items[:3]

    if top_items:
        picks = ", ".join(
            f"{it['ticker']} ({it.get('powerScore') or 0})"
            for it in top_items
            if it.get("ticker")
        )
        body = f"IHSG {ihsg_close} ({regime_label}). Pantauan pagi: {picks}."
    else:
        body = f"IHSG {ihsg_close} ({regime_label}). Belum ada kandidat unggulan pagi ini."

    title = f"Morning Brief SahamBot — IHSG {regime_status}"
    return title, body, regime_status


def _compose_closing_brief(svc: IDXMarketDataService) -> tuple[str, str, str]:
    regime = svc.get_regime()
    regime_status = str(regime.get("status") or "NEUTRAL")
    regime_label = str(regime.get("label") or regime_status)
    ihsg_close = _fmt_price(regime.get("close"))

    screener = svc.get_screener(syariah_only=False, signal="ALL", query="")
    items = list(screener.get("items") or [])
    movers = sorted(
        [it for it in items if it.get("changePercent") is not None],
        key=lambda x: abs(float(x.get("changePercent") or 0.0)),
        reverse=True,
    )[:3]

    if movers:
        mover_str = ", ".join(
            f"{it['ticker']} {float(it['changePercent']):+.1f}%"
            for it in movers
            if it.get("ticker")
        )
        body = f"Penutupan IHSG {ihsg_close} ({regime_label}). Top movers: {mover_str}."
    else:
        body = f"Penutupan IHSG {ihsg_close} ({regime_label}). Ringkasan bursa sore siap dicek."

    title = f"Closing Brief SahamBot — IHSG {regime_status}"
    return title, body, regime_status


# ---------------------------------------------------------------------------
# FastAPI App Factory & Dependencies
# ---------------------------------------------------------------------------

def _validate_ticker(ticker: str) -> str:
    cleaned = ticker.strip()
    if not _TICKER_RE.match(cleaned):
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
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


def _validate_admin_tickers(raw_tickers: List[str], max_count: int = _MAX_ADMIN_TICKERS) -> List[str]:
    """Validate and deduplicate admin request tickers, enforcing a hard cap."""
    if len(raw_tickers) > max_count:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=f"Maksimal {max_count} ticker per permintaan (diterima {len(raw_tickers)})",
        )
    validated: List[str] = []
    seen: set[str] = set()
    for raw in raw_tickers:
        norm = _validate_ticker(raw)
        if norm not in seen:
            seen.add(norm)
            validated.append(norm)
    return validated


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


class AlphaRefreshRequest(BaseModel):
    tickers: List[str] = Field(default_factory=list)
    period: str = Field(default="3y")
    sleepSeconds: float = Field(default=0.6, ge=0.0, le=5.0)


class AlphaBackfillRequest(BaseModel):
    tickers: List[str] = Field(default_factory=list)
    months: int = Field(default=12, ge=1, le=36)
    stepBars: int = Field(default=1, ge=1, le=20)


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
    market_service = service or IDXMarketDataService()
    push_client = fcm_client or FcmPushClient()
    ai_client = gemini_client or GeminiRestClient()
    sb_provider = stockbit_provider or StockbitProvider()

    prewarm_enabled = os.getenv("PREWARM_ENABLED", "false").strip().lower() == "true"
    live_scan_enabled = os.getenv("LIVE_SCAN_ENABLED", "false").strip().lower() == "true"
    prewarm_lock = threading.Lock()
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

                def _do_scan():
                    scan_lim = _safe_int_env("LIVE_SCAN_LIMIT", 120, minimum=1, maximum=_MAX_ADMIN_TICKERS)
                    tickers_live = [t for t, meta in IDX_UNIVERSE.items() if meta.get("isSyariah")][:scan_lim]
                    return run_daily_live_scan(
                        tickers_live,
                        market_service,
                        engine_version="v1",
                        refresh_first=True,
                        stockbit_provider=sb_provider,
                    )

                while not stop_event.is_set():
                    scheduler.step(
                        _dt_live.now(_WIB_LIVE),
                        time.monotonic(),
                        run_paper_fills=process_pending_paper_fills,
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

    fastapi_kwargs: Dict[str, Any] = {
        "title": "SahamBot IDX Backend Proxy",
        "version": SERVICE_VERSION,
        "description": "Production-ready FastAPI IDX Backend Proxy for SahamBot Android.",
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
    app.state.api_rate_limiter = api_rate_limiter
    app.state.ai_rate_limiter = ai_rate_limiter
    app.state.stockbit_rate_limiter = stockbit_rate_limiter
    app.state.screener_rate_limiter = screener_rate_limiter

    admin_job_locks: Dict[str, threading.Lock] = {
        "refresh-data": threading.Lock(),
        "backfill": threading.Lock(),
        "backfill-outcomes": threading.Lock(),
        "paper-fills": threading.Lock(),
        "live-scan": threading.Lock(),
    }
    app.state.admin_job_locks = admin_job_locks

    def _acquire_admin_job(job_name: str) -> threading.Lock:
        lock = admin_job_locks[job_name]
        if not lock.acquire(blocking=False):
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail=f"Job admin '{job_name}' sedang berjalan. Coba lagi setelah selesai.",
            )
        return lock

    def _run_locked_admin_job(lock: threading.Lock, fn, *args, **kwargs) -> None:
        try:
            fn(*args, **kwargs)
        finally:
            lock.release()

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

    @app.api_route("/", methods=["GET", "HEAD"], tags=["Health"])
    def root_index(
        fcm: FcmPushClient = Depends(get_fcm),
        gemini: GeminiRestClient = Depends(get_gemini),
    ) -> dict:
        """Friendly root endpoint for Render, UptimeRobot, and browser GET/HEAD checks."""
        return {
            "status": "ok",
            "service": SERVICE_NAME,
            "version": SERVICE_VERSION,
            "health": "/health",
            "docs": "/docs",
            "universeCount": len(IDX_UNIVERSE),
            "syariahCount": syariah_universe_count(),
            "fcmConfigured": fcm.is_configured(),
            "geminiConfigured": gemini.is_configured(),
            "geminiModel": gemini.model,
        }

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
        signal: str = Query(default="ALL"),
        q: str = Query(default=""),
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

    def _ensure_tracker_muse_columns(tracker: object) -> None:
        conn = getattr(tracker, "_conn", None)
        lock = getattr(tracker, "_lock", None)
        if conn is None or lock is None:
            return
        with lock:
            cols = {
                row[1]
                for row in conn.execute("PRAGMA table_info(signal_records)").fetchall()
            }
            changed = False
            if "signal_time" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN signal_time TEXT")
                changed = True
            if "price_time" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN price_time TEXT")
                changed = True
            if "current_price" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN current_price REAL")
                changed = True
            if changed:
                conn.commit()

    def _record_tracker_signal_with_meta(
        tracker: object,
        payload: dict,
    ) -> tuple[int, bool]:
        """Record signal using frozen SignalTrackerStore plus Muse metadata & idempotent dedup.

        Returns (record_id, deduped). Never modifies providers.py.
        """
        _ensure_tracker_muse_columns(tracker)
        ticker = normalize_ticker(payload["ticker"])
        raw_verdict = payload.get("verdict")
        verdict_norm = str(raw_verdict).strip().upper() if raw_verdict is not None else ""
        raw_sig_time = payload.get("signalTime")
        signal_time = (
            str(raw_sig_time).strip()
            if isinstance(raw_sig_time, str) and raw_sig_time.strip()
            else now_wib_iso()
        )
        raw_price_time = payload.get("priceTime")
        price_time = (
            str(raw_price_time).strip()
            if isinstance(raw_price_time, str) and raw_price_time.strip()
            else None
        )
        current_price = safe_float(payload.get("currentPrice"))

        conn = getattr(tracker, "_conn", None)
        lock = getattr(tracker, "_lock", None)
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
                    SET signal_time = ?, price_time = ?, current_price = ?
                    WHERE id = ?
                    """,
                    (signal_time, price_time, current_price, rec_id),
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
        _ensure_tracker_muse_columns(tracker)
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
                price_time
            FROM signal_records
            {where_sql}
            ORDER BY id DESC
            LIMIT ?
        """
        params.append(limit)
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
        payload = request.dict() if hasattr(request, "dict") else request.model_dump()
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
        updated = svc.tracker.evaluate(svc.get_latest_price)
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

    @app.post(
        "/api/devices/register",
        response_model=DeviceRegisterResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Push FCM"],
    )
    def register_device(
        request: DeviceRegisterRequest,
        fcm: FcmPushClient = Depends(get_fcm),
    ) -> DeviceRegisterResponse:
        token = (request.token or "").strip()
        if not token:
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                detail="Token FCM tidak boleh kosong",
            )
        fcm.token_store.register(
            token=token,
            platform=request.platform,
            app_version=request.appVersion,
        )
        return DeviceRegisterResponse(
            status="ok",
            registeredDevices=fcm.token_store.count(),
            fcmConfigured=fcm.is_configured(),
        )


    @app.get(
        "/api/devices/tokens",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Push FCM"],
    )
    def list_registered_devices(
        fcm: FcmPushClient = Depends(get_fcm),
    ) -> dict:
        return {
            "status": "ok",
            "registeredDevices": fcm.token_store.count(),
            "fcmConfigured": fcm.is_configured(),
        }

    @app.post(
        "/api/cron/morning-brief",
        response_model=CronPushResponse,
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Cron Push"],
    )
    def cron_morning_brief(
        svc: IDXMarketDataService = Depends(get_service),
        fcm: FcmPushClient = Depends(get_fcm),
    ) -> CronPushResponse:
        try:
            title, body, regime_status = _compose_morning_brief(svc)
        except Exception as exc:
            logger.exception("Failed composing morning brief")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menyusun morning brief: {_sanitize_error_detail(exc)}",
            )

        as_of = now_wib_iso()
        res = fcm.send_to_all(
            title=title,
            body=body,
            data={"type": "morning_brief", "regime": regime_status, "asOf": as_of},
        )
        return CronPushResponse(
            status="ok",
            briefType="morning_brief",
            title=title,
            body=body,
            fcmConfigured=bool(res.get("fcmConfigured", False)),
            sent=int(res.get("sent", 0)),
            failed=int(res.get("failed", 0)),
            removedInvalid=int(res.get("removedInvalid", 0)),
            registeredDevices=int(res.get("registeredDevices", 0)),
            message=str(res.get("message", "")),
            asOf=as_of,
        )

    @app.post(
        "/api/cron/closing-brief",
        response_model=CronPushResponse,
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Cron Push"],
    )
    def cron_closing_brief(
        svc: IDXMarketDataService = Depends(get_service),
        fcm: FcmPushClient = Depends(get_fcm),
    ) -> CronPushResponse:
        try:
            title, body, regime_status = _compose_closing_brief(svc)
        except Exception as exc:
            logger.exception("Failed composing closing brief")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menyusun closing brief: {_sanitize_error_detail(exc)}",
            )

        as_of = now_wib_iso()
        res = fcm.send_to_all(
            title=title,
            body=body,
            data={"type": "closing_brief", "regime": regime_status, "asOf": as_of},
        )
        return CronPushResponse(
            status="ok",
            briefType="closing_brief",
            title=title,
            body=body,
            fcmConfigured=bool(res.get("fcmConfigured", False)),
            sent=int(res.get("sent", 0)),
            failed=int(res.get("failed", 0)),
            removedInvalid=int(res.get("removedInvalid", 0)),
            registeredDevices=int(res.get("registeredDevices", 0)),
            message=str(res.get("message", "")),
            asOf=as_of,
        )

    @app.post(
        "/api/cron/test-push",
        response_model=CronPushResponse,
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Cron Push"],
    )
    def cron_test_push(
        fcm: FcmPushClient = Depends(get_fcm),
    ) -> CronPushResponse:
        as_of = now_wib_iso()
        title = "SahamBot Push Aktif"
        body = "Notifikasi push Firebase dari server SahamBot berjalan normal."
        res = fcm.send_to_all(
            title=title,
            body=body,
            data={"type": "test_push", "asOf": as_of},
        )
        return CronPushResponse(
            status="ok",
            briefType="test_push",
            title=title,
            body=body,
            fcmConfigured=bool(res.get("fcmConfigured", False)),
            sent=int(res.get("sent", 0)),
            failed=int(res.get("failed", 0)),
            removedInvalid=int(res.get("removedInvalid", 0)),
            registeredDevices=int(res.get("registeredDevices", 0)),
            message=str(res.get("message", "")),
            asOf=as_of,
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
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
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
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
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

    # -------------------------------------------------------------------
    # Stockbit On-Demand Enrichment Endpoints (Hardened, Non-Breaking)
    # -------------------------------------------------------------------

    @app.get(
        "/api/stockbit/status",
        response_model=StockbitStatusResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def stockbit_status(
        response: Response,
        x_stockbit_token: Optional[str] = Header(default=None, alias="X-Stockbit-Token"),
        x_stockbit_refresh_token: Optional[str] = Header(default=None, alias="X-Stockbit-Refresh-Token"),
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitStatusResponse:
        result = StockbitStatusResponse(
            **sb.get_status(
                header_token=x_stockbit_token,
                refresh_token=x_stockbit_refresh_token,
                device_id=x_device_id,
            )
        )
        if result.refreshedTokens is not None:
            response.headers["Cache-Control"] = "no-store"
        return result

    @app.post(
        "/api/stockbit/refresh",
        response_model=StockbitRefreshResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def stockbit_refresh_token(
        response: Response,
        x_stockbit_refresh_token: Optional[str] = Header(default=None, alias="X-Stockbit-Refresh-Token"),
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        body: Optional[StockbitRefreshRequest] = Body(default=None),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitRefreshResponse:
        response.headers["Cache-Control"] = "no-store"
        server_mode = is_server_session_mode()
        dev_id = normalize_device_id(x_device_id)
        if server_mode and not dev_id:
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                detail="Header X-Device-Id wajib diisi saat STOCKBIT_SERVER_SESSION_MODE=true",
            )
        explicit_refresh = (
            x_stockbit_refresh_token
            or (body.refreshToken if body is not None else None)
            or ""
        ).strip()
        raw_refresh = explicit_refresh
        if not raw_refresh and server_mode and dev_id:
            sess = sb._device_sessions.get(dev_id)
            if sess and sess.get("refreshToken"):
                raw_refresh = str(sess["refreshToken"]).strip()
        if not raw_refresh:
            return StockbitRefreshResponse(
                refreshed=False,
                status=StockbitStatusResponse(**sb.get_status(device_id=dev_id, allow_refresh=False)),
                message="Refresh token tidak tersedia.",
            )
        try:
            refreshed, err = sb.refresh_access_token(raw_refresh)
        except Exception as exc:
            safe_msg = redact_token(str(exc), raw_refresh)
            logger.warning("Stockbit manual refresh error: %s", safe_msg)
            return StockbitRefreshResponse(
                refreshed=False,
                status=StockbitStatusResponse(**sb.get_status(device_id=dev_id, allow_refresh=False)),
                message="Gagal memperbarui sesi Stockbit (INTERNAL_ERROR).",
            )
        if refreshed is None:
            return StockbitRefreshResponse(
                refreshed=False,
                status=StockbitStatusResponse(**sb.get_status(device_id=dev_id, allow_refresh=False)),
                message=f"Gagal memperbarui sesi Stockbit ({err or 'REFRESH_FAILED'}).",
            )
        if server_mode:
            sb.set_device_session(
                dev_id,
                access_token=refreshed["accessToken"],
                refresh_token=refreshed.get("refreshToken") or raw_refresh,
                expires_at=refreshed.get("expiresAt"),
            )
            st = sb.get_status(
                header_token=None,
                device_id=dev_id,
                allow_refresh=False,
            )
            return StockbitRefreshResponse(
                refreshed=True,
                accessToken=None,
                refreshToken=None,
                expiresAt=refreshed.get("expiresAt"),
                expiresInSeconds=refreshed.get("expiresInSeconds"),
                status=StockbitStatusResponse(**st),
                message="Sesi Stockbit berhasil diperbarui (server-session mode).",
            )
        st = sb.get_status(header_token=refreshed["accessToken"], allow_refresh=False)
        return StockbitRefreshResponse(
            refreshed=True,
            accessToken=refreshed["accessToken"],
            refreshToken=refreshed.get("refreshToken"),
            expiresAt=refreshed.get("expiresAt"),
            expiresInSeconds=refreshed.get("expiresInSeconds"),
            status=StockbitStatusResponse(**st),
            message="Sesi Stockbit berhasil diperbarui.",
        )

    @app.post(
        "/api/stockbit/token",
        response_model=StockbitStatusResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def stockbit_set_token(
        request: StockbitTokenRequest,
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitStatusResponse:
        raw_token = (request.accessToken or "").strip()
        if not raw_token:
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                detail="accessToken tidak boleh kosong",
            )
        if is_server_session_mode():
            dev_id = normalize_device_id(x_device_id)
            if not dev_id:
                raise HTTPException(
                    status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                    detail="Header X-Device-Id wajib diisi saat STOCKBIT_SERVER_SESSION_MODE=true",
                )
            return StockbitStatusResponse(
                **sb.set_device_session(
                    dev_id,
                    access_token=raw_token,
                    refresh_token=request.refreshToken,
                )
            )
        if os.getenv("ALLOW_SHARED_STOCKBIT_TOKEN", "").strip().lower() != "true":
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail=(
                    "Penyimpanan token Stockbit global dinonaktifkan (ALLOW_SHARED_STOCKBIT_TOKEN != 'true'). "
                    "Gunakan header per-request X-Stockbit-Token."
                ),
            )
        return StockbitStatusResponse(**sb.set_runtime_token(raw_token))

    @app.delete(
        "/api/stockbit/token",
        response_model=StockbitStatusResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def stockbit_delete_token(
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitStatusResponse:
        if is_server_session_mode():
            dev_id = normalize_device_id(x_device_id)
            if not dev_id:
                raise HTTPException(
                    status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                    detail="Header X-Device-Id wajib diisi saat STOCKBIT_SERVER_SESSION_MODE=true",
                )
            return StockbitStatusResponse(**sb.clear_device_session(dev_id))
        if os.getenv("ALLOW_SHARED_STOCKBIT_TOKEN", "").strip().lower() != "true":
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail=(
                    "Penghapusan token Stockbit global dinonaktifkan (ALLOW_SHARED_STOCKBIT_TOKEN != 'true')."
                ),
            )
        return StockbitStatusResponse(**sb.clear_runtime_token())

    @app.get(
        "/api/stocks/{ticker}/stockbit",
        response_model=StockbitEnrichmentResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def get_stock_stockbit_enrichment(
        ticker: str,
        response: Response,
        x_stockbit_token: Optional[str] = Header(default=None, alias="X-Stockbit-Token"),
        x_stockbit_refresh_token: Optional[str] = Header(default=None, alias="X-Stockbit-Refresh-Token"),
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitEnrichmentResponse:
        norm = _validate_ticker(ticker)
        try:
            payload = sb.get_enrichment(
                norm,
                header_token=x_stockbit_token,
                refresh_token=x_stockbit_refresh_token,
                device_id=x_device_id,
            )
            result = StockbitEnrichmentResponse(**payload)
            if result.refreshedTokens is not None:
                response.headers["Cache-Control"] = "no-store"
            return result
        except Exception as exc:
            safe_msg = redact_token(str(exc), x_stockbit_token, x_stockbit_refresh_token)
            logger.warning("Stockbit enrichment error for %s: %s", norm, safe_msg)
            return StockbitEnrichmentResponse(
                ticker=normalize_stockbit_symbol(norm),
                available=False,
                reason="INTERNAL_ERROR",
                status=StockbitStatusResponse(
                    **sb.get_status(header_token=x_stockbit_token, device_id=x_device_id, allow_refresh=False)
                ),
            )

    @app.get(
        "/api/stocks/{ticker}/bandar",
        response_model=StockbitBandarAliasResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def get_stock_bandar(
        ticker: str,
        response: Response,
        x_stockbit_token: Optional[str] = Header(default=None, alias="X-Stockbit-Token"),
        x_stockbit_refresh_token: Optional[str] = Header(default=None, alias="X-Stockbit-Refresh-Token"),
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitBandarAliasResponse:
        norm = _validate_ticker(ticker)
        symbol = normalize_stockbit_symbol(norm)
        try:
            payload = sb.get_bandar_with_refresh(
                symbol,
                header_token=x_stockbit_token,
                refresh_token=x_stockbit_refresh_token,
                device_id=x_device_id,
            )
            result = StockbitBandarAliasResponse(**payload)
            if result.refreshedTokens is not None:
                response.headers["Cache-Control"] = "no-store"
            return result
        except Exception as exc:
            safe_msg = redact_token(str(exc), x_stockbit_token, x_stockbit_refresh_token)
            logger.warning("Stockbit bandar error for %s: %s", symbol, safe_msg)
            return StockbitBandarAliasResponse(
                ticker=symbol,
                available=False,
                reason="INTERNAL_ERROR",
                status=StockbitStatusResponse(
                    **sb.get_status(header_token=x_stockbit_token, device_id=x_device_id, allow_refresh=False)
                ),
            )

    @app.get(
        "/api/stocks/{ticker}/orderbook",
        response_model=StockbitOrderbookAliasResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def get_stock_orderbook(
        ticker: str,
        response: Response,
        x_stockbit_token: Optional[str] = Header(default=None, alias="X-Stockbit-Token"),
        x_stockbit_refresh_token: Optional[str] = Header(default=None, alias="X-Stockbit-Refresh-Token"),
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitOrderbookAliasResponse:
        norm = _validate_ticker(ticker)
        symbol = normalize_stockbit_symbol(norm)
        try:
            payload = sb.get_orderbook_with_refresh(
                symbol,
                header_token=x_stockbit_token,
                refresh_token=x_stockbit_refresh_token,
                device_id=x_device_id,
            )
            result = StockbitOrderbookAliasResponse(**payload)
            if result.refreshedTokens is not None:
                response.headers["Cache-Control"] = "no-store"
            return result
        except Exception as exc:
            safe_msg = redact_token(str(exc), x_stockbit_token, x_stockbit_refresh_token)
            logger.warning("Stockbit orderbook error for %s: %s", symbol, safe_msg)
            return StockbitOrderbookAliasResponse(
                ticker=symbol,
                available=False,
                reason="INTERNAL_ERROR",
                status=StockbitStatusResponse(
                    **sb.get_status(header_token=x_stockbit_token, device_id=x_device_id, allow_refresh=False)
                ),
            )



    def _default_syariah_core_tickers(limit: int = 60) -> List[str]:
        return [t for t, meta in IDX_UNIVERSE.items() if meta.get("isSyariah")][:limit]

    @app.post(
        "/admin/refresh-data",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_refresh_alpha_data(
        req: AlphaRefreshRequest,
        bg: BackgroundTasks,
    ) -> dict:
        from alpha.market_data import refresh_universe

        period = (req.period or "").strip()
        if period not in _VALID_ADMIN_PERIODS:
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                detail=f"Period tidak valid: {req.period!r}. Pilih salah satu: {sorted(_VALID_ADMIN_PERIODS)}",
            )
        tickers = _validate_admin_tickers(req.tickers) if req.tickers else _default_syariah_core_tickers(60)
        lock = _acquire_admin_job("refresh-data")
        bg.add_task(_run_locked_admin_job, lock, refresh_universe, tickers, req.sleepSeconds, period)
        return {"status": "refresh_started", "n_tickers": len(tickers), "period": period}

    @app.post(
        "/admin/backfill",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_run_alpha_backfill(
        req: AlphaBackfillRequest,
        bg: BackgroundTasks,
        svc: IDXMarketDataService = Depends(get_service),
    ) -> dict:
        from alpha.backfiller import replay_history
        from alpha.engine_adapter import SahamBotEngine

        tickers = _validate_admin_tickers(req.tickers) if req.tickers else _default_syariah_core_tickers(60)
        lock = _acquire_admin_job("backfill")
        engine = SahamBotEngine(svc)
        bg.add_task(_run_locked_admin_job, lock, replay_history, tickers, engine, req.months, req.stepBars)
        return {
            "status": "backfill_started",
            "n_tickers": len(tickers),
            "months": req.months,
            "step_bars": req.stepBars,
        }

    @app.post(
        "/admin/backfill-outcomes",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_run_alpha_outcomes(bg: BackgroundTasks) -> dict:
        from alpha.backfiller import backfill_outcomes

        lock = _acquire_admin_job("backfill-outcomes")
        bg.add_task(_run_locked_admin_job, lock, backfill_outcomes)
        return {"status": "outcomes_started"}

    @app.post(
        "/admin/paper-fills",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_run_alpha_paper_fills() -> dict:
        from alpha.paper_fill_job import process_pending_paper_fills

        lock = _acquire_admin_job("paper-fills")
        try:
            res = process_pending_paper_fills()
            return {"status": "ok", "result": res}
        finally:
            lock.release()

    @app.post(
        "/admin/live-scan",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_run_alpha_live_scan(
        bg: BackgroundTasks,
        req: AlphaRefreshRequest = Body(default_factory=AlphaRefreshRequest),
        sync: bool = Query(default=False),
        svc: IDXMarketDataService = Depends(get_service),
        sb: StockbitProvider = Depends(get_stockbit),
    ):
        from alpha.daily_live_scan import run_daily_live_scan

        period = (req.period or "").strip()
        if period not in _VALID_ADMIN_PERIODS:
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                detail=f"Period tidak valid: {req.period!r}. Pilih salah satu: {sorted(_VALID_ADMIN_PERIODS)}",
            )
        scan_lim = _safe_int_env("LIVE_SCAN_LIMIT", 120, minimum=1, maximum=_MAX_ADMIN_TICKERS)
        tickers = _validate_admin_tickers(req.tickers) if req.tickers else _default_syariah_core_tickers(scan_lim)
        lock = _acquire_admin_job("live-scan")
        job_id = f"live-scan-{uuid.uuid4().hex[:12]}"
        effective_sb = sb or StockbitProvider()

        if sync:
            ev_q: queue.Queue[Optional[dict[str, Any]]] = queue.Queue()
            heartbeat_sec = float(_safe_int_env("LIVE_SCAN_HEARTBEAT_SECONDS", 15, minimum=1, maximum=45))
            supports_cb = False
            try:
                sig = inspect.signature(run_daily_live_scan)
                supports_cb = "progress_callback" in sig.parameters or any(
                    p.kind == inspect.Parameter.VAR_KEYWORD for p in sig.parameters.values()
                )
            except (TypeError, ValueError):
                supports_cb = False

            def _sync_worker() -> None:
                try:
                    kwargs: Dict[str, Any] = {"stockbit_provider": effective_sb}
                    if supports_cb:
                        kwargs["progress_callback"] = lambda ev: ev_q.put(ev)
                    res = run_daily_live_scan(tickers, svc, **kwargs)
                    ev_q.put(
                        {
                            "event": "completed",
                            "status": "live_scan_completed",
                            "job_id": job_id,
                            "n_tickers": len(tickers),
                            "result": res,
                        }
                    )
                except Exception as exc:
                    ev_q.put(
                        {
                            "event": "error",
                            "status": "live_scan_error",
                            "job_id": job_id,
                            "detail": _sanitize_error_detail(exc),
                        }
                    )
                finally:
                    ev_q.put(None)

            worker_thread = threading.Thread(
                target=_sync_worker, name=f"sahambot-{job_id}", daemon=True
            )
            worker_thread.start()

            def _ndjson_stream():
                try:
                    yield json.dumps(
                        {
                            "event": "accepted",
                            "job_id": job_id,
                            "n_tickers": len(tickers),
                            "ts": now_wib_iso(),
                        },
                        ensure_ascii=False,
                    ) + "\n"
                    while True:
                        try:
                            item = ev_q.get(timeout=heartbeat_sec)
                        except queue.Empty:
                            yield json.dumps(
                                {
                                    "event": "heartbeat",
                                    "job_id": job_id,
                                    "ts": now_wib_iso(),
                                },
                                ensure_ascii=False,
                            ) + "\n"
                            continue
                        if item is None:
                            break
                        yield json.dumps(item, ensure_ascii=False) + "\n"
                finally:
                    worker_thread.join(timeout=5.0)
                    lock.release()

            return StreamingResponse(
                _ndjson_stream(),
                media_type="application/x-ndjson",
                headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
            )

        bg.add_task(
            _run_locked_admin_job,
            lock,
            run_daily_live_scan,
            tickers,
            svc,
            stockbit_provider=effective_sb,
        )
        return JSONResponse(
            status_code=status.HTTP_202_ACCEPTED,
            content={
                "status": "live_scan_started",
                "job_id": job_id,
                "n_tickers": len(tickers),
                "status_url": "/admin/live-scan-status",
            },
        )

    @app.get(
        "/admin/live-scan-status",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_live_scan_status() -> dict:
        from alpha.daily_live_scan import get_live_scan_status

        return get_live_scan_status()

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

        return get_weight_calibration_report(log_proposal=True, engine_version=engine_version)

    return app


app = create_app()

if __name__ == "__main__":
    import uvicorn

    port = int(os.getenv("PORT", "8000"))
    uvicorn.run("main:app", host="0.0.0.0", port=port, reload=False)
