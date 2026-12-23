"""Additive Shadow v2 Logger (Rule v1.2 Structural BEI + Hybrid 70% ML / 30% Rule v1.2).

Architectural guarantees:
- ZERO-TOUCH on frozen `backend/providers.py`, `backend/alpha/eval_live_v1.py`, and
  `backend/requirements.txt`.
- ZERO interference with existing `ml_shadow_predictions` table, `MlShadowCard` UI,
  FCM briefs, or production `v1` user-facing signals.
- Persists strictly point-in-time daily shadow scores into an isolated `shadow_v2_predictions`
  table inside `alpha.db`, evaluates matured outcomes with both realistic `Hold 20D`
  (primary per 5Y BEI benchmark) and `Close SL -10%` exits (next_open + 1 tick, exit - 1 tick,
  0.45% round-trip cost), and exposes read-only head-to-head live evaluation metrics.
"""

from __future__ import annotations

import datetime as dt
import json
import logging
import math
import statistics
import threading
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Mapping, Optional, Sequence

from alpha.db import get_conn, init_db, tx
from alpha.engine_adapter import compute_ihsg_regime_pit
from alpha.exit_replay import ROUNDTRIP_COST_PCT, bei_tick_size, bei_tick_size_down
from alpha.market_data import IHSG_TICKER, load_cached, normalize_symbol
from alpha.ml_shadow import compute_stock_pit_features, enrich_cross_sectional_day

log = logging.getLogger("alpha.shadow_v2")
WIB_TZ = timezone(timedelta(hours=7))

ENGINE_RULE_V1_2 = "rule_v1_2"
ENGINE_HYBRID = "hybrid_70ml_30v1_2"
VALID_SHADOW_V2_ENGINES: tuple[str, ...] = (ENGINE_RULE_V1_2, ENGINE_HYBRID)

SHADOW_V2_MIN_MATURE_N = 30
MISSING_FUNDAMENTAL_NEUTRAL_SCORE = 48.0
HYBRID_ML_WEIGHT = 0.70
HYBRID_RULE_WEIGHT = 0.30

SHADOW_V2_SCHEMA_SQL = """
CREATE TABLE IF NOT EXISTS shadow_v2_predictions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    signal_date TEXT NOT NULL,
    ticker TEXT NOT NULL,
    engine_version TEXT NOT NULL,
    raw_score REAL NOT NULL,
    veto_capped_score REAL NOT NULL,
    cs_rank_pct REAL NOT NULL,
    shadow_tier TEXT NOT NULL,
    rule_decision TEXT,
    regime_ihsg TEXT,
    market_breadth_sma50 REAL,
    exposure_multiplier REAL NOT NULL DEFAULT 1.0,
    fundamental_available INTEGER NOT NULL DEFAULT 0,
    pillar_scores_json TEXT,
    hard_vetoes_json TEXT,
    risk_flags_json TEXT,
    entry_ref REAL,
    close_sl10_ref REAL,
    v1_decision TEXT,
    v1_score_final REAL,
    ml_model_version TEXT,
    ml_cs_rank_pct REAL,
    outcome_20d REAL,
    hold20_net_pct REAL,
    excess_20d REAL,
    close_sl10_ret_20d REAL,
    outcome_status TEXT NOT NULL DEFAULT 'PENDING',
    created_at TEXT DEFAULT (datetime('now')),
    UNIQUE(signal_date, ticker, engine_version)
);
CREATE INDEX IF NOT EXISTS idx_shadow_v2_date_eng
    ON shadow_v2_predictions(engine_version, signal_date DESC, cs_rank_pct DESC);
CREATE INDEX IF NOT EXISTS idx_shadow_v2_ticker
    ON shadow_v2_predictions(ticker, engine_version, signal_date DESC);
CREATE INDEX IF NOT EXISTS idx_shadow_v2_status
    ON shadow_v2_predictions(outcome_status, engine_version);
"""

_shadow_v2_init_lock = threading.Lock()
_initialized_shadow_v2_dbs: set[tuple[str, int]] = set()


def init_shadow_v2_tables(db_path: Optional[Path | str] = None) -> None:
    path = init_db(db_path)
    resolved = str(path.resolve())
    try:
        ino = path.stat().st_ino
    except OSError:
        ino = 0
    cache_key = (resolved, ino)
    if ino and cache_key in _initialized_shadow_v2_dbs:
        return
    with _shadow_v2_init_lock:
        if ino and cache_key in _initialized_shadow_v2_dbs:
            return
        conn = get_conn(path)
        conn.executescript(SHADOW_V2_SCHEMA_SQL)
        conn.commit()
        try:
            ino = path.stat().st_ino
        except OSError:
            ino = 0
        if ino:
            _initialized_shadow_v2_dbs.add((resolved, ino))


# ---------------------------------------------------------------------------
# Pure Structural Rule v1.2 Helpers (Strictly Point-in-Time)
# ---------------------------------------------------------------------------


def calendar_weekly_sma10_bull(bars: Sequence[Mapping[str, Any]]) -> bool:
    """Aggregate daily bars into ISO (year, week) closes instead of `closes[::5]`."""
    wk_closes: list[float] = []
    cur_yw: Optional[tuple[int, int]] = None
    cur_c = 0.0
    for b in bars:
        d_raw = str(b.get("timestamp") or b.get("date") or "")[:10]
        if len(d_raw) != 10:
            continue
        try:
            iso = dt.date.fromisoformat(d_raw).isocalendar()
            yw = (int(iso[0]), int(iso[1]))
        except ValueError:
            continue
        c = float(b["close"])
        if cur_yw is None:
            cur_yw = yw
            cur_c = c
        elif yw != cur_yw:
            wk_closes.append(cur_c)
            cur_yw = yw
            cur_c = c
        else:
            cur_c = c
    if cur_yw is not None:
        wk_closes.append(cur_c)
    if len(wk_closes) < 10:
        return True
    w_sma10 = sum(wk_closes[-10:]) / 10.0
    return wk_closes[-1] > w_sma10


