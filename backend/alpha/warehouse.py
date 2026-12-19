"""IDX Research Warehouse: daily perishable archive (foreign flow, broker flow, ARA/ARB extremes, macro, news sentiment, corporate catalysts).

Runs cleanly alongside the 17:30 WIB LIVE scan without touching frozen v1 signal_log logic.
"""

from __future__ import annotations

import json
import logging
import math
import os
import threading
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

import httpx

from alpha.bei_rules import (
    ara_limit_pct,
    arb_limit_pct,
    describe_active_arb_rule,
    is_ara_hit,
    is_arb_hit,
)
from alpha.db import get_conn, init_db, tx
from alpha.ipot_collector import compute_broker_flow_metrics, fetch_ipot_broker_summary
from alpha.macro_news import capture_daily_macro, capture_daily_news_sentiment
from alpha.market_data import load_cached, normalize_symbol

log = logging.getLogger("alpha.warehouse")
WIB_TZ = timezone(timedelta(hours=7))

_IPOT_COOLDOWN_LOCK = threading.Lock()
_IPOT_COOLDOWN_UNTIL_MONO: float = 0.0


def reset_ipot_cooldown() -> None:
    """Reset in-memory IPOT outage cooldown (primarily for tests/admin retries)."""
    global _IPOT_COOLDOWN_UNTIL_MONO
    with _IPOT_COOLDOWN_LOCK:
        _IPOT_COOLDOWN_UNTIL_MONO = 0.0


def _is_ipot_in_cooldown() -> bool:
    with _IPOT_COOLDOWN_LOCK:
        return time.monotonic() < _IPOT_COOLDOWN_UNTIL_MONO


def _set_ipot_cooldown(seconds: float) -> None:
    global _IPOT_COOLDOWN_UNTIL_MONO
    if seconds <= 0:
        return
    with _IPOT_COOLDOWN_LOCK:
        _IPOT_COOLDOWN_UNTIL_MONO = time.monotonic() + float(seconds)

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

CREATE TABLE IF NOT EXISTS daily_broker_flow (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    trade_date TEXT NOT NULL,
    ticker TEXT NOT NULL,
    total_value REAL,
    foreign_net REAL,
    foreign_net_ratio REAL,
    top3_buy_val REAL,
    top3_sell_val REAL,
    top3_net_val REAL,
    top3_concentration REAL,
    top5_concentration REAL,
    foreign_broker_net REAL,
    retail_broker_net REAL,
    top_buyer_avg_price REAL,
    source TEXT NOT NULL DEFAULT 'ipot',
    raw_json TEXT,
    captured_at TEXT DEFAULT (datetime('now')),
    UNIQUE(trade_date, ticker)
);
CREATE INDEX IF NOT EXISTS idx_bf_date_ticker ON daily_broker_flow(trade_date, ticker);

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

CREATE TABLE IF NOT EXISTS daily_microstructure_flags (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    trade_date TEXT NOT NULL,
    ticker TEXT NOT NULL,
    board TEXT NOT NULL DEFAULT 'MAIN',
    is_fca INTEGER NOT NULL DEFAULT 0,
    notations_json TEXT,
    ara_limit_pct REAL,
    arb_limit_pct REAL,
    is_ara_hit INTEGER NOT NULL DEFAULT 0,
    is_arb_hit INTEGER NOT NULL DEFAULT 0,
    captured_at TEXT DEFAULT (datetime('now')),
    UNIQUE(trade_date, ticker)
);
CREATE INDEX IF NOT EXISTS idx_ms_date_ticker ON daily_microstructure_flags(trade_date, ticker);

CREATE TABLE IF NOT EXISTS daily_macro (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    trade_date TEXT NOT NULL,
    symbol TEXT NOT NULL,
    close REAL NOT NULL,
    ret_1d REAL,
    ret_5d REAL,
    ret_20d REAL,
    source TEXT NOT NULL DEFAULT 'yahoo',
    captured_at TEXT DEFAULT (datetime('now')),
    UNIQUE(trade_date, symbol)
);
CREATE INDEX IF NOT EXISTS idx_macro_date_sym ON daily_macro(trade_date, symbol);

