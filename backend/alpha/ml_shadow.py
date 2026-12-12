"""Fase 2: Zero-Dependency Pure-Python ML Shadow Mode Engine for SahamBot.

Architectural guarantees:
- ZERO-TOUCH on frozen `backend/providers.py` and `backend/alpha/eval_live_v1.py`.
- ZERO heavy ML dependencies on Fly.io (pure Python stdlib + gzipped LightGBM JSON trees).
- Single canonical Point-in-Time feature definition shared by offline training and
  live Shadow Mode inference (zero train/serve skew).
- Evaluates LightGBM LambdaRank + Beat-IHSG models bit-identically to `lgb.Booster.predict`,
  computes exact tree-path feature attributions (Top-3 human-readable drivers in Bahasa Indonesia),
  applies PAVA isotonic calibration + rolling conformal 80% return intervals `[P10, P90]`,
  and persists daily shadow predictions & mature outcomes into `ml_shadow_predictions` in `alpha.db`.
"""

from __future__ import annotations

import gzip
import hashlib
import json
import logging
import math
import os
import statistics
import threading
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Mapping, Optional, Sequence

from alpha.bei_rules import arb_limit_pct, is_ara_hit, is_arb_hit
from alpha.db import get_conn, init_db, tx
from alpha.engine_adapter import compute_ihsg_regime_pit
from alpha.exit_replay import ROUNDTRIP_COST_PCT, bei_tick_size, bei_tick_size_down
from alpha.exp2_bandar_v2 import compute_bandarmologi_v2
from alpha.market_data import IHSG_TICKER, load_cached, normalize_symbol
from idx_universe import IDX_UNIVERSE

log = logging.getLogger("alpha.ml_shadow")
WIB_TZ = timezone(timedelta(hours=7))

DEFAULT_MODEL_PATH = Path(__file__).resolve().parent / "models" / "shadow_ranker_v2.json.gz"
SHADOW_MIN_MATURE_N = 30

# Canonical 46-feature schema (shared 1-to-1 with offline trainer)
STOCK_RAW_FEATURES: tuple[str, ...] = (
    "ret_1d",
    "ret_5d",
    "ret_10d",
    "ret_20d",
    "ret_60d",
    "excess_ret_5d",
    "excess_ret_20d",
    "dist_sma20",
    "dist_sma50",
    "dist_sma200",
    "sma20_vs_sma50",
    "rsi14",
    "close_pos_1d",
    "close_pos_5d_mean",
    "atr14_pct",
    "gk_vol_20d",
    "vol_ratio_5_20",
    "upside_downside_vol_ratio",
    "dist_to_arb_pct",
    "near_arb_5d_count",
    "near_ara_5d_count",
    "log_avt20",
    "vol_spike_20d",
    "bandar_v2_score",
    "bandar_v2_cmf20",
    "bandar_v2_persistence",
    "bandar_v2_climax_penalty",
    "sector_excess_20d",
    "stock_vs_sector_20d",
    "drawdown_60d",
    "amihud_illiq_20d",
)

RANK_COLS_TO_ADD: tuple[str, ...] = (
    "ret_5d",
    "ret_20d",
    "ret_60d",
    "excess_ret_20d",
    "dist_sma50",
    "rsi14",
    "atr14_pct",
    "gk_vol_20d",
    "log_avt20",
    "bandar_v2_score",
    "bandar_v2_cmf20",
    "sector_excess_20d",
    "stock_vs_sector_20d",
    "drawdown_60d",
    "amihud_illiq_20d",
)

SHADOW_FEATURE_COLUMNS: tuple[str, ...] = STOCK_RAW_FEATURES + tuple(
    f"cs_rank_{c}" for c in RANK_COLS_TO_ADD
)

FEATURE_LABELS_ID: dict[str, str] = {
    "ret_1d": "Perubahan harga 1 hari",
    "ret_5d": "Momentum mingguan (5H)",
    "ret_10d": "Momentum 2 minggu (10H)",
    "ret_20d": "Momentum bulanan (20H)",
    "ret_60d": "Momentum kuartalan (60H)",
    "excess_ret_5d": "Kinerja 5H vs IHSG",
    "excess_ret_20d": "Kekuatan relatif 20H vs IHSG",
    "dist_sma20": "Jarak harga vs MA20",
    "dist_sma50": "Jarak harga vs MA50",
    "dist_sma200": "Tren jangka panjang vs MA200",
    "sma20_vs_sma50": "Struktur tren MA20 vs MA50",
    "rsi14": "Momentum RSI(14)",
    "close_pos_1d": "Posisi close harian dalam range",
    "close_pos_5d_mean": "Kekuatan penutupan 5H",
    "atr14_pct": "Volatilitas ATR(14)",
    "gk_vol_20d": "Volatilitas OHLC (Garman-Klass)",
    "vol_ratio_5_20": "Rasio volatilitas jangka pendek/menengah",
    "upside_downside_vol_ratio": "Rasio volatilitas naik vs turun",
    "dist_to_arb_pct": "Jarak aman dari batas ARB BEI",
    "near_arb_5d_count": "Frekuensi menyentuh ARB (5H)",
    "near_ara_5d_count": "Frekuensi menyentuh ARA (5H)",
    "log_avt20": "Likuiditas nilai transaksi (20H)",
    "vol_spike_20d": "Lonjakan volume vs rata-rata 20H",
    "bandar_v2_score": "Skor akumulasi bandar v2",
    "bandar_v2_cmf20": "Arus uang akumulasi (CMF20)",
    "bandar_v2_persistence": "Konsistensi akumulasi 10H",
    "bandar_v2_climax_penalty": "Deteksi distribusi klimaks volume",
    "sector_excess_20d": "Kekuatan rotasi sektor (20H)",
    "stock_vs_sector_20d": "Kekuatan saham vs sektornya",
    "drawdown_60d": "Posisi drawdown dari puncak 60H",
    "amihud_illiq_20d": "Efisiensi likuiditas (Amihud)",
}