def _clamp(val: float, lo: float, hi: float) -> float:
    return max(lo, min(hi, float(val)))


def _safe_finite(val: Any) -> Optional[float]:
    if val is None:
        return None
    try:
        f = float(val)
    except (TypeError, ValueError):
        return None
    return f if math.isfinite(f) else None


def compute_rule_v1_2_score(
    feat: Mapping[str, Any],
    pit_bars: Sequence[Mapping[str, Any]],
    ihsg_regime: str,
    *,
    fundamental_score: Optional[float] = None,
    min_liquidity_idr: float = 500_000_000.0,
) -> dict[str, Any]:
    """Compute structural BEI Rule v1.2 pillar scores, raw score, hard vetoes, and exposure sizing.

    Key fixes vs frozen v1:
    - ISO calendar weekly SMA10 instead of `closes[::5]`.
    - Sector & IHSG relative strength replacing negatively-predictive v1 momentum.
    - Controlled low-volatility & microstructure geometry replacing inverted v1 R:R proxy.
    - Neutral conservative fallback (48.0) for missing fundamentals instead of `/ 0.85` inflation.
    - Soft risk flags adjust position `exposure_multiplier` instead of capping `raw_score` at 59;
      only hard safety vetoes (`ILLIQUID`, `ARB_DISTRESS_5D`) block the actionable tier.
    """
    reg = (ihsg_regime or "NEUTRAL").upper()
    dist20 = _safe_finite(feat.get("dist_sma20"))
    dist50 = _safe_finite(feat.get("dist_sma50"))
    dist200 = _safe_finite(feat.get("dist_sma200"))
    sma20_vs_50 = _safe_finite(feat.get("sma20_vs_sma50"))

    # 1) Pillar Trend Calendar MTF & Structure (30%)
    wk_bull = calendar_weekly_sma10_bull(pit_bars)
    t_score = 15.0
    if wk_bull:
        t_score += 30.0
    if dist200 is not None and dist200 > 0.0:
        t_score += 25.0
    if sma20_vs_50 is not None and sma20_vs_50 > 0.0:
        t_score += 15.0
    if dist50 is not None and dist50 > 0.0:
        t_score += 15.0
    t_score = round(_clamp(t_score, 0.0, 100.0), 2)

    # 2) Pillar Relative Strength & Sector Rotation (25%)
    ex20 = _safe_finite(feat.get("excess_ret_20d")) or 0.0
    svs20 = _safe_finite(feat.get("stock_vs_sector_20d")) or 0.0
    sec20 = _safe_finite(feat.get("sector_excess_20d")) or 0.0
    rs_score = round(_clamp(50.0 + 1.8 * ex20 + 1.4 * svs20 + 0.8 * sec20, 10.0, 95.0), 2)

    # 3) Pillar Bandarmologi v2 (20%)
    b2_raw = _safe_finite(feat.get("bandar_v2_score"))
    b2_score = round(_clamp(b2_raw if b2_raw is not None else 50.0, 0.0, 100.0), 2)
    climax_pen = _safe_finite(feat.get("bandar_v2_climax_penalty")) or 0.0

    # 4) Pillar Controlled Volatility & Cost/Microstructure Geometry (15%)
    atr_pct = _safe_finite(feat.get("atr14_pct"))
    atr_eff = atr_pct if atr_pct is not None else 2.5
    near_arb = _safe_finite(feat.get("near_arb_5d_count")) or 0.0
    near_ara = _safe_finite(feat.get("near_ara_5d_count")) or 0.0
    if atr_eff < 0.80:
        vol_geom = 35.0
    elif atr_eff <= 2.60:
        vol_geom = 88.0
    elif atr_eff <= 4.00:
        vol_geom = 70.0
    elif atr_eff <= 5.80:
        vol_geom = 45.0
    else:
        vol_geom = 20.0
    if near_arb > 0.0:
        vol_geom -= 25.0
    if near_ara > 0.0:
        vol_geom -= 15.0
    vol_geom = round(_clamp(vol_geom, 0.0, 100.0), 2)

    # 5) Pillar Fundamental (10%) -> real score if present, else conservative neutral 48.0
    fund_fin = _safe_finite(fundamental_score)
    if fund_fin is not None:
        fund_score = round(_clamp(fund_fin, 0.0, 100.0), 2)
        fundamental_available = True
    else:
        fund_score = MISSING_FUNDAMENTAL_NEUTRAL_SCORE
        fundamental_available = False

    raw_score = round(
        0.30 * t_score
        + 0.25 * rs_score
        + 0.20 * b2_score
        + 0.15 * vol_geom
        + 0.10 * fund_score,
        2,
    )

    # Hard safety vetoes (liquidity & ARB distress only)
    avt20 = _safe_finite(feat.get("avt20")) or 0.0
    hard_vetoes: list[str] = []
    if avt20 < min_liquidity_idr:
        hard_vetoes.append("ILLIQUID")
    if near_arb >= 1.0:
        hard_vetoes.append("ARB_DISTRESS_5D")

    # Soft risk flags -> position exposure sizing (do NOT distort ranking score)
    rsi14 = _safe_finite(feat.get("rsi14"))
    rsi_eff = rsi14 if rsi14 is not None else 50.0
    falling_knife = (
        dist50 is not None
        and dist200 is not None
        and sma20_vs_50 is not None
        and dist50 < 0.0
        and sma20_vs_50 < 0.0
        and dist200 < 0.0
    )
    risk_flags: list[str] = []
    exp_mult = 1.0 if reg == "BULLISH" else (0.75 if reg == "NEUTRAL" else 0.25)
    if reg == "BEARISH":
        risk_flags.append("IHSG_BEARISH")
    if falling_knife:
        risk_flags.append("FALLING_KNIFE")
        exp_mult *= 0.50
    if rsi_eff >= 76.0 or climax_pen > 0.0:
        risk_flags.append("OVERBOUGHT_OR_CLIMAX")
        exp_mult *= 0.70
    if dist20 is not None and dist20 > 10.0:
        risk_flags.append("OVEREXTENDED_GT10PCT_SMA20")
        exp_mult *= 0.75

    exposure_multiplier = 0.0 if hard_vetoes else round(_clamp(exp_mult, 0.05, 1.0), 4)
    veto_capped_score = min(raw_score, 59.0) if (hard_vetoes or risk_flags) else raw_score

    if hard_vetoes:
        rule_decision = "AVOID"
    elif raw_score >= 72.0:
        rule_decision = "WAIT" if reg == "BEARISH" else "BUY"
    elif raw_score >= 60.0:
        rule_decision = "WAIT" if reg == "BEARISH" else "ACCUMULATE"
    elif raw_score >= 45.0:
        rule_decision = "WAIT"
    else:
        rule_decision = "AVOID"

    return {
        "raw_score": raw_score,
        "veto_capped_score": veto_capped_score,
        "rule_decision": rule_decision,
        "hard_vetoes": hard_vetoes,
        "risk_flags": risk_flags,
        "exposure_multiplier": exposure_multiplier,
        "fundamental_available": fundamental_available,
        "weekly_sma10_bull": wk_bull,
        "pillar_scores": {
            "trend_cal": t_score,
            "rs_sector": rs_score,
            "bandar_v2": b2_score,
            "vol_geom": vol_geom,
            "fundamental": fund_score,
        },
    }


