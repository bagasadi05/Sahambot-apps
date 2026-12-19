"""Experiment 1b: Post-hoc Exit Management Replay on existing v1 mature signals (zero Yahoo calls).

Variants tested (all with 0.45% round-trip cost + 1 BEI tick slippage, conservative SL-first):
- exit_v0: Hold until SL / TP1 / day 20 close (baseline)
- exit_t5: SL / TP1 with hard time-stop at close of trading day 5
- exit_t10: SL / TP1 with hard time-stop at close of trading day 10
- exit_partial: Sell 50% at min(TP1, entry * 1.04); trail remaining 50% with Chandelier 2x ATR, max 20d
- exit_breakeven: Once high >= entry * 1.03, move SL to entry (breakeven); rest like exit_v0
"""

from __future__ import annotations

import json
import statistics
from pathlib import Path
from typing import Any, Optional

from alpha.db import get_conn, init_db
from alpha.exp1_sl_sweep import _atr14_at_date
from alpha.market_data import load_cached

ROUNDTRIP_COST_PCT = 0.45  # 0.20% buy + 0.25% sell + tax


def bei_tick_size(price: float) -> float:
    """Tick size when stepping UP by 1 BEI tick from `price`."""
    if price < 200:
        return 1.0
    if price < 500:
        return 2.0
    if price < 2000:
        return 5.0
    if price < 5000:
        return 10.0
    return 25.0


def bei_tick_size_down(price: float) -> float:
    """Tick size when stepping DOWN by 1 BEI tick from `price` (handles exact tier boundaries)."""
    if price <= 200:
        return 1.0
    if price <= 500:
        return 2.0
    if price <= 2000:
        return 5.0
    if price <= 5000:
        return 10.0
    return 25.0


def round_to_bei_tick(price: float) -> float:
    """Round price to the nearest valid BEI tick fraction."""
    if price <= 1.0:
        return 1.0
    tick = bei_tick_size(price)
    return float(max(1.0, round(price / tick) * tick))


def _net_ret_pct(entry: float, exit_price: float) -> float:
    """Net return (%) after 1 BEI tick slippage on exit (tier-boundary-safe) and 0.45% round-trip fee."""
    slip_exit = max(1.0, exit_price - bei_tick_size_down(exit_price))
    gross_pct = ((slip_exit / entry) - 1.0) * 100.0
    return gross_pct - ROUNDTRIP_COST_PCT


def _stop_fill_price(sl_level: float, bar: dict[str, Any]) -> float:
    """Overnight gap-down fill: if bar opens below SL, fill at bar open; else fill at SL."""
    raw_open = bar.get("open")
    if raw_open is not None:
        bar_open = float(raw_open)
        if bar_open > 0.0 and bar_open < sl_level:
            return bar_open
    return sl_level


def _resolve_partial_target(entry: float, tp1: Optional[float]) -> float:
    """Compute BEI-tick-rounded partial target, guarding against tp1 <= entry."""
    fallback = round_to_bei_tick(entry * 1.04)
    if fallback <= entry:
        fallback = entry + bei_tick_size(entry)
    if tp1 is None or tp1 <= entry:
        return fallback
    target = round_to_bei_tick(min(tp1, entry * 1.04))
    if target <= entry:
        return fallback
    return target