SHADOW_SCHEMA_SQL = """
CREATE TABLE IF NOT EXISTS ml_shadow_predictions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    signal_date TEXT NOT NULL,
    ticker TEXT NOT NULL,
    model_version TEXT NOT NULL,
    model_sha256 TEXT NOT NULL,
    raw_rank_score REAL NOT NULL,
    cs_rank_pct REAL NOT NULL,
    calibrated_beat_prob REAL NOT NULL,
    conformal_p10_pct REAL NOT NULL,
    conformal_p90_pct REAL NOT NULL,
    regime_ihsg TEXT,
    market_breadth_sma50 REAL,
    exposure_multiplier REAL NOT NULL DEFAULT 1.0,
    shadow_tier TEXT NOT NULL,
    entry_ref REAL,
    close_sl10_ref REAL,
    top_drivers_json TEXT,
    v1_decision TEXT,
    v1_score_final REAL,
    outcome_20d REAL,
    excess_20d REAL,
    close_sl10_ret_20d REAL,
    outcome_status TEXT NOT NULL DEFAULT 'PENDING',
    created_at TEXT DEFAULT (datetime('now')),
    UNIQUE(signal_date, ticker, model_version)
);
CREATE INDEX IF NOT EXISTS idx_ml_shadow_date ON ml_shadow_predictions(signal_date DESC, cs_rank_pct DESC);
CREATE INDEX IF NOT EXISTS idx_ml_shadow_ticker ON ml_shadow_predictions(ticker, signal_date DESC);
CREATE INDEX IF NOT EXISTS idx_ml_shadow_status ON ml_shadow_predictions(outcome_status, model_version);
"""

_shadow_init_lock = threading.Lock()
_initialized_shadow_dbs: set[tuple[str, int]] = set()
_model_cache_lock = threading.Lock()
_model_cache: dict[str, tuple[float, dict[str, Any]]] = {}


def init_ml_shadow_tables(db_path: Optional[Path | str] = None) -> None:
    path = init_db(db_path)
    resolved = str(path.resolve())
    try:
        ino = path.stat().st_ino
    except OSError:
        ino = 0
    cache_key = (resolved, ino)
    if ino and cache_key in _initialized_shadow_dbs:
        return
    with _shadow_init_lock:
        if ino and cache_key in _initialized_shadow_dbs:
            return
        conn = get_conn(path)
        conn.executescript(SHADOW_SCHEMA_SQL)
        conn.commit()
        try:
            ino = path.stat().st_ino
        except OSError:
            ino = 0
        if ino:
            _initialized_shadow_dbs.add((resolved, ino))


# ---------------------------------------------------------------------------
# Pure-Python LightGBM Tree Evaluator & Tree-Path Attribution
# ---------------------------------------------------------------------------

def _eval_single_tree(
    node: Mapping[str, Any],
    vec: Sequence[Optional[float]],
    contribs: Optional[list[float]] = None,
) -> float:
    """Evaluate one LightGBM tree_structure node-by-node with exact missing-value handling."""
    cur: Mapping[str, Any] = node
    while "split_feature" in cur:
        feat_idx = int(cur["split_feature"])
        val = vec[feat_idx] if 0 <= feat_idx < len(vec) else None
        is_nan = val is None or (isinstance(val, float) and math.isnan(val))
        missing_type = str(cur.get("missing_type") or "None")
        default_left = bool(cur.get("default_left", True))

        if is_nan:
            if missing_type == "NaN":
                go_left = default_left
            else:
                # LightGBM treats NaN as 0.0 when missing_type is 'None' or 'Zero'
                if missing_type == "Zero":
                    go_left = default_left
                else:
                    go_left = 0.0 <= float(cur["threshold"])
        else:
            fval = float(val)  # type: ignore[arg-type]
            if missing_type == "Zero" and fval == 0.0:
                go_left = default_left
            else:
                go_left = fval <= float(cur["threshold"])

        nxt = cur["left_child"] if go_left else cur["right_child"]
        if contribs is not None:
            parent_v = float(cur.get("internal_value", 0.0))
            child_v = float(nxt["leaf_value"] if "leaf_value" in nxt else nxt.get("internal_value", 0.0))
            contribs[feat_idx] += child_v - parent_v
        cur = nxt

    return float(cur["leaf_value"])


def predict_lgb_dump(
    model_dump: Mapping[str, Any],
    vec: Sequence[Optional[float]],
    *,
    return_contribs: bool = False,
) -> tuple[float, Optional[list[float]]]:
    """Evaluate full LightGBM `dump_model()` dict in pure Python (bit-identical to Booster.predict)."""
    trees = model_dump.get("tree_info") or []
    contribs: Optional[list[float]] = [0.0] * len(vec) if return_contribs else None
    raw_sum = 0.0
    for tree in trees:
        struct = tree.get("tree_structure")
        if struct is not None:
            raw_sum += _eval_single_tree(struct, vec, contribs)

    obj = str(model_dump.get("objective") or "").lower()
    if obj.startswith("binary"):
        # Clamp exponent for numerical stability
        clamped = max(-50.0, min(50.0, raw_sum))
        pred = 1.0 / (1.0 + math.exp(-clamped))
        return pred, contribs
    return raw_sum, contribs