def _assign_cs_percentiles(values: Sequence[float]) -> list[float]:
    """Tie-aware cross-sectional percentile ranks in [0.0, 1.0]."""
    n = len(values)
    if n == 0:
        return []
    if n == 1:
        return [0.5]
    indexed = sorted(enumerate(values), key=lambda pair: pair[1])
    ranks = [0.0] * n
    i = 0
    while i < n:
        j = i
        while j + 1 < n and indexed[j + 1][1] == indexed[i][1]:
            j += 1
        avg_pct = 0.5 * (i + j) / (n - 1)
        for k in range(i, j + 1):
            ranks[indexed[k][0]] = round(avg_pct, 6)
        i = j + 1
    return ranks


def _assign_shadow_v2_tier(
    cs_rank_pct: float,
    regime_ihsg: str,
    hard_vetoes: Sequence[str],
) -> str:
    if hard_vetoes:
        return "BLOCKED"
    reg = (regime_ihsg or "NEUTRAL").upper()
    if cs_rank_pct >= 0.90:
        return "TOP_ALPHA_DEFENSIVE" if reg == "BEARISH" else "TOP_ALPHA"
    if cs_rank_pct >= 0.70:
        return "WATCH"
    if cs_rank_pct >= 0.30:
        return "NEUTRAL"
    return "AVOID"


# ---------------------------------------------------------------------------
# Daily Scoring Runner & Outcome Backfiller
# ---------------------------------------------------------------------------


def _extract_v1_live_metadata(
    conn: Any,
    target_date: str,
) -> dict[str, dict[str, Any]]:
    """Read-only lookup of v1 live signals & fundamental pillar score from `signal_log`."""
    out: dict[str, dict[str, Any]] = {}
    try:
        rows = conn.execute(
            """
            SELECT ticker, decision, score_final, pillar_scores
            FROM signal_log
            WHERE signal_date=? AND source='LIVE' AND engine_version='v1'
            """,
            (target_date,),
        ).fetchall()
    except Exception:
        return out

    for sr in rows:
        fund_val: Optional[float] = None
        raw_ps = sr["pillar_scores"]
        if raw_ps:
            try:
                parsed = json.loads(raw_ps)
                if isinstance(parsed, dict):
                    fund_val = _safe_finite(parsed.get("fundamental"))
            except Exception:
                fund_val = None
        out[str(sr["ticker"])] = {
            "v1_decision": sr["decision"],
            "v1_score_final": _safe_finite(sr["score_final"]),
            "fundamental_score": fund_val,
        }
    return out


def _extract_ml_shadow_ranks(
    conn: Any,
    target_date: str,
) -> dict[str, tuple[str, float]]:
    """Read-only lookup of ML Shadow v2.1 cross-sectional percentiles for `target_date`."""
    out: dict[str, tuple[str, float]] = {}
    try:
        exists = conn.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='ml_shadow_predictions'"
        ).fetchone()
        if not exists:
            return out
        rows = conn.execute(
            """
            SELECT ticker, model_version, cs_rank_pct
            FROM ml_shadow_predictions
            WHERE signal_date=?
            ORDER BY id ASC
            """,
            (target_date,),
        ).fetchall()
    except Exception:
        return out

    for r in rows:
        pct = _safe_finite(r["cs_rank_pct"])
        if pct is not None:
            out[str(r["ticker"])] = (str(r["model_version"]), pct)
    return out


_UPSERT_SHADOW_V2_SQL = """
INSERT INTO shadow_v2_predictions
(signal_date, ticker, engine_version, raw_score, veto_capped_score, cs_rank_pct,
 shadow_tier, rule_decision, regime_ihsg, market_breadth_sma50, exposure_multiplier,
 fundamental_available, pillar_scores_json, hard_vetoes_json, risk_flags_json,
 entry_ref, close_sl10_ref, v1_decision, v1_score_final, ml_model_version, ml_cs_rank_pct)
VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
ON CONFLICT(signal_date, ticker, engine_version) DO UPDATE SET
    raw_score = excluded.raw_score,
    veto_capped_score = excluded.veto_capped_score,
    cs_rank_pct = excluded.cs_rank_pct,
    shadow_tier = excluded.shadow_tier,
    rule_decision = excluded.rule_decision,
    regime_ihsg = excluded.regime_ihsg,
    market_breadth_sma50 = excluded.market_breadth_sma50,
    exposure_multiplier = excluded.exposure_multiplier,
    fundamental_available = excluded.fundamental_available,
    pillar_scores_json = excluded.pillar_scores_json,
    hard_vetoes_json = excluded.hard_vetoes_json,
    risk_flags_json = excluded.risk_flags_json,
    entry_ref = excluded.entry_ref,
    close_sl10_ref = excluded.close_sl10_ref,
    v1_decision = excluded.v1_decision,
    v1_score_final = excluded.v1_score_final,
    ml_model_version = excluded.ml_model_version,
    ml_cs_rank_pct = excluded.ml_cs_rank_pct
"""