def simulate_exit_detailed(
    variant: str,
    entry: float,
    sl_init: float,
    tp1: Optional[float],
    atr14: float,
    future_bars: list[dict[str, Any]],
    apply_entry_slippage: bool = False,
) -> dict[str, Any]:
    """Simulate exit rules and return detailed status including whether position closed."""
    eff_entry = (entry + bei_tick_size(entry)) if apply_entry_slippage else entry
    max_days = 5 if variant == "exit_t5" else (10 if variant == "exit_t10" else 20)
    win = future_bars[: min(max_days, len(future_bars))]
    if not win:
        return {
            "closed": False,
            "net_return_pct": -ROUNDTRIP_COST_PCT,
            "holding_days": 0,
            "exit_date": None,
            "exit_price": None,
            "close_reason": "NO_BARS",
        }

    tp1_eff = tp1 if (tp1 is not None and tp1 > eff_entry) else round_to_bei_tick(eff_entry * 1.08)

    if variant in {"exit_v0", "exit_t5", "exit_t10"}:
        sl_cur = round_to_bei_tick(sl_init)
        for idx, b in enumerate(win, start=1):
            lo, hi = float(b["low"]), float(b["high"])
            bar_open = float(b.get("open") or 0.0)
            hit_s = lo <= sl_cur or (bar_open > 0.0 and bar_open <= sl_cur)
            hit_t = hi >= tp1_eff
            if hit_s:  # conservative: if both hit same bar, SL first
                fill_px = _stop_fill_price(sl_cur, b)
                return {
                    "closed": True,
                    "net_return_pct": _net_ret_pct(eff_entry, fill_px),
                    "holding_days": idx,
                    "exit_date": str(b["timestamp"])[:10],
                    "exit_price": round(fill_px, 2),
                    "close_reason": "STOP_LOSS",
                }
            if hit_t:
                return {
                    "closed": True,
                    "net_return_pct": _net_ret_pct(eff_entry, tp1_eff),
                    "holding_days": idx,
                    "exit_date": str(b["timestamp"])[:10],
                    "exit_price": round(tp1_eff, 2),
                    "close_reason": "TP1",
                }
        last_c = float(win[-1]["close"])
        closed = len(win) >= max_days
        return {
            "closed": closed,
            "net_return_pct": _net_ret_pct(eff_entry, last_c),
            "holding_days": len(win),
            "exit_date": str(win[-1]["timestamp"])[:10] if closed else None,
            "exit_price": round(last_c, 2) if closed else None,
            "close_reason": f"TIME_STOP_{max_days}D" if closed else "OPEN",
        }

    if variant == "exit_breakeven":
        sl_cur = round_to_bei_tick(sl_init)
        be_trigger = eff_entry * 1.03
        for idx, b in enumerate(win, start=1):
            lo, hi = float(b["low"]), float(b["high"])
            bar_open = float(b.get("open") or 0.0)
            # Conservative: check current SL before raising SL on the same bar
            if lo <= sl_cur or (bar_open > 0.0 and bar_open <= sl_cur):
                fill_px = _stop_fill_price(sl_cur, b)
                return {
                    "closed": True,
                    "net_return_pct": _net_ret_pct(eff_entry, fill_px),
                    "holding_days": idx,
                    "exit_date": str(b["timestamp"])[:10],
                    "exit_price": round(fill_px, 2),
                    "close_reason": "STOP_LOSS",
                }
            if hi >= tp1_eff:
                return {
                    "closed": True,
                    "net_return_pct": _net_ret_pct(eff_entry, tp1_eff),
                    "holding_days": idx,
                    "exit_date": str(b["timestamp"])[:10],
                    "exit_price": round(tp1_eff, 2),
                    "close_reason": "TP1",
                }
            if hi >= be_trigger and sl_cur < eff_entry:
                sl_cur = round_to_bei_tick(eff_entry)
        last_c = float(win[-1]["close"])
        closed = len(win) >= max_days
        return {
            "closed": closed,
            "net_return_pct": _net_ret_pct(eff_entry, last_c),
            "holding_days": len(win),
            "exit_date": str(win[-1]["timestamp"])[:10] if closed else None,
            "exit_price": round(last_c, 2) if closed else None,
            "close_reason": f"TIME_STOP_{max_days}D" if closed else "OPEN",
        }

    if variant == "exit_partial":
        partial_target = _resolve_partial_target(eff_entry, tp1)
        half_sold = False
        first_half_ret = 0.0
        first_half_day = 0
        highest_high = eff_entry
        sl_cur = round_to_bei_tick(sl_init)

        for idx, b in enumerate(win, start=1):
            lo, hi = float(b["low"]), float(b["high"])
            bar_open = float(b.get("open") or 0.0)
            if not half_sold:
                if lo <= sl_cur or (bar_open > 0.0 and bar_open <= sl_cur):
                    fill_px = _stop_fill_price(sl_cur, b)
                    return {
                        "closed": True,
                        "net_return_pct": _net_ret_pct(eff_entry, fill_px),
                        "holding_days": idx,
                        "exit_date": str(b["timestamp"])[:10],
                        "exit_price": round(fill_px, 2),
                        "close_reason": "STOP_LOSS",
                    }
                if hi >= partial_target:
                    half_sold = True
                    first_half_ret = _net_ret_pct(eff_entry, partial_target)
                    first_half_day = idx
                    highest_high = max(highest_high, hi)
                    sl_cur = max(sl_cur, round_to_bei_tick(highest_high - 2.0 * atr14))
            else:
                if lo <= sl_cur or (bar_open > 0.0 and bar_open <= sl_cur):
                    fill_px = _stop_fill_price(sl_cur, b)
                    second_half_ret = _net_ret_pct(eff_entry, fill_px)
                    avg_days = int(round((first_half_day + idx) / 2.0))
                    blended_exit_px = 0.5 * partial_target + 0.5 * fill_px
                    return {
                        "closed": True,
                        "net_return_pct": 0.5 * first_half_ret + 0.5 * second_half_ret,
                        "holding_days": avg_days,
                        "exit_date": str(b["timestamp"])[:10],
                        "exit_price": round(blended_exit_px, 2),
                        "close_reason": "PARTIAL_THEN_CHANDELIER_SL",
                    }
                highest_high = max(highest_high, hi)
                sl_cur = max(sl_cur, round_to_bei_tick(highest_high - 2.0 * atr14))

        last_c = float(win[-1]["close"])
        closed = len(win) >= max_days
        if half_sold:
            second_half_ret = _net_ret_pct(eff_entry, last_c)
            avg_days = int(round((first_half_day + len(win)) / 2.0))
            blended_exit_px = 0.5 * partial_target + 0.5 * last_c
            return {
                "closed": closed,
                "net_return_pct": 0.5 * first_half_ret + 0.5 * second_half_ret,
                "holding_days": avg_days,
                "exit_date": str(win[-1]["timestamp"])[:10] if closed else None,
                "exit_price": round(blended_exit_px, 2) if closed else None,
                "close_reason": "PARTIAL_THEN_TIME_STOP_20D" if closed else "OPEN_PARTIAL",
            }
        return {
            "closed": closed,
            "net_return_pct": _net_ret_pct(eff_entry, last_c),
            "holding_days": len(win),
            "exit_date": str(win[-1]["timestamp"])[:10] if closed else None,
            "exit_price": round(last_c, 2) if closed else None,
            "close_reason": "TIME_STOP_20D" if closed else "OPEN",
        }

    if variant in {"hold_20d", "hold_20d_sl10"}:
        sl10_level = eff_entry * 0.90
        if variant == "hold_20d_sl10":
            for idx, b in enumerate(win, start=1):
                c = float(b["close"])
                if c <= sl10_level:
                    return {
                        "closed": True,
                        "net_return_pct": _net_ret_pct(eff_entry, c),
                        "holding_days": idx,
                        "exit_date": str(b["timestamp"])[:10],
                        "exit_price": round(c, 2),
                        "close_reason": "CLOSE_SL_10PCT",
                    }
        last_c = float(win[-1]["close"])
        closed = len(win) >= max_days
        return {
            "closed": closed,
            "net_return_pct": _net_ret_pct(eff_entry, last_c),
            "holding_days": len(win),
            "exit_date": str(win[-1]["timestamp"])[:10] if closed else None,
            "exit_price": round(last_c, 2) if closed else None,
            "close_reason": "HOLD_20D_MATURED" if closed else "OPEN",
        }

    raise ValueError(f"Unknown exit variant: {variant}")