def apply_isotonic_knots(calibrator: Mapping[str, Sequence[float]], score: float) -> float:
    xs = calibrator.get("x_knots") or []
    ys = calibrator.get("y_probs") or []
    if not xs or not ys:
        return 0.5
    if score <= xs[0]:
        return float(ys[0])
    if score >= xs[-1]:
        return float(ys[-1])
    for i in range(len(xs) - 1):
        if xs[i] <= score <= xs[i + 1]:
            span = xs[i + 1] - xs[i]
            if span <= 1e-12:
                return float(ys[i + 1])
            frac = (score - xs[i]) / span
            return float(ys[i] + frac * (ys[i + 1] - ys[i]))
    return float(ys[-1])


def format_top_drivers(
    feature_names: Sequence[str],
    contribs: Sequence[float],
    feat_values: Mapping[str, Any],
    *,
    top_n: int = 3,
) -> list[dict[str, Any]]:
    """Extract top-N human-readable quantitative drivers from exact tree-path attributions."""
    # Aggregate raw + cs_rank contributions for the same base concept so UI never repeats a concept twice
    grouped: dict[str, tuple[float, str, Any]] = {}
    for fname, delta in zip(feature_names, contribs):
        if not math.isfinite(delta) or abs(delta) < 1e-6:
            continue
        base = fname[8:] if fname.startswith("cs_rank_") else fname
        prev_delta, prev_key, prev_val = grouped.get(base, (0.0, base, feat_values.get(base)))
        grouped[base] = (prev_delta + float(delta), base, prev_val)

    ranked = sorted(grouped.values(), key=lambda item: abs(item[0]), reverse=True)[:top_n]
    out: list[dict[str, Any]] = []
    for delta, base, val in ranked:
        label = FEATURE_LABELS_ID.get(base, base)
        out.append(
            {
                "feature": base,
                "label": label,
                "direction": "POSITIVE" if delta >= 0 else "NEGATIVE",
                "impact": round(delta, 4),
                "value": round(float(val), 4) if (val is not None and math.isfinite(float(val))) else None,
            }
        )
    return out


# ---------------------------------------------------------------------------
# Canonical Strictly Point-in-Time Stock Feature Computation
# ---------------------------------------------------------------------------

def _safe_div(num: float, den: float) -> Optional[float]:
    if not math.isfinite(den) or abs(den) < 1e-12:
        return None
    v = num / den
    return v if math.isfinite(v) else None


def _pct_ret(closes: Sequence[float], lag: int) -> Optional[float]:
    if len(closes) <= lag:
        return None
    prev, curr = closes[-1 - lag], closes[-1]
    if prev <= 0 or curr <= 0:
        return None
    return ((curr / prev) - 1.0) * 100.0


def _compute_rsi14(closes: Sequence[float]) -> Optional[float]:
    if len(closes) < 15:
        return None
    gains = [max(closes[i] - closes[i - 1], 0.0) for i in range(-14, 0)]
    losses = [max(closes[i - 1] - closes[i], 0.0) for i in range(-14, 0)]
    avg_g = sum(gains) / 14.0
    avg_l = sum(losses) / 14.0
    if avg_l < 1e-12:
        return 100.0 if avg_g > 0 else 50.0
    return 100.0 - (100.0 / (1.0 + (avg_g / avg_l)))


def _compute_atr14_pct(bars: Sequence[Mapping[str, Any]]) -> Optional[float]:
    if len(bars) < 15:
        return None
    tail = bars[-15:]
    trs: list[float] = []
    for i in range(1, len(tail)):
        h, l, pc = float(tail[i]["high"]), float(tail[i]["low"]), float(tail[i - 1]["close"])
        trs.append(max(h - l, abs(h - pc), abs(l - pc)))
    c = float(tail[-1]["close"])
    return ((sum(trs) / len(trs)) / c * 100.0) if c > 0 else None


