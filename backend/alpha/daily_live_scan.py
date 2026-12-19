"""Post-close daily live signal ingestion (17:30 WIB cron) and health status monitor."""

from __future__ import annotations

import inspect
import json
import logging
import math
import os
import threading
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Callable, Optional
from alpha.backfiller import backfill_outcomes, get_signal_id, insert_signal_row
from alpha.db import get_conn, init_db, tx
from alpha.engine_adapter import SahamBotEngine, SignalContext
from alpha.market_data import IHSG_TICKER, get_ohlcv, normalize_symbol, refresh_universe
from alpha.stockbit_cron_session import (
    get_cron_stockbit_session_status,
    load_cron_stockbit_tokens,
    record_cron_stockbit_error,
    record_cron_stockbit_success,
    save_cron_stockbit_tokens,
)

log = logging.getLogger("alpha.live")
WIB_TZ = timezone(timedelta(hours=7))

_TERMINAL_STOCKBIT_STATES = frozenset(
    {"TOKEN_MISSING", "TOKEN_EXPIRED", "CLOUDFLARE_CHALLENGE", "RATE_LIMITED", "PAYMENT_REQUIRED"}
)


def _call_stockbit_enrichment(
    stockbit_provider: Any,
    ticker: str,
    *,
    access_token: Optional[str],
    refresh_token: Optional[str],
    device_id: Optional[str],
) -> Any:
    """Invoke StockbitProvider.get_enrichment cleanly, skipping keystats when supported."""
    fn = stockbit_provider.get_enrichment
    kwargs: dict[str, Any] = {}
    if access_token or refresh_token or device_id:
        kwargs["header_token"] = access_token
        kwargs["refresh_token"] = refresh_token
        kwargs["device_id"] = device_id
    try:
        params = inspect.signature(fn).parameters
        if "include_keystats" in params:
            kwargs["include_keystats"] = False
    except (TypeError, ValueError):
        pass
    return fn(ticker, **kwargs) if kwargs else fn(ticker)

_ALERT_DEDUP_LOCK = threading.Lock()
_SENT_ALERTS_BY_DAY: set[tuple[str, str]] = set()
_FUND_META_KEYS = {"provider", "currency", "quarterly", "multiYear", "asOf", "ticker", "name", "sector"}


def _has_real_fundamentals(fund: Any) -> bool:
    """Return True iff fund came from a real provider (not fallback_empty) with >= 1 finite numeric metric."""
    if not isinstance(fund, dict):
        return False
    provider = str(fund.get("provider") or "").strip().lower()
    if provider in {"", "fallback_empty"}:
        return False
    for key, val in fund.items():
        if key in _FUND_META_KEYS:
            continue
        if isinstance(val, (int, float)) and not isinstance(val, bool) and math.isfinite(val):
            return True
    return False


def _send_alert_once_per_day(alert_key: str, message: str) -> bool:
    """Send webhook alert at most once per WIB day per alert_key."""
    today_wib = datetime.now(WIB_TZ).strftime("%Y-%m-%d")
    dedup_key = (today_wib, alert_key)
    with _ALERT_DEDUP_LOCK:
        stale = [k for k in _SENT_ALERTS_BY_DAY if k[0] != today_wib]
        for k in stale:
            _SENT_ALERTS_BY_DAY.discard(k)
        if dedup_key in _SENT_ALERTS_BY_DAY:
            return False
    sent = send_alert_webhook(message)
    if sent:
        with _ALERT_DEDUP_LOCK:
            _SENT_ALERTS_BY_DAY.add(dedup_key)
    return sent