def _simulate_exit_variant(
    variant: str,
    entry: float,
    sl_init: float,
    tp1: Optional[float],
    atr14: float,
    future_bars: list[dict[str, Any]],
    apply_entry_slippage: bool = False,
) -> tuple[float, int]:
    """Return (net_return_pct, holding_days) for a single trade."""
    detail = simulate_exit_detailed(
        variant=variant,
        entry=entry,
        sl_init=sl_init,
        tp1=tp1,
        atr14=atr14,
        future_bars=future_bars,
        apply_entry_slippage=apply_entry_slippage,
    )
    return float(detail["net_return_pct"]), int(detail["holding_days"])


def _summarize_trades(trades: list[tuple[float, int]]) -> dict[str, Any]:
    if not trades:
        return {"n": 0}
    rets = [r for r, _ in trades]
    days = [d for _, d in trades]
    wins = [r for r in rets if r > 0]
    losses = [r for r in rets if r <= 0]
    winrate = len(wins) / len(rets)
    avg_win = statistics.mean(wins) if wins else 0.0
    avg_loss = abs(statistics.mean(losses)) if losses else 0.0
    expectancy = winrate * avg_win - (1.0 - winrate) * avg_loss

    max_consec_loss = 0
    cur_loss = 0
    for r in rets:
        if r <= 0:
            cur_loss += 1
            if cur_loss > max_consec_loss:
                max_consec_loss = cur_loss
        else:
            cur_loss = 0

    return {
        "n": len(rets),
        "net_expectancy_%": round(expectancy, 3),
        "median_return_%": round(statistics.median(rets), 2),
        "winrate_%": round(winrate * 100.0, 1),
        "max_consecutive_losses": max_consec_loss,
        "expected_holding_days": round(statistics.mean(days), 1),
    }


