"""IDX Research Warehouse: daily perishable archive (foreign flow, ARA/ARB extremes, corporate catalysts).

Runs cleanly alongside the 17:30 WIB LIVE scan without touching frozen v1 signal_log logic.
"""

from __future__ import annotations

import json
import logging
import threading
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

from alpha.db import get_conn, init_db, tx
from alpha.market_data import load_cached, normalize_symbol

log = logging.getLogger("alpha.warehouse")
WIB_TZ = timezone(timedelta(hours=7))

WAREHOUSE_SCHEMA_SQL = """
CREATE TABLE IF NOT EXISTS daily_foreign_flow (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    trade_date TEXT NOT NULL,
    ticker TEXT NOT NULL,
    foreign_buy REAL,
    foreign_sell REAL,
    foreign_net REAL,
    source TEXT NOT NULL DEFAULT 'stockbit',
    captured_at TEXT DEFAULT (datetime('now')),
    UNIQUE(trade_date, ticker)
);
CREATE INDEX IF NOT EXISTS idx_ff_date_ticker ON daily_foreign_flow(trade_date, ticker);

CREATE TABLE IF NOT EXISTS daily_market_extremes (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    trade_date TEXT NOT NULL UNIQUE,
    universe_checked INTEGER NOT NULL DEFAULT 0,
    ara_count INTEGER NOT NULL DEFAULT 0,
    arb_count INTEGER NOT NULL DEFAULT 0,
    ara_tickers_json TEXT,
    arb_tickers_json TEXT,
    snapshot_json TEXT,
    captured_at TEXT DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS corporate_catalyst_archive (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    captured_date TEXT NOT NULL,
    ticker TEXT NOT NULL,
    event_type TEXT NOT NULL,
    event_date TEXT NOT NULL,
    detail_json TEXT,
    captured_at TEXT DEFAULT (datetime('now')),
    UNIQUE(ticker, event_type, event_date)
);
CREATE INDEX IF NOT EXISTS idx_cat_ticker_date ON corporate_catalyst_archive(ticker, event_date);
"""


_wh_init_lock = threading.Lock()
_initialized_wh_dbs: set[tuple[str, int]] = set()


def init_warehouse_tables(db_path: Optional[Path | str] = None) -> None:
    path = init_db(db_path)
    resolved = str(path.resolve())
    try:
        ino = path.stat().st_ino
    except OSError:
        ino = 0
    cache_key = (resolved, ino)
    if ino and cache_key in _initialized_wh_dbs:
        return
    with _wh_init_lock:
        if ino and cache_key in _initialized_wh_dbs:
            return
        conn = get_conn(path)
        conn.executescript(WAREHOUSE_SCHEMA_SQL)
        conn.commit()
        try:
            ino = path.stat().st_ino
        except OSError:
            ino = 0
        if ino:
            _initialized_wh_dbs.add((resolved, ino))


def _ara_limit_pct(prev_close: float) -> float:
    """BEI symmetric/asymmetric auto-rejection upper thresholds."""
    if prev_close <= 200:
        return 35.0
    if prev_close <= 5000:
        return 25.0
    return 20.0