def run_daily_live_scan(
    tickers: list[str],
    market_service: Any,
    engine_version: str = "v1",
    refresh_first: bool = True,
    stockbit_provider: Any = None,
    db_path: Optional[Path | str] = None,
    progress_callback: Optional[Callable[[dict[str, Any]], None]] = None,
) -> dict[str, Any]:
    """Run post-close LIVE scan with full fundamentals and insert into signal_log (source='LIVE')."""
    init_db(db_path)
    started_at = datetime.now(WIB_TZ).isoformat(timespec="seconds")

    def _emit_progress(payload: dict[str, Any]) -> None:
        if progress_callback is None:
            return
        try:
            progress_callback(payload)
        except Exception:
            pass

    _emit_progress(
        {
            "event": "started",
            "total": len(tickers),
            "phase": "refresh" if refresh_first else "scan",
            "ts": started_at,
        }
    )

    refresh_stats = None
    if refresh_first:
        refresh_stats = refresh_universe(tickers, sleep_s=0.15, period="3y", db_path=db_path)
        _emit_progress(
            {
                "event": "refresh_done",
                "total": len(tickers),
                "refresh_ok": refresh_stats.get("ok") if isinstance(refresh_stats, dict) else None,
                "ts": datetime.now(WIB_TZ).isoformat(timespec="seconds"),
            }
        )

    engine = SahamBotEngine(market_service)
    if refresh_first:
        ihsg_bars = get_ohlcv(IHSG_TICKER, max_age_days=1, db_path=db_path)
    else:
        from alpha.market_data import load_cached

        ihsg_bars = load_cached(IHSG_TICKER, db_path=db_path, min_bars=200) or get_ohlcv(
            IHSG_TICKER, max_age_days=1, db_path=db_path
        )
    if not ihsg_bars or len(ihsg_bars) < 200:
        err_stats = {"status": "ERROR", "detail": "IHSG bars unavailable", "errors": ["IHSG bars unavailable"]}
        finished_at = datetime.now(WIB_TZ).isoformat(timespec="seconds")
        with tx(db_path) as conn:
            conn.execute(
                "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
                ("LIVE_SCAN_ERROR", started_at, finished_at, json.dumps(err_stats, ensure_ascii=False)),
            )
        _send_alert_once_per_day("LIVE_SCAN_ERROR", f"[SahamBot ALERT] LIVE_SCAN_ERROR: {err_stats['detail']}")
        return err_stats

    latest_ihsg_date = str(ihsg_bars[-1]["timestamp"])[:10]
    prev_live_row = get_conn(db_path).execute(
        "SELECT MAX(signal_date) AS d FROM signal_log WHERE source='LIVE' AND engine_version=?",
        (engine_version,),
    ).fetchone()
    prev_live_date = str(prev_live_row["d"])[:10] if (prev_live_row and prev_live_row["d"]) else None
    ihsg_advanced = bool(prev_live_date is None or latest_ihsg_date > prev_live_date)

    stats: dict[str, Any] = {
        "status": "OK",
        "engine_version": engine_version,
        "latest_ihsg_date": latest_ihsg_date,
        "ihsg_advanced": ihsg_advanced,
        "scanned": 0,
        "inserted": 0,
        "with_fundamentals": 0,
        "fundamental_snapshots_saved": 0,
        "broker_snapshots_saved": 0,
        "stockbit_skipped_existing": 0,
        "stockbit_token_refreshed": False,
        "stockbit_stop_reason": None,
        "paper_trades_opened": 0,
        "skipped_stale_paper": 0,
        "refresh_ok": refresh_stats["ok"] if refresh_stats else None,
        "errors": [],
    }
    sb_candidates: list[tuple[int, float, int, str, str]] = []
    total_tickers = len(tickers)
    for idx, raw_t in enumerate(tickers, start=1):
        ticker = normalize_symbol(raw_t)
        if refresh_first:
            bars = get_ohlcv(ticker, max_age_days=1, db_path=db_path)
        else:
            from alpha.market_data import load_cached

            bars = load_cached(ticker, db_path=db_path, min_bars=200) or get_ohlcv(
                ticker, max_age_days=1, db_path=db_path
            )
        if not bars or len(bars) < 200:
            continue
        as_of = str(bars[-1]["timestamp"])[:10]
        # Strictly slice IHSG bars <= as_of so stale/suspended tickers never see future IHSG bars
        ihsg_for_ticker = [b for b in ihsg_bars if str(b["timestamp"])[:10] <= as_of]
        if not ihsg_for_ticker:
            continue
        is_stale_ticker = as_of < latest_ihsg_date

        tail20 = bars[-20:]
        avt20 = sum(float(b["close"]) * float(b.get("volume") or 0) for b in tail20) / max(len(tail20), 1)
        try:
            fund = market_service.get_fundamentals_with_fallback(ticker)
        except Exception as exc:
            log.warning("Fundamentals fetch failed for %s: %s", ticker, exc)
            fund = None
        if _has_real_fundamentals(fund):
            stats["with_fundamentals"] += 1
            try:
                from alpha.warehouse import save_fundamental_snapshot

                if save_fundamental_snapshot(as_of, ticker, fund, db_path=db_path):
                    stats["fundamental_snapshots_saved"] += 1
            except Exception as exc:
                log.debug("Fundamental snapshot archive skipped for %s: %s", ticker, exc)

        ctx = SignalContext(
            ticker_name=ticker,
            as_of=as_of,
            bars=bars,
            ihsg_bars=ihsg_for_ticker,
            avg_value_traded_20d=avt20,
            fund=fund,
        )
        try:
            res = engine.evaluate(ctx)
            stats["scanned"] += 1
            inserted_new = insert_signal_row(
                as_of,
                ticker,
                res,
                source="LIVE",
                engine_version=engine_version,
                db_path=db_path,
            )
            if inserted_new:
                stats["inserted"] += 1
            sig_id = get_signal_id(as_of, ticker, source="LIVE", engine_version=engine_version, db_path=db_path)
            if sig_id is not None:
                if stockbit_provider is not None:
                    prio = 0 if res.decision in {"BUY", "ACCUMULATE"} else 1
                    sb_candidates.append((prio, avt20, sig_id, ticker, as_of))
                # Auto-enroll non-stale BUY/ACCUMULATE LIVE signals into paper_portfolio
                # Default exit rule is hold_20d (5Y BEI benchmark winner; configurable via PAPER_DEFAULT_EXIT_RULE)
                if res.decision in {"BUY", "ACCUMULATE"}:
                    if is_stale_ticker:
                        stats["skipped_stale_paper"] += 1
                    else:
                        paper_exit_rule = (
                            os.getenv("PAPER_DEFAULT_EXIT_RULE", "hold_20d").strip().lower() or "hold_20d"
                        )
                        if paper_exit_rule not in {"hold_20d", "hold_20d_sl10", "exit_partial", "exit_v0", "exit_t5", "exit_t10", "exit_breakeven"}:
                            paper_exit_rule = "hold_20d"
                        with tx(db_path) as cx:
                            cur_pp = cx.execute(
                                """
                                INSERT OR IGNORE INTO paper_portfolio
                                (signal_id, ticker, engine_version, entry_date, entry_price, stop_loss, tp1, exit_rule, fill_assumption, status)
                                VALUES (?,?,?,?,?,?,?,?, 'NEXT_OPEN_PLUS_1_TICK','PENDING_FILL')
                                """,
                                (sig_id, ticker, engine_version, as_of, res.entry_ref, res.stop_loss, res.tp1, paper_exit_rule),
                            )
                            if cur_pp.rowcount > 0:
                                stats["paper_trades_opened"] += 1
        except Exception as exc:
            if len(stats["errors"]) < 30:
                stats["errors"].append(f"{ticker}: {exc}")
        if idx % 10 == 0 or idx == total_tickers:
            _emit_progress(
                {
                    "event": "progress",
                    "processed": idx,
                    "total": total_tickers,
                    "scanned": stats["scanned"],
                    "inserted": stats["inserted"],
                    "ts": datetime.now(WIB_TZ).isoformat(timespec="seconds"),
                }
            )

    # Capture perishable Stockbit broker/orderbook snapshots AFTER signals are safely committed,
    # prioritizing BUY/ACCUMULATE signals then highest 20d liquidity within a Fly.io-safe time budget
    # (300s default covers all 120 tickers at Stockbit's 1.0s/request rate limit).
    if stockbit_provider is not None and sb_candidates:
        sb_access_tok, sb_refresh_tok, sb_seed_key = load_cron_stockbit_tokens(db_path=db_path)
        sb_device_id = os.getenv("STOCKBIT_DEVICE_ID", "").strip() or None
        try:
            sb_budget_sec = max(5.0, float(os.getenv("LIVE_SCAN_STOCKBIT_BUDGET_SEC", "300")))
        except ValueError:
            sb_budget_sec = 300.0
        sb_started = time.monotonic()
        sb_candidates.sort(key=lambda item: (item[0], -item[1], item[3]))
        conn_sb = get_conn(db_path)
        sb_recorded_success = False
        for _prio, _avt20, sig_id, ticker, as_of in sb_candidates:
            if (time.monotonic() - sb_started) >= sb_budget_sec:
                stats["stockbit_stop_reason"] = "BUDGET_REACHED"
                break
            exists = conn_sb.execute(
                "SELECT 1 FROM broker_snapshot WHERE ticker=? AND signal_date=? LIMIT 1",
                (ticker, as_of),
            ).fetchone()
            if exists is not None:
                stats["stockbit_skipped_existing"] += 1
                continue
            try:
                sb_raw = _call_stockbit_enrichment(
                    stockbit_provider,
                    ticker,
                    access_token=sb_access_tok,
                    refresh_token=sb_refresh_tok,
                    device_id=sb_device_id,
                )
                if isinstance(sb_raw, dict):
                    refreshed = sb_raw.get("refreshedTokens")
                    if isinstance(refreshed, dict):
                        new_acc = refreshed.get("accessToken")
                        new_ref = refreshed.get("refreshToken")
                        if new_acc:
                            sb_access_tok = str(new_acc)
                        if new_ref:
                            sb_refresh_tok = str(new_ref)
                        if new_acc or new_ref:
                            stats["stockbit_token_refreshed"] = True
                            save_cron_stockbit_tokens(
                                sb_seed_key,
                                access_token=sb_access_tok,
                                refresh_token=sb_refresh_tok,
                                expires_at=refreshed.get("expiresAt"),
                                db_path=db_path,
                            )
                            sb_recorded_success = True
                    if sb_raw.get("available"):
                        if not sb_recorded_success:
                            record_cron_stockbit_success(sb_seed_key, db_path=db_path)
                            sb_recorded_success = True
                        # Never persist raw refreshedTokens into alpha.db broker_snapshot
                        sb_persist = {k: v for k, v in sb_raw.items() if k != "refreshedTokens"}
                        with tx(db_path) as cx:
                            cur_sb = cx.execute(
                                "INSERT OR IGNORE INTO broker_snapshot (signal_id, ticker, signal_date, snapshot_json) VALUES (?,?,?,?)",
                                (sig_id, ticker, as_of, json.dumps(sb_persist, ensure_ascii=False)),
                            )
                            if cur_sb.rowcount > 0:
                                stats["broker_snapshots_saved"] += 1
                    else:
                        reason = str(sb_raw.get("reason") or "").strip()
                        c_state = str((sb_raw.get("status") or {}).get("circuitState") or "").strip()
                        stop_code: Optional[str] = None
                        if c_state in _TERMINAL_STOCKBIT_STATES:
                            stop_code = c_state
                        elif reason in _TERMINAL_STOCKBIT_STATES or "402" in reason:
                            stop_code = reason
                        if stop_code is not None:
                            stats["stockbit_stop_reason"] = stop_code
                            record_cron_stockbit_error(sb_seed_key, stop_code, db_path=db_path)
                            if stop_code in {"TOKEN_EXPIRED", "PAYMENT_REQUIRED"} or "402" in stop_code:
                                _send_alert_once_per_day(
                                    f"STOCKBIT_CRON_{stop_code}",
                                    f"[SahamBot ALERT] Stockbit cron berhenti ({stop_code}). Login ulang Stockbit di Incognito khusus server & perbarui secrets Fly.io.",
                                )
                            break
            except Exception as exc:
                log.warning("Stockbit enrichment failed for %s: %s", ticker, exc)

    # Also update mature outcomes for older LIVE/BACKFILL signals
    try:
        out_stats = backfill_outcomes(db_path=db_path)
        stats["outcomes_updated"] = out_stats.get("updated", 0)
    except Exception as exc:
        stats["errors"].append(f"outcomes: {exc}")

    # Close matured paper_portfolio positions using each position's recorded exit_rule (hold_20d / exit_partial)
    try:
        from alpha.paper_fill_job import close_matured_paper_positions

        close_stats = close_matured_paper_positions(db_path=db_path)
        stats["paper_trades_closed"] = close_stats.get("closed", 0)
    except Exception as exc:
        stats["errors"].append(f"paper_close: {exc}")

    # Archive daily perishable IDX Research Warehouse data (ARA/ARB, foreign/broker flow, macro, news, catalysts)
    try:
        from alpha.warehouse import capture_daily_warehouse

        is_friday = datetime.now(WIB_TZ).weekday() == 4
        allow_net = bool(refresh_first)
        cap_ipot = allow_net and os.getenv("WAREHOUSE_IPOT_ENABLED", "true").strip().lower() in {"1", "true", "yes"}
        cap_macro = allow_net and os.getenv("WAREHOUSE_MACRO_ENABLED", "true").strip().lower() in {"1", "true", "yes"}
        cap_news = allow_net and os.getenv("WAREHOUSE_NEWS_ENABLED", "true").strip().lower() in {"1", "true", "yes"}
        wh_stats = capture_daily_warehouse(
            tickers,
            market_service=market_service,
            stockbit_provider=stockbit_provider,
            capture_catalysts=is_friday,
            db_path=db_path,
            capture_ipot=cap_ipot,
            capture_macro=cap_macro,
            capture_news=cap_news,
        )
        stats["warehouse"] = {
            "ara": wh_stats.get("ara_count", 0),
            "arb": wh_stats.get("arb_count", 0),
            "arb_rule": (wh_stats.get("arb_rule") or {}).get("arb_pct"),
            "foreign_flow": wh_stats.get("foreign_flow_saved", 0),
            "broker_flow": wh_stats.get("broker_flow_saved", 0),
            "ipot_flow": wh_stats.get("ipot_broker_flow_saved", 0),
            "macro_rows": (wh_stats.get("macro") or {}).get("rows_upserted", 0) if isinstance(wh_stats.get("macro"), dict) else 0,
            "news_rows": (wh_stats.get("news_sentiment") or {}).get("sentiment_rows_saved", 0) if isinstance(wh_stats.get("news_sentiment"), dict) else 0,
            "catalysts": wh_stats.get("catalysts_saved", 0),
        }
    except Exception as exc:
        stats["errors"].append(f"warehouse: {exc}")

    # Fase 2 Additive ML Shadow Mode scoring (strictly parallel, zero-touch on frozen v1 signals)
    if os.getenv("ML_SHADOW_ENABLED", "true").strip().lower() in {"1", "true", "yes"}:
        try:
            from alpha.ml_shadow import run_ml_shadow_scoring

            sh_stats = run_ml_shadow_scoring(tickers, db_path=db_path)
            stats["ml_shadow"] = {
                "status": sh_stats.get("status"),
                "scored": sh_stats.get("scored", 0),
                "model_version": sh_stats.get("model_version"),
                "outcomes_matured": sh_stats.get("outcomes_matured", 0),
            }
        except Exception as exc:
            stats["errors"].append(f"ml_shadow: {exc}")

    # Additive Shadow v2 (Rule v1.2 + Hybrid 70/30) logger (strictly parallel, zero-touch on v1 & ML v2.1)
    if os.getenv("SHADOW_V2_ENABLED", "true").strip().lower() in {"1", "true", "yes"}:
        try:
            from alpha.shadow_v2 import run_shadow_v2_scoring

            s2_stats = run_shadow_v2_scoring(tickers, db_path=db_path)
            stats["shadow_v2"] = {
                "status": s2_stats.get("status"),
                "signal_date": s2_stats.get("signal_date"),
                "rule_v1_2_scored": s2_stats.get("rule_v1_2_scored", 0),
                "hybrid_scored": s2_stats.get("hybrid_scored", 0),
                "outcomes_matured": s2_stats.get("outcomes_matured", 0),
            }
        except Exception as exc:
            stats["errors"].append(f"shadow_v2: {exc}")

    # Fase 4 Additive Top-N Gemini Bull-vs-Bear Catalyst Auditor (cached per day, Fly.io budget-capped)
    if (
        refresh_first
        and os.getenv("CATALYST_AUDIT_ENABLED", "true").strip().lower() in {"1", "true", "yes"}
        and (stats.get("ml_shadow") or {}).get("scored", 0) > 0
    ):
        _local_gemini = None
        try:
            from alpha.catalyst_auditor import reaudit_fallback_catalyst_audits, run_top_catalyst_audits
            from gemini_ai import GeminiRestClient

            try:
                top_n = max(1, min(20, int(os.getenv("CATALYST_AUDIT_TOP_N", "10"))))
            except ValueError:
                top_n = 10
            _local_gemini = GeminiRestClient(timeout=20.0)
            configured_gemini = _local_gemini if _local_gemini.is_configured() else None
            cat_stats = run_top_catalyst_audits(
                gemini_client=configured_gemini,
                limit=top_n,
                force=False,
                db_path=db_path,
            )
            reaudit_upgraded = 0
            if configured_gemini is not None and (cat_stats.get("geminiCount") or 0) > 0:
                re_stats = reaudit_fallback_catalyst_audits(
                    gemini_client=configured_gemini,
                    lookback_days=3,
                    limit=5,
                    budget_sec=25.0,
                    db_path=db_path,
                )
                reaudit_upgraded = int(re_stats.get("upgraded") or 0)
            stats["catalyst_audit"] = {
                "status": cat_stats.get("status"),
                "audited": cat_stats.get("audited", 0),
                "gemini": cat_stats.get("geminiCount", 0),
                "fallback": cat_stats.get("fallbackCount", 0),
                "skipped_cached": cat_stats.get("skippedCached", 0),
                "reaudit_upgraded": reaudit_upgraded,
            }
        except Exception as exc:
            stats["errors"].append(f"catalyst_audit: {exc}")
        finally:
            if _local_gemini is not None:
                try:
                    _local_gemini.close()
                except Exception:
                    pass

    finished_at = datetime.now(WIB_TZ).isoformat(timespec="seconds")
    with tx(db_path) as conn:
        conn.execute(
            "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
            ("LIVE_SCAN", started_at, finished_at, json.dumps(stats, ensure_ascii=False)),
        )
    return stats


