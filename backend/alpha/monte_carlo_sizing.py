"""Offline Monte Carlo Position Sizing & Risk-of-Ruin simulator on actual backfill trade distributions."""

from __future__ import annotations

import json
import random
import statistics
from pathlib import Path
from typing import Any, Optional

from alpha.db import get_conn, init_db
from alpha.exit_replay import _simulate_exit_variant
from alpha.exp1_sl_sweep import _atr14_at_date
from alpha.market_data import load_cached
from alpha.reports import dedupe_rows_min_spacing

DEFAULT_RISK_LEVELS: tuple[float, ...] = (0.005, 0.01, 0.02, 0.05)


def _run_mc_on_returns(
    r_multiples: list[float],
    risk_levels: Optional[list[float]] = None,
    n_paths: int = 1000,
    trades_per_path: int = 100,
    seed: int = 20261204,
) -> dict[str, Any]:
    if not r_multiples:
        return {"n_trades": 0}
    levels = list(DEFAULT_RISK_LEVELS) if risk_levels is None else list(risk_levels)
    wins = [r for r in r_multiples if r > 0]
    losses = [r for r in r_multiples if r <= 0]
    p_win = len(wins) / len(r_multiples)
    avg_win_r = statistics.mean(wins) if wins else 0.0
    avg_loss_r = abs(statistics.mean(losses)) if losses else 1.0
    payoff_b = (avg_win_r / avg_loss_r) if avg_loss_r > 1e-9 else 0.0
    kelly_raw = (
        (p_win - ((1.0 - p_win) / payoff_b)) / avg_loss_r
        if (payoff_b > 1e-9 and avg_loss_r > 1e-9)
        else -1.0
    )

    rng = random.Random(seed)
    by_risk: dict[str, Any] = {}
    for risk_frac in levels:
        max_dds: list[float] = []
        final_rets: list[float] = []
        ruin_30 = 0
        ruin_50 = 0
        for _ in range(n_paths):
            eq = 1.0
            peak = 1.0
            max_dd = 0.0
            for _ in range(trades_per_path):
                r_mult = rng.choice(r_multiples)
                eq *= max(0.01, 1.0 + risk_frac * r_mult)
                if eq > peak:
                    peak = eq
                dd = (peak - eq) / peak
                if dd > max_dd:
                    max_dd = dd
            max_dds.append(max_dd * 100.0)
            final_rets.append((eq - 1.0) * 100.0)
            if max_dd >= 0.30:
                ruin_30 += 1
            if max_dd >= 0.50:
                ruin_50 += 1
        max_dds.sort()
        by_risk[f"{risk_frac * 100:.1f}%_risk"] = {
            "median_max_dd_%": round(statistics.median(max_dds), 1),
            "p95_max_dd_%": round(max_dds[min(len(max_dds) - 1, int(0.95 * len(max_dds)))], 1),
            "risk_of_dd_30pct_%": round(100.0 * ruin_30 / n_paths, 1),
            "risk_of_dd_50pct_%": round(100.0 * ruin_50 / n_paths, 1),
            "median_100trade_return_%": round(statistics.median(final_rets), 1),
        }

    return {
        "n_source_trades": len(r_multiples),
        "winrate_%": round(p_win * 100.0, 1),
        "avg_win_R": round(avg_win_r, 2),
        "avg_loss_R": round(-avg_loss_r, 2),
        "expectancy_R": round(statistics.mean(r_multiples), 3),
        "kelly_fraction_raw": round(kelly_raw, 3),
        "kelly_recommended": round(max(0.0, kelly_raw * 0.25), 3),  # Quarter-Kelly floored at 0
        "simulations_100trades_1000paths": by_risk,
    }


def run_monte_carlo_sizing(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Compute R-multiples from v1 BUY/ACCUM signals under exit_v0 and exit_partial and run Monte Carlo."""
    init_db(db_path)
    conn = get_conn(db_path)
    raw_rows = [
        dict(r)
        for r in conn.execute(
            """
            SELECT signal_date, ticker, entry_ref, stop_loss, tp1, decision
            FROM signal_log
            WHERE source='BACKFILL' AND engine_version='v1'
              AND decision IN ('BUY','ACCUMULATE') AND outcome_20d IS NOT NULL
            ORDER BY signal_date ASC, ticker ASC
            """
        ).fetchall()
    ]
    rows = dedupe_rows_min_spacing(raw_rows, min_calendar_days=14)

    price_cache: dict[str, list[dict[str, Any]]] = {}
    r_v0: list[float] = []
    r_partial: list[float] = []
    skipped_invalid_sl = 0

    for r in rows:
        t = str(r["ticker"])
        if t not in price_cache:
            price_cache[t] = load_cached(t, db_path=db_path, min_bars=21) or []
        bars = price_cache[t]
        as_of = str(r["signal_date"])[:10]
        future = [b for b in bars if str(b["timestamp"])[:10] > as_of]
        entry = float(r["entry_ref"] or 0.0)
        if len(future) < 20 or entry <= 0:
            continue
        sl = float(r["stop_loss"]) if r["stop_loss"] is not None else entry * 0.95
        if sl <= 0.0 or sl >= entry:
            skipped_invalid_sl += 1
            continue
        sl_risk_pct = ((entry - sl) / entry) * 100.0
        if sl_risk_pct <= 1e-6:
            skipped_invalid_sl += 1
            continue
        tp1 = float(r["tp1"]) if r["tp1"] is not None else entry * 1.08
        atr14 = _atr14_at_date(bars, as_of) or (entry * 0.03)

        ret_v0, _ = _simulate_exit_variant("exit_v0", entry, sl, tp1, atr14, future)
        ret_ep, _ = _simulate_exit_variant("exit_partial", entry, sl, tp1, atr14, future)
        r_v0.append(ret_v0 / sl_risk_pct)
        r_partial.append(ret_ep / sl_risk_pct)

    return {
        "raw_signal_count": len(raw_rows),
        "deduped_signal_count": len(rows),
        "skipped_invalid_sl": skipped_invalid_sl,
        "v1_buy_accum_exit_v0": _run_mc_on_returns(r_v0),
        "v1_buy_accum_exit_partial": _run_mc_on_returns(r_partial),
    }


if __name__ == "__main__":
    print(json.dumps(run_monte_carlo_sizing(), ensure_ascii=False, indent=2))