def run_shadow_v2_scoring(
    tickers: Sequence[str],
    *,
    db_path: Optional[Path | str] = None,
    min_liquidity_idr: float = 500_000_000.0,
) -> dict[str, Any]:
    """Score latest cached bars for `tickers` with `rule_v1_2` and `hybrid_70ml_30v1_2`.

    Strictly additive: reads cached OHLCV bars, read-only `signal_log` fundamentals, and
    read-only `ml_shadow_predictions`, then upserts into `shadow_v2_predictions`.
    """
    init_shadow_v2_tables(db_path)

    ihsg_bars = load_cached(IHSG_TICKER, db_path=db_path, min_bars=60)
    if not ihsg_bars or len(ihsg_bars) < 60:
        return {"status": "IHSG_UNAVAILABLE", "rule_v1_2_scored": 0, "hybrid_scored": 0}

    latest_ihsg_date = str(ihsg_bars[-1]["timestamp"])[:10]
    _, ihsg_regime = compute_ihsg_regime_pit(ihsg_bars)

    day_rows: list[dict[str, Any]] = []
    bars_by_ticker: dict[str, list[dict[str, Any]]] = {}
    seen: set[str] = set()
    for raw_t in tickers:
        tk = normalize_symbol(raw_t)
        if tk == IHSG_TICKER or tk in seen:
            continue
        seen.add(tk)
        bars = load_cached(tk, db_path=db_path, min_bars=60)
        if not bars or len(bars) < 60:
            continue
        as_of = str(bars[-1]["timestamp"])[:10]
        if as_of < latest_ihsg_date:
            try:
                gap = (
                    datetime.strptime(latest_ihsg_date, "%Y-%m-%d")
                    - datetime.strptime(as_of, "%Y-%m-%d")
                ).days
                if gap > 5:
                    continue
            except ValueError:
                pass
        ihsg_pit = [b for b in ihsg_bars if str(b["timestamp"])[:10] <= as_of]
        feat = compute_stock_pit_features(tk, as_of, bars, ihsg_pit)
        if feat is None or float(feat.get("avt20") or 0.0) < min_liquidity_idr:
            continue
        day_rows.append(feat)
        bars_by_ticker[tk] = [b for b in bars if str(b["timestamp"])[:10] <= as_of]

    if not day_rows:
        return {"status": "NO_ELIGIBLE_TICKERS", "rule_v1_2_scored": 0, "hybrid_scored": 0}

    target_date = max(str(r["trade_date"]) for r in day_rows)
    day_rows = [r for r in day_rows if r["trade_date"] == target_date]
    day_rows, breadth_sma50 = enrich_cross_sectional_day(day_rows)

    conn = get_conn(db_path)
    v1_meta_map = _extract_v1_live_metadata(conn, target_date)
    ml_rank_map = _extract_ml_shadow_ranks(conn, target_date)

    # 1) Score every eligible ticker with Rule v1.2
    rule_items: list[dict[str, Any]] = []
    with_fundamentals = 0
    for r in day_rows:
        tk = str(r["ticker"])
        v1_meta = v1_meta_map.get(tk) or {}
        eval_res = compute_rule_v1_2_score(
            r,
            bars_by_ticker.get(tk) or [],
            ihsg_regime,
            fundamental_score=v1_meta.get("fundamental_score"),
            min_liquidity_idr=min_liquidity_idr,
        )
        if eval_res["fundamental_available"]:
            with_fundamentals += 1
        rule_items.append({"row": r, "eval": eval_res, "v1_meta": v1_meta})

    rule_cs_pcts = _assign_cs_percentiles([it["eval"]["raw_score"] for it in rule_items])
    rows_to_upsert: list[tuple[Any, ...]] = []
    hybrid_candidates: list[dict[str, Any]] = []

    for item, r_cs_pct in zip(rule_items, rule_cs_pcts):
        r = item["row"]
        ev = item["eval"]
        v1_meta = item["v1_meta"]
        tk = str(r["ticker"])
        close_px = float(r["close"])
        sl10_ref = round(close_px * 0.90, 2)
        ml_pair = ml_rank_map.get(tk)
        ml_ver = ml_pair[0] if ml_pair else None
        ml_pct = ml_pair[1] if ml_pair else None
        tier = _assign_shadow_v2_tier(r_cs_pct, ihsg_regime, ev["hard_vetoes"])

        rows_to_upsert.append(
            (
                target_date,
                tk,
                ENGINE_RULE_V1_2,
                ev["raw_score"],
                ev["veto_capped_score"],
                r_cs_pct,
                tier,
                ev["rule_decision"],
                ihsg_regime,
                breadth_sma50,
                ev["exposure_multiplier"],
                1 if ev["fundamental_available"] else 0,
                json.dumps(ev["pillar_scores"], ensure_ascii=False),
                json.dumps(ev["hard_vetoes"], ensure_ascii=False),
                json.dumps(ev["risk_flags"], ensure_ascii=False),
                close_px,
                sl10_ref,
                v1_meta.get("v1_decision"),
                v1_meta.get("v1_score_final"),
                ml_ver,
                ml_pct,
            )
        )
        item["rule_cs_pct"] = r_cs_pct
        item["tier"] = tier
        if ml_pair is not None:
            hybrid_raw = round(HYBRID_ML_WEIGHT * ml_pair[1] + HYBRID_RULE_WEIGHT * r_cs_pct, 6)
            hybrid_candidates.append(
                {
                    "row": r,
                    "eval": ev,
                    "v1_meta": v1_meta,
                    "rule_cs_pct": r_cs_pct,
                    "ml_model_version": ml_pair[0],
                    "ml_cs_pct": ml_pair[1],
                    "hybrid_raw": hybrid_raw,
                }
            )

    # 2) Score Hybrid 70% ML + 30% Rule v1.2 for tickers present in both engines on target_date
    hybrid_cs_pcts = _assign_cs_percentiles([it["hybrid_raw"] for it in hybrid_candidates])
    for item, h_cs_pct in zip(hybrid_candidates, hybrid_cs_pcts):
        r = item["row"]
        ev = item["eval"]
        v1_meta = item["v1_meta"]
        tk = str(r["ticker"])
        close_px = float(r["close"])
        sl10_ref = round(close_px * 0.90, 2)
        h_raw = item["hybrid_raw"]
        h_capped = min(h_raw, 0.59) if (ev["hard_vetoes"] or ev["risk_flags"]) else h_raw
        tier = _assign_shadow_v2_tier(h_cs_pct, ihsg_regime, ev["hard_vetoes"])
        h_pillars = {
            "ml_cs_pct": round(item["ml_cs_pct"], 6),
            "rule_v1_2_cs_pct": round(item["rule_cs_pct"], 6),
            "ml_weight": HYBRID_ML_WEIGHT,
            "rule_weight": HYBRID_RULE_WEIGHT,
        }
        rows_to_upsert.append(
            (
                target_date,
                tk,
                ENGINE_HYBRID,
                h_raw,
                h_capped,
                h_cs_pct,
                tier,
                ev["rule_decision"],
                ihsg_regime,
                breadth_sma50,
                ev["exposure_multiplier"],
                1 if ev["fundamental_available"] else 0,
                json.dumps(h_pillars, ensure_ascii=False),
                json.dumps(ev["hard_vetoes"], ensure_ascii=False),
                json.dumps(ev["risk_flags"], ensure_ascii=False),
                close_px,
                sl10_ref,
                v1_meta.get("v1_decision"),
                v1_meta.get("v1_score_final"),
                item["ml_model_version"],
                item["ml_cs_pct"],
            )
        )
        item["hybrid_cs_pct"] = h_cs_pct
        item["tier"] = tier

    with tx(db_path) as cx:
        cx.executemany(_UPSERT_SHADOW_V2_SQL, rows_to_upsert)

    backfilled = backfill_shadow_v2_outcomes(db_path=db_path)

    top_rule = sorted(
        rule_items,
        key=lambda x: (x["eval"]["raw_score"], float(x["row"].get("avt20") or 0.0), x["row"]["ticker"]),
        reverse=True,
    )[:5]
    top_hybrid = sorted(
        hybrid_candidates,
        key=lambda x: (x["hybrid_raw"], float(x["row"].get("avt20") or 0.0), x["row"]["ticker"]),
        reverse=True,
    )[:5]

    return {
        "status": "OK",
        "shadow_only": True,
        "frozen_v1_untouched": True,
        "signal_date": target_date,
        "regime_ihsg": ihsg_regime,
        "market_breadth_sma50": breadth_sma50,
        "rule_v1_2_scored": len(rule_items),
        "hybrid_scored": len(hybrid_candidates),
        "ml_available": len(ml_rank_map) > 0,
        "with_fundamentals": with_fundamentals,
        "outcomes_matured": backfilled.get("updated", 0),
        "top5_rule_v1_2": [
            {
                "ticker": it["row"]["ticker"],
                "rawScore": it["eval"]["raw_score"],
                "csRankPct": round(it["rule_cs_pct"] * 100.0, 1),
                "shadowTier": it["tier"],
            }
            for it in top_rule
        ],
        "top5_hybrid": [
            {
                "ticker": it["row"]["ticker"],
                "hybridScore": round(it["hybrid_raw"] * 100.0, 1),
                "csRankPct": round(it["hybrid_cs_pct"] * 100.0, 1),
                "shadowTier": it["tier"],
            }
            for it in top_hybrid
        ],
    }


