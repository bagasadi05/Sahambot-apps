"""Morning 09:10 WIB job: resolve PENDING_FILL paper_portfolio rows at next-day OPEN + 1 BEI tick."""

from __future__ import annotations

import json
import logging
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

from alpha.db import get_conn, init_db, tx
from alpha.exit_replay import bei_tick_size
from alpha.market_data import fetch_ohlcv

log = logging.getLogger("alpha.paper_fill")
WIB_TZ = timezone(timedelta(hours=7))


def ensure_paper_fill_columns(db_path: Optional[Path | str] = None) -> None:
    init_db(db_path)
    conn = get_conn(db_path)
    cols = {r["name"] for r in conn.execute("PRAGMA table_info(paper_portfolio)").fetchall()}
    if not cols:
        return
    for col_name, col_def in [
        ("actual_fill_price", "REAL"),
        ("fill_gap_pct", "REAL"),
        ("filled_at_wib", "TEXT"),
    ]:
        if col_name not in cols:
            conn.execute(f"ALTER TABLE paper_portfolio ADD COLUMN {col_name} {col_def}")
    conn.commit()


def process_pending_paper_fills(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Fill PENDING_FILL paper_portfolio rows using next trading day's OPEN + 1 BEI tick.

    Marks status = 'FILLED_LATE' if actual_fill > signal entry_price * 1.02 (>2% gap-up),
    otherwise status = 'FILLED'.
    """
    ensure_paper_fill_columns(db_path)
    conn = get_conn(db_path)
    now_iso = datetime.now(WIB_TZ).isoformat(timespec="seconds")

    pending = conn.execute(
        "SELECT * FROM paper_portfolio WHERE status='PENDING_FILL' ORDER BY entry_date ASC"
    ).fetchall()

    stats = {"checked": len(pending), "filled": 0, "filled_late": 0, "waiting": 0, "errors": []}
    for row in pending:
        ticker = str(row["ticker"])
        sig_date = str(row["entry_date"])[:10]
        ref_close = float(row["entry_price"] or 0.0)
        if ref_close <= 0:
            stats["waiting"] += 1
            continue
        try:
            bars = fetch_ohlcv(ticker, period="1mo", retries=2, min_bars=1)
            if not bars:
                stats["waiting"] += 1
                continue
            next_bars = [b for b in bars if str(b["timestamp"])[:10] > sig_date]
            if not next_bars:
                stats["waiting"] += 1
                continue
            open_px = float(next_bars[0]["open"])
            if open_px <= 0:
                stats["waiting"] += 1
                continue
            actual_fill = open_px + bei_tick_size(open_px)
            gap_pct = ((actual_fill / ref_close) - 1.0) * 100.0
            new_status = "FILLED_LATE" if actual_fill > ref_close * 1.02 else "FILLED"
            with tx(db_path) as cx:
                cx.execute(
                    """
                    UPDATE paper_portfolio
                    SET status=?, actual_fill_price=?, fill_gap_pct=?, filled_at_wib=?
                    WHERE id=?
                    """,
                    (new_status, round(actual_fill, 2), round(gap_pct, 2), now_iso, row["id"]),
                )
            if new_status == "FILLED_LATE":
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


if __name__ == "__main__":
    print(json.dumps(process_pending_paper_fills(), ensure_ascii=False, indent=2))
