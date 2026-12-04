"""FROZEN Pre-Registered LIVE Evaluation Script (LIVE_EVAL_V1.1).

ALL implementation decisions are locked BEFORE any LIVE signal matures:
1. De-duplication: Sort ascending by (signal_date, ticker); keep FIRST signal per ticker
   in each >= 14-calendar-day (~10 trading days) spacing window.
2. Partial data: Strictly exclude rows where outcome_20d IS NULL or excess_20d IS NULL.
3. Window split: Split de-duplicated mature rows chronologically into two equal halves
   (window_1 = first half, window_2 = second half).
4. Target 1 (Pillar Edge): Requires n >= 150 effective rows in EACH window; pillar has edge
   iff point Spearman > 0 AND 500x per-ticker cluster bootstrap CI95 lower bound > 0 in BOTH windows.
5. Target 2 (Decision Edge): BUY/ACCUM mature signals evaluated with exit_partial (0.45% round-trip
   fee + 1 BEI tick slippage, conservative SL-first), stratified by regime_ihsg, compared against
   -0.4% benchmark (mrev_pb20) in BOTH windows.
6. Determinism: Fixed RNG seed = 20261204; SHA-256 hash of this file is recorded in run_log.
"""

from __future__ import annotations

import hashlib
import json
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

from alpha.db import get_conn, init_db, tx
from alpha.exit_replay import _simulate_exit_variant, _summarize_trades
from alpha.exp1_sl_sweep import _atr14_at_date
from alpha.market_data import load_cached
from alpha.reports import cluster_bootstrap_spearman, dedupe_rows_min_spacing

WIB_TZ = timezone(timedelta(hours=7))
LOCKED_SEED = 20261204
BENCHMARK_EXPECTANCY_PCT = -0.40


def script_sha256() -> str:
    return hashlib.sha256(Path(__file__).read_bytes()).hexdigest()