def backfill_shadow_v2_outcomes(db_path: Optional[Path | str] = None) -> dict[str, int]:
    """Fill mature 20-day Hold 20D net, Close SL -10% net, and excess-vs-IHSG returns."""
    init_shadow_v2_tables(db_path)
    conn = get_conn(db_path)
    pending = conn.execute(
        """
        SELECT id, signal_date, ticker
        FROM shadow_v2_predictions
        WHERE outcome_status='PENDING'
        ORDER BY signal_date ASC
        """
    ).fetchall()
    if not pending:
        return {"updated": 0}

    ihsg_bars = load_cached(IHSG_TICKER, db_path=db_path, min_bars=25) or []
    ihsg_by_d = {str(b["timestamp"])[:10]: i for i, b in enumerate(ihsg_bars)}
    price_cache: dict[str, list[dict[str, Any]]] = {}
    updates: list[tuple[float, float, float, float, int]] = []

    for row in pending:
        tk = str(row["ticker"])
        sd = str(row["signal_date"])[:10]
        if tk not in price_cache:
            price_cache[tk] = load_cached(tk, db_path=db_path, min_bars=25) or []
        bars = price_cache[tk]
        fut = [b for b in bars if str(b["timestamp"])[:10] > sd]
        if len(fut) < 20:
            continue
        past = [b for b in bars if str(b["timestamp"])[:10] <= sd]
        if not past:
            continue
        c0 = _safe_finite(past[-1].get("close"))
        c20 = _safe_finite(fut[19].get("close"))
        if c0 is None or c20 is None or c0 <= 0 or c20 <= 0:
            continue
        out20 = ((c20 / c0) - 1.0) * 100.0

        exc20 = None
        i0 = ihsg_by_d.get(sd)
        end_d = str(fut[19].get("timestamp", ""))[:10]
        i20 = ihsg_by_d.get(end_d) if end_d else None
        if i20 is None and i0 is not None and i0 + 20 < len(ihsg_bars):
            i20 = i0 + 20
        if i0 is not None and i20 is not None:
            ic0 = _safe_finite(ihsg_bars[i0].get("close"))
            ic20 = _safe_finite(ihsg_bars[i20].get("close"))
            if ic0 is not None and ic20 is not None and ic0 > 0 and ic20 > 0:
                ihsg_ret = ((ic20 / ic0) - 1.0) * 100.0
                exc20 = out20 - ihsg_ret

        # Realistic BEI entry: next_open + 1 tick; exit - 1 tick; round-trip cost 0.45%
        nxt_o = _safe_finite(fut[0].get("open"))
        entry = nxt_o + bei_tick_size(nxt_o) if (nxt_o is not None and nxt_o > 0) else c0

        # Primary exit per 5Y benchmark: Hold 20D time-stop
        slip_hold_exit = max(1.0, c20 - bei_tick_size_down(c20))
        hold20_net = ((slip_hold_exit / entry) - 1.0) * 100.0 - ROUNDTRIP_COST_PCT

        # Secondary exit: Close-based SL -10% (exit T+1 open on close <= SL; day 20 exits at close)
        sl_exit_px = c20
        sl_px = entry * 0.90
        for d_i, b in enumerate(fut[:20]):
            b_close = _safe_finite(b.get("close"))
            if b_close is not None and b_close <= sl_px:
                if d_i < 19:
                    nxt_sl_o = _safe_finite(fut[d_i + 1].get("open"))
                    sl_exit_px = nxt_sl_o if (nxt_sl_o is not None and nxt_sl_o > 0) else b_close
                else:
                    sl_exit_px = b_close
                break
        slip_sl_exit = max(1.0, sl_exit_px - bei_tick_size_down(sl_exit_px))
        sl10_ret = ((slip_sl_exit / entry) - 1.0) * 100.0 - ROUNDTRIP_COST_PCT

        updates.append(
            (
                round(out20, 4),
                round(hold20_net, 4),
                round(exc20, 4) if exc20 is not None else None,
                round(sl10_ret, 4),
                int(row["id"]),
            )
        )

    if updates:
        with tx(db_path) as cx:
            cx.executemany(
                """
                UPDATE shadow_v2_predictions
                SET outcome_20d=?, hold20_net_pct=?, excess_20d=?, close_sl10_ret_20d=?, outcome_status='DONE'
                WHERE id=?
                """,
                updates,
            )
    return {"updated": len(updates)}


