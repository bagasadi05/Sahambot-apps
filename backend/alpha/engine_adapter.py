"""Zero-fork adapter wrapping IDXMarketDataService._analyze_stock for Alpha Engine v2.0."""

from __future__ import annotations

import math
from dataclasses import dataclass, field
from typing import Any, Optional, Protocol


@dataclass
class SignalContext:
    """Strictly point-in-time evaluation payload (all slices <= as_of)."""

    ticker_name: str
    as_of: str
    bars: list[dict[str, Any]]
    ihsg_bars: list[dict[str, Any]]
    avg_value_traded_20d: float
    fund: Optional[dict[str, Any]] = None


@dataclass
class SignalResult:
    score_raw: float
    score_final: float
    confidence: float
    decision: str
    regime_stock: str
    regime_ihsg: str
    vetos_active: list[str] = field(default_factory=list)
    veto_primary: Optional[str] = None
    pillar_scores: dict[str, Optional[float]] = field(default_factory=dict)
    active_pillars: list[str] = field(default_factory=list)
    entry_ref: float = 0.0
    stop_loss: Optional[float] = None
    tp1: Optional[float] = None
    tp2: Optional[float] = None
    net_rr: Optional[float] = None


class ScoringEngine(Protocol):
    def evaluate(self, ctx: SignalContext) -> SignalResult: ...


VETO_SEVERITY_ORDER: tuple[str, ...] = (
    "IHSG_BEARISH",
    "ILLIQUID",
    "FALLING_KNIFE",
    "DEAD_CAT_BOUNCE",
    "PASSED_TP1",
    "RR_THIN",
    "SLIGHTLY_LATE",
    "RSI_OVERBOUGHT",
    "STOCH_OVERBOUGHT",
)
_VETO_PRIORITY_MAP: dict[str, int] = {code: idx for idx, code in enumerate(VETO_SEVERITY_ORDER)}


def normalize_veto_code(reason: str) -> str:
    r = reason.lower()
    if "tp1" in r:
        return "PASSED_TP1"
    if "zona beli" in r or ">2%" in r:
        return "SLIGHTLY_LATE"
    if "risk:reward" in r or "net risk" in r:
        return "RR_THIN"
    if "rsi" in r:
        return "RSI_OVERBOUGHT"
    if "stoch" in r:
        return "STOCH_OVERBOUGHT"
    if "falling knife" in r:
        return "FALLING_KNIFE"
    if "dead cat" in r:
        return "DEAD_CAT_BOUNCE"
    if "likuiditas" in r:
        return "ILLIQUID"
    if "regime ihsg" in r:
        return "IHSG_BEARISH"
    return reason.strip()[:32]


def select_primary_veto(veto_codes: list[str]) -> Optional[str]:
    """Select the highest-severity veto code using explicit priority instead of alphabetical order."""
    if not veto_codes:
        return None
    return min(
        veto_codes,
        key=lambda code: (_VETO_PRIORITY_MAP.get(code, len(VETO_SEVERITY_ORDER)), code),
    )


def _sma_last(values: list[float], period: int) -> Optional[float]:
    if len(values) < period:
        return None
    return sum(values[-period:]) / period


def compute_ihsg_regime_pit(ihsg_bars: list[dict[str, Any]]) -> tuple[float, str]:
    """Compute point-in-time IHSG 20-day return (%) and regime from sliced IHSG bars.

    Aligned with frozen providers.py:1398-1417 so live screener and alpha engine agree.
    """
    closes = [float(b["close"]) for b in ihsg_bars]
    if not closes:
        return 0.0, "NEUTRAL"
    last_c = closes[-1]
    ret20 = ((last_c / closes[-21]) - 1.0) * 100.0 if len(closes) >= 21 and closes[-21] > 0 else 0.0
    sma50 = _sma_last(closes, 50)
    sma200 = _sma_last(closes, 200)
    if sma50 is not None and sma200 is not None:
        if last_c > sma50 and sma50 > sma200:
            return ret20, "BULLISH"
        if last_c < sma50 and sma50 < sma200:
            return ret20, "BEARISH"
        return ret20, "NEUTRAL"
    if sma50 is not None:
        return ret20, ("BULLISH" if last_c >= sma50 else "BEARISH")
    return ret20, "NEUTRAL"


def detect_stock_regime_pit(bars: list[dict[str, Any]]) -> str:
    """Point-in-time stock regime classification: BULL | BEAR | SIDEWAYS | TRANSITION."""
    closes = [float(b["close"]) for b in bars]
    if len(closes) < 200:
        return "TRANSITION"
    last_c = closes[-1]
    sma20 = _sma_last(closes, 20)
    sma50 = _sma_last(closes, 50)
    sma200 = _sma_last(closes, 200)
    if sma20 is None or sma50 is None or sma200 is None:
        return "TRANSITION"
    if last_c < sma20 < sma50 < sma200:
        return "BEAR"
    if last_c > sma20 > sma50 > sma200:
        return "BULL"
    band_spread = abs(sma20 - sma50) / max(sma50, 1e-6)
    if band_spread < 0.025:
        return "SIDEWAYS"
    return "TRANSITION"


