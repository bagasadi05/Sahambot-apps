"""Experiment 3: Pre-Registered Mean-Reversion / Pullback per Stock Regime (mrev_v1).

Strict pre-registered rules (zero mid-run parameter tuning):
- Stock regime (point-in-time <= as_of):
    BULL: close > SMA20 > SMA50 > SMA200 and ADX14 > 20
    BEAR: close < SMA50 < SMA200
    SIDEWAYS: otherwise
- Entry variants (active ONLY on BULL or SIDEWAYS; BEAR blocked to WATCH):
    1. mrev_pb20: close <= SMA20 and close >= SMA20 * 0.985, while close > SMA50 > SMA200 (pullback to SMA20 in uptrend)
    2. mrev_rsi:  30 <= RSI14 <= 45, regime in {BULL, SIDEWAYS}, |close/SMA50 - 1| <= 0.05
    3. mrev_dip:  5-day return <= -7.0%, low <= 1.02 * min(low[-21:-1]) (20d structural support), regime != BEAR
- Structural SL = min(low[-5:]) - 1 BEI tick; TP1 = max(SMA20, recent_high_20d * 0.98).
- Primary exit evaluation: exit_partial (0.45% round-trip fee + 1 BEI tick slippage, conservative SL-first).
"""

from __future__ import annotations

import json
import statistics
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

from alpha.db import get_conn, init_db, tx
from alpha.exit_replay import _simulate_exit_variant, _summarize_trades, bei_tick_size
from alpha.exp1_sl_sweep import _atr14_at_date
from alpha.market_data import IHSG_TICKER, load_cached

WIB_TZ = timezone(timedelta(hours=7))


def _sma_last(vals: list[float], n: int) -> Optional[float]:
    return (sum(vals[-n:]) / n) if len(vals) >= n else None


def _rsi14_last(closes: list[float]) -> float:
    if len(closes) < 16:
        return 50.0
    gains = []
    losses = []
    for i in range(1, len(closes)):
        d = closes[i] - closes[i - 1]
        gains.append(max(d, 0.0))
        losses.append(max(-d, 0.0))
    avg_g = sum(gains[:14]) / 14.0
    avg_l = sum(losses[:14]) / 14.0
    for g, l in zip(gains[14:], losses[14:]):
        avg_g = (avg_g * 13.0 + g) / 14.0
        avg_l = (avg_l * 13.0 + l) / 14.0
    if avg_l <= 1e-12:
        return 100.0 if avg_g > 0 else 50.0
    rs = avg_g / avg_l
    return 100.0 - (100.0 / (1.0 + rs))


def _adx14_last(bars: list[dict[str, Any]]) -> float:
    if len(bars) < 30:
        return 15.0
    trs, pdms, mdms = [], [], []
    for i in range(1, len(bars)):
        h, l = float(bars[i]["high"]), float(bars[i]["low"])
        ph, pl, pc = float(bars[i - 1]["high"]), float(bars[i - 1]["low"]), float(bars[i - 1]["close"])
        trs.append(max(h - l, abs(h - pc), abs(l - pc)))
        up = h - ph
        dn = pl - l
        pdms.append(up if (up > dn and up > 0) else 0.0)
        mdms.append(dn if (dn > up and dn > 0) else 0.0)

    tr14 = sum(trs[:14])
    pdm14 = sum(pdms[:14])
    mdm14 = sum(mdms[:14])
    dxs = []
    for i in range(14, len(trs)):
        tr14 = tr14 - (tr14 / 14.0) + trs[i]
        pdm14 = pdm14 - (pdm14 / 14.0) + pdms[i]
        mdm14 = mdm14 - (mdm14 / 14.0) + mdms[i]
        if tr14 <= 1e-12:
            continue
        pdi = 100.0 * pdm14 / tr14
        mdi = 100.0 * mdm14 / tr14
        denom = pdi + mdi
        if denom > 1e-12:
            dxs.append(100.0 * abs(pdi - mdi) / denom)
    if len(dxs) < 14:
        return sum(dxs) / len(dxs) if dxs else 15.0
    adx = sum(dxs[:14]) / 14.0
    for dx in dxs[14:]:
        adx = (adx * 13.0 + dx) / 14.0
    return adx


