"""Point-in-time historical signal replay and forward outcome backfiller."""

from __future__ import annotations

import json
import logging
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

from alpha.db import get_conn, init_db, tx
from alpha.engine_adapter import ScoringEngine, SignalContext, SignalResult
from alpha.market_data import IHSG_TICKER, get_ohlcv, load_cached, normalize_symbol

log = logging.getLogger("alpha.backfill")
WIB_TZ = timezone(timedelta(hours=7))


def slice_bars_up_to(bars: list[dict[str, Any]], as_of_date: str) -> list[dict[str, Any]]:
    """STRICT point-in-time slice: returns ONLY bars with timestamp <= as_of_date."""
    return [b for b in bars if str(b["timestamp"])[:10] <= as_of_date]


def insert_signal_row(
    signal_date: str,
    ticker: str,
    result: SignalResult,
    source: str = "BACKFILL",
    engine_version: str = "v1",
    db_path: Optional[Path | str] = None,
) -> bool:
    """Immutable INSERT OR IGNORE into signal_log. Returns True if a new row was inserted."""
    norm = normalize_symbol(ticker)
    with tx(db_path) as conn:
        cur = conn.execute(
            """
            INSERT OR IGNORE INTO signal_log (
                signal_date, ticker, source, engine_version,
                regime_stock, regime_ihsg,
                score_raw, score_final, confidence, decision,
                vetos_active, veto_primary,
                pillar_scores, active_pillars,
                entry_ref, stop_loss, tp1, tp2, net_rr,
                outcome_status
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?, 'PENDING')
            """,
            (
                signal_date,
                norm,
                source,
                engine_version,
                result.regime_stock,
                result.regime_ihsg,
                result.score_raw,
                result.score_final,
                result.confidence,
                result.decision,
                json.dumps(result.vetos_active, ensure_ascii=False),
                result.veto_primary,
                json.dumps(result.pillar_scores, ensure_ascii=False),
                json.dumps(result.active_pillars, ensure_ascii=False),
                result.entry_ref,
                result.stop_loss,
                result.tp1,
                result.tp2,
                result.net_rr,
            ),
        )
        return cur.rowcount > 0




def get_signal_id(
    signal_date: str,
    ticker: str,
    source: str = "LIVE",
    engine_version: str = "v1",
    db_path: Optional[Path | str] = None,
) -> Optional[int]:
    norm = normalize_symbol(ticker)
    row = get_conn(db_path).execute(
        "SELECT id FROM signal_log WHERE signal_date=? AND ticker=? AND source=? AND engine_version=?",
        (signal_date, norm, source, engine_version),
    ).fetchone()
    return int(row["id"]) if row else None