def backfill_missing_stockbit_snapshots(
    stockbit_provider: Any,
    *,
    signal_date: Optional[str] = None,
    budget_sec: float = 200.0,
    max_tickers: int = 120,
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    """Second-pass idempotent Stockbit snapshot capture for LIVE tickers missing `broker_snapshot`."""
    init_db(db_path)
    conn = get_conn(db_path)
    target_date = (signal_date or "").strip()[:10] or None
    if not target_date:
        r_max = conn.execute(
            "SELECT MAX(signal_date) AS d FROM signal_log WHERE source='LIVE'"
        ).fetchone()
        target_date = str(r_max["d"])[:10] if (r_max and r_max["d"]) else None
    if not target_date:
        return {
            "status": "NO_LIVE_SIGNALS",
            "signalDate": None,
            "missingFound": 0,
            "saved": 0,
            "stopReason": None,
        }

    missing_rows = conn.execute(
        """
        SELECT s.id AS sig_id, s.ticker, s.decision
        FROM signal_log s
        LEFT JOIN broker_snapshot b
          ON b.ticker = s.ticker AND b.signal_date = s.signal_date
        WHERE s.source = 'LIVE'
          AND s.signal_date = ?
          AND b.id IS NULL
        ORDER BY CASE WHEN s.decision IN ('BUY', 'ACCUMULATE') THEN 0 ELSE 1 END, s.ticker ASC
        LIMIT ?
        """,
        (target_date, max(1, min(250, int(max_tickers)))),
    ).fetchall()

    if not missing_rows:
        return {
            "status": "COMPLETE",
            "signalDate": target_date,
            "missingFound": 0,
            "saved": 0,
            "stopReason": None,
        }

    sb_access_tok, sb_refresh_tok, sb_seed_key = load_cron_stockbit_tokens(db_path=db_path)
    sb_device_id = os.getenv("STOCKBIT_DEVICE_ID", "").strip() or None
    started = time.monotonic()
    eff_budget = max(5.0, float(budget_sec))
    saved = 0
    refreshed_flag = False
    stop_reason: Optional[str] = None
    recorded_success = False

    for row in missing_rows:
        if (time.monotonic() - started) >= eff_budget:
            stop_reason = "BUDGET_REACHED"
            break
        ticker = str(row["ticker"])
        sig_id = int(row["sig_id"])
        try:
            sb_raw = _call_stockbit_enrichment(
                stockbit_provider,
                ticker,
                access_token=sb_access_tok,
                refresh_token=sb_refresh_tok,
                device_id=sb_device_id,
            )
            if isinstance(sb_raw, dict):
                refreshed = sb_raw.get("refreshedTokens")
                if isinstance(refreshed, dict):
                    new_acc = refreshed.get("accessToken")
                    new_ref = refreshed.get("refreshToken")
                    if new_acc:
                        sb_access_tok = str(new_acc)
                    if new_ref:
                        sb_refresh_tok = str(new_ref)
                    if new_acc or new_ref:
                        refreshed_flag = True
                        save_cron_stockbit_tokens(
                            sb_seed_key,
                            access_token=sb_access_tok,
                            refresh_token=sb_refresh_tok,
                            expires_at=refreshed.get("expiresAt"),
                            db_path=db_path,
                        )
                        recorded_success = True
                if sb_raw.get("available"):
                    if not recorded_success:
                        record_cron_stockbit_success(sb_seed_key, db_path=db_path)
                        recorded_success = True
                    sb_persist = {k: v for k, v in sb_raw.items() if k != "refreshedTokens"}
                    with tx(db_path) as cx:
                        cur_sb = cx.execute(
                            "INSERT OR IGNORE INTO broker_snapshot (signal_id, ticker, signal_date, snapshot_json) VALUES (?,?,?,?)",
                            (sig_id, ticker, target_date, json.dumps(sb_persist, ensure_ascii=False)),
                        )
                        if cur_sb.rowcount > 0:
                            saved += 1
                else:
                    reason = str(sb_raw.get("reason") or "").strip()
                    c_state = str((sb_raw.get("status") or {}).get("circuitState") or "").strip()
                    stop_code: Optional[str] = None
                    if c_state in _TERMINAL_STOCKBIT_STATES:
                        stop_code = c_state
                    elif reason in _TERMINAL_STOCKBIT_STATES or "402" in reason:
                        stop_code = reason
                    if stop_code is not None:
                        stop_reason = stop_code
                        record_cron_stockbit_error(sb_seed_key, stop_code, db_path=db_path)
                        break
        except Exception as exc:
            log.warning("Stockbit backfill failed for %s: %s", ticker, exc)

    return {
        "status": "OK",
        "signalDate": target_date,
        "missingFound": len(missing_rows),
        "saved": saved,
        "remaining": max(0, len(missing_rows) - saved),
        "tokenRefreshed": refreshed_flag,
        "stopReason": stop_reason,
    }


def get_live_scan_status(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Return operational health of daily LIVE ingestion including holiday-aware stale/blind alerts."""
    init_db(db_path)
    conn = get_conn(db_path)
    last_run = conn.execute(
        "SELECT run_type, started_at, finished_at, stats FROM run_log "
        "WHERE run_type IN ('LIVE_SCAN', 'LIVE_SCAN_ERROR') ORDER BY id DESC LIMIT 1"
    ).fetchone()
    live_count = int(
        conn.execute("SELECT COUNT(*) FROM signal_log WHERE source='LIVE'").fetchone()[0]
    )
    latest_live_date_row = conn.execute(
        "SELECT MAX(signal_date) AS d FROM signal_log WHERE source='LIVE'"
    ).fetchone()
    latest_live_date = latest_live_date_row["d"] if latest_live_date_row else None

    latest_ihsg_row = conn.execute(
        "SELECT MAX(date) AS d FROM prices WHERE ticker=?",
        (IHSG_TICKER,),
    ).fetchone()
    latest_ihsg_date = latest_ihsg_row["d"] if latest_ihsg_row else None

    last_stats = json.loads(last_run["stats"]) if (last_run and last_run["stats"]) else {}
    error_count = len(last_stats.get("errors") or [])

    # Check if > 2 calendar weekdays have elapsed since last successful LIVE_SCAN,
    # avoiding false STALE_ALERT on IDX holidays when latest IHSG bar hasn't advanced.
    now_wib = datetime.now(WIB_TZ)
    stale_alert = False
    stale_reason = None
    if last_run is None:
        stale_alert = True
        stale_reason = "Belum pernah ada LIVE_SCAN tercatat di run_log."
    elif last_run["run_type"] == "LIVE_SCAN_ERROR":
        stale_alert = True
        stale_reason = "Run LIVE_SCAN terakhir gagal."
    else:
        try:
            last_dt = datetime.fromisoformat(last_run["finished_at"])
            if last_dt.tzinfo is None:
                last_dt = last_dt.replace(tzinfo=WIB_TZ)
            # Count missed weekdays between last_dt and now_wib
            missed_weekdays = 0
            cur = last_dt.date() + timedelta(days=1)
            while cur <= now_wib.date():
                if cur.weekday() < 5:
                    missed_weekdays += 1
                cur += timedelta(days=1)
            # Suppress false STALE_ALERT during IDX holidays (up to ~9 weekdays) if IHSG bar hasn't advanced
            ihsg_unchanged = bool(
                latest_ihsg_date
                and latest_live_date
                and str(latest_ihsg_date)[:10] <= str(latest_live_date)[:10]
            )
            if missed_weekdays >= 2 and not (ihsg_unchanged and missed_weekdays < 10):
                stale_alert = True
                stale_reason = f"LIVE_SCAN tidak berjalan selama {missed_weekdays} hari bursa berturut-turut."
                log.error("ALERT LIVE_SCAN STALE: %s", stale_reason)
        except Exception as exc:
            log.warning("Failed parsing last LIVE_SCAN timestamp: %s", exc)

    if stale_alert and stale_reason:
        _send_alert_once_per_day("STALE_ALERT", f"[SahamBot ALERT] {stale_reason}")

    latest_broker_snapshots = 0
    if latest_live_date:
        latest_broker_snapshots = int(
            conn.execute(
                "SELECT COUNT(*) FROM broker_snapshot WHERE signal_date=?",
                (latest_live_date,),
            ).fetchone()[0]
        )

    is_holiday_noop = bool(
        last_stats.get("ihsg_advanced") is False and (last_stats.get("inserted") or 0) == 0
    )
    broker_snapshot_alert = bool(live_count > 0 and latest_broker_snapshots == 0 and not is_holiday_noop)
    broker_snapshot_reason = (
        f"LIVE scan berjalan tanpa data Stockbit (broker_snapshot=0 pada {latest_live_date}). Segera aktifkan token Stockbit di server."
        if broker_snapshot_alert
        else None
    )
    if broker_snapshot_alert:
        log.error("ALERT BROKER_SNAPSHOT_BLIND: %s", broker_snapshot_reason)
        recent_rows = conn.execute(
            "SELECT stats FROM run_log WHERE run_type='LIVE_SCAN' ORDER BY id DESC LIMIT 10"
        ).fetchall()
        trading_runs = []
        for r in recent_rows:
            st = json.loads(r["stats"] or "{}")
            if st.get("ihsg_advanced") is False and (st.get("inserted") or 0) == 0:
                continue
            trading_runs.append(st)
            if len(trading_runs) >= 2:
                break
        if len(trading_runs) >= 2 and all((st.get("broker_snapshots_saved") or 0) == 0 for st in trading_runs):
            _send_alert_once_per_day("BROKER_SNAPSHOT_BLIND", f"[SahamBot ALERT] {broker_snapshot_reason}")

    return {
        "status": "ALERT" if (stale_alert or broker_snapshot_alert) else "OK",
        "staleAlert": stale_alert,
        "staleReason": stale_reason,
        "brokerSnapshotAlert": broker_snapshot_alert,
        "brokerSnapshotReason": broker_snapshot_reason,
        "latestBrokerSnapshotCount": latest_broker_snapshots,
        "latestIhsgDate": latest_ihsg_date,
        "lastRunType": last_run["run_type"] if last_run else None,
        "lastRunAtWib": last_run["finished_at"] if last_run else None,
        "latestLiveSignalDate": latest_live_date,
        "totalLiveSignals": live_count,
        "lastRunInserted": last_stats.get("inserted", 0),
        "lastRunWithFundamentals": last_stats.get("with_fundamentals", 0),
        "lastRunErrorCount": error_count,
        "stockbitCronSession": get_cron_stockbit_session_status(db_path=db_path),
        "checkedAtWib": now_wib.isoformat(timespec="seconds"),
    }


def main() -> None:
    from providers import IDX_UNIVERSE, IDXMarketDataService
    from stockbit_provider import StockbitProvider

    svc = IDXMarketDataService()
    sb = StockbitProvider()
    limit = max(1, int(os.getenv("LIVE_SCAN_LIMIT", "120")))
    syariah_target = [t for t, m in IDX_UNIVERSE.items() if m.get("isSyariah")][:limit]
    res = run_daily_live_scan(
        syariah_target,
        svc,
        engine_version="v1",
        refresh_first=True,
        stockbit_provider=sb,
    )
    print(json.dumps(res, ensure_ascii=False))
    status = get_live_scan_status()
    print(json.dumps(status, ensure_ascii=False))


def register_freeze_and_prereg_contract(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Idempotently record formal ENGINE_FREEZE (v1) and pre-registered LIVE evaluation criteria in run_log."""
    init_db(db_path)
    conn = get_conn(db_path)
    now_iso = datetime.now(WIB_TZ).isoformat(timespec="seconds")

    freeze_exists = conn.execute(
        "SELECT id FROM run_log WHERE run_type='ENGINE_FREEZE' ORDER BY id DESC LIMIT 1"
    ).fetchone()
    prereg_exists = conn.execute(
        "SELECT id FROM run_log WHERE run_type='PREREGISTER_LIVE_CONTRACT' ORDER BY id DESC LIMIT 1"
    ).fetchone()

    freeze_doc = {
        "engine_version": "v1",
        "status": "FROZEN_CANDIDATE",
        "frozen_at_wib": now_iso,
        "policy": "No changes to scoring, weights, vetoes, or SL/TP until first LIVE evaluation completes. Any emergency bugfix must bump engine_version (e.g. v1.1fix).",
        "default_exit_standard": "exit_partial",
    }
    prereg_doc = {
        "contract_version": "LIVE_EVAL_V1",
        "registered_at_wib": now_iso,
        "targets": {
            "target_1_pillar_calibration": {"metric": "mature_live_all_decisions", "min_n": 300},
            "target_2_decision_edge": {"metric": "mature_live_buy_accum", "min_n": 150},
        },
        "success_criteria": {
            "pillar_edge": "Spearman(pillar, excess_20d) > 0 in BOTH first and second 8-week windows (n >= 150 each) for fundamental and live bandarmologi.",
            "production_edge": "BUY/ACCUM net expectancy with exit_partial (0.45% fee + 1 tick slippage) > -0.4% (mrev_pb20 benchmark) in BOTH 8-week windows.",
            "cadence": "Evaluate once when targets are reached, then monthly review only (no daily peeking).",
        },
    }

    with tx(db_path) as cx:
        if not freeze_exists:
            cx.execute(
                "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
                ("ENGINE_FREEZE", now_iso, now_iso, json.dumps(freeze_doc, ensure_ascii=False)),
            )
        if not prereg_exists:
            cx.execute(
                "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
                ("PREREGISTER_LIVE_CONTRACT", now_iso, now_iso, json.dumps(prereg_doc, ensure_ascii=False)),
            )
    return {"engine_freeze": freeze_doc, "preregister_contract": prereg_doc}


def register_live_contract_v1_1(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Record formal LIVE_EVAL_V1.1 amendment before any LIVE signal matures."""
    init_db(db_path)
    conn = get_conn(db_path)
    now_iso = datetime.now(WIB_TZ).isoformat(timespec="seconds")

    existing = conn.execute(
        "SELECT stats FROM run_log WHERE run_type='PREREGISTER_LIVE_CONTRACT_V1_1' ORDER BY id DESC LIMIT 1"
    ).fetchone()
    if existing and existing["stats"]:
        return json.loads(existing["stats"])

    amendment = {
        "contract_version": "LIVE_EVAL_V1.1",
        "amends": "LIVE_EVAL_V1",
        "registered_at_wib": now_iso,
        "registered_before_any_mature_live": True,
        "deduplication_rule": {
            "method": "MIN_SPACING_PER_TICKER",
            "min_trading_days": 10,
            "min_calendar_days_approx": 14,
            "locked": True,
            "note": "Per ticker, only retain signals spaced >= 10 trading days apart for calibration and progress effective_n.",
        },
        "cluster_aware_check": {
            "method": "TICKER_CLUSTER_BOOTSTRAP_SPEARMAN",
            "n_bootstrap": 500,
            "rule": "If Spearman significance disappears under per-ticker cluster bootstrap CI95, conclude NOT significant.",
        },
        "regime_stratification": {
            "required": True,
            "strata": ["BULLISH", "NEUTRAL", "BEARISH"],
            "silence_rule": "If after 90 trading days Target 2 has < 50 BUY/ACCUM signals due to persistent bearish regime, allow AT MOST ONE documented reschedule in run_log.",
        },
        "paper_portfolio_fill_assumption": {
            "rule": "NEXT_TRADING_DAY_OPEN_PLUS_1_BEI_TICK",
            "roundtrip_fee_pct": 0.45,
            "note": "Signals generated at 17:30 WIB post-close are filled at next trading day OPEN + 1 tick slippage (never same-day close).",
        },
        "expansion_120_to_242_gates": [
            "At least 5 clean trading days (0 errors and broker_snapshot > 0).",
            "Measured refresh duration fits cleanly before 17:30 WIB.",
            "Monitor ILLIQUID veto post-mortem once n >= 20.",
        ],
    }
    with tx(db_path) as cx:
        cx.execute(
            "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
            ("PREREGISTER_LIVE_CONTRACT_V1_1", now_iso, now_iso, json.dumps(amendment, ensure_ascii=False)),
        )
    return amendment


def send_alert_webhook(message: str) -> bool:
    """Send urgent operational alert to ALERT_WEBHOOK_URL (Discord/Telegram/generic JSON webhook)."""
    url = os.getenv("ALERT_WEBHOOK_URL", "").strip()
    if not url:
        return False
    try:
        import httpx

        # Discord uses {"content": ...}; Telegram Bot API sendMessage uses {"text": ...}
        payload = {"text": message, "content": message}
        with httpx.Client(timeout=10.0) as client:
            resp = client.post(url, json=payload)
        return 200 <= resp.status_code < 300
    except Exception as exc:
        log.warning("Webhook alert dispatch failed: %s", exc)
        return False


if __name__ == "__main__":
    main()