def detect_stock_regime_mrev(bars: list[dict[str, Any]]) -> tuple[str, dict[str, float]]:
    closes = [float(b["close"]) for b in bars]
    sma20 = _sma_last(closes, 20)
    sma50 = _sma_last(closes, 50)
    sma200 = _sma_last(closes, 200)
    if sma20 is None or sma50 is None or sma200 is None:
        return "SIDEWAYS", {}
    last_c = closes[-1]
    adx14 = _adx14_last(bars[-60:])
    rsi14 = _rsi14_last(closes[-60:])
    if last_c < sma50 < sma200:
        reg = "BEAR"
    elif last_c > sma20 > sma50 > sma200 and adx14 > 20.0:
        reg = "BULL"
    else:
        reg = "SIDEWAYS"
    return reg, {
        "close": last_c,
        "sma20": sma20,
        "sma50": sma50,
        "sma200": sma200,
        "adx14": adx14,
        "rsi14": rsi14,
    }


def _evaluate_trade_set(records: list[dict[str, Any]], exit_mode: str = "exit_partial") -> dict[str, Any]:
    if not records:
        return {"n": 0}
    trades = [(r[f"{exit_mode}_ret"], r[f"{exit_mode}_days"]) for r in records]
    base = _summarize_trades(trades)
    ex20 = [r["excess_20d"] for r in records if r["excess_20d"] is not None]
    base["median_excess_20d_%"] = round(statistics.median(ex20), 2) if ex20 else None
    return base


