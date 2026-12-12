"""Pydantic DTO schemas for SahamBot IDX Backend (1:1 camelCase match with SahamBotDtos.kt)."""

from __future__ import annotations

from typing import Any, Dict, List, Optional

import pydantic
from pydantic import BaseModel, Field

_PYDANTIC_V2 = int(getattr(pydantic, "__version__", "1").split(".")[0]) >= 2
_HISTORY_LIST_KW = {"max_length": 50} if _PYDANTIC_V2 else {"max_items": 50}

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

    @pydantic.field_validator("vetoReasons")
    @classmethod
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