def compute_confidence(pillar_vals: list[float], veto_count: int) -> float:
    if not pillar_vals:
        return 0.0
    mean = sum(pillar_vals) / len(pillar_vals)
    var = sum((v - mean) ** 2 for v in pillar_vals) / len(pillar_vals)
    std = math.sqrt(var)
    alignment = 40.0 * max(0.0, 1.0 - std / 25.0)
    magnitude = mean * 0.4
    cleanliness = 20.0 - (veto_count * 6.0)
    return round(max(0.0, min(100.0, alignment + magnitude + cleanliness)), 1)


class SahamBotEngine:
    """Zero-fork wrapper around IDXMarketDataService._analyze_stock."""

    def __init__(self, market_service: Any):
        self.svc = market_service

    def evaluate(self, ctx: SignalContext) -> SignalResult:
        ihsg_ret20, ihsg_regime = compute_ihsg_regime_pit(ctx.ihsg_bars)
        stock_regime = detect_stock_regime_pit(ctx.bars)

        raw = self.svc._analyze_stock(
            ticker=ctx.ticker_name,
            bars=ctx.bars,
            fund=ctx.fund,
            ihsg_ret20=ihsg_ret20,
            regime_status=ihsg_regime,
        )

        power = raw.get("powerScore") or {}
        levels = raw.get("levels") or {}
        pillars = raw.get("pillarScores") or {}
        cek = raw.get("cek") or {}

        raw_vetos = list(power.get("vetoReasons") or [])
        veto_codes = sorted(
            {normalize_veto_code(v) for v in raw_vetos},
            key=lambda code: (_VETO_PRIORITY_MAP.get(code, len(VETO_SEVERITY_ORDER)), code),
        )
        veto_primary = select_primary_veto(veto_codes)

        fund_val = pillars.get("fundamental")
        pillar_map: dict[str, Optional[float]] = {
            "tren": float(pillars.get("trendMtf") or 0.0),
            "momentum": float(pillars.get("momentum") or 0.0),
            "bandarmologi": float(pillars.get("bandarmologi") or 0.0),
            "fundamental": float(fund_val) if (ctx.fund is not None and fund_val is not None) else None,
            "net_rr": float(pillars.get("riskReward") or 0.0),
        }
        active_pillars = [k for k, v in pillar_map.items() if v is not None]
        active_vals = [float(pillar_map[k]) for k in active_pillars]

        # Reconstruct raw score before veto cap for transparent audit
        weights = {"tren": 0.25, "momentum": 0.20, "bandarmologi": 0.20, "net_rr": 0.20}
        if pillar_map["fundamental"] is not None:
            weights["fundamental"] = 0.15
        w_sum = sum(weights.values())
        score_raw = round(sum(float(pillar_map[k]) * (w / w_sum) for k, w in weights.items()), 1)
        score_final = float(power.get("pct") or 0.0)
        confidence = compute_confidence(active_vals, len(veto_codes))

        entry_ref = float(ctx.bars[-1]["close"])
        raw_sl = levels.get("sl1xAtr")
        stop_loss = float(raw_sl) if raw_sl is not None else None
        if stop_loss is not None and (not math.isfinite(stop_loss) or stop_loss <= 0.0 or stop_loss >= entry_ref):
            stop_loss = None

        raw_tp1 = levels.get("tp1")
        tp1 = float(raw_tp1) if raw_tp1 is not None else None
        if tp1 is not None and (not math.isfinite(tp1) or tp1 <= entry_ref):
            tp1 = None

        raw_tp2 = levels.get("tp2")
        tp2 = float(raw_tp2) if raw_tp2 is not None else None
        if tp2 is not None and (not math.isfinite(tp2) or tp2 <= entry_ref or (tp1 is not None and tp2 < tp1)):
            tp2 = None

        return SignalResult(
            score_raw=score_raw,
            score_final=score_final,
            confidence=confidence,
            decision=str(cek.get("verdict") or "WAIT").upper(),
            regime_stock=stock_regime,
            regime_ihsg=ihsg_regime,
            vetos_active=veto_codes,
            veto_primary=veto_primary,
            pillar_scores=pillar_map,
            active_pillars=active_pillars,
            entry_ref=entry_ref,
            stop_loss=stop_loss,
            tp1=tp1,
            tp2=tp2,
            net_rr=levels.get("netRiskRewardRatio"),
        )
