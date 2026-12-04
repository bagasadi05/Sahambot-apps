"""Experiment 4: Tiered Veto Evaluation (Hard vs Soft) on v1 mature signals with exit_partial.

Pre-registered rules:
- HARD veto (block to AVOID/WAIT, excluded from BUY/ACCUM): RSI >= 78, FALLING_KNIFE, RR < 1.0, ILLIQUID
- SOFT veto (cap 59 + point penalty, NOT hard-block): RSI 70-77, SLIGHTLY_LATE, RR 1.0-1.2, PASSED_TP1, IHSG_BEARISH
- Evaluates delta expectancy (exit_partial) & trade count vs v1 baseline across 2x6-month splits.
"""

from __future__ import annotations

import json
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

from alpha.db import get_conn, init_db, tx
from alpha.exit_replay import _simulate_exit_variant, _summarize_trades
from alpha.exp1_sl_sweep import _atr14_at_date
from alpha.exp3_mrev import _rsi14_last
from alpha.market_data import load_cached

WIB_TZ = timezone(timedelta(hours=7))


def run_tiered_veto_experiment(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    init_db(db_path)
    started_at = datetime.now(WIB_TZ).isoformat(timespec="seconds")
    conn = get_conn(db_path)
    rows = conn.execute(
        """
        SELECT signal_date, ticker, score_raw, score_final, decision, vetos_active,
               entry_ref, stop_loss, tp1, net_rr, excess_20d
        FROM signal_log
        WHERE source='BACKFILL' AND engine_version='v1' AND outcome_20d IS NOT NULL
        ORDER BY signal_date ASC
        """
    ).fetchall()

    price_cache: dict[str, list[dict[str, Any]]] = {}
    mid = len(rows) // 2

    v1_buy_trades: list[tuple[int, float, int]] = []
    tiered_buy_trades: list[tuple[int, float, int]] = []
    tiered_hard_blocked = 0
    tiered_soft_capped = 0

    for idx, r in enumerate(rows):
        t = r["ticker"]
        if t not in price_cache:
            price_cache[t] = load_cached(t, db_path=db_path) or []
        bars = price_cache[t]
        as_of = str(r["signal_date"])[:10]
        sliced = [b for b in bars if str(b["timestamp"])[:10] <= as_of]
        future = [b for b in bars if str(b["timestamp"])[:10] > as_of]
        entry = float(r["entry_ref"] or 0.0)
        if len(future) < 20 or len(sliced) < 20 or entry <= 0:
            continue

        sl = float(r["stop_loss"]) if r["stop_loss"] is not None else entry * 0.95
        tp1 = float(r["tp1"]) if r["tp1"] is not None else entry * 1.08
        atr14 = _atr14_at_date(sliced, as_of) or (entry * 0.03)
        ep_ret, ep_days = _simulate_exit_variant("exit_partial", entry, sl, tp1, atr14, future)

        vetos = set(json.loads(r["vetos_active"] or "[]"))
        score_raw = float(r["score_raw"] or 0.0)
        net_rr = float(r["net_rr"] or 0.0)
        rsi14 = _rsi14_last([float(b["close"]) for b in sliced[-60:]])

        # Baseline v1 BUY/ACCUM
        if str(r["decision"]).upper() in {"BUY", "ACCUMULATE"}:
            v1_buy_trades.append((idx, ep_ret, ep_days))

        # Tiered Veto v2 evaluation
        hard_hit = (
            rsi14 >= 78.0
            or "FALLING_KNIFE" in vetos
            or net_rr < 1.0
            or "ILLIQUID" in vetos
        )
        soft_penalty = 0.0
        if 70.0 <= rsi14 < 78.0:
            soft_penalty += 8.0
        if "SLIGHTLY_LATE" in vetos:
            soft_penalty += 10.0
        if 1.0 <= net_rr < 1.2:
            soft_penalty += 10.0
        if "PASSED_TP1" in vetos:
            soft_penalty += 12.0
        if "IHSG_BEARISH" in vetos:
            soft_penalty += 15.0

        if hard_hit:
            tiered_hard_blocked += 1
            tiered_score = min(score_raw - soft_penalty, 49.0)
        elif soft_penalty > 0:
            tiered_soft_capped += 1
            tiered_score = min(score_raw - soft_penalty, 59.0)
        else:
            tiered_score = score_raw

        if tiered_score >= 60.0:
            tiered_buy_trades.append((idx, ep_ret, ep_days))

    def _split_summary(items: list[tuple[int, float, int]]) -> dict[str, Any]:
        full = [(r, d) for _, r, d in items]
        w1 = [(r, d) for i, r, d in items if i < mid]
        w2 = [(r, d) for i, r, d in items if i >= mid]
        return {
            "full_12m": _summarize_trades(full),
            "first_6m": _summarize_trades(w1),
            "second_6m": _summarize_trades(w2),
        }

    s_v1 = _split_summary(v1_buy_trades)
    s_t2 = _split_summary(tiered_buy_trades)

    adopted = (
        (s_t2["first_6m"].get("net_expectancy_%") or -999) >= (s_v1["first_6m"].get("net_expectancy_%") or 999)
        and (s_t2["second_6m"].get("net_expectancy_%") or -999) >= (s_v1["second_6m"].get("net_expectancy_%") or 999)
        and (s_t2["full_12m"].get("n") or 0) <= (s_v1["full_12m"].get("n") or 0)
    )

    finished_at = datetime.now(WIB_TZ).isoformat(timespec="seconds")
    payload = {
        "experiment": "EXP4_TIERED_VETO",
        "cumulative_variants_tested_on_window": 13,
        "hard_blocked_count": tiered_hard_blocked,
        "soft_capped_count": tiered_soft_capped,
        "v1_buy_accum": s_v1,
        "tiered_v2_buy_accum": s_t2,
        "meets_adoption_criteria": adopted,
    }
    with tx(db_path) as cx:
        cx.execute(
            "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
            ("EXP4_TIERED_VETO", started_at, finished_at, json.dumps(payload, ensure_ascii=False)),
        )
    return payload


if __name__ == "__main__":
    print(json.dumps(run_tiered_veto_experiment(), ensure_ascii=False, indent=2))