CREATE TABLE IF NOT EXISTS daily_news_sentiment (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    trade_date TEXT NOT NULL,
    ticker TEXT NOT NULL,
    news_count INTEGER NOT NULL DEFAULT 0,
    sentiment_score REAL NOT NULL DEFAULT 0.0,
    pos_count INTEGER NOT NULL DEFAULT 0,
    neg_count INTEGER NOT NULL DEFAULT 0,
    event_tags_json TEXT,
    headlines_json TEXT,
    source TEXT NOT NULL DEFAULT 'rss_lexicon_v1',
    captured_at TEXT DEFAULT (datetime('now')),
    UNIQUE(trade_date, ticker)
);
CREATE INDEX IF NOT EXISTS idx_news_date_ticker ON daily_news_sentiment(trade_date, ticker);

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

CREATE TABLE IF NOT EXISTS daily_fundamental_snapshots (
    trade_date TEXT NOT NULL,
    ticker TEXT NOT NULL,
    provider TEXT,
    per REAL,
    forward_per REAL,
    pbv REAL,
    roe_pct REAL,
    der_ratio REAL,
    dividend_yield_pct REAL,
    npm_pct REAL,
    fcf_yield_pct REAL,
    market_cap_idr REAL,
    captured_at TEXT DEFAULT (datetime('now')),
    PRIMARY KEY (trade_date, ticker)
);
CREATE INDEX IF NOT EXISTS idx_fund_snap_ticker_date ON daily_fundamental_snapshots(ticker, trade_date DESC);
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
    """Backward-compatible wrapper around date/board-aware `bei_rules.ara_limit_pct`."""
    return ara_limit_pct(prev_close, board="MAIN")


