"""Experiment 1: Controlled SL Sensitivity Sweep (1.0x / 1.5x / 2.0x ATR) without touching v1 baseline."""

from __future__ import annotations

import json
import statistics
from pathlib import Path
from typing import Any, Optional

from alpha.backfiller import backfill_outcomes, insert_signal_row
from alpha.db import get_conn, init_db
from alpha.engine_adapter import SignalResult
from alpha.market_data import load_cached


def _atr14_at_date(bars: list[dict[str, Any]], as_of: str) -> Optional[float]:
    sliced = [b for b in bars if str(b["timestamp"])[:10] <= as_of]
    if len(sliced) < 16:
        return None
    trs: list[float] = []
    for i in range(1, len(sliced)):
        h = float(sliced[i]["high"])
        l = float(sliced[i]["low"])
        pc = float(sliced[i - 1]["close"])
        trs.append(max(h - l, abs(h - pc), abs(l - pc)))
    # Wilder smoothing
    atr = sum(trs[:14]) / 14.0
    for tr in trs[14:]:
        atr = (atr * 13.0 + tr) / 14.0
    return atr if atr > 0 else None


def run_sl_sensitivity_sweep(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Create controlled variants sl10, sl15, sl20 from v1 baseline signals (never mutating v1)."""
    init_db(db_path)
    conn = get_conn(db_path)
    base_rows = conn.execute(
        "SELECT * FROM signal_log WHERE source='BACKFILL' AND engine_version='v1' ORDER BY signal_date ASC"
    ).fetchall()

    price_cache: dict[str, list[dict[str, Any]]] = {}
    variants = [("sl10", 1.0), ("sl15", 1.5), ("sl20", 2.0)]

    inserted = {v: 0 for v, _ in variants}
    for row in base_rows:
        ticker = row["ticker"]
        if ticker not in price_cache:
            price_cache[ticker] = load_cached(ticker, db_path=db_path) or []
        bars = price_cache[ticker]
        entry = float(row["entry_ref"] or 0.0)
        if not bars or entry <= 0:
            continue
        atr14 = _atr14_at_date(bars, str(row["signal_date"])[:10])
        if not atr14:
            continue

        tp1 = round(entry + 2.0 * atr14, 2)  # TP1 fixed at 2.0x ATR across all 3 variants
        tp2 = round(entry + 3.5 * atr14, 2)
        vetos = json.loads(row["vetos_active"] or "[]")
        pillars = json.loads(row["pillar_scores"] or "{}")
        active = json.loads(row["active_pillars"] or "[]")

        for ver, mult in variants:
            sl = round(max(1.0, entry - mult * atr14), 2)
            risk = max(entry - sl, 1e-6)
            net_rr = round(((tp1 - entry) * 0.996) / (risk * 1.004), 2)
            sig = SignalResult(
                score_raw=float(row["score_raw"] or 0),
                score_final=float(row["score_final"] or 0),
                confidence=float(row["confidence"] or 0),
                decision=str(row["decision"] or "WAIT"),
                regime_stock=str(row["regime_stock"] or "TRANSITION"),
                regime_ihsg=str(row["regime_ihsg"] or "NEUTRAL"),
                vetos_active=vetos,
                veto_primary=row["veto_primary"],
                pillar_scores=pillars,
                active_pillars=active,
                entry_ref=entry,
                stop_loss=sl,
                tp1=tp1,
                tp2=tp2,
                net_rr=net_rr,
            )
            if insert_signal_row(
                str(row["signal_date"])[:10],
                ticker,
                sig,
                source="BACKFILL",
                engine_version=ver,
                db_path=db_path,
            ):
                inserted[ver] += 1

    # Compute forward outcomes for all new variant rows (v1 rows untouched)
    out_stats = backfill_outcomes(db_path=db_path)

    # Summarize comparison table + 2x6-month split + outcome_5d vs outcome_20d
    summary: dict[str, Any] = {"inserted": inserted, "outcomes_updated": out_stats.get("updated", 0), "variants": {}}
    for ver, mult in variants:
        rows = conn.execute(
            """
            SELECT signal_date, entry_ref, stop_loss, tp1, outcome_5d, outcome_20d, excess_20d,
                   sl_hit, tp1_hit, sl_first
            FROM signal_log
            WHERE source='BACKFILL' AND engine_version=? AND outcome_20d IS NOT NULL
            ORDER BY signal_date ASC
            """,
            (ver,),
        ).fetchall()
        if not rows:
            continue

        def _metrics(subset: list[Any]) -> dict[str, Any]:
            n = len(subset)
            resolved = [r for r in subset if r["sl_hit"] == 1 or r["tp1_hit"] == 1]
            sl_first_cnt = sum(1 for r in resolved if r["sl_first"] == 1)
            tp1_first_cnt = sum(1 for r in resolved if r["sl_first"] == 0)
            sl_first_rate = round(100.0 * sl_first_cnt / max(len(resolved), 1), 1)
            tp1_first_rate = round(100.0 * tp1_first_cnt / max(len(resolved), 1), 1)
            # Expectancy in % using actual TP1/SL distance on resolved trades
            win_r = tp1_first_cnt / max(len(resolved), 1)
            loss_r = sl_first_cnt / max(len(resolved), 1)
            avg_tp_pct = statistics.mean([(r["tp1"] / r["entry_ref"] - 1.0) * 100.0 for r in resolved]) if resolved else 0.0
            avg_sl_pct = statistics.mean([(1.0 - r["stop_loss"] / r["entry_ref"]) * 100.0 for r in resolved]) if resolved else 0.0
            expectancy_pct = round(win_r * avg_tp_pct - loss_r * avg_sl_pct, 2)
            o5 = [float(r["outcome_5d"]) for r in subset if r["outcome_5d"] is not None]
            o20 = [float(r["outcome_20d"]) for r in subset if r["outcome_20d"] is not None]
            ex20 = [float(r["excess_20d"]) for r in subset if r["excess_20d"] is not None]
            return {
                "n": n,
                "resolved": len(resolved),
                "sl_first_rate_%": sl_first_rate,
                "tp1_first_rate_%": tp1_first_rate,
                "expectancy_%": expectancy_pct,
                "median_outcome_5d_%": round(statistics.median(o5), 2) if o5 else None,
                "median_outcome_20d_%": round(statistics.median(o20), 2) if o20 else None,
                "median_excess_20d_%": round(statistics.median(ex20), 2) if ex20 else None,
            }

        mid = len(rows) // 2
        summary["variants"][ver] = {
            "sl_atr_mult": mult,
            "full_12m": _metrics(rows),
            "first_6m": _metrics(rows[:mid]),
            "second_6m": _metrics(rows[mid:]),
        }

    return summary


if __name__ == "__main__":
    print(json.dumps(run_sl_sensitivity_sweep(), ensure_ascii=False, indent=2))