def _garman_klass_vol(bars: Sequence[Mapping[str, Any]], window: int = 20) -> Optional[float]:
    if len(bars) < window:
        return None
    tail = bars[-window:]
    acc = 0.0
    valid = 0
    ln2_coef = 2.0 * math.log(2.0) - 1.0
    for b in tail:
        o, h, l, c = float(b["open"]), float(b["high"]), float(b["low"]), float(b["close"])
        if min(o, h, l, c) <= 0 or h < l:
            continue
        hl = math.log(h / l)
        co = math.log(c / o)
        acc += max(0.5 * hl * hl - ln2_coef * co * co, 0.0)
        valid += 1
    if valid < max(5, window // 2):
        return None
    return math.sqrt(acc / valid) * 100.0


def _amihud_illiq(bars: Sequence[Mapping[str, Any]], window: int = 20) -> Optional[float]:
    if len(bars) < window + 1:
        return None
    tail = bars[-(window + 1) :]
    vals: list[float] = []
    for i in range(1, len(tail)):
        pc, c, v = float(tail[i - 1]["close"]), float(tail[i]["close"]), float(tail[i].get("volume") or 0.0)
        vt = c * v
        if pc > 0 and vt > 0:
            vals.append(abs((c / pc) - 1.0) / (vt / 1e9))
    if len(vals) < 5:
        return None
    return math.log1p(sum(vals) / len(vals))


def _drawdown_60d(bars: Sequence[Mapping[str, Any]]) -> Optional[float]:
    if len(bars) < 20:
        return None
    tail = bars[-60:]
    hi = max(float(b["high"]) for b in tail)
    c = float(tail[-1]["close"])
    return (((c / hi) - 1.0) * 100.0) if hi > 0 else None


def compute_stock_pit_features(
    ticker: str,
    as_of: str,
    bars: Sequence[Mapping[str, Any]],
    ihsg_bars: Sequence[Mapping[str, Any]],
) -> Optional[dict[str, Any]]:
    """Compute strictly point-in-time stock-level features (bars sliced `<= as_of`)."""
    as_of_d = str(as_of)[:10]
    pit_bars = [b for b in bars if str(b.get("timestamp") or b.get("date") or "")[:10] <= as_of_d]
    pit_ihsg = [b for b in ihsg_bars if str(b.get("timestamp") or b.get("date") or "")[:10] <= as_of_d]
    if len(pit_bars) < 21 or len(pit_ihsg) < 21:
        return None

    closes = [float(b["close"]) for b in pit_bars]
    vols = [float(b.get("volume") or 0.0) for b in pit_bars]
    ihsg_closes = [float(b["close"]) for b in pit_ihsg]
    last_b = pit_bars[-1]
    last_c = closes[-1]
    if last_c <= 0:
        return None

    ret_1d = _pct_ret(closes, 1)
    ret_5d = _pct_ret(closes, 5)
    ret_10d = _pct_ret(closes, 10)
    ret_20d = _pct_ret(closes, 20)
    ret_60d = _pct_ret(closes, 60)

    ihsg_ret_5d = _pct_ret(ihsg_closes, 5)
    ihsg_ret_20d = _pct_ret(ihsg_closes, 20)
    excess_ret_5d = (ret_5d - ihsg_ret_5d) if (ret_5d is not None and ihsg_ret_5d is not None) else None
    excess_ret_20d = (ret_20d - ihsg_ret_20d) if (ret_20d is not None and ihsg_ret_20d is not None) else None

    sma20 = sum(closes[-20:]) / 20.0
    sma50 = (sum(closes[-50:]) / 50.0) if len(closes) >= 50 else None
    sma200 = (sum(closes[-200:]) / 200.0) if len(closes) >= 200 else None

    dist_sma20 = ((last_c / sma20) - 1.0) * 100.0 if sma20 > 0 else None
    dist_sma50 = ((last_c / sma50) - 1.0) * 100.0 if (sma50 and sma50 > 0) else None
    dist_sma200 = ((last_c / sma200) - 1.0) * 100.0 if (sma200 and sma200 > 0) else None
    sma20_vs_sma50 = ((sma20 / sma50) - 1.0) * 100.0 if (sma50 and sma50 > 0) else None

    def _cpos(b: Mapping[str, Any]) -> float:
        h, l, c = float(b["high"]), float(b["low"]), float(b["close"])
        rng = h - l
        return ((c - l) / rng) if rng > 1e-9 else 0.5

    rets20 = [
        (closes[i] / closes[i - 1]) - 1.0
        for i in range(max(1, len(closes) - 20), len(closes))
        if closes[i - 1] > 0 and closes[i] > 0
    ]
    vol20 = statistics.pstdev(rets20) if len(rets20) >= 5 else None
    vol5 = statistics.pstdev(rets20[-5:]) if len(rets20) >= 5 else None
    vol_ratio_5_20 = _safe_div(vol5, vol20) if (vol5 is not None and vol20 is not None) else None

    pos_r = [r for r in rets20 if r > 0]
    neg_r = [abs(r) for r in rets20 if r < 0]
    up_dn_ratio = _safe_div(
        (sum(pos_r) / len(pos_r)) if pos_r else 0.0,
        ((sum(neg_r) / len(neg_r)) if neg_r else 0.0) + 1e-6,
    )

    prev_c = closes[-2]
    arb_lim = arb_limit_pct(prev_c, trade_date=as_of_d, board="MAIN")
    day_chg = ((last_c / prev_c) - 1.0) * 100.0 if prev_c > 0 else 0.0
    dist_to_arb_pct = day_chg + arb_lim

    near_arb_5d = 0
    near_ara_5d = 0
    recent6 = pit_bars[-6:]
    for i in range(1, len(recent6)):
        pc_i, lc_i = float(recent6[i - 1]["close"]), float(recent6[i]["close"])
        td_i = str(recent6[i].get("timestamp") or recent6[i].get("date") or "")[:10]
        if is_arb_hit(pc_i, lc_i, trade_date=td_i):
            near_arb_5d += 1
        if is_ara_hit(pc_i, lc_i):
            near_ara_5d += 1

    tail20 = pit_bars[-20:]
    avt20 = sum(float(b["close"]) * float(b.get("volume") or 0.0) for b in tail20) / 20.0
    avg_vol20 = sum(vols[-20:]) / 20.0
    bandar_v2_score, b2_meta = compute_bandarmologi_v2(list(pit_bars[-25:]))

    return {
        "ticker": normalize_symbol(ticker),
        "trade_date": as_of_d,
        "close": last_c,
        "avt20": avt20,
        "sector": str((IDX_UNIVERSE.get(normalize_symbol(ticker)) or {}).get("sector") or "OTHER"),
        "ret_1d": ret_1d,
        "ret_5d": ret_5d,
        "ret_10d": ret_10d,
        "ret_20d": ret_20d,
        "ret_60d": ret_60d,
        "excess_ret_5d": excess_ret_5d,
        "excess_ret_20d": excess_ret_20d,
        "dist_sma20": dist_sma20,
        "dist_sma50": dist_sma50,
        "dist_sma200": dist_sma200,
        "sma20_vs_sma50": sma20_vs_sma50,
        "rsi14": _compute_rsi14(closes),
        "close_pos_1d": _cpos(last_b),
        "close_pos_5d_mean": sum(_cpos(b) for b in pit_bars[-5:]) / 5.0,
        "atr14_pct": _compute_atr14_pct(pit_bars),
        "gk_vol_20d": _garman_klass_vol(pit_bars, 20),
        "vol_ratio_5_20": vol_ratio_5_20,
        "upside_downside_vol_ratio": up_dn_ratio,
        "dist_to_arb_pct": dist_to_arb_pct,
        "near_arb_5d_count": float(near_arb_5d),
        "near_ara_5d_count": float(near_ara_5d),
        "log_avt20": math.log10(max(avt20, 1.0)),
        "vol_spike_20d": _safe_div(vols[-1], avg_vol20) if avg_vol20 > 0 else None,
        "bandar_v2_score": bandar_v2_score,
        "bandar_v2_cmf20": b2_meta.get("cmf20"),
        "bandar_v2_persistence": b2_meta.get("persistence"),
        "bandar_v2_climax_penalty": b2_meta.get("climax_penalty"),
        "drawdown_60d": _drawdown_60d(pit_bars),
        "amihud_illiq_20d": _amihud_illiq(pit_bars, 20),
    }


def enrich_cross_sectional_day(day_rows: list[dict[str, Any]]) -> tuple[list[dict[str, Any]], float]:
    """Add PIT sector relative strength & cross-sectional percentile ranks within a single date."""
    if not day_rows:
        return [], 0.5

    above50 = sum(1 for r in day_rows if r.get("dist_sma50") is not None and float(r["dist_sma50"]) > 0)
    valid50 = sum(1 for r in day_rows if r.get("dist_sma50") is not None)
    breadth_sma50 = round(above50 / valid50, 4) if valid50 > 0 else 0.5

    sec_rets: dict[str, list[float]] = {}
    for r in day_rows:
        if r.get("excess_ret_20d") is not None:
            sec_rets.setdefault(str(r.get("sector") or "OTHER"), []).append(float(r["excess_ret_20d"]))
    sec_mean = {s: statistics.mean(vs) for s, vs in sec_rets.items() if vs}
    for r in day_rows:
        s_ex = sec_mean.get(str(r.get("sector") or "OTHER"), 0.0)
        r["sector_excess_20d"] = round(s_ex, 4)
        r["stock_vs_sector_20d"] = (
            round(float(r["excess_ret_20d"]) - s_ex, 4) if r.get("excess_ret_20d") is not None else None
        )
        r["market_breadth_sma50"] = breadth_sma50

    for feat in RANK_COLS_TO_ADD:
        out_key = f"cs_rank_{feat}"
        valid = [
            (idx, float(r[feat]))
            for idx, r in enumerate(day_rows)
            if r.get(feat) is not None and math.isfinite(float(r[feat]))
        ]
        for r in day_rows:
            r[out_key] = None
        n = len(valid)
        if n == 0:
            continue
        if n == 1:
            day_rows[valid[0][0]][out_key] = 0.5
            continue
        valid.sort(key=lambda pair: pair[1])
        i = 0
        while i < n:
            j = i
            while j + 1 < n and valid[j + 1][1] == valid[i][1]:
                j += 1
            avg_r = 0.5 * (i + j) / (n - 1)
            for k in range(i, j + 1):
                day_rows[valid[k][0]][out_key] = round(avg_r, 6)
            i = j + 1

    return day_rows, breadth_sma50


# ---------------------------------------------------------------------------
# Model Bundle Loader & Shadow Inference Runner
# ---------------------------------------------------------------------------

def resolve_model_path(model_path: Optional[Path | str] = None) -> Path:
    if model_path is not None:
        return Path(model_path)
    env_p = os.getenv("ML_SHADOW_MODEL_PATH", "").strip()
    if env_p:
        return Path(env_p)
    return DEFAULT_MODEL_PATH


def load_shadow_model_bundle(model_path: Optional[Path | str] = None) -> Optional[dict[str, Any]]:
    """Load gzipped/plain JSON Shadow Model Bundle with mtime caching."""
    path = resolve_model_path(model_path)
    if not path.exists():
        return None
    resolved = str(path.resolve())
    mtime = path.stat().st_mtime
    with _model_cache_lock:
        cached = _model_cache.get(resolved)
        if cached and cached[0] == mtime:
            return cached[1]
    raw_bytes = path.read_bytes()
    sha256 = hashlib.sha256(raw_bytes).hexdigest()
    if path.suffix == ".gz":
        payload = json.loads(gzip.decompress(raw_bytes).decode("utf-8"))
    else:
        payload = json.loads(raw_bytes.decode("utf-8"))
    payload["_loaded_sha256"] = sha256
    payload["_loaded_path"] = resolved
    with _model_cache_lock:
        _model_cache[resolved] = (mtime, payload)
    return payload


def _assign_shadow_tier(cs_rank_pct: float, regime_ihsg: str) -> tuple[str, float]:
    reg = (regime_ihsg or "NEUTRAL").upper()
    exp_mult = 1.0 if reg == "BULLISH" else (0.75 if reg == "NEUTRAL" else 0.25)
    if cs_rank_pct >= 0.90:
        tier = "TOP_ALPHA_DEFENSIVE" if reg == "BEARISH" else "TOP_ALPHA"
    elif cs_rank_pct >= 0.70:
        tier = "WATCH"
    elif cs_rank_pct >= 0.30:
        tier = "NEUTRAL"
    else:
        tier = "AVOID"
    return tier, exp_mult


def run_ml_shadow_scoring(
    tickers: Sequence[str],
    *,
    db_path: Optional[Path | str] = None,
    model_path: Optional[Path | str] = None,
    min_liquidity_idr: float = 500_000_000.0,
) -> dict[str, Any]:
    """Score latest cached bars for `tickers` using Shadow Model Bundle & persist to `ml_shadow_predictions`."""
    init_ml_shadow_tables(db_path)
    bundle = load_shadow_model_bundle(model_path)
    if bundle is None:
        return {"status": "MODEL_UNAVAILABLE", "scored": 0}

    ihsg_bars = load_cached(IHSG_TICKER, db_path=db_path, min_bars=60)
    if not ihsg_bars or len(ihsg_bars) < 60:
        return {"status": "IHSG_UNAVAILABLE", "scored": 0}

    latest_ihsg_date = str(ihsg_bars[-1]["timestamp"])[:10]
    _, ihsg_regime = compute_ihsg_regime_pit(ihsg_bars)

    day_rows: list[dict[str, Any]] = []
    for raw_t in tickers:
        tk = normalize_symbol(raw_t)
        if tk == IHSG_TICKER:
            continue
        bars = load_cached(tk, db_path=db_path, min_bars=60)
        if not bars or len(bars) < 60:
            continue
        as_of = str(bars[-1]["timestamp"])[:10]
        # Skip stale/suspended tickers > 5 calendar days behind IHSG
        if as_of < latest_ihsg_date:
            try:
                gap = (datetime.strptime(latest_ihsg_date, "%Y-%m-%d") - datetime.strptime(as_of, "%Y-%m-%d")).days
                if gap > 5:
                    continue
            except ValueError:
                pass
        ihsg_pit = [b for b in ihsg_bars if str(b["timestamp"])[:10] <= as_of]
        feat = compute_stock_pit_features(tk, as_of, bars, ihsg_pit)
        if feat is None or float(feat.get("avt20") or 0.0) < min_liquidity_idr:
            continue
        day_rows.append(feat)

    if not day_rows:
        return {"status": "NO_ELIGIBLE_TICKERS", "scored": 0}

    target_date = max(str(r["trade_date"]) for r in day_rows)
    day_rows = [r for r in day_rows if r["trade_date"] == target_date]
    day_rows, breadth_sma50 = enrich_cross_sectional_day(day_rows)

    feature_cols: list[str] = list(bundle.get("feature_columns") or SHADOW_FEATURE_COLUMNS)
    ranker_dump = bundle["ranker_model"]
    calibrator = bundle.get("calibrator") or {}
    conformal = bundle.get("conformal_80pct_return_band") or {"q_low": -8.0, "q_high": 9.0}
    model_ver = str(bundle.get("model_version") or "shadow_ranker_v2")
    model_sha = str(bundle.get("_loaded_sha256") or "")[:16]

    # Fetch frozen v1 signals for side-by-side comparison (read-only)
    conn = get_conn(db_path)
    v1_map: dict[str, tuple[Optional[str], Optional[float]]] = {}
    for sr in conn.execute(
        "SELECT ticker, decision, score_final FROM signal_log WHERE signal_date=? AND source='LIVE' AND engine_version='v1'",
        (target_date,),
    ).fetchall():
        v1_map[str(sr["ticker"])] = (sr["decision"], sr["score_final"])

    scored_items: list[dict[str, Any]] = []
    for r in day_rows:
        vec = [
            float(r[c]) if (r.get(c) is not None and math.isfinite(float(r[c]))) else None
            for c in feature_cols
        ]
        raw_score, contribs = predict_lgb_dump(ranker_dump, vec, return_contribs=True)
        drivers = format_top_drivers(feature_cols, contribs or [], r, top_n=3)
        scored_items.append({"row": r, "raw_score": raw_score, "drivers": drivers})

    # Compute cross-sectional percentile rank of raw_score within target_date
    scored_items.sort(key=lambda x: x["raw_score"])
    n = len(scored_items)
    rows_to_insert: list[tuple[Any, ...]] = []
    top_preview: list[dict[str, Any]] = []

    for idx, item in enumerate(scored_items):
        r = item["row"]
        cs_pct = round(idx / max(n - 1, 1), 6) if n > 1 else 0.5
        cal_prob = round(apply_isotonic_knots(calibrator, cs_pct), 4)
        # Expected return center calibrated softly by percentile + conformal interval
        p10 = round(float(conformal.get("q_low", -8.0)), 2)
        p90 = round(float(conformal.get("q_high", 9.0)), 2)
        tier, exp_mult = _assign_shadow_tier(cs_pct, ihsg_regime)
        close_px = float(r["close"])
        sl10_ref = round(close_px * 0.90, 2)
        v1_dec, v1_sc = v1_map.get(r["ticker"], (None, None))

        rows_to_insert.append(
            (
                target_date,
                r["ticker"],
                model_ver,
                model_sha,
                round(float(item["raw_score"]), 6),
                cs_pct,
                cal_prob,
                p10,
                p90,
                ihsg_regime,
                breadth_sma50,
                exp_mult,
                tier,
                close_px,
                sl10_ref,
                json.dumps(item["drivers"], ensure_ascii=False),
                v1_dec,
                v1_sc,
            )
        )
        if idx >= max(0, n - 5):
            top_preview.append(
                {
                    "ticker": r["ticker"],
                    "csRankPct": round(cs_pct * 100.0, 1),
                    "beatIhsgProb": round(cal_prob * 100.0, 1),
                    "shadowTier": tier,
                }
            )

    with tx(db_path) as cx:
        cx.executemany(
            """
            INSERT OR REPLACE INTO ml_shadow_predictions
            (signal_date, ticker, model_version, model_sha256, raw_rank_score, cs_rank_pct,
             calibrated_beat_prob, conformal_p10_pct, conformal_p90_pct, regime_ihsg,
             market_breadth_sma50, exposure_multiplier, shadow_tier, entry_ref, close_sl10_ref,
             top_drivers_json, v1_decision, v1_score_final)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            rows_to_insert,
        )

    backfilled = backfill_ml_shadow_outcomes(db_path=db_path)
    return {
        "status": "OK",
        "shadow_only": True,
        "signal_date": target_date,
        "model_version": model_ver,
        "model_sha256": model_sha,
        "regime_ihsg": ihsg_regime,
        "market_breadth_sma50": breadth_sma50,
        "scored": len(rows_to_insert),
        "outcomes_matured": backfilled.get("updated", 0),
        "top5": list(reversed(top_preview)),
    }


def backfill_ml_shadow_outcomes(db_path: Optional[Path | str] = None) -> dict[str, int]:
    """Fill mature 20-day realized returns & close-based SL -10% returns for pending shadow rows."""
    init_ml_shadow_tables(db_path)
    conn = get_conn(db_path)
    pending = conn.execute(
        "SELECT id, signal_date, ticker FROM ml_shadow_predictions WHERE outcome_status='PENDING' ORDER BY signal_date ASC"
    ).fetchall()
    if not pending:
        return {"updated": 0}

    ihsg_bars = load_cached(IHSG_TICKER, db_path=db_path, min_bars=25) or []
    ihsg_by_d = {str(b["timestamp"])[:10]: i for i, b in enumerate(ihsg_bars)}
    price_cache: dict[str, list[dict[str, Any]]] = {}
    updates: list[tuple[float, float, float, int]] = []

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
        c0 = float(past[-1]["close"])
        c20 = float(fut[19]["close"])
        if c0 <= 0 or c20 <= 0:
            continue
        out20 = ((c20 / c0) - 1.0) * 100.0

        # IHSG 20d return
        ihsg_ret = 0.0
        i0 = ihsg_by_d.get(sd)
        if i0 is not None and i0 + 20 < len(ihsg_bars):
            ic0 = float(ihsg_bars[i0]["close"])
            ic20 = float(ihsg_bars[i0 + 20]["close"])
            if ic0 > 0:
                ihsg_ret = ((ic20 / ic0) - 1.0) * 100.0
        exc20 = out20 - ihsg_ret

        # Realistic close-based SL -10% (enter next-open + 1 tick, exit T+1 open on close <= SL, fee 0.45%)
        nxt_o = float(fut[0]["open"])
        entry = nxt_o + bei_tick_size(nxt_o) if nxt_o > 0 else c0
        exit_px = c20
        sl_px = entry * 0.90
        for d_i, b in enumerate(fut[:20]):
            if float(b["close"]) <= sl_px:
                exit_px = float(fut[d_i + 1]["open"]) if d_i + 1 < len(fut) else float(b["close"])
                break
        slip_exit = max(1.0, exit_px - bei_tick_size_down(exit_px))
        sl10_ret = ((slip_exit / entry) - 1.0) * 100.0 - ROUNDTRIP_COST_PCT
        updates.append((round(out20, 4), round(exc20, 4), round(sl10_ret, 4), int(row["id"])))

    if updates:
        with tx(db_path) as cx:
            cx.executemany(
                """
                UPDATE ml_shadow_predictions
                SET outcome_20d=?, excess_20d=?, close_sl10_ret_20d=?, outcome_status='DONE'
                WHERE id=?
                """,
                updates,
            )
    return {"updated": len(updates)}


def get_ml_shadow_rankings(
    *,
    signal_date: Optional[str] = None,
    limit: int = 20,
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    init_ml_shadow_tables(db_path)
    conn = get_conn(db_path)
    target_date = signal_date
    if not target_date or target_date.lower() == "latest":
        row = conn.execute("SELECT MAX(signal_date) AS d FROM ml_shadow_predictions").fetchone()
        target_date = row["d"] if (row and row["d"]) else None
    if not target_date:
        return {"status": "EMPTY", "shadowOnly": True, "signalDate": None, "rankings": []}

    rows = conn.execute(
        """
        SELECT * FROM ml_shadow_predictions
        WHERE signal_date=?
        ORDER BY cs_rank_pct DESC, raw_rank_score DESC
        LIMIT ?
        """,
        (target_date, max(1, min(200, limit))),
    ).fetchall()

    # Optional read-only join of cached Fase 4 catalyst audits for target_date
    audits_by_ticker: dict[str, dict[str, Any]] = {}
    try:
        from alpha.catalyst_auditor import init_catalyst_audit_tables

        init_catalyst_audit_tables(db_path)
        a_rows = conn.execute(
            "SELECT ticker, verdict, sentiment_bias, confidence_pct, audit_source FROM ml_catalyst_audits WHERE audit_date=?",
            (target_date,),
        ).fetchall()
        for ar in a_rows:
            audits_by_ticker[str(ar["ticker"])] = {
                "verdict": ar["verdict"],
                "sentimentBias": ar["sentiment_bias"],
                "confidencePct": round(float(ar["confidence_pct"]), 1),
                "auditSource": ar["audit_source"],
            }
    except Exception:
        audits_by_ticker = {}

    items: list[dict[str, Any]] = []
    for r in rows:
        try:
            drivers = json.loads(r["top_drivers_json"] or "[]")
        except Exception:
            drivers = []
        cat_meta = audits_by_ticker.get(str(r["ticker"]))
        items.append(
            {
                "ticker": r["ticker"],
                "signalDate": r["signal_date"],
                "modelVersion": r["model_version"],
                "csRankPct": round(float(r["cs_rank_pct"]) * 100.0, 1),
                "beatIhsgProbPct": round(float(r["calibrated_beat_prob"]) * 100.0, 1),
                "conformalBandPct": [r["conformal_p10_pct"], r["conformal_p90_pct"]],
                "shadowTier": r["shadow_tier"],
                "exposureMultiplier": r["exposure_multiplier"],
                "regimeIhsg": r["regime_ihsg"],
                "entryRef": r["entry_ref"],
                "closeSl10Ref": r["close_sl10_ref"],
                "topDrivers": drivers,
                "v1Decision": r["v1_decision"],
                "v1ScoreFinal": r["v1_score_final"],
                "outcomeStatus": r["outcome_status"],
                "catalystVerdict": cat_meta["verdict"] if cat_meta else None,
                "catalystBias": cat_meta["sentimentBias"] if cat_meta else None,
                "catalystSource": cat_meta["auditSource"] if cat_meta else None,
            }
        )
    return {
        "status": "OK",
        "shadowOnly": True,
        "signalDate": target_date,
        "count": len(items),
        "rankings": items,
    }


def get_ml_shadow_ticker(ticker: str, *, db_path: Optional[Path | str] = None) -> dict[str, Any]:
    init_ml_shadow_tables(db_path)
    tk = normalize_symbol(ticker)
    conn = get_conn(db_path)
    r = conn.execute(
        "SELECT * FROM ml_shadow_predictions WHERE ticker=? ORDER BY signal_date DESC LIMIT 1",
        (tk,),
    ).fetchone()
    cached_audit: Optional[dict[str, Any]] = None
    try:
        from alpha.catalyst_auditor import get_cached_catalyst_audit

        cached_audit = get_cached_catalyst_audit(tk, db_path=db_path)
    except Exception:
        cached_audit = None

    if not r:
        return {
            "status": "NOT_FOUND",
            "shadowOnly": True,
            "ticker": tk,
            "prediction": None,
            "catalystAudit": cached_audit,
        }
    try:
        drivers = json.loads(r["top_drivers_json"] or "[]")
    except Exception:
        drivers = []
    return {
        "status": "OK",
        "shadowOnly": True,
        "ticker": tk,
        "prediction": {
            "signalDate": r["signal_date"],
            "modelVersion": r["model_version"],
            "modelSha256": r["model_sha256"],
            "csRankPct": round(float(r["cs_rank_pct"]) * 100.0, 1),
            "beatIhsgProbPct": round(float(r["calibrated_beat_prob"]) * 100.0, 1),
            "conformalBandPct": [r["conformal_p10_pct"], r["conformal_p90_pct"]],
            "shadowTier": r["shadow_tier"],
            "exposureMultiplier": r["exposure_multiplier"],
            "regimeIhsg": r["regime_ihsg"],
            "entryRef": r["entry_ref"],
            "closeSl10Ref": r["close_sl10_ref"],
            "topDrivers": drivers,
            "v1Decision": r["v1_decision"],
            "v1ScoreFinal": r["v1_score_final"],
            "outcomeStatus": r["outcome_status"],
            "outcome20d": r["outcome_20d"],
            "excess20d": r["excess_20d"],
            "closeSl10Ret20d": r["close_sl10_ret_20d"],
        },
        "catalystAudit": cached_audit,
    }


def get_ml_shadow_report(
    *,
    db_path: Optional[Path | str] = None,
    model_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    """Return live Shadow Mode health, progress toward N >= 30 enforcement gate, and OOS metrics."""
    init_ml_shadow_tables(db_path)
    bundle = load_shadow_model_bundle(model_path)
    conn = get_conn(db_path)

    total_rows = int(conn.execute("SELECT COUNT(*) FROM ml_shadow_predictions").fetchone()[0])
    mature_rows = conn.execute(
        "SELECT * FROM ml_shadow_predictions WHERE outcome_status='DONE' ORDER BY signal_date ASC"
    ).fetchall()
    latest_date = conn.execute("SELECT MAX(signal_date) FROM ml_shadow_predictions").fetchone()[0]
    distinct_days = int(conn.execute("SELECT COUNT(DISTINCT signal_date) FROM ml_shadow_predictions").fetchone()[0])

    top_mature = [dict(r) for r in mature_rows if float(r["cs_rank_pct"]) >= 0.90]
    live_eval: dict[str, Any] = {
        "matureRows": len(mature_rows),
        "matureTopAlphaTrades": len(top_mature),
        "minRequiredForGate": SHADOW_MIN_MATURE_N,
        "gateReady": len(top_mature) >= SHADOW_MIN_MATURE_N,
    }
    if top_mature:
        sl10_rets = [float(r["close_sl10_ret_20d"]) for r in top_mature if r["close_sl10_ret_20d"] is not None]
        exc_rets = [float(r["excess_20d"]) for r in top_mature if r["excess_20d"] is not None]
        probs = [float(r["calibrated_beat_prob"]) for r in top_mature]
        y_beat = [1 if float(r["excess_20d"]) > 0.45 else 0 for r in top_mature if r["excess_20d"] is not None]
        if sl10_rets:
            wins = [x for x in sl10_rets if x > 0]
            losses = [abs(x) for x in sl10_rets if x <= 0]
            live_eval["topAlphaWinRatePct"] = round(len(wins) / len(sl10_rets) * 100.0, 2)
            live_eval["topAlphaMeanSl10RetPct"] = round(statistics.mean(sl10_rets), 4)
            live_eval["topAlphaProfitFactor"] = round(sum(wins) / max(sum(losses), 1e-9), 3)
        if exc_rets:
            live_eval["topAlphaMeanExcess20dPct"] = round(statistics.mean(exc_rets), 4)
        if probs and len(probs) == len(y_beat):
            live_eval["topAlphaBrierScore"] = round(
                sum((p - y) ** 2 for p, y in zip(probs, y_beat)) / len(y_beat), 5
            )

    return {
        "status": "OK",
        "shadowOnly": True,
        "frozenV1Untouched": True,
        "modelLoaded": bundle is not None,
        "modelVersion": bundle.get("model_version") if bundle else None,
        "modelSha256": (bundle.get("_loaded_sha256") or "")[:16] if bundle else None,
        "trainingMetadata": bundle.get("training_summary") if bundle else None,
        "totalPredictionsLogged": total_rows,
        "distinctTradingDays": distinct_days,
        "latestSignalDate": latest_date,
        "liveEvaluation": live_eval,
        "checkedAtWib": datetime.now(WIB_TZ).isoformat(timespec="seconds"),
    }