# ---------------------------------------------------------------------------
# Pure-Python Read Queries & Live Head-to-Head Evaluation
# ---------------------------------------------------------------------------


def _avg_ranks(vals: Sequence[float]) -> list[float]:
    n = len(vals)
    indexed = sorted(enumerate(vals), key=lambda p: p[1])
    out = [0.0] * n
    i = 0
    while i < n:
        j = i
        while j + 1 < n and indexed[j + 1][1] == indexed[i][1]:
            j += 1
        avg_r = 0.5 * (i + j) + 1.0
        for k in range(i, j + 1):
            out[indexed[k][0]] = avg_r
        i = j + 1
    return out


def _spearman_corr(xs: Sequence[float], ys: Sequence[float]) -> Optional[float]:
    if len(xs) != len(ys) or len(xs) < 5:
        return None
    rx = _avg_ranks(xs)
    ry = _avg_ranks(ys)
    mx = statistics.mean(rx)
    my = statistics.mean(ry)
    dx = [a - mx for a in rx]
    dy = [b - my for b in ry]
    den_x = math.sqrt(sum(a * a for a in dx))
    den_y = math.sqrt(sum(b * b for b in dy))
    if den_x <= 1e-12 or den_y <= 1e-12:
        return None
    return sum(a * b for a, b in zip(dx, dy)) / (den_x * den_y)


def _daily_rank_ic(rows: Sequence[Mapping[str, Any]], score_key: str, target_key: str) -> dict[str, Any]:
    by_date: dict[str, list[tuple[float, float]]] = {}
    for r in rows:
        sc = _safe_finite(r.get(score_key))
        tg = _safe_finite(r.get(target_key))
        if sc is not None and tg is not None:
            by_date.setdefault(str(r["signal_date"]), []).append((sc, tg))
    ics: list[float] = []
    for pairs in by_date.values():
        if len(pairs) < 5:
            continue
        corr = _spearman_corr([p[0] for p in pairs], [p[1] for p in pairs])
        if corr is not None:
            ics.append(corr)
    if not ics:
        return {"matureDates": 0, "meanRankIc": None, "icPosRatePct": None}
    return {
        "matureDates": len(ics),
        "meanRankIc": round(statistics.mean(ics), 4),
        "icPosRatePct": round(100.0 * sum(1 for c in ics if c > 0) / len(ics), 1),
    }


def _trade_metrics(rets: Sequence[float]) -> dict[str, Optional[float]]:
    if not rets:
        return {"winRatePct": None, "meanRetPct": None, "profitFactor": None}
    wins = [x for x in rets if x > 0]
    losses = [abs(x) for x in rets if x <= 0]
    return {
        "winRatePct": round(100.0 * len(wins) / len(rets), 2),
        "meanRetPct": round(statistics.mean(rets), 4),
        "profitFactor": round(sum(wins) / max(sum(losses), 1e-9), 3),
    }


def _parse_json_safe(raw: Any, default: Any) -> Any:
    if not raw:
        return default
    try:
        return json.loads(raw)
    except Exception:
        return default