def capture_daily_warehouse(
    tickers: list[str],
    market_service: Any = None,
    stockbit_provider: Any = None,
    capture_catalysts: bool = False,
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    """Capture daily ARA/ARB extremes, foreign flow (if Stockbit active), and optional corporate catalysts."""
    init_warehouse_tables(db_path)
    now_wib = datetime.now(WIB_TZ)
    captured_date = now_wib.strftime("%Y-%m-%d")

    bar_snapshots: list[tuple[str, str, float, float]] = []
    ticker_trade_dates: dict[str, str] = {}
    for raw_t in tickers:
        t = normalize_symbol(raw_t)
        bars = load_cached(t, db_path=db_path, min_bars=2)
        if bars and len(bars) >= 2:
            prev_c = float(bars[-2]["close"])
            last_b = bars[-1]
            last_c = float(last_b["close"])
            td = str(last_b["timestamp"])[:10]
            bar_snapshots.append((t, td, prev_c, last_c))
            ticker_trade_dates[t] = td

    latest_trade_date = max((td for _, td, _, _ in bar_snapshots), default=captured_date)

    ara_list: list[dict[str, Any]] = []
    arb_list: list[dict[str, Any]] = []
    checked = 0
    for t, td, prev_c, last_c in bar_snapshots:
        if td != latest_trade_date:
            continue
        checked += 1
        if prev_c > 0:
            chg_pct = ((last_c / prev_c) - 1.0) * 100.0
            ara_lim = _ara_limit_pct(prev_c)
            if chg_pct >= ara_lim - 1.0:
                ara_list.append({"ticker": t, "close": last_c, "chg_pct": round(chg_pct, 2)})
            elif chg_pct <= -14.5:  # BEI ARB 15% threshold (with 0.5% tick tolerance)
                arb_list.append({"ticker": t, "close": last_c, "chg_pct": round(chg_pct, 2)})

    ff_saved = 0
    cat_saved = 0
    for raw_t in tickers:
        t = normalize_symbol(raw_t)
        snap_date = ticker_trade_dates.get(t) or latest_trade_date

        # Foreign flow from Stockbit broker_snapshot matching the latest bar trade date (zero extra rate-limit load)
        if stockbit_provider is not None:
            try:
                conn = get_conn(db_path)
                snap = conn.execute(
                    "SELECT signal_date, snapshot_json FROM broker_snapshot WHERE ticker=? AND signal_date=? ORDER BY id DESC LIMIT 1",
                    (t, snap_date),
                ).fetchone()
                if snap and snap["snapshot_json"]:
                    payload = json.loads(snap["snapshot_json"])
                    ob = payload.get("orderbook") or {}
                    f_buy = ob.get("foreignBuy")
                    f_sell = ob.get("foreignSell")
                    f_net = ob.get("netForeign") if ob.get("netForeign") is not None else ob.get("foreignNet")
                    if f_buy is not None or f_sell is not None or f_net is not None:
                        with tx(db_path) as cx:
                            cur = cx.execute(
                                """
                                INSERT OR REPLACE INTO daily_foreign_flow
                                (trade_date, ticker, foreign_buy, foreign_sell, foreign_net, source)
                                VALUES (?,?,?,?,?,'stockbit')
                                """,
                                (str(snap["signal_date"]), t, f_buy, f_sell, f_net),
                            )
                            if cur.rowcount > 0:
                                ff_saved += 1
            except Exception as exc:
                log.warning("Warehouse foreign flow capture failed for %s: %s", t, exc)

        # Weekly/explicit corporate catalyst archive (dividends, splits, RUPS metadata)
        if capture_catalysts and market_service is not None:
            try:
                ca = market_service.get_corporate_actions(t)
                raw_events = (ca.get("dividends") or []) + (ca.get("splits") or [])
                events = sorted(
                    raw_events,
                    key=lambda ev: str(ev.get("exDate") or ev.get("date") or "")[:10],
                    reverse=True,
                )
                for ev in events[:10]:
                    ev_type = str(ev.get("type") or "EVENT").upper()
                    ev_date = str(ev.get("exDate") or ev.get("date") or "")[:10]
                    if not ev_date:
                        continue
                    with tx(db_path) as cx:
                        cur = cx.execute(
                            """
                            INSERT OR IGNORE INTO corporate_catalyst_archive
                            (captured_date, ticker, event_type, event_date, detail_json)
                            VALUES (?,?,?,?,?)
                            """,
                            (captured_date, t, ev_type, ev_date, json.dumps(ev, ensure_ascii=False)),
                        )
                        if cur.rowcount > 0:
                            cat_saved += 1
            except Exception as exc:
                log.warning("Warehouse corporate catalyst capture failed for %s: %s", t, exc)

    if checked > 0:
        with tx(db_path) as cx:
            cx.execute(
                """
                INSERT OR REPLACE INTO daily_market_extremes
                (trade_date, universe_checked, ara_count, arb_count, ara_tickers_json, arb_tickers_json, snapshot_json)
                VALUES (?,?,?,?,?,?,?)
                """,
                (
                    latest_trade_date,
                    checked,
                    len(ara_list),
                    len(arb_list),
                    json.dumps([x["ticker"] for x in ara_list], ensure_ascii=False),
                    json.dumps([x["ticker"] for x in arb_list], ensure_ascii=False),
                    json.dumps({"ara": ara_list, "arb": arb_list}, ensure_ascii=False),
                ),
            )

    stats = {
        "trade_date": latest_trade_date,
        "universe_checked": checked,
        "ara_count": len(ara_list),
        "arb_count": len(arb_list),
        "foreign_flow_saved": ff_saved,
        "catalysts_saved": cat_saved,
        "captured_at_wib": now_wib.isoformat(timespec="seconds"),
    }
    with tx(db_path) as cx:
        cx.execute(
            "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
            ("WAREHOUSE_CAPTURE", stats["captured_at_wib"], stats["captured_at_wib"], json.dumps(stats, ensure_ascii=False)),
        )
    return stats


def get_warehouse_status(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    init_warehouse_tables(db_path)
    conn = get_conn(db_path)
    ext_cnt = int(conn.execute("SELECT COUNT(*) FROM daily_market_extremes").fetchone()[0])
    ff_cnt = int(conn.execute("SELECT COUNT(*) FROM daily_foreign_flow").fetchone()[0])
    cat_cnt = int(conn.execute("SELECT COUNT(*) FROM corporate_catalyst_archive").fetchone()[0])
    snap_cnt = int(conn.execute("SELECT COUNT(*) FROM broker_snapshot").fetchone()[0])
    latest_ext = conn.execute(
        "SELECT trade_date, universe_checked, ara_count, arb_count FROM daily_market_extremes ORDER BY trade_date DESC LIMIT 1"
    ).fetchone()
    return {
        "status": "OK",
        "broker_snapshots": snap_cnt,
        "daily_extremes_days": ext_cnt,
        "foreign_flow_rows": ff_cnt,
        "corporate_catalysts_archived": cat_cnt,
        "latest_extremes": dict(latest_ext) if latest_ext else None,
        "checked_at_wib": datetime.now(WIB_TZ).isoformat(timespec="seconds"),
    }


if __name__ == "__main__":
    from providers import IDX_UNIVERSE, IDXMarketDataService
    from stockbit_provider import StockbitProvider

    svc = IDXMarketDataService()
    sb = StockbitProvider()
    syariah_120 = [t for t, m in IDX_UNIVERSE.items() if m.get("isSyariah")][:120]
    cap = capture_daily_warehouse(syariah_120, market_service=svc, stockbit_provider=sb, capture_catalysts=True)
    print(json.dumps({"capture": cap, "status": get_warehouse_status()}, ensure_ascii=False, indent=2))