def _persist_broker_flow_row(
    db_path: Optional[Path | str],
    trade_date: str,
    ticker: str,
    total_value: Optional[float],
    foreign_net: Optional[float],
    metrics: dict[str, Optional[float]],
    source: str,
    raw_payload: Optional[dict[str, Any]] = None,
) -> bool:
    with tx(db_path) as cx:
        cur = cx.execute(
            """
            INSERT OR REPLACE INTO daily_broker_flow
            (trade_date, ticker, total_value, foreign_net, foreign_net_ratio,
             top3_buy_val, top3_sell_val, top3_net_val, top3_concentration,
             top5_concentration, foreign_broker_net, retail_broker_net,
             top_buyer_avg_price, source, raw_json)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            (
                trade_date,
                ticker,
                total_value,
                foreign_net,
                metrics.get("foreign_net_ratio"),
                metrics.get("top3_buy_val"),
                metrics.get("top3_sell_val"),
                metrics.get("top3_net_val"),
                metrics.get("top3_concentration"),
                metrics.get("top5_concentration"),
                metrics.get("foreign_broker_net"),
                metrics.get("retail_broker_net"),
                metrics.get("top_buyer_avg_price"),
                source,
                json.dumps(raw_payload, ensure_ascii=False) if raw_payload is not None else None,
            ),
        )
        return cur.rowcount > 0


def _normalize_broker_kind(raw_kind: Any) -> str:
    """Normalize Indonesian & English Stockbit/IPOT broker types to foreign/bumn/local/unknown."""
    val = str(raw_kind or "").strip().lower()
    if val in {"foreign", "asing", "f"}:
        return "foreign"
    if val in {"bumn", "pemerintah", "government", "gov"}:
        return "bumn"
    if val in {"local", "lokal", "domestic", "d"}:
        return "local"
    return "unknown"


def _safe_abs_float(raw: Any) -> Optional[float]:
    if raw is None or isinstance(raw, bool):
        return None
    try:
        v = float(raw)
    except (TypeError, ValueError):
        return None
    if v != v:  # NaN guard
        return None
    return abs(v)


def _extract_stockbit_broker_lists(
    payload: dict[str, Any],
    *,
    fallback_total_value: Optional[float] = None,
) -> tuple[list[dict[str, Any]], list[dict[str, Any]], Optional[float]]:
    """Extract normalized buyers/sellers & total value from a cached Stockbit enrichment payload.

    Supports both the live `StockbitProvider.get_enrichment` schema (`payload["bandar"]["brokersBuy"]` /
    `brokersSell`) and legacy `brokerSummary.topBuyers`/`topSellers` shapes.
    """
    bandar = payload.get("bandar") if isinstance(payload.get("bandar"), dict) else {}
    legacy_bs = payload.get("brokerSummary") or payload.get("broker_summary") or {}
    if not isinstance(legacy_bs, dict):
        legacy_bs = {}

    raw_buyers = (
        bandar.get("brokersBuy")
        or bandar.get("topBuyers")
        or legacy_bs.get("topBuyers")
        or legacy_bs.get("buyers")
        or legacy_bs.get("brokersBuy")
        or []
    )
    raw_sellers = (
        bandar.get("brokersSell")
        or bandar.get("topSellers")
        or legacy_bs.get("topSellers")
        or legacy_bs.get("sellers")
        or legacy_bs.get("brokersSell")
        or []
    )
    if not isinstance(raw_buyers, list):
        raw_buyers = []
    if not isinstance(raw_sellers, list):
        raw_sellers = []

    buyers: list[dict[str, Any]] = []
    sellers: list[dict[str, Any]] = []
    for item in raw_buyers[:10]:
        if isinstance(item, dict) and item.get("code"):
            raw_val = item.get("value") if item.get("value") is not None else item.get("netVal")
            val_num = _safe_abs_float(raw_val)
            avg_raw = item.get("avgPrice") if item.get("avgPrice") is not None else item.get("avg_price")
            buyers.append(
                {
                    "code": str(item["code"]).strip().upper(),
                    "kind": _normalize_broker_kind(item.get("type") or item.get("kind")),
                    "value": val_num if val_num is not None else 0.0,
                    "avg_price": _safe_abs_float(avg_raw),
                }
            )
    for item in raw_sellers[:10]:
        if isinstance(item, dict) and item.get("code"):
            raw_val = item.get("value") if item.get("value") is not None else item.get("netVal")
            val_num = _safe_abs_float(raw_val)
            avg_raw = item.get("avgPrice") if item.get("avgPrice") is not None else item.get("avg_price")
            sellers.append(
                {
                    "code": str(item["code"]).strip().upper(),
                    "kind": _normalize_broker_kind(item.get("type") or item.get("kind")),
                    "value": val_num if val_num is not None else 0.0,
                    "avg_price": _safe_abs_float(avg_raw),
                }
            )

    total_val = (
        legacy_bs.get("totalValue")
        or legacy_bs.get("total_value")
        or bandar.get("totalValue")
        or bandar.get("total_value")
    )
    if total_val is None:
        ob = payload.get("orderbook") or {}
        if isinstance(ob, dict):
            total_val = ob.get("value") or ob.get("totalValue")
    tv_float = _safe_abs_float(total_val)
    if (tv_float is None or tv_float <= 0) and fallback_total_value is not None:
        fb = _safe_abs_float(fallback_total_value)
        if fb is not None and fb > 0:
            tv_float = round(fb, 2)
    if (tv_float is None or tv_float <= 0) and (buyers or sellers):
        side_sum = max(
            sum(float(b.get("value") or 0.0) for b in buyers),
            sum(float(s.get("value") or 0.0) for s in sellers),
        )
        if side_sum > 0:
            tv_float = round(side_sum, 2)
    return buyers, sellers, tv_float


def capture_daily_warehouse(
    tickers: list[str],
    market_service: Any = None,
    stockbit_provider: Any = None,
    capture_catalysts: bool = False,
    db_path: Optional[Path | str] = None,
    *,
    capture_ipot: bool = False,
    capture_macro: bool = False,
    capture_news: bool = False,
    ipot_max_tickers: Optional[int] = None,
) -> dict[str, Any]:
    """Capture daily ARA/ARB extremes (date-aware BEI rules), foreign/broker flow, macro, news & catalysts."""
    init_warehouse_tables(db_path)
    now_wib = datetime.now(WIB_TZ)
    captured_date = now_wib.strftime("%Y-%m-%d")

    bar_snapshots: list[tuple[str, str, float, float]] = []
    ticker_trade_dates: dict[str, str] = {}
    ticker_bar_value: dict[str, float] = {}
    for raw_t in tickers:
        t = normalize_symbol(raw_t)
        bars = load_cached(t, db_path=db_path, min_bars=2)
        if bars and len(bars) >= 2:
            prev_c = float(bars[-2]["close"])
            last_b = bars[-1]
            last_c = float(last_b["close"])
            last_v = float(last_b.get("volume") or 0.0)
            td = str(last_b["timestamp"])[:10]
            bar_snapshots.append((t, td, prev_c, last_c))
            ticker_trade_dates[t] = td
            if last_c > 0 and last_v > 0:
                ticker_bar_value[t] = round(last_c * last_v, 2)

    latest_trade_date = max((td for _, td, _, _ in bar_snapshots), default=captured_date)
    arb_rule_meta = describe_active_arb_rule(latest_trade_date)

    ara_list: list[dict[str, Any]] = []
    arb_list: list[dict[str, Any]] = []
    ms_flag_rows: list[tuple[Any, ...]] = []
    checked = 0
    for t, td, prev_c, last_c in bar_snapshots:
        if td != latest_trade_date:
            continue
        checked += 1
        if prev_c > 0:
            chg_pct = ((last_c / prev_c) - 1.0) * 100.0
            ara_lim = ara_limit_pct(prev_c, board="MAIN")
            arb_lim = arb_limit_pct(prev_c, trade_date=td, board="MAIN")
            hit_ara = is_ara_hit(prev_c, last_c, board="MAIN")
            hit_arb = is_arb_hit(prev_c, last_c, trade_date=td, board="MAIN")
            if hit_ara:
                ara_list.append({"ticker": t, "close": last_c, "chg_pct": round(chg_pct, 2), "ara_limit_pct": ara_lim})
                ms_flag_rows.append((td, t, "MAIN", 0, "[]", ara_lim, arb_lim, 1, 0))
            elif hit_arb:
                arb_list.append({"ticker": t, "close": last_c, "chg_pct": round(chg_pct, 2), "arb_limit_pct": arb_lim})
                ms_flag_rows.append((td, t, "MAIN", 0, "[]", ara_lim, arb_lim, 0, 1))

    if ms_flag_rows:
        with tx(db_path) as cx:
            cx.executemany(
                """
                INSERT OR REPLACE INTO daily_microstructure_flags
                (trade_date, ticker, board, is_fca, notations_json, ara_limit_pct, arb_limit_pct, is_ara_hit, is_arb_hit)
                VALUES (?,?,?,?,?,?,?,?,?)
                """,
                ms_flag_rows,
            )

    ff_saved = 0
    bf_saved = 0
    ipot_saved = 0
    cat_saved = 0
    tickers_with_stockbit_ff: set[str] = set()

    for raw_t in tickers:
        t = normalize_symbol(raw_t)
        snap_date = ticker_trade_dates.get(t) or latest_trade_date

        # 1) Foreign & broker flow from already-captured Stockbit broker_snapshot (zero extra network load)
        try:
            conn = get_conn(db_path)
            snap = conn.execute(
                "SELECT signal_date, snapshot_json FROM broker_snapshot WHERE ticker=? AND signal_date=? ORDER BY id DESC LIMIT 1",
                (t, snap_date),
            ).fetchone()
            if snap is None and snap_date:
                snap = conn.execute(
                    "SELECT signal_date, snapshot_json FROM broker_snapshot WHERE ticker=? AND ABS(julianday(signal_date) - julianday(?)) <= 4 ORDER BY signal_date DESC, id DESC LIMIT 1",
                    (t, snap_date),
                ).fetchone()
            if snap and snap["snapshot_json"]:
                payload = json.loads(snap["snapshot_json"])
                ob = payload.get("orderbook") if isinstance(payload.get("orderbook"), dict) else {}
                bandar = payload.get("bandar") if isinstance(payload.get("bandar"), dict) else {}
                f_buy = ob.get("foreignBuy")
                f_sell = ob.get("foreignSell")
                f_net = (
                    ob.get("netForeign")
                    if ob.get("netForeign") is not None
                    else ob.get("foreignNet")
                )
                if f_net is None and bandar.get("netForeignValue") is not None:
                    f_net = bandar.get("netForeignValue")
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
                            tickers_with_stockbit_ff.add(t)
                sb_buyers, sb_sellers, sb_tv = _extract_stockbit_broker_lists(
                    payload,
                    fallback_total_value=ticker_bar_value.get(t),
                )
                if sb_buyers or sb_sellers:
                    metrics = compute_broker_flow_metrics(sb_buyers, sb_sellers, sb_tv, f_net)
                    bandar_meta = {
                        k: bandar.get(k)
                        for k in (
                            "brokerAccDist",
                            "top1AccDist",
                            "top3AccDist",
                            "top5AccDist",
                            "totalBuyer",
                            "totalSeller",
                            "average",
                            "sessionDate",
                        )
                        if bandar.get(k) is not None
                    }
                    if _persist_broker_flow_row(
                        db_path,
                        str(snap["signal_date"]),
                        t,
                        sb_tv,
                        f_net,
                        metrics,
                        "stockbit",
                        raw_payload=bandar_meta or None,
                    ):
                        bf_saved += 1
        except Exception as exc:
            log.warning("Warehouse Stockbit flow capture failed for %s: %s", t, exc)

        # 2) Weekly/explicit corporate catalyst archive (dividends, splits, RUPS metadata)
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

    # 3) Daily Macro & Commodity drivers (fast Yahoo v8 chart batch)
    macro_stats: Optional[dict[str, Any]] = None
    if capture_macro:
        try:
            macro_stats = capture_daily_macro(db_path=db_path)
        except Exception as exc:
            log.warning("Warehouse macro capture failed: %s", exc)
            macro_stats = {"error": str(exc)}

    # 4) Daily Indonesian Financial News Sentiment (CNBC ID + Antara + Sindo + Tempo + Google News per-ticker Top-15)
    news_stats: Optional[dict[str, Any]] = None
    if capture_news:
        try:
            priority_news_tickers: list[str] = []
            try:
                conn_ml = get_conn(db_path)
                has_ml = conn_ml.execute(
                    "SELECT 1 FROM sqlite_master WHERE type='table' AND name='ml_shadow_predictions'"
                ).fetchone()
                if has_ml:
                    r_max = conn_ml.execute("SELECT MAX(signal_date) AS d FROM ml_shadow_predictions").fetchone()
                    if r_max and r_max["d"]:
                        top_rows = conn_ml.execute(
                            "SELECT ticker FROM ml_shadow_predictions WHERE signal_date=? ORDER BY cs_rank_pct DESC LIMIT 15",
                            (r_max["d"],),
                        ).fetchall()
                        priority_news_tickers = [str(r["ticker"]) for r in top_rows]
            except Exception:
                priority_news_tickers = []
            if not priority_news_tickers:
                priority_news_tickers = [normalize_symbol(t) for t in tickers[:15]]
            news_stats = capture_daily_news_sentiment(
                tickers,
                db_path=db_path,
                priority_tickers=priority_news_tickers,
            )
        except Exception as exc:
            log.warning("Warehouse news sentiment capture failed: %s", exc)
            news_stats = {"error": str(exc)}

    # 4b) Zero-Cloudflare BEI FCA & Special Monitoring Notation detector (Stockbit orderbook +-10% + news + override)
    fca_stats: dict[str, Any] = {"fca_count": 0, "fca_tickers": [], "flagged_rows": 0}
    try:
        from alpha.fca_detector import capture_daily_fca_flags

        prev_close_map = {t: prev_c for t, _td, prev_c, _lc in bar_snapshots}
        fca_stats = capture_daily_fca_flags(
            tickers,
            trade_dates=ticker_trade_dates,
            prev_closes=prev_close_map,
            default_trade_date=latest_trade_date,
            db_path=db_path,
        )
    except Exception as exc:
        log.warning("Warehouse FCA detection failed: %s", exc)

    # 5) Free IPOT broker summary & foreign net flow fallback (fast-fail on 502/503 + process cooldown)
    ipot_circuit_broken = False
    if capture_ipot:
        if _is_ipot_in_cooldown():
            ipot_circuit_broken = True
            log.info("Skipping IPOT warehouse fallback: upstream cooldown active")
        else:
            try:
                env_cap = int(os.getenv("IPOT_WAREHOUSE_MAX_TICKERS", "40"))
            except ValueError:
                env_cap = 40
            try:
                max_consec_fail = max(1, int(os.getenv("IPOT_CIRCUIT_MAX_FAILS", "2")))
            except ValueError:
                max_consec_fail = 2
            try:
                cooldown_sec = max(0.0, float(os.getenv("IPOT_COOLDOWN_SECONDS", "1800")))
            except ValueError:
                cooldown_sec = 1800.0
            max_ipot = max(0, min(120, ipot_max_tickers if ipot_max_tickers is not None else env_cap))
            ipot_candidates = [
                normalize_symbol(raw_t)
                for raw_t in tickers
                if normalize_symbol(raw_t) not in tickers_with_stockbit_ff
            ][:max_ipot]
            if ipot_candidates:
                consec_failures = 0
                try:
                    ipot_budget_sec = float(os.getenv("IPOT_WAREHOUSE_BUDGET_SECONDS", "12"))
                except ValueError:
                    ipot_budget_sec = 12.0
                ipot_budget_sec = max(3.0, min(60.0, ipot_budget_sec))
                ipot_deadline = time.monotonic() + ipot_budget_sec
                with httpx.Client(timeout=3.0, follow_redirects=True) as ipot_http:
                    for t in ipot_candidates:
                        if consec_failures >= max_consec_fail or time.monotonic() >= ipot_deadline:
                            ipot_circuit_broken = True
                            if consec_failures >= max_consec_fail and cooldown_sec > 0:
                                _set_ipot_cooldown(cooldown_sec)
                            log.warning(
                                "IPOT circuit breaker / budget tripped (failures=%d, saved=%d, cooldown=%.0fs)",
                                consec_failures,
                                ipot_saved,
                                cooldown_sec if consec_failures >= max_consec_fail else 0.0,
                            )
                            break
                        snap_date = ticker_trade_dates.get(t) or latest_trade_date
                        try:
                            parsed = fetch_ipot_broker_summary(
                                t,
                                snap_date,
                                timeout=3.0,
                                max_attempts=1,
                                fast_fail_on_5xx=True,
                                client=ipot_http,
                            )
                            if parsed is None:
                                consec_failures += 1
                                continue
                            consec_failures = 0
                            if not parsed.get("traded"):
                                continue
                            td_eff = str(parsed.get("trade_date") or snap_date)[:10]
                            f_net = parsed.get("foreign_net_value")
                            if f_net is not None:
                                with tx(db_path) as cx:
                                    cur = cx.execute(
                                        """
                                        INSERT OR IGNORE INTO daily_foreign_flow
                                        (trade_date, ticker, foreign_buy, foreign_sell, foreign_net, source)
                                        VALUES (?,?,NULL,NULL,?,'ipot')
                                        """,
                                        (td_eff, t, f_net),
                                    )
                                    if cur.rowcount > 0:
                                        ff_saved += 1
                            if _persist_broker_flow_row(
                                db_path,
                                td_eff,
                                t,
                                parsed.get("total_value"),
                                f_net,
                                parsed.get("metrics") or {},
                                "ipot",
                                raw_payload={
                                    "buyers": (parsed.get("buyers") or [])[:5],
                                    "sellers": (parsed.get("sellers") or [])[:5],
                                    "total_lots": parsed.get("total_lots"),
                                    "average_price": parsed.get("average_price"),
                                },
                            ):
                                bf_saved += 1
                                ipot_saved += 1
                        except Exception as exc:
                            consec_failures += 1
                            log.debug("Warehouse IPOT capture failed for %s: %s", t, exc)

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
                    json.dumps(
                        {"ara": ara_list, "arb": arb_list, "arb_rule": arb_rule_meta},
                        ensure_ascii=False,
                    ),
                ),
            )

    stats: dict[str, Any] = {
        "trade_date": latest_trade_date,
        "universe_checked": checked,
        "ara_count": len(ara_list),
        "arb_count": len(arb_list),
        "arb_rule": arb_rule_meta,
        "fca_count": fca_stats.get("fca_count", 0),
        "fca_tickers": fca_stats.get("fca_tickers", []),
        "foreign_flow_saved": ff_saved,
        "broker_flow_saved": bf_saved,
        "ipot_broker_flow_saved": ipot_saved,
        "ipot_circuit_broken": ipot_circuit_broken,
        "catalysts_saved": cat_saved,
        "macro": macro_stats,
        "news_sentiment": news_stats,
        "captured_at_wib": now_wib.isoformat(timespec="seconds"),
    }
    with tx(db_path) as cx:
        cx.execute(
            "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
            ("WAREHOUSE_CAPTURE", stats["captured_at_wib"], stats["captured_at_wib"], json.dumps(stats, ensure_ascii=False)),
        )
    return stats


def _finite_opt(val: Any) -> Optional[float]:
    if val is None or isinstance(val, bool):
        return None
    try:
        f = float(val)
    except (TypeError, ValueError):
        return None
    return f if math.isfinite(f) else None


def save_fundamental_snapshot(
    trade_date: str,
    ticker: str,
    fund: Optional[dict[str, Any]],
    *,
    db_path: Optional[Path | str] = None,
) -> bool:
    """Persist raw point-in-time fundamental ratios into `daily_fundamental_snapshots`."""
    if not isinstance(fund, dict):
        return False
    provider = str(fund.get("provider") or "").strip().lower()
    if provider in {"", "fallback_empty"}:
        return False
    vals = (
        _finite_opt(fund.get("per")),
        _finite_opt(fund.get("forwardPer")),
        _finite_opt(fund.get("pbv")),
        _finite_opt(fund.get("roePct")),
        _finite_opt(fund.get("derRatio")),
        _finite_opt(fund.get("dividendYieldPct")),
        _finite_opt(fund.get("npmPct")),
        _finite_opt(fund.get("fcfYieldPct")),
        _finite_opt(fund.get("marketCapIdr")),
    )
    if not any(v is not None for v in vals):
        return False
    init_warehouse_tables(db_path)
    td = str(trade_date)[:10]
    tk = normalize_symbol(ticker)
    with tx(db_path) as cx:
        cx.execute(
            """
            INSERT OR REPLACE INTO daily_fundamental_snapshots
            (trade_date, ticker, provider, per, forward_per, pbv, roe_pct, der_ratio,
             dividend_yield_pct, npm_pct, fcf_yield_pct, market_cap_idr)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            (td, tk, provider, *vals),
        )
    return True