def _format_shadow_v2_row(r: Mapping[str, Any]) -> dict[str, Any]:
    return {
        "ticker": r["ticker"],
        "signalDate": r["signal_date"],
        "engineVersion": r["engine_version"],
        "rawScore": r["raw_score"],
        "vetoCappedScore": r["veto_capped_score"],
        "csRankPct": round(float(r["cs_rank_pct"]) * 100.0, 1),
        "shadowTier": r["shadow_tier"],
        "ruleDecision": r["rule_decision"],
        "regimeIhsg": r["regime_ihsg"],
        "marketBreadthSma50": r["market_breadth_sma50"],
        "exposureMultiplier": r["exposure_multiplier"],
        "fundamentalAvailable": bool(r["fundamental_available"]),
        "pillarScores": _parse_json_safe(r["pillar_scores_json"], {}),
        "hardVetoes": _parse_json_safe(r["hard_vetoes_json"], []),
        "riskFlags": _parse_json_safe(r["risk_flags_json"], []),
        "entryRef": r["entry_ref"],
        "closeSl10Ref": r["close_sl10_ref"],
        "v1Decision": r["v1_decision"],
        "v1ScoreFinal": r["v1_score_final"],
        "mlModelVersion": r["ml_model_version"],
        "mlCsRankPct": round(float(r["ml_cs_rank_pct"]) * 100.0, 1) if r["ml_cs_rank_pct"] is not None else None,
        "outcomeStatus": r["outcome_status"],
        "outcome20d": r["outcome_20d"],
        "hold20NetPct": r["hold20_net_pct"],
        "excess20d": r["excess_20d"],
        "closeSl10Ret20d": r["close_sl10_ret_20d"],
    }


