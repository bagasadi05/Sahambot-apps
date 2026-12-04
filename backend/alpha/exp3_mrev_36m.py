"""Parallel 24-36 Month Regime-Conditional Test for mrev_pb20 (zero Yahoo calls, separate research track)."""

from __future__ import annotations

import json
import statistics
from pathlib import Path
from typing import Any, Optional

from alpha.db import init_db
from alpha.engine_adapter import compute_ihsg_regime_pit
from alpha.exit_replay import _simulate_exit_variant, _summarize_trades, bei_tick_size
from alpha.exp1_sl_sweep import _atr14_at_date
from alpha.exp3_mrev import detect_stock_regime_mrev
from alpha.market_data import IHSG_TICKER, load_cached


def run_mrev_pb20_36m(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Test pre-registered mrev_pb20 across the full ~24-month cached OHLCV window (3y cache - 250d SMA200 warmup)."""
    from providers import IDX_UNIVERSE

    init_db(db_path)
    ihsg_bars = load_cached(IHSG_TICKER, db_path=db_path)
    if not ihsg_bars:
        return {"status": "ERROR", "detail": "IHSG cache missing"}
    ihsg_idx_map = {str(b["timestamp"])[:10]: i for i, b in enumerate(ihsg_bars)}

    syariah_60 = [t for t, m in IDX_UNIVERSE.items() if m.get("isSyariah")][:60]
    records: list[dict[str, Any]] = []

    for ticker in syariah_60:
        bars = load_cached(ticker, db_path=db_path)
        if not bars or len(bars) < 280:
            continue
        last_fire = -99
        for i in range(250, len(bars) - 20):
            slice_b = bars[: i + 1]
            as_of = str(slice_b[-1]["timestamp"])[:10]
            reg, m = detect_stock_regime_mrev(slice_b)
            if not m or reg == "BEAR":
                continue
            tail20 = slice_b[-20:]
            avt20 = sum(float(b["close"]) * float(b.get("volume") or 0) for b in tail20) / 20.0
            if avt20 < 500_000_000.0:
                continue

            c, sma20, sma50, sma200 = m["close"], m["sma20"], m["sma50"], m["sma200"]
            if not (i - last_fire >= 5 and sma20 * 0.985 <= c <= sma20 and c > sma50 > sma200):
                continue

            ihsg_i = ihsg_idx_map.get(as_of)
            if ihsg_i is None or ihsg_i < 200 or ihsg_i + 20 >= len(ihsg_bars):
                continue
            _, ihsg_reg = compute_ihsg_regime_pit(ihsg_bars[: ihsg_i + 1])

            future = bars[i + 1 : i + 21]
            if len(future) < 20:
                continue

            swing_low_5 = min(float(b["low"]) for b in slice_b[-5:])
            sl = max(1.0, swing_low_5 - bei_tick_size(swing_low_5))
            if sl >= c * 0.99:
                sl = max(1.0, c * 0.97)
            recent_high_20 = max(float(b["high"]) for b in slice_b[-20:])
            tp1 = max(sma20, recent_high_20 * 0.98, c * 1.035)
            atr14 = _atr14_at_date(slice_b, as_of) or (c * 0.03)

            ep_ret, ep_days = _simulate_exit_variant("exit_partial", c, sl, tp1, atr14, future)
            o20 = ((float(future[19]["close"]) / c) - 1.0) * 100.0
            ihsg_base = float(ihsg_bars[ihsg_i]["close"])
            ihsg_20 = ((float(ihsg_bars[ihsg_i + 20]["close"]) / ihsg_base) - 1.0) * 100.0 if ihsg_base > 0 else 0.0

            last_fire = i
            records.append(
                {
                    "date": as_of,
                    "ticker": ticker,
                    "ihsg_regime": ihsg_reg,
                    "ep_ret": ep_ret,
                    "ep_days": ep_days,
                    "excess_20d": o20 - ihsg_20,
                }
            )

    records.sort(key=lambda r: r["date"])

    def _pack(sub: list[dict[str, Any]]) -> dict[str, Any]:
        if not sub:
            return {"n": 0}
        s = _summarize_trades([(r["ep_ret"], r["ep_days"]) for r in sub])
        s["median_excess_20d_%"] = round(statistics.median([r["excess_20d"] for r in sub]), 2)
        s["date_range"] = f"{sub[0]['date']}..{sub[-1]['date']}"
        return s

    by_ihsg = {rg: _pack([r for r in records if r["ihsg_regime"] == rg]) for rg in ("BULLISH", "NEUTRAL", "BEARISH")}
    q_size = max(1, len(records) // 4)
    by_period = {
        f"period_{k + 1}": _pack(records[k * q_size : (len(records) if k == 3 else (k + 1) * q_size)])
        for k in range(4)
    }

    return {
        "research_track": "mrev_pb20_36m_cached_regime_check",
        "full_window": _pack(records),
        "by_ihsg_regime": by_ihsg,
        "by_4_chronological_periods": by_period,
    }


if __name__ == "__main__":
    print(json.dumps(run_mrev_pb20_36m(), ensure_ascii=False, indent=2))