def get_warehouse_status(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    init_warehouse_tables(db_path)
    conn = get_conn(db_path)
    ext_cnt = int(conn.execute("SELECT COUNT(*) FROM daily_market_extremes").fetchone()[0])
    ff_cnt = int(conn.execute("SELECT COUNT(*) FROM daily_foreign_flow").fetchone()[0])
    bf_cnt = int(conn.execute("SELECT COUNT(*) FROM daily_broker_flow").fetchone()[0])
    macro_cnt = int(conn.execute("SELECT COUNT(*) FROM daily_macro").fetchone()[0])
    news_cnt = int(conn.execute("SELECT COUNT(*) FROM daily_news_sentiment").fetchone()[0])
    ms_cnt = int(conn.execute("SELECT COUNT(*) FROM daily_microstructure_flags").fetchone()[0])
    cat_cnt = int(conn.execute("SELECT COUNT(*) FROM corporate_catalyst_archive").fetchone()[0])
    fund_cnt = int(conn.execute("SELECT COUNT(*) FROM daily_fundamental_snapshots").fetchone()[0])
    snap_cnt = int(conn.execute("SELECT COUNT(*) FROM broker_snapshot").fetchone()[0])
    latest_ext = conn.execute(
        "SELECT trade_date, universe_checked, ara_count, arb_count FROM daily_market_extremes ORDER BY trade_date DESC LIMIT 1"
    ).fetchone()
    latest_macro = conn.execute("SELECT MAX(trade_date) FROM daily_macro").fetchone()[0]
    latest_news = conn.execute("SELECT MAX(trade_date) FROM daily_news_sentiment").fetchone()[0]
    latest_fund = conn.execute("SELECT MAX(trade_date) FROM daily_fundamental_snapshots").fetchone()[0]
    fca_rows = conn.execute(
        "SELECT DISTINCT ticker FROM daily_microstructure_flags WHERE is_fca=1 ORDER BY trade_date DESC LIMIT 20"
    ).fetchall()
    fca_tickers = [str(r["ticker"]) for r in fca_rows]
    sb_session = None
    try:
        from alpha.stockbit_cron_session import get_cron_stockbit_session_status

        sb_session = get_cron_stockbit_session_status(db_path=db_path)
    except Exception:
        sb_session = None
    disk_health = None
    try:
        from alpha.ops_health import get_volume_disk_health

        disk_health = get_volume_disk_health(db_path=db_path)
    except Exception:
        disk_health = None
    today_wib = datetime.now(WIB_TZ).strftime("%Y-%m-%d")
    return {
        "status": "OK",
        "broker_snapshots": snap_cnt,
        "daily_extremes_days": ext_cnt,
        "foreign_flow_rows": ff_cnt,
        "broker_flow_rows": bf_cnt,
        "macro_rows": macro_cnt,
        "news_sentiment_rows": news_cnt,
        "microstructure_flags_rows": ms_cnt,
        "fundamental_snapshots_rows": fund_cnt,
        "fca_flagged_count": len(fca_tickers),
        "fca_tickers": fca_tickers,
        "corporate_catalysts_archived": cat_cnt,
        "latest_extremes": dict(latest_ext) if latest_ext else None,
        "latest_macro_date": latest_macro,
        "latest_news_date": latest_news,
        "latest_fundamental_date": latest_fund,
        "active_arb_rule": describe_active_arb_rule(today_wib),
        "stockbit_cron_session": sb_session,
        "disk_health": disk_health,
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
