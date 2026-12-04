"""Morning 09:10 WIB job: resolve PENDING_FILL paper_portfolio rows at next-day OPEN + 1 BEI tick."""

from __future__ import annotations

import json
import logging
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

from alpha.db import get_conn, init_db, tx
from alpha.exit_replay import bei_tick_size, simulate_exit_detailed
from alpha.exp1_sl_sweep import _atr14_at_date
from alpha.market_data import fetch_ohlcv, load_cached

log = logging.getLogger("alpha.paper_fill")
WIB_TZ = timezone(timedelta(hours=7))
MAX_FILL_STALE_CALENDAR_DAYS = 10


def ensure_paper_fill_columns(db_path: Optional[Path | str] = None) -> None:
    init_db(db_path)
    with tx(db_path) as conn:
        cols = {r["name"] for r in conn.execute("PRAGMA table_info(paper_portfolio)").fetchall()}
        if not cols:
            return
        for col_name, col_def in [
            ("fill_date", "TEXT"),
            ("actual_fill_price", "REAL"),
            ("fill_gap_pct", "REAL"),
            ("filled_at_wib", "TEXT"),
        ]:
            if col_name not in cols:
                conn.execute(f"ALTER TABLE paper_portfolio ADD COLUMN {col_name} {col_def}")


def process_pending_paper_fills(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Fill PENDING_FILL paper_portfolio rows using next trading day's OPEN + 1 BEI tick.

    - Rejects stale bars > 10 calendar days after entry_date (status = 'SKIPPED_STALE').
    - Marks gap-down at/below stop_loss (actual_fill <= stop_loss) as 'SKIPPED_GAP_DOWN'.
    - Marks status = 'FILLED_LATE' if actual_fill > signal entry_price * 1.02 (>2% gap-up),
      otherwise status = 'FILLED'.
    """
    ensure_paper_fill_columns(db_path)
    conn = get_conn(db_path)
    now_iso = datetime.now(WIB_TZ).isoformat(timespec="seconds")

    pending = conn.execute(
        "SELECT * FROM paper_portfolio WHERE status='PENDING_FILL' ORDER BY entry_date ASC"
    ).fetchall()

    stats: dict[str, Any] = {
        "checked": len(pending),
        "filled": 0,
        "filled_late": 0,
        "skipped_gap_down": 0,
        "skipped_stale": 0,
        "waiting": 0,
        "errors": [],
    }
    for row in pending:
        ticker = str(row["ticker"])
        sig_date = str(row["entry_date"])[:10]
        ref_close = float(row["entry_price"] or 0.0)
        stop_loss = float(row["stop_loss"]) if row["stop_loss"] is not None else None
        if ref_close <= 0:
            stats["waiting"] += 1
            continue
        try:
            bars = fetch_ohlcv(ticker, period="1mo", retries=2, min_bars=1)
            if not bars:
                bars = load_cached(ticker, db_path=db_path, min_bars=1)
            if not bars:
                stats["waiting"] += 1
                continue
            next_bars = [b for b in bars if str(b["timestamp"])[:10] > sig_date]
            if not next_bars:
                stats["waiting"] += 1
                continue
            fill_bar = next_bars[0]
            fill_date = str(fill_bar["timestamp"])[:10]

            try:
                sig_dt = datetime.strptime(sig_date, "%Y-%m-%d")
                fill_dt = datetime.strptime(fill_date, "%Y-%m-%d")
            except ValueError:
                stats["waiting"] += 1
                continue

            if (fill_dt - sig_dt).days > MAX_FILL_STALE_CALENDAR_DAYS:
                with tx(db_path) as cx:
                    cx.execute(
                        "UPDATE paper_portfolio SET status='SKIPPED_STALE', filled_at_wib=? WHERE id=?",
                        (now_iso, row["id"]),
                    )
                stats["skipped_stale"] += 1
                continue

            open_px = float(fill_bar["open"])
            if open_px <= 0:
                stats["waiting"] += 1
                continue

            actual_fill = open_px + bei_tick_size(open_px)
            gap_pct = ((actual_fill / ref_close) - 1.0) * 100.0

            if stop_loss is not None and actual_fill <= stop_loss:
                new_status = "SKIPPED_GAP_DOWN"
            elif actual_fill > ref_close * 1.02:
                new_status = "FILLED_LATE"
            else:
                new_status = "FILLED"

            with tx(db_path) as cx:
                cx.execute(
                    """
                    UPDATE paper_portfolio
                    SET status=?, fill_date=?, actual_fill_price=?, fill_gap_pct=?, filled_at_wib=?
                    WHERE id=?
                    """,
                    (new_status, fill_date, round(actual_fill, 2), round(gap_pct, 2), now_iso, row["id"]),
                )
            if new_status == "SKIPPED_GAP_DOWN":
                stats["skipped_gap_down"] += 1
            elif new_status == "FILLED_LATE":
                stats["filled_late"] += 1
            else:
                stats["filled"] += 1
        except Exception as exc:
            stats["errors"].append(f"{ticker}: {exc}")

    if stats["checked"] > 0:
        with tx(db_path) as cx:
            cx.execute(
                "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
                ("PAPER_FILL", now_iso, now_iso, json.dumps(stats, ensure_ascii=False)),
            )
    return stats


def close_matured_paper_positions(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Evaluate open FILLED/FILLED_LATE paper_portfolio positions and close them on SL, Chandelier SL, or 20d time-stop."""
    ensure_paper_fill_columns(db_path)
    conn = get_conn(db_path)
    now_iso = datetime.now(WIB_TZ).isoformat(timespec="seconds")

    open_rows = conn.execute(
        "SELECT * FROM paper_portfolio WHERE status IN ('FILLED', 'FILLED_LATE') ORDER BY entry_date ASC"
    ).fetchall()

    stats: dict[str, Any] = {
        "checked": len(open_rows),
        "closed": 0,
        "still_open": 0,
        "errors": [],
    }
    price_cache: dict[str, list[dict[str, Any]]] = {}

    for row in open_rows:
        ticker = str(row["ticker"])
        sig_date = str(row["entry_date"])[:10]
        fill_date = str(row["fill_date"])[:10] if row["fill_date"] else None
        entry = float(row["actual_fill_price"] or row["entry_price"] or 0.0)
        if entry <= 0:
            stats["still_open"] += 1
            continue

        try:
            if ticker not in price_cache:
                cached = load_cached(ticker, db_path=db_path, min_bars=2)
                if not cached:
                    cached = fetch_ohlcv(ticker, period="3mo", retries=2, min_bars=1) or []
                price_cache[ticker] = cached
            bars = price_cache[ticker]
            if not bars:
                stats["still_open"] += 1
                continue

            if fill_date:
                pos_bars = [b for b in bars if str(b["timestamp"])[:10] >= fill_date]
            else:
                pos_bars = [b for b in bars if str(b["timestamp"])[:10] > sig_date]

            if not pos_bars:
                stats["still_open"] += 1
                continue

            sl = float(row["stop_loss"]) if row["stop_loss"] is not None else entry * 0.95
            tp1 = float(row["tp1"]) if row["tp1"] is not None else None
            atr14 = _atr14_at_date(bars, sig_date) or (entry * 0.03)
            exit_rule = str(row["exit_rule"] or "exit_partial")

            detail = simulate_exit_detailed(
                variant=exit_rule,
                entry=entry,
                sl_init=sl,
                tp1=tp1,
                atr14=atr14,
                future_bars=pos_bars,
                apply_entry_slippage=False,  # actual_fill_price already includes +1 BEI tick
            )
            if detail["closed"]:
                with tx(db_path) as cx:
                    cx.execute(
                        """
                        UPDATE paper_portfolio
                        SET status='CLOSED', exit_date=?, exit_price=?, net_return_pct=?, holding_days=?
                        WHERE id=?
                        """,
                        (
                            detail["exit_date"],
                            detail["exit_price"],
                            round(float(detail["net_return_pct"]), 3),
                            int(detail["holding_days"]),
                            row["id"],
                        ),
                    )
                stats["closed"] += 1
            else:
                stats["still_open"] += 1
        except Exception as exc:
            log.warning("Failed closing paper position %s (id=%s): %s", ticker, row["id"], exc)
            stats["errors"].append(f"{ticker}: {exc}")

    if stats["closed"] > 0:
        with tx(db_path) as cx:
            cx.execute(
                "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
                ("PAPER_CLOSE", now_iso, now_iso, json.dumps(stats, ensure_ascii=False)),
            )
    return stats


if __name__ == "__main__":
    fill_res = process_pending_paper_fills()
    close_res = close_matured_paper_positions()
    print(json.dumps({"fills": fill_res, "closes": close_res}, ensure_ascii=False, indent=2))