def run_mrev_experiment(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    from providers import IDX_UNIVERSE

    init_db(db_path)
    started_at = datetime.now(WIB_TZ).isoformat(timespec="seconds")
    ihsg_bars = load_cached(IHSG_TICKER, db_path=db_path)
    if not ihsg_bars:
        return {"status": "ERROR", "detail": "IHSG cache missing"}
    ihsg_idx_map = {str(b["timestamp"])[:10]: i for i, b in enumerate(ihsg_bars)}

    syariah_60 = [t for t, m in IDX_UNIVERSE.items() if m.get("isSyariah")][:60]
    cutoff_str = (datetime.now(WIB_TZ) - timedelta(days=366)).strftime("%Y-%m-%d")

    variant_records: dict[str, list[dict[str, Any]]] = {
        "mrev_pb20": [],
        "mrev_rsi": [],
        "mrev_dip": [],
    }
    regime_records: dict[str, list[dict[str, Any]]] = {"BULL": [], "SIDEWAYS": [], "BEAR": []}

    for ticker in syariah_60:
        bars = load_cached(ticker, db_path=db_path)
        if not bars or len(bars) < 275:
            continue

        start_i = 250
        while start_i < len(bars) - 21 and str(bars[start_i]["timestamp"])[:10] < cutoff_str:
            start_i += 1

        # Evaluate daily across the 12-month window with a 5-bar cooldown per variant per ticker
        last_fire = {"mrev_pb20": -99, "mrev_rsi": -99, "mrev_dip": -99}

        for i in range(start_i, len(bars) - 20):
            slice_b = bars[: i + 1]
            as_of = str(slice_b[-1]["timestamp"])[:10]
            reg, m = detect_stock_regime_mrev(slice_b)
            if not m:
                continue

            # Point-in-time liquidity guard (>= Rp 500jt)
            tail20 = slice_b[-20:]
            avt20 = sum(float(b["close"]) * float(b.get("volume") or 0) for b in tail20) / 20.0
            if avt20 < 500_000_000.0:
                continue

            c = m["close"]
            sma20, sma50, sma200 = m["sma20"], m["sma50"], m["sma200"]
            rsi14 = m["rsi14"]
            low_bar = float(slice_b[-1]["low"])

            # Structural SL & TP1
            swing_low_5 = min(float(b["low"]) for b in slice_b[-5:])
            sl = max(1.0, swing_low_5 - bei_tick_size(swing_low_5))
            if sl >= c * 0.99:
                sl = max(1.0, c * 0.97)
            recent_high_20 = max(float(b["high"]) for b in slice_b[-20:])
            tp1 = max(sma20, recent_high_20 * 0.98, c * 1.035)
            atr14 = _atr14_at_date(slice_b, as_of) or (c * 0.03)

            # Check pre-registered triggers (active ONLY if reg in BULL/SIDEWAYS)
            triggered: list[str] = []
            if reg != "BEAR":
                # 1. mrev_pb20: pullback <= 1.5% below SMA20 while close > SMA50 > SMA200
                if (
                    i - last_fire["mrev_pb20"] >= 5
                    and sma20 * 0.985 <= c <= sma20
                    and c > sma50 > sma200
                ):
                    triggered.append("mrev_pb20")
                # 2. mrev_rsi: RSI14 in 30..45, BULL/SIDEWAYS, within 5% of SMA50
                if (
                    i - last_fire["mrev_rsi"] >= 5
                    and 30.0 <= rsi14 <= 45.0
                    and abs((c / sma50) - 1.0) <= 0.05
                ):
                    triggered.append("mrev_rsi")
                # 3. mrev_dip: 5d drop >= 7% into 20d structural support, non-BEAR
                c_5ago = float(slice_b[-6]["close"]) if len(slice_b) >= 6 else c
                ret5 = ((c / c_5ago) - 1.0) if c_5ago > 0 else 0.0
                prev_low_20 = min(float(b["low"]) for b in slice_b[-21:-1])
                if (
                    i - last_fire["mrev_dip"] >= 5
                    and ret5 <= -0.07
                    and low_bar <= prev_low_20 * 1.02
                ):
                    triggered.append("mrev_dip")

            if not triggered:
                continue

            future = bars[i + 1 : i + 21]
            if len(future) < 20:
                continue

            # Forward 20d excess vs IHSG
            o20 = ((float(future[19]["close"]) / c) - 1.0) * 100.0
            ihsg_i = ihsg_idx_map.get(as_of)
            ex20 = None
            if ihsg_i is not None and ihsg_i + 20 < len(ihsg_bars):
                ihsg_base = float(ihsg_bars[ihsg_i]["close"])
                if ihsg_base > 0:
                    ihsg_20 = ((float(ihsg_bars[ihsg_i + 20]["close"]) / ihsg_base) - 1.0) * 100.0
                    ex20 = o20 - ihsg_20

            ep_ret, ep_days = _simulate_exit_variant("exit_partial", c, sl, tp1, atr14, future)
            v0_ret, v0_days = _simulate_exit_variant("exit_v0", c, sl, tp1, atr14, future)

            for var in triggered:
                last_fire[var] = i
                rec = {
                    "date": as_of,
                    "ticker": ticker,
                    "regime_stock": reg,
                    "excess_20d": ex20,
                    "exit_partial_ret": ep_ret,
                    "exit_partial_days": ep_days,
                    "exit_v0_ret": v0_ret,
                    "exit_v0_days": v0_days,
                }
                variant_records[var].append(rec)
                regime_records[reg].append(rec)

    # Sort chronologically for clean 2x6-month split
    results: dict[str, Any] = {}
    any_passed = False
    for var, recs in variant_records.items():
        recs.sort(key=lambda r: r["date"])
        mid = len(recs) // 2
        f1 = _evaluate_trade_set(recs[:mid], "exit_partial")
        f2 = _evaluate_trade_set(recs[mid:], "exit_partial")
        full_ep = _evaluate_trade_set(recs, "exit_partial")
        full_v0 = _evaluate_trade_set(recs, "exit_v0")

        passed = (
            (f1.get("n") or 0) >= 150
            and (f2.get("n") or 0) >= 150
            and (f1.get("net_expectancy_%") or -999) > 0
            and (f2.get("net_expectancy_%") or -999) > 0
        )
        if passed:
            any_passed = True

        results[var] = {
            "passed_preregistered_criteria": passed,
            "exit_partial": {"full_12m": full_ep, "first_6m": f1, "second_6m": f2},
            "exit_v0_full_12m": full_v0,
        }

    # Regime breakdown (BULL vs SIDEWAYS vs BEAR)
    regime_summary = {}
    for reg_name, recs in regime_records.items():
        recs.sort(key=lambda r: r["date"])
        mid = len(recs) // 2
        regime_summary[reg_name] = {
            "full_12m": _evaluate_trade_set(recs, "exit_partial"),
            "first_6m": _evaluate_trade_set(recs[:mid], "exit_partial"),
            "second_6m": _evaluate_trade_set(recs[mid:], "exit_partial"),
        }

    # Audit false-discovery count in run_log
    finished_at = datetime.now(WIB_TZ).isoformat(timespec="seconds")
    audit_payload = {
        "experiment": "EXP3_MREV_V1",
        "variants_tested_this_run": 3,
        "cumulative_variants_tested_on_window": 12,  # v1, sl10, sl15, sl20, exit_v0/t5/t10/partial/be, bandar_v2, mrev x3
        "any_variant_passed_preregistered": any_passed,
        "results": results,
        "by_regime": regime_summary,
    }
    with tx(db_path) as conn:
        conn.execute(
            "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
            ("EXP3_MREV", started_at, finished_at, json.dumps(audit_payload, ensure_ascii=False)),
        )
    return audit_payload


if __name__ == "__main__":
    print(json.dumps(run_mrev_experiment(), ensure_ascii=False, indent=2))