def reconcile_sl_first_discrepancy(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Task 0: Reconcile why v1 baseline sl_first (63.9%) differed from sl10 sweep (70.2%)."""
    init_db(db_path)
    conn = get_conn(db_path)
    v1_rows = conn.execute(
        "SELECT entry_ref, stop_loss, tp1, sl_hit, tp1_hit, sl_first FROM signal_log "
        "WHERE source='BACKFILL' AND engine_version='v1' AND outcome_20d IS NOT NULL"
    ).fetchall()
    sl10_rows = conn.execute(
        "SELECT entry_ref, stop_loss, tp1, sl_hit, tp1_hit, sl_first FROM signal_log "
        "WHERE source='BACKFILL' AND engine_version='sl10' AND outcome_20d IS NOT NULL"
    ).fetchall()

    def _stats(rows: list[Any]) -> dict[str, Any]:
        res = [r for r in rows if r["sl_hit"] == 1 or r["tp1_hit"] == 1]
        sl_dists = [(1.0 - r["stop_loss"] / r["entry_ref"]) * 100.0 for r in rows if r["stop_loss"] and r["entry_ref"]]
        tp_dists = [(r["tp1"] / r["entry_ref"] - 1.0) * 100.0 for r in rows if r["tp1"] and r["entry_ref"]]
        sl_dist = statistics.median(sl_dists) if sl_dists else 0.0
        tp_dist = statistics.median(tp_dists) if tp_dists else 0.0
        sl_f = round(100.0 * sum(1 for r in res if r["sl_first"] == 1) / max(len(res), 1), 1)
        return {
            "n": len(rows),
            "resolved": len(res),
            "sl_first_rate_%": sl_f,
            "median_sl_dist_from_close_%": round(sl_dist, 2),
            "median_tp1_dist_from_close_%": round(tp_dist, 2),
        }

    return {"v1_baseline": _stats(v1_rows), "sl10_sweep": _stats(sl10_rows)}


def run_exit_replay(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Run all 5 exit variants on existing v1 mature signals (split 2x6-month)."""
    init_db(db_path)
    conn = get_conn(db_path)
    rows = conn.execute(
        """
        SELECT signal_date, ticker, entry_ref, stop_loss, tp1
        FROM signal_log
        WHERE source='BACKFILL' AND engine_version='v1' AND outcome_20d IS NOT NULL
        ORDER BY signal_date ASC
        """
    ).fetchall()

    price_cache: dict[str, list[dict[str, Any]]] = {}
    variants = ["exit_v0", "exit_t5", "exit_t10", "exit_partial", "exit_breakeven"]
    mid = len(rows) // 2

    out: dict[str, Any] = {
        "reconciliation_task0": reconcile_sl_first_discrepancy(db_path),
        "total_v1_signals": len(rows),
        "variants": {},
    }

    for var in variants:
        all_trades: list[tuple[float, int]] = []
        first_trades: list[tuple[float, int]] = []
        second_trades: list[tuple[float, int]] = []

        for idx, r in enumerate(rows):
            t = r["ticker"]
            if t not in price_cache:
                price_cache[t] = load_cached(t, db_path=db_path) or []
            bars = price_cache[t]
            as_of = str(r["signal_date"])[:10]
            future = [b for b in bars if str(b["timestamp"])[:10] > as_of]
            entry = float(r["entry_ref"] or 0.0)
            if len(future) < 20 or entry <= 0:
                continue
            sl = float(r["stop_loss"]) if r["stop_loss"] is not None else entry * 0.95
            tp1 = float(r["tp1"]) if r["tp1"] is not None else entry * 1.08
            atr14 = _atr14_at_date(bars, as_of) or (entry * 0.03)
            tr = _simulate_exit_variant(var, entry, sl, tp1, atr14, future, apply_entry_slippage=True)
            all_trades.append(tr)
            if idx < mid:
                first_trades.append(tr)
            else:
                second_trades.append(tr)

        s_full = _summarize_trades(all_trades)
        s_1 = _summarize_trades(first_trades)
        s_2 = _summarize_trades(second_trades)
        e1 = s_1.get("net_expectancy_%")
        e2 = s_2.get("net_expectancy_%")
        out["variants"][var] = {
            "full_12m": s_full,
            "first_6m": s_1,
            "second_6m": s_2,
            "positive_both_windows": bool(e1 is not None and e2 is not None and e1 > 0 and e2 > 0),
        }

    return out


if __name__ == "__main__":
    print(json.dumps(run_exit_replay(), ensure_ascii=False, indent=2))