def register_frozen_eval_hash(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    init_db(db_path)
    h = script_sha256()
    now_iso = datetime.now(WIB_TZ).isoformat(timespec="seconds")
    payload = {
        "script": "alpha/eval_live_v1.py",
        "contract_version": "LIVE_EVAL_V1.1",
        "sha256": h,
        "locked_seed": LOCKED_SEED,
        "frozen_at_wib": now_iso,
    }
    conn = get_conn(db_path)
    existing = conn.execute(
        "SELECT stats FROM run_log WHERE run_type='EVAL_SCRIPT_FROZEN' ORDER BY id DESC LIMIT 1"
    ).fetchone()
    if existing and existing["stats"]:
        prev = json.loads(existing["stats"])
        if prev.get("sha256") == h:
            return prev
    with tx(db_path) as cx:
        cx.execute(
            "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
            ("EVAL_SCRIPT_FROZEN", now_iso, now_iso, json.dumps(payload, ensure_ascii=False)),
        )
    return payload


def run_live_evaluation(
    db_path: Optional[Path | str] = None,
    engine_version: str = "v1",
    dry_run: bool = False,
) -> dict[str, Any]:
    init_db(db_path)
    conn = get_conn(db_path)
    now_iso = datetime.now(WIB_TZ).isoformat(timespec="seconds")

    all_live = [
        dict(r)
        for r in conn.execute(
            "SELECT * FROM signal_log WHERE source='LIVE' AND engine_version=? ORDER BY signal_date ASC, ticker ASC",
            (engine_version,),
        ).fetchall()
    ]
    mature = [r for r in all_live if r["outcome_20d"] is not None and r["excess_20d"] is not None]
    eff_mature = dedupe_rows_min_spacing(mature, min_calendar_days=14)

    # Target 1: Pillar Edge (fundamental & bandarmologi-live) across 2 chronological windows
    mid = len(eff_mature) // 2
    w1, w2 = eff_mature[:mid], eff_mature[mid:]
    pillar_eval: dict[str, Any] = {}
    for p_key in ("fundamental", "bandarmologi", "tren", "momentum", "net_rr"):
        c1 = cluster_bootstrap_spearman(w1, p_key, n_bootstrap=500, seed=LOCKED_SEED)
        c2 = cluster_bootstrap_spearman(w2, p_key, n_bootstrap=500, seed=LOCKED_SEED + 1)
        ci1 = c1.get("cluster_ci95")
        ci2 = c2.get("cluster_ci95")
        has_edge = bool(
            len(w1) >= 150
            and len(w2) >= 150
            and ci1 is not None
            and ci2 is not None
            and ci1[0] > 0
            and ci2[0] > 0
        )
        pillar_eval[p_key] = {
            "window_1": c1,
            "window_2": c2,
            "edge_confirmed": has_edge,
        }

    # Target 2: BUY/ACCUM Decision Edge (exit_partial) stratified by regime_ihsg
    buy_mature = [r for r in eff_mature if str(r["decision"]).upper() in {"BUY", "ACCUMULATE"}]
    price_cache: dict[str, list[dict[str, Any]]] = {}
    buy_trades: list[tuple[dict[str, Any], float, int]] = []
    for r in buy_mature:
        t = str(r["ticker"])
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
        ret, days = _simulate_exit_variant("exit_partial", entry, sl, tp1, atr14, future)
        buy_trades.append((r, ret, days))

    b_mid = len(buy_trades) // 2
    bw1 = [(ret, d) for _, ret, d in buy_trades[:b_mid]]
    bw2 = [(ret, d) for _, ret, d in buy_trades[b_mid:]]
    s_bw1 = _summarize_trades(bw1)
    s_bw2 = _summarize_trades(bw2)

    by_regime: dict[str, Any] = {}
    for rg in ("BULLISH", "NEUTRAL", "BEARISH"):
        sub = [(ret, d) for row, ret, d in buy_trades if str(row.get("regime_ihsg") or "").upper() == rg]
        by_regime[rg] = _summarize_trades(sub)

    prod_ready = bool(
        len(buy_trades) >= 150
        and (s_bw1.get("net_expectancy_%") or -999) > BENCHMARK_EXPECTANCY_PCT
        and (s_bw2.get("net_expectancy_%") or -999) > BENCHMARK_EXPECTANCY_PCT
    )

    result = {
        "mode": "DRY_RUN" if dry_run else "OFFICIAL_EVAL",
        "dry_run_ok": True,
        "script_sha256": script_sha256(),
        "contract_version": "LIVE_EVAL_V1.1",
        "engine_version": engine_version,
        "evaluated_at_wib": now_iso,
        "counts": {
            "raw_live_total": len(all_live),
            "raw_live_mature": len(mature),
            "effective_live_mature": len(eff_mature),
            "effective_buy_accum_mature": len(buy_trades),
        },
        "target_1_pillars": pillar_eval,
        "target_2_decision_edge": {
            "benchmark_expectancy_%": BENCHMARK_EXPECTANCY_PCT,
            "window_1": s_bw1,
            "window_2": s_bw2,
            "by_regime_ihsg": by_regime,
            "production_edge_confirmed": prod_ready,
        },
        "verdict": (
            "DRY_RUN_COMPLETE_NO_MATURE_VERDICT"
            if dry_run or len(eff_mature) < 300
            else ("PRODUCTION_READY" if prod_ready else "INSUFFICIENT_EDGE_KEEP_WATCHLIST_ONLY")
        ),
    }

    if not dry_run:
        with tx(db_path) as cx:
            cx.execute(
                "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
                ("OFFICIAL_LIVE_EVAL", now_iso, now_iso, json.dumps(result, ensure_ascii=False)),
            )
    return result


def main() -> None:
    dry = "--dry-run" in sys.argv
    freeze_info = register_frozen_eval_hash()
    res = run_live_evaluation(dry_run=dry)
    print(json.dumps({"frozen_hash": freeze_info, "evaluation": res}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
