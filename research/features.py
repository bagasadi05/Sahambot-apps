"""Strictly Point-in-Time (PIT) Cross-Sectional Feature Builder for IDX Alpha Research.

Zero-leakage contract:
- Every feature for `(ticker, as_of)` is computed EXCLUSIVELY from bars and
  warehouse records with `date <= as_of`.
- Mutating or appending bars with `date > as_of` MUST produce bit-identical
  feature values (enforced by unit tests).
- Uses pure Python stdlib math so both offline training and lightweight Fly.io
  shadow inference share ONE single canonical feature definition (zero train/serve skew).
"""

from __future__ import annotations

import json
import math
import statistics
import sys
from pathlib import Path
from typing import Any, Mapping, Optional, Sequence

_BACKEND_DIR = Path(__file__).resolve().parent.parent / "backend"
if str(_BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(_BACKEND_DIR))

from alpha.bei_rules import arb_limit_pct, is_ara_hit, is_arb_hit  # noqa: E402
from alpha.exp2_bandar_v2 import compute_bandarmologi_v2  # noqa: E402

FEATURE_SCHEMA_VERSION = "pit_idx_v1.0"

CORE_NUMERIC_FEATURES: tuple[str, ...] = (
    # Price & Momentum (Alpha158-lite)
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
    # Volatility & Microstructure
    "atr14_pct",
    "gk_vol_20d",
    "vol_ratio_5_20",
    "upside_downside_vol_ratio",
    "dist_to_arb_pct",
    "near_arb_5d_count",
    "near_ara_5d_count",
    # Liquidity & Bandarmologi Proxy v2
    "log_avt20",
    "vol_spike_20d",
    "bandar_v2_score",
    "bandar_v2_cmf20",
    "bandar_v2_persistence",
    "bandar_v2_climax_penalty",
    # Real Flow / Macro / News (nullable when absent; GBDT handles NaN natively)
    "foreign_net_ratio_1d",
    "foreign_net_ratio_5d",
    "top3_broker_concentration",
    "foreign_minus_retail_broker_ratio",
    "macro_usdidr_ret_5d",
    "macro_eido_ret_5d",
    "macro_vix_close",
    "news_sentiment_3d",
    "news_count_3d",
    # Primary SahamBot v1 Meta-Features
    "v1_score_raw",
    "v1_score_final",
    "v1_confidence",
    "v1_net_rr",
    "v1_veto_count",
    "v1_ihsg_regime_num",
    "v1_pillar_tren",
    "v1_pillar_momentum",
    "v1_pillar_bandar",
    "v1_pillar_fundamental",
    "v1_pillar_rr",
)


def _safe_div(num: float, den: float, default: Optional[float] = None) -> Optional[float]:
    if den is None or not math.isfinite(den) or abs(den) < 1e-12:
        return default
    val = num / den
    return val if math.isfinite(val) else default


def _pct_ret(closes: Sequence[float], lag: int) -> Optional[float]:
    if len(closes) <= lag:
        return None
    prev = closes[-1 - lag]
    curr = closes[-1]
    if prev <= 0 or curr <= 0:
        return None
    return ((curr / prev) - 1.0) * 100.0


def _compute_rsi14(closes: Sequence[float]) -> Optional[float]:
    if len(closes) < 15:
        return None
    gains: list[float] = []
    losses: list[float] = []
    for i in range(-14, 0):
        diff = closes[i] - closes[i - 1]
        gains.append(max(diff, 0.0))
        losses.append(max(-diff, 0.0))
    avg_g = sum(gains) / 14.0
    avg_l = sum(losses) / 14.0
    if avg_l < 1e-12:
        return 100.0 if avg_g > 0 else 50.0
    rs = avg_g / avg_l
    return 100.0 - (100.0 / (1.0 + rs))


def _compute_atr14_pct(bars: Sequence[Mapping[str, Any]]) -> Optional[float]:
    if len(bars) < 15:
        return None
    trs: list[float] = []
    tail = bars[-15:]
    for i in range(1, len(tail)):
        h = float(tail[i]["high"])
        l = float(tail[i]["low"])
        pc = float(tail[i - 1]["close"])
        trs.append(max(h - l, abs(h - pc), abs(l - pc)))
    last_c = float(tail[-1]["close"])
    if last_c <= 0:
        return None
    return (sum(trs) / len(trs)) / last_c * 100.0