def replay_history(
    tickers: list[str],
    engine: ScoringEngine,
    months: int = 12,
    step_bars: int = 1,
    min_bars: int = 250,
    engine_version: str = "v1",
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    """Point-in-time replay across trading days in the last `months` months.

    Strictly enforces slice-then-compute and fund=None for zero lookahead bias.
    """
    init_db(db_path)
    started_at = datetime.now(WIB_TZ).isoformat(timespec="seconds")
    ihsg_bars = get_ohlcv(IHSG_TICKER, db_path=db_path)
    if not ihsg_bars or len(ihsg_bars) < min_bars:
        stats = {"ticker_ok": 0, "signals_inserted": 0, "errors": ["IHSG data insufficient"]}
        return stats

    cutoff_dt = datetime.now(WIB_TZ) - timedelta(days=int(months * 30.5))
    cutoff_str = cutoff_dt.strftime("%Y-%m-%d")
    ihsg_date_idx = {str(b["timestamp"])[:10]: i for i, b in enumerate(ihsg_bars)}

    stats: dict[str, Any] = {
        "tickers_requested": len(tickers),
        "ticker_ok": 0,
        "signals_inserted": 0,
        "signals_evaluated": 0,
        "months": months,
        "step_bars": step_bars,
        "errors": [],
    }
    step = max(1, int(step_bars))

    for raw_t in tickers:
        ticker = normalize_symbol(raw_t)
        bars_full = get_ohlcv(ticker, db_path=db_path)
        if not bars_full or len(bars_full) < min_bars:
            log.info("Skipping %s: insufficient bars (%d < %d)", ticker, len(bars_full or []), min_bars)
            continue

        start_i = min_bars - 1
        while start_i < len(bars_full) and str(bars_full[start_i]["timestamp"])[:10] < cutoff_str:
            start_i += 1

        for idx in range(start_i, len(bars_full), step):
            as_of = str(bars_full[idx]["timestamp"])[:10]
            ihsg_idx = ihsg_date_idx.get(as_of)
            if ihsg_idx is None or ihsg_idx + 1 < min_bars:
                continue

            # Strict slice-then-compute (zero future bars visible)
            stock_slice = bars_full[: idx + 1]
            ihsg_slice = ihsg_bars[: ihsg_idx + 1]

            # Point-in-time rolling 20-day traded value
            tail20 = stock_slice[-20:]
            avt20 = sum(float(b["close"]) * float(b.get("volume") or 0) for b in tail20) / max(len(tail20), 1)
            if avt20 <= 0:
                continue

            ctx = SignalContext(
                ticker_name=ticker,
                as_of=as_of,
                bars=stock_slice,
                ihsg_bars=ihsg_slice,
                avg_value_traded_20d=avt20,
                fund=None,  # Mandatory: zero fundamental lookahead in backfill
            )
            try:
                res = engine.evaluate(ctx)
                stats["signals_evaluated"] += 1
            except Exception as exc:
                if len(stats["errors"]) < 50:
                    stats["errors"].append(f"{ticker}@{as_of}: {exc}")
                continue

            if insert_signal_row(as_of, ticker, res, source="BACKFILL", engine_version=engine_version, db_path=db_path):
                stats["signals_inserted"] += 1

        stats["ticker_ok"] += 1

    finished_at = datetime.now(WIB_TZ).isoformat(timespec="seconds")
    with tx(db_path) as conn:
        conn.execute(
            "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
            ("BACKFILL", started_at, finished_at, json.dumps(stats, ensure_ascii=False)),
        )
    return stats


def backfill_outcomes(
    db_path: Optional[Path | str] = None,
    min_bars_for_outcome: int = 20,
) -> dict[str, Any]:
    """Fill forward outcomes (5d/20d/60d, MFE/MAE, sl_first, excess_20d) for PENDING/PARTIAL signals."""
    init_db(db_path)
    started_at = datetime.now(WIB_TZ).isoformat(timespec="seconds")
    conn = get_conn(db_path)
    pending = conn.execute(
        "SELECT * FROM signal_log WHERE outcome_status IN ('PENDING', 'PARTIAL') ORDER BY signal_date ASC"
    ).fetchall()

    required_bars = max(20, int(min_bars_for_outcome))
    ihsg_bars = (
        load_cached(IHSG_TICKER, db_path=db_path, min_bars=required_bars)
        or get_ohlcv(IHSG_TICKER, db_path=db_path)
    )
    ihsg_by_date: dict[str, int] = {}
    if ihsg_bars:
        ihsg_by_date = {str(b["timestamp"])[:10]: i for i, b in enumerate(ihsg_bars)}

    price_cache: dict[str, list[dict[str, Any]]] = {}
    stats = {"checked": len(pending), "updated": 0, "done": 0, "partial": 0, "skipped": 0}

    for row in pending:
        ticker = row["ticker"]
        if ticker not in price_cache:
            bars = (
                load_cached(ticker, db_path=db_path, min_bars=required_bars)
                or get_ohlcv(ticker, db_path=db_path)
            )
            price_cache[ticker] = bars or []
        bars_full = price_cache[ticker]
        if not bars_full:
            stats["skipped"] += 1
            continue

        as_of = str(row["signal_date"])[:10]
        # Strictly after signal_date — zero peeking
        future = [b for b in bars_full if str(b["timestamp"])[:10] > as_of]
        if len(future) < required_bars:
            stats["skipped"] += 1
            continue

        n_fut = len(future)
        has_60 = n_fut >= 60
        if (
            str(row["outcome_status"] or "").upper() == "PARTIAL"
            and row["outcome_20d"] is not None
            and not has_60
        ):
            stats["skipped"] += 1
            continue

        entry = float(row["entry_ref"] or 0.0)
        if entry <= 0:
            stats["skipped"] += 1
            continue

        o5 = ((float(future[min(4, n_fut - 1)]["close"]) / entry) - 1.0) * 100.0
        o20 = ((float(future[19]["close"]) / entry) - 1.0) * 100.0
        o60 = ((float(future[59]["close"]) / entry) - 1.0) * 100.0 if has_60 else None

        # MFE / MAE over 20 trading days using intraday high/low (not close)
        win20 = future[:20]
        mfe_20d = ((max(float(b["high"]) for b in win20) / entry) - 1.0) * 100.0
        mae_20d = ((min(float(b["low"]) for b in win20) / entry) - 1.0) * 100.0

        # Conservative SL vs TP1 replay over 20d window (same-bar hit => sl_first=1)
        sl = float(row["stop_loss"]) if row["stop_loss"] is not None else entry * 0.95
        tp1 = (
            float(row["tp1"])
            if (row["tp1"] is not None and float(row["tp1"]) > entry)
            else entry * 1.08
        )
        sl_hit = 0
        tp1_hit = 0
        sl_first: Optional[int] = None
        for fb in win20:
            if sl_first is None:
                hit_s = float(fb["low"]) <= sl
                hit_t = float(fb["high"]) >= tp1
                if hit_s and hit_t:
                    sl_hit = 1
                    tp1_hit = 1
                    sl_first = 1  # Conservative: assume SL hit first
                elif hit_s:
                    sl_hit = 1
                    sl_first = 1
                elif hit_t:
                    tp1_hit = 1
                    sl_first = 0
        entry_hit = 1 if (sl_hit or tp1_hit) else 0

        # Excess return vs IHSG aligned to exact future[19]["timestamp"]
        # (falling back to base_idx + 20 only if exact date is absent in IHSG bars)
        ihsg_ret_20d: Optional[float] = None
        excess_20d: Optional[float] = None
        if ihsg_bars:
            base_idx = ihsg_by_date.get(as_of)
            if base_idx is None:
                # fallback: last IHSG bar <= as_of
                prev_idxs = [i for i, b in enumerate(ihsg_bars) if str(b["timestamp"])[:10] <= as_of]
                base_idx = prev_idxs[-1] if prev_idxs else None
            if base_idx is not None:
                target_date_20d = str(future[19]["timestamp"])[:10]
                end_idx = ihsg_by_date.get(target_date_20d)
                if end_idx is None and base_idx + 20 < len(ihsg_bars):
                    end_idx = base_idx + 20
                if end_idx is not None and end_idx > base_idx:
                    ihsg_base = float(ihsg_bars[base_idx]["close"])
                    if ihsg_base > 0:
                        ihsg_ret_20d = ((float(ihsg_bars[end_idx]["close"]) / ihsg_base) - 1.0) * 100.0
                        excess_20d = o20 - ihsg_ret_20d

        new_status = "DONE" if has_60 else "PARTIAL"
        with tx(db_path) as cx:
            cx.execute(
                """
                UPDATE signal_log SET
                    ihsg_ret_20d=?, excess_20d=?,
                    outcome_5d=?, outcome_20d=?, outcome_60d=?,
                    mfe_20d=?, mae_20d=?,
                    entry_hit=?, tp1_hit=?, sl_hit=?, sl_first=?,
                    outcome_status=?
                WHERE id=?
                """,
                (
                    round(ihsg_ret_20d, 3) if ihsg_ret_20d is not None else None,
                    round(excess_20d, 3) if excess_20d is not None else None,
                    round(o5, 3),
                    round(o20, 3),
                    round(o60, 3) if o60 is not None else None,
                    round(mfe_20d, 3),
                    round(mae_20d, 3),
                    entry_hit,
                    tp1_hit,
                    sl_hit,
                    sl_first,
                    new_status,
                    row["id"],
                ),
            )
        stats["updated"] += 1
        if new_status == "DONE":
            stats["done"] += 1
        else:
            stats["partial"] += 1

    finished_at = datetime.now(WIB_TZ).isoformat(timespec="seconds")
    with tx(db_path) as cx:
        cx.execute(
            "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
            ("OUTCOMES", started_at, finished_at, json.dumps(stats, ensure_ascii=False)),
        )
    return stats