def get_shadow_v2_rankings(
    *,
    engine: str = ENGINE_HYBRID,
    signal_date: Optional[str] = None,
    limit: int = 20,
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    if engine not in VALID_SHADOW_V2_ENGINES:
        raise ValueError(f"Unsupported engine '{engine}'. Must be one of {VALID_SHADOW_V2_ENGINES}")
    init_shadow_v2_tables(db_path)
    conn = get_conn(db_path)
    target_date = signal_date
    if not target_date or target_date.lower() == "latest":
        row = conn.execute(
            "SELECT MAX(signal_date) AS d FROM shadow_v2_predictions WHERE engine_version=?",
            (engine,),
        ).fetchone()
        target_date = row["d"] if (row and row["d"]) else None
    if not target_date:
        return {
            "status": "EMPTY",
            "shadowOnly": True,
            "frozenV1Untouched": True,
            "engineVersion": engine,
            "signalDate": None,
            "count": 0,
            "rankings": [],
        }

    rows = conn.execute(
        """
        SELECT * FROM shadow_v2_predictions
        WHERE engine_version=? AND signal_date=?
        ORDER BY cs_rank_pct DESC, raw_score DESC, ticker ASC
        LIMIT ?
        """,
        (engine, target_date, max(1, min(200, limit))),
    ).fetchall()
    items = [_format_shadow_v2_row(r) for r in rows]
    return {
        "status": "OK",
        "shadowOnly": True,
        "frozenV1Untouched": True,
        "engineVersion": engine,
        "signalDate": target_date,
        "count": len(items),
        "rankings": items,
    }


def get_shadow_v2_ticker(
    ticker: str,
    *,
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    init_shadow_v2_tables(db_path)
    tk = normalize_symbol(ticker)
    conn = get_conn(db_path)
    engines_out: dict[str, Optional[dict[str, Any]]] = {}
    for eng in VALID_SHADOW_V2_ENGINES:
        r = conn.execute(
            """
            SELECT * FROM shadow_v2_predictions
            WHERE ticker=? AND engine_version=?
            ORDER BY signal_date DESC
            LIMIT 1
            """,
            (tk, eng),
        ).fetchone()
        engines_out[eng] = _format_shadow_v2_row(r) if r else None

    found = any(v is not None for v in engines_out.values())
    return {
        "status": "OK" if found else "NOT_FOUND",
        "shadowOnly": True,
        "frozenV1Untouched": True,
        "ticker": tk,
        "predictions": engines_out,
    }


def _summarize_shadow_v2_engine(conn: Any, engine: str) -> dict[str, Any]:
    total = int(
        conn.execute(
            "SELECT COUNT(*) FROM shadow_v2_predictions WHERE engine_version=?",
            (engine,),
        ).fetchone()[0]
    )
    distinct_days = int(
        conn.execute(
            "SELECT COUNT(DISTINCT signal_date) FROM shadow_v2_predictions WHERE engine_version=?",
            (engine,),
        ).fetchone()[0]
    )
    latest_date = conn.execute(
        "SELECT MAX(signal_date) FROM shadow_v2_predictions WHERE engine_version=?",
        (engine,),
    ).fetchone()[0]
    with_fund = int(
        conn.execute(
            "SELECT COUNT(*) FROM shadow_v2_predictions WHERE engine_version=? AND fundamental_available=1",
            (engine,),
        ).fetchone()[0]
    )
    mature_rows = [
        dict(r)
        for r in conn.execute(
            """
            SELECT * FROM shadow_v2_predictions
            WHERE engine_version=? AND outcome_status='DONE'
            ORDER BY signal_date ASC
            """,
            (engine,),
        ).fetchall()
    ]

    top_mature = [
        r
        for r in mature_rows
        if float(r["cs_rank_pct"]) >= 0.90 and r["shadow_tier"] != "BLOCKED"
    ]
    ic_stats = _daily_rank_ic(mature_rows, "raw_score", "excess_20d")
    hold20_m = _trade_metrics(
        [float(r["hold20_net_pct"]) for r in top_mature if r["hold20_net_pct"] is not None]
    )
    sl10_m = _trade_metrics(
        [float(r["close_sl10_ret_20d"]) for r in top_mature if r["close_sl10_ret_20d"] is not None]
    )
    exc_vals = [float(r["excess_20d"]) for r in top_mature if r["excess_20d"] is not None]

    return {
        "engineVersion": engine,
        "totalPredictionsLogged": total,
        "distinctTradingDays": distinct_days,
        "latestSignalDate": latest_date,
        "withFundamentalsCount": with_fund,
        "liveEvaluation": {
            "matureRows": len(mature_rows),
            "matureDates": ic_stats["matureDates"],
            "meanRankIc": ic_stats["meanRankIc"],
            "icPosRatePct": ic_stats["icPosRatePct"],
            "matureTopAlphaTrades": len(top_mature),
            "minRequiredForGate": SHADOW_V2_MIN_MATURE_N,
            "gateReady": len(top_mature) >= SHADOW_V2_MIN_MATURE_N,
            "topAlphaHold20WinRatePct": hold20_m["winRatePct"],
            "topAlphaHold20MeanRetPct": hold20_m["meanRetPct"],
            "topAlphaHold20ProfitFactor": hold20_m["profitFactor"],
            "topAlphaSl10WinRatePct": sl10_m["winRatePct"],
            "topAlphaSl10MeanRetPct": sl10_m["meanRetPct"],
            "topAlphaSl10ProfitFactor": sl10_m["profitFactor"],
            "topAlphaMeanExcess20dPct": round(statistics.mean(exc_vals), 4) if exc_vals else None,
        },
    }


def _build_head_to_head_live_summary(conn: Any, engines_map: Mapping[str, dict[str, Any]]) -> dict[str, Any]:
    summary: dict[str, Any] = {}

    # Read-only v1 frozen live summary from signal_log
    try:
        v1_mature = [
            dict(r)
            for r in conn.execute(
                """
                SELECT signal_date, score_final, excess_20d, outcome_20d, decision
                FROM signal_log
                WHERE source='LIVE' AND engine_version='v1' AND outcome_status='DONE'
                """
            ).fetchall()
        ]
        v1_ic = _daily_rank_ic(v1_mature, "score_final", "excess_20d")
        v1_buys = [r for r in v1_mature if str(r.get("decision") or "").upper() == "BUY"]
        v1_exc = [float(r["excess_20d"]) for r in v1_buys if r.get("excess_20d") is not None]
        summary["v1_frozen"] = {
            "matureRows": len(v1_mature),
            "matureDates": v1_ic["matureDates"],
            "meanRankIc": v1_ic["meanRankIc"],
            "icPosRatePct": v1_ic["icPosRatePct"],
            "matureActionableTrades": len(v1_buys),
            "actionableMeanExcess20dPct": round(statistics.mean(v1_exc), 4) if v1_exc else None,
        }
    except Exception:
        summary["v1_frozen"] = {"matureRows": 0, "meanRankIc": None}

    # Read-only ML Shadow v2.1 live summary from ml_shadow_predictions
    try:
        exists = conn.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='ml_shadow_predictions'"
        ).fetchone()
        ml_mature = (
            [
                dict(r)
                for r in conn.execute(
                    """
                    SELECT signal_date, raw_rank_score, cs_rank_pct, excess_20d, close_sl10_ret_20d
                    FROM ml_shadow_predictions
                    WHERE outcome_status='DONE'
                    """
                ).fetchall()
            ]
            if exists
            else []
        )
        ml_ic = _daily_rank_ic(ml_mature, "raw_rank_score", "excess_20d")
        ml_top = [r for r in ml_mature if float(r["cs_rank_pct"]) >= 0.90]
        ml_exc = [float(r["excess_20d"]) for r in ml_top if r.get("excess_20d") is not None]
        summary["ml_shadow_v2_1"] = {
            "matureRows": len(ml_mature),
            "matureDates": ml_ic["matureDates"],
            "meanRankIc": ml_ic["meanRankIc"],
            "icPosRatePct": ml_ic["icPosRatePct"],
            "matureActionableTrades": len(ml_top),
            "actionableMeanExcess20dPct": round(statistics.mean(ml_exc), 4) if ml_exc else None,
        }
    except Exception:
        summary["ml_shadow_v2_1"] = {"matureRows": 0, "meanRankIc": None}

    for eng in VALID_SHADOW_V2_ENGINES:
        ev = engines_map[eng]["liveEvaluation"]
        summary[eng] = {
            "matureRows": ev["matureRows"],
            "matureDates": ev["matureDates"],
            "meanRankIc": ev["meanRankIc"],
            "icPosRatePct": ev["icPosRatePct"],
            "matureActionableTrades": ev["matureTopAlphaTrades"],
            "actionableMeanExcess20dPct": ev["topAlphaMeanExcess20dPct"],
            "topAlphaHold20MeanRetPct": ev["topAlphaHold20MeanRetPct"],
        }
    return summary


def get_shadow_v2_report(*, db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Return live Shadow v2 health, per-engine progress, and head-to-head comparison."""
    init_shadow_v2_tables(db_path)
    conn = get_conn(db_path)
    engines_map = {eng: _summarize_shadow_v2_engine(conn, eng) for eng in VALID_SHADOW_V2_ENGINES}
    h2h = _build_head_to_head_live_summary(conn, engines_map)
    return {
        "status": "OK",
        "shadowOnly": True,
        "frozenV1Untouched": True,
        "primaryExitRule": "HOLD_20D_NEXT_OPEN_PLUS_1TICK",
        "engines": engines_map,
        "headToHeadLive": h2h,
        "caveats": [
            "Shadow logging only; tidak mengubah sinyal produksi v1 yang tampil di aplikasi.",
            "Ambang rule_v1_2 disusun dengan pengamatan data historis BEI 5 tahun (potensi bias in-sample); wajib menunggu bukti live matang (N >= 30) sebelum promosi.",
        ],
        "checkedAtWib": datetime.now(WIB_TZ).isoformat(timespec="seconds"),
    }