def _garman_klass_vol(bars: Sequence[Mapping[str, Any]], window: int = 20) -> Optional[float]:
    if len(bars) < window:
        return None
    tail = bars[-window:]
    acc = 0.0
    valid = 0
    ln2_coef = 2.0 * math.log(2.0) - 1.0
    for b in tail:
        o = float(b["open"])
        h = float(b["high"])
        l = float(b["low"])
        c = float(b["close"])
        if min(o, h, l, c) <= 0 or h < l:
            continue
        hl = math.log(h / l)
        co = math.log(c / o)
        var = 0.5 * (hl * hl) - ln2_coef * (co * co)
        acc += max(var, 0.0)
        valid += 1
    if valid < max(5, window // 2):
        return None
    return math.sqrt(acc / valid) * 100.0


def _daily_returns(closes: Sequence[float]) -> list[float]:
    out: list[float] = []
    for i in range(1, len(closes)):
        if closes[i - 1] > 0 and closes[i] > 0:
            out.append((closes[i] / closes[i - 1]) - 1.0)
    return out


def build_pit_features(
    ticker: str,
    as_of: str,
    bars: Sequence[Mapping[str, Any]],
    ihsg_bars: Sequence[Mapping[str, Any]],
    *,
    primary_signal: Optional[Mapping[str, Any]] = None,
    broker_flow_history: Optional[Sequence[Mapping[str, Any]]] = None,
    macro_history: Optional[Mapping[str, Sequence[Mapping[str, Any]]]] = None,
    news_history: Optional[Sequence[Mapping[str, Any]]] = None,
) -> Optional[dict[str, Any]]:
    """Compute strictly point-in-time feature vector for `(ticker, as_of)`.

    All input series are defensively sliced to `date <= as_of` inside this function
    to guarantee zero lookahead leakage even if full histories are passed in.
    """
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

    rsi14 = _compute_rsi14(closes)

    def _close_pos(bar: Mapping[str, Any]) -> float:
        h, l, c = float(bar["high"]), float(bar["low"]), float(bar["close"])
        rng = h - l
        return ((c - l) / rng) if rng > 1e-9 else 0.5

    close_pos_1d = _close_pos(last_b)
    close_pos_5d_mean = sum(_close_pos(b) for b in pit_bars[-5:]) / 5.0

    # Volatility & Microstructure
    atr14_pct = _compute_atr14_pct(pit_bars)
    gk_vol_20d = _garman_klass_vol(pit_bars, 20)
    rets20 = _daily_returns(closes[-21:])
    rets5 = rets20[-5:]
    vol20 = statistics.pstdev(rets20) if len(rets20) >= 5 else None
    vol5 = statistics.pstdev(rets5) if len(rets5) >= 3 else None
    vol_ratio_5_20 = _safe_div(vol5, vol20) if (vol5 is not None and vol20 is not None) else None

    pos_rets = [r for r in rets20 if r > 0]
    neg_rets = [abs(r) for r in rets20 if r < 0]
    up_mean = sum(pos_rets) / len(pos_rets) if pos_rets else 0.0
    dn_mean = sum(neg_rets) / len(neg_rets) if neg_rets else 0.0
    upside_downside_vol_ratio = _safe_div(up_mean, dn_mean + 1e-6)

    prev_c = closes[-2]
    arb_lim = arb_limit_pct(prev_c, trade_date=as_of_d, board="MAIN")
    day_chg = ((last_c / prev_c) - 1.0) * 100.0 if prev_c > 0 else 0.0
    dist_to_arb_pct = day_chg + arb_lim  # 0.0 means sitting right on ARB limit

    near_arb_5d = 0
    near_ara_5d = 0
    recent6 = pit_bars[-6:]
    for i in range(1, len(recent6)):
        pc_i = float(recent6[i - 1]["close"])
        lc_i = float(recent6[i]["close"])
        td_i = str(recent6[i].get("timestamp") or recent6[i].get("date") or "")[:10]
        if is_arb_hit(pc_i, lc_i, trade_date=td_i):
            near_arb_5d += 1
        if is_ara_hit(pc_i, lc_i):
            near_ara_5d += 1

    # Liquidity & Bandarmologi v2 proxy
    tail20 = pit_bars[-20:]
    avt20 = sum(float(b["close"]) * float(b.get("volume") or 0.0) for b in tail20) / 20.0
    log_avt20 = math.log10(max(avt20, 1.0))
    avg_vol20 = sum(vols[-20:]) / 20.0
    vol_spike_20d = _safe_div(vols[-1], avg_vol20) if avg_vol20 > 0 else None

    bandar_v2_score, b2_meta = compute_bandarmologi_v2(list(pit_bars[-25:]))

    # Real Broker & Foreign Flow (strictly <= as_of_d)
    f_ratio_1d: Optional[float] = None
    f_ratio_5d: Optional[float] = None
    top3_conc: Optional[float] = None
    f_minus_r_ratio: Optional[float] = None
    if broker_flow_history:
        pit_bf = sorted(
            [r for r in broker_flow_history if str(r.get("trade_date") or "")[:10] <= as_of_d],
            key=lambda r: str(r.get("trade_date") or ""),
        )
        if pit_bf:
            latest_bf = pit_bf[-1]
            if latest_bf.get("foreign_net_ratio") is not None:
                f_ratio_1d = float(latest_bf["foreign_net_ratio"])
            elif latest_bf.get("foreign_net") is not None and avt20 > 0:
                f_ratio_1d = float(latest_bf["foreign_net"]) / avt20
            if latest_bf.get("top3_concentration") is not None:
                top3_conc = float(latest_bf["top3_concentration"])
            tv = float(latest_bf.get("total_value") or 0.0)
            fb = latest_bf.get("foreign_broker_net")
            rb = latest_bf.get("retail_broker_net")
            if tv > 0 and fb is not None and rb is not None:
                f_minus_r_ratio = (float(fb) - float(rb)) / tv
            tail5_bf = pit_bf[-5:]
            fn5 = [float(r["foreign_net"]) for r in tail5_bf if r.get("foreign_net") is not None]
            if fn5 and avt20 > 0:
                f_ratio_5d = sum(fn5) / (avt20 * len(fn5))

    # Macro drivers (strictly <= as_of_d)
    macro_usdidr_5d: Optional[float] = None
    macro_eido_5d: Optional[float] = None
    macro_vix_close: Optional[float] = None
    if macro_history:
        def _latest_macro(sym: str, col: str) -> Optional[float]:
            seq = macro_history.get(sym) or []
            pit_m = [r for r in seq if str(r.get("trade_date") or "")[:10] <= as_of_d]
            if not pit_m:
                return None
            pit_m.sort(key=lambda r: str(r.get("trade_date") or ""))
            val = pit_m[-1].get(col)
            return float(val) if val is not None else None

        macro_usdidr_5d = _latest_macro("USDIDR", "ret_5d")
        macro_eido_5d = _latest_macro("EIDO", "ret_5d")
        macro_vix_close = _latest_macro("VIX", "close")

    # News sentiment 3-day rolling (strictly <= as_of_d)
    news_sent_3d: Optional[float] = None
    news_cnt_3d: float = 0.0
    if news_history:
        pit_news = sorted(
            [r for r in news_history if str(r.get("trade_date") or "")[:10] <= as_of_d],
            key=lambda r: str(r.get("trade_date") or ""),
        )[-3:]
        if pit_news:
            tot_n = sum(int(r.get("news_count") or 0) for r in pit_news)
            if tot_n > 0:
                w_sum = sum(float(r.get("sentiment_score") or 0.0) * int(r.get("news_count") or 0) for r in pit_news)
                news_sent_3d = w_sum / tot_n
                news_cnt_3d = float(tot_n)

    # Primary SahamBot v1 Meta-Features (from signal_log)
    v1_raw: Optional[float] = None
    v1_final: Optional[float] = None
    v1_conf: Optional[float] = None
    v1_rr: Optional[float] = None
    v1_veto_cnt: float = 0.0
    v1_reg_num: float = 0.0
    p_tren = p_mom = p_bandar = p_fund = p_rr = None

    if primary_signal:
        v1_raw = float(primary_signal["score_raw"]) if primary_signal.get("score_raw") is not None else None
        v1_final = float(primary_signal["score_final"]) if primary_signal.get("score_final") is not None else None
        v1_conf = float(primary_signal["confidence"]) if primary_signal.get("confidence") is not None else None
        v1_rr = float(primary_signal["net_rr"]) if primary_signal.get("net_rr") is not None else None
        raw_vetos = primary_signal.get("vetos_active")
        if isinstance(raw_vetos, str):
            try:
                raw_vetos = json.loads(raw_vetos)
            except Exception:
                raw_vetos = []
        if isinstance(raw_vetos, (list, tuple, set)):
            v1_veto_cnt = float(len(raw_vetos))
        reg_str = str(primary_signal.get("regime_ihsg") or "").upper()
        v1_reg_num = 1.0 if reg_str == "BULLISH" else (-1.0 if reg_str == "BEARISH" else 0.0)
        pillars = primary_signal.get("pillar_scores")
        if isinstance(pillars, str):
            try:
                pillars = json.loads(pillars)
            except Exception:
                pillars = {}
        if isinstance(pillars, dict):
            def _p(k: str) -> Optional[float]:
                v = pillars.get(k)
                return float(v) if v is not None else None

            p_tren = _p("tren")
            p_mom = _p("momentum")
            p_bandar = _p("bandarmologi")
            p_fund = _p("fundamental")
            p_rr = _p("net_rr")

    return {
        "ticker": ticker.upper(),
        "trade_date": as_of_d,
        "schema_version": FEATURE_SCHEMA_VERSION,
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
        "rsi14": rsi14,
        "close_pos_1d": close_pos_1d,
        "close_pos_5d_mean": close_pos_5d_mean,
        "atr14_pct": atr14_pct,
        "gk_vol_20d": gk_vol_20d,
        "vol_ratio_5_20": vol_ratio_5_20,
        "upside_downside_vol_ratio": upside_downside_vol_ratio,
        "dist_to_arb_pct": dist_to_arb_pct,
        "near_arb_5d_count": float(near_arb_5d),
        "near_ara_5d_count": float(near_ara_5d),
        "log_avt20": log_avt20,
        "vol_spike_20d": vol_spike_20d,
        "bandar_v2_score": bandar_v2_score,
        "bandar_v2_cmf20": b2_meta.get("cmf20"),
        "bandar_v2_persistence": b2_meta.get("persistence"),
        "bandar_v2_climax_penalty": b2_meta.get("climax_penalty"),
        "foreign_net_ratio_1d": f_ratio_1d,
        "foreign_net_ratio_5d": f_ratio_5d,
        "top3_broker_concentration": top3_conc,
        "foreign_minus_retail_broker_ratio": f_minus_r_ratio,
        "macro_usdidr_ret_5d": macro_usdidr_5d,
        "macro_eido_ret_5d": macro_eido_5d,
        "macro_vix_close": macro_vix_close,
        "news_sentiment_3d": news_sent_3d,
        "news_count_3d": news_cnt_3d,
        "v1_score_raw": v1_raw,
        "v1_score_final": v1_final,
        "v1_confidence": v1_conf,
        "v1_net_rr": v1_rr,
        "v1_veto_count": v1_veto_cnt,
        "v1_ihsg_regime_num": v1_reg_num,
        "v1_pillar_tren": p_tren,
        "v1_pillar_momentum": p_mom,
        "v1_pillar_bandar": p_bandar,
        "v1_pillar_fundamental": p_fund,
        "v1_pillar_rr": p_rr,
    }


def add_cross_sectional_ranks(
    rows: list[dict[str, Any]],
    rank_features: Sequence[str] = (
        "ret_20d",
        "excess_ret_20d",
        "atr14_pct",
        "log_avt20",
        "bandar_v2_score",
        "v1_score_raw",
    ),
) -> list[dict[str, Any]]:
    """Append per-`trade_date` cross-sectional percentile ranks (`cs_rank_<feat>` in [0, 1]).

    Strictly grouped by `trade_date` so cross-sectional normalization NEVER leaks
    across different dates.
    """
    by_date: dict[str, list[dict[str, Any]]] = {}
    for r in rows:
        by_date.setdefault(str(r["trade_date"]), []).append(r)

    for _, group in by_date.items():
        for feat in rank_features:
            valid = [(idx, float(r[feat])) for idx, r in enumerate(group) if r.get(feat) is not None and math.isfinite(float(r[feat]))]
            out_key = f"cs_rank_{feat}"
            for r in group:
                r[out_key] = None
            n = len(valid)
            if n == 0:
                continue
            if n == 1:
                group[valid[0][0]][out_key] = 0.5
                continue
            valid.sort(key=lambda pair: pair[1])
            i = 0
            while i < n:
                j = i
                while j + 1 < n and valid[j + 1][1] == valid[i][1]:
                    j += 1
                avg_rank = 0.5 * (i + j) / (n - 1)
                for k in range(i, j + 1):
                    group[valid[k][0]][out_key] = round(avg_rank, 6)
                i = j + 1
    return rows
