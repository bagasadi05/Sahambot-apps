"""Signal Tracker & Overlay Summary endpoints (/api/tracker/*)."""

from __future__ import annotations

import json
import logging
import threading
from typing import Any, Callable, Dict, List, Optional

from fastapi import APIRouter, Depends, HTTPException, Query, status

from providers import IDXMarketDataService, normalize_ticker, now_wib_iso, safe_float
from schemas import (
    _MAX_VETO_REASON_LEN,
    _MAX_VETO_REASONS,
    TrackerActionResponse,
    TrackerOverlaySummaryResponse,
    TrackerRecordRequest,
    TrackerRecordsResponse,
    TrackerReportResponse,
    TrackerSignalRecordDto,
)

logger = logging.getLogger("sahambot.tracker")
_SHADOW_ENFORCEMENT_MIN_N = 30


def create_tracker_router(
    *,
    get_service: Callable[[], IDXMarketDataService],
    verify_api_key: Callable[..., None],
    enforce_api_rate_limit: Callable[..., None],
    enforce_overlay_rate_limit: Callable[..., None],
    validate_ticker: Callable[[str], str],
    tracker_evaluate_lock: threading.Lock,
    prune_overlay_events: Callable[..., int],
    sanitize_error_detail: Callable[[BaseException | str], str],
    overlay_events_retention_days: int,
) -> APIRouter:
    router = APIRouter(tags=["Signal Tracker"])
    _tracker_muse_lock = threading.Lock()
    _migrated_tracker_conn_ids: set[int] = set()

    def _ensure_tracker_muse_columns(tracker: object) -> None:
        conn = getattr(tracker, "_conn", None)
        lock = getattr(tracker, "_lock", None)
        if conn is None or lock is None:
            return
        conn_id = id(conn)
        if conn_id in _migrated_tracker_conn_ids:
            return
        with lock:
            if conn_id in _migrated_tracker_conn_ids:
                return
            cols = {
                row[1]
                for row in conn.execute("PRAGMA table_info(signal_records)").fetchall()
            }
            if "signal_time" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN signal_time TEXT")
            if "price_time" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN price_time TEXT")
            if "current_price" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN current_price REAL")
            if "raw_power" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN raw_power INTEGER")
            if "veto_reasons" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN veto_reasons TEXT")
            if "app_regime" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN app_regime TEXT")
            if "schema_version" not in cols:
                conn.execute("ALTER TABLE signal_records ADD COLUMN schema_version TEXT")
            conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_signal_records_ticker_id ON signal_records(ticker, id DESC)"
            )
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS overlay_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    signal_record_id INTEGER,
                    ticker TEXT NOT NULL,
                    event_time TEXT NOT NULL,
                    verdict TEXT,
                    overlay_snapshot TEXT NOT NULL,
                    created_at TEXT DEFAULT (datetime('now'))
                )
                """
            )
            conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_overlay_events_created ON overlay_events(created_at)"
            )
            conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_overlay_events_ticker ON overlay_events(ticker, id DESC)"
            )
            conn.commit()
            _migrated_tracker_conn_ids.add(conn_id)

    def _parse_veto_reasons_json(raw: object) -> Optional[List[str]]:
        if raw is None:
            return None
        if isinstance(raw, list):
            return [str(x) for x in raw]
        if isinstance(raw, str):
            text = raw.strip()
            if not text:
                return None
            try:
                parsed = json.loads(text)
                if isinstance(parsed, list):
                    return [str(x) for x in parsed]
            except Exception:
                return None
        return None

    def _record_tracker_signal_with_meta(
        tracker: object,
        payload: dict,
    ) -> tuple[int, bool]:
        """Record signal using frozen SignalTrackerStore plus Muse metadata & idempotent dedup.

        Returns (record_id, deduped). Never modifies providers.py.
        """
        ticker = normalize_ticker(payload["ticker"])
        raw_verdict = payload.get("verdict")
        verdict_norm = str(raw_verdict).strip().upper()[:64] if raw_verdict is not None else ""
        raw_sig_time = payload.get("signalTime")
        signal_time = (
            str(raw_sig_time).strip()[:64]
            if isinstance(raw_sig_time, str) and raw_sig_time.strip()
            else now_wib_iso()
        )
        raw_price_time = payload.get("priceTime")
        price_time = (
            str(raw_price_time).strip()[:64]
            if isinstance(raw_price_time, str) and raw_price_time.strip()
            else None
        )
        current_price = safe_float(payload.get("currentPrice"))
        raw_power_val = payload.get("rawPower")
        raw_power = int(raw_power_val) if raw_power_val is not None else None
        raw_veto_reasons = payload.get("vetoReasons")
        veto_reasons_json = (
            json.dumps(
                [str(x)[:_MAX_VETO_REASON_LEN] for x in raw_veto_reasons[:_MAX_VETO_REASONS]],
                ensure_ascii=False,
            )
            if isinstance(raw_veto_reasons, list)
            else None
        )
        raw_app_regime = payload.get("appRegime")
        if not (isinstance(raw_app_regime, str) and raw_app_regime.strip()):
            raw_app_regime = payload.get("regime")
        app_regime = (
            str(raw_app_regime).strip()[:64]
            if isinstance(raw_app_regime, str) and raw_app_regime.strip()
            else None
        )
        raw_schema_version = payload.get("schemaVersion")
        schema_version = (
            str(raw_schema_version).strip()[:16]
            if isinstance(raw_schema_version, str) and raw_schema_version.strip()
            else "1.1"
        )

        conn = getattr(tracker, "_conn", None)
        lock = getattr(tracker, "_lock", None)
        with _tracker_muse_lock:
            _ensure_tracker_muse_columns(tracker)
            if conn is not None and lock is not None and price_time is not None:
                with lock:
                    latest = conn.execute(
                        """
                        SELECT id, COALESCE(UPPER(TRIM(verdict)), ''), COALESCE(price_time, '')
                        FROM signal_records
                        WHERE ticker = ?
                        ORDER BY id DESC
                        LIMIT 1
                        """,
                        (ticker,),
                    ).fetchone()
                    if latest is not None and latest[1] == verdict_norm and latest[2] == price_time:
                        return int(latest[0]), True

            rec_id = tracker.record(payload)  # type: ignore[attr-defined]
            if conn is not None and lock is not None:
                with lock:
                    conn.execute(
                        """
                        UPDATE signal_records
                        SET signal_time = ?,
                            price_time = ?,
                            current_price = ?,
                            raw_power = ?,
                            veto_reasons = ?,
                            app_regime = ?,
                            schema_version = ?
                        WHERE id = ?
                        """,
                        (
                            signal_time,
                            price_time,
                            current_price,
                            raw_power,
                            veto_reasons_json,
                            app_regime,
                            schema_version,
                            rec_id,
                        ),
                    )
                    raw_overlay = payload.get("overlaySnapshot")
                    if isinstance(raw_overlay, str) and raw_overlay.strip():
                        conn.execute(
                            """
                            INSERT INTO overlay_events
                            (signal_record_id, ticker, event_time, verdict, overlay_snapshot)
                            VALUES (?, ?, ?, ?, ?)
                            """,
                            (
                                int(rec_id),
                                ticker,
                                signal_time,
                                verdict_norm or None,
                                raw_overlay.strip()[:2048],
                            ),
                        )
                        conn.execute(
                            "DELETE FROM overlay_events WHERE created_at < datetime('now', ?)",
                            (f"-{overlay_events_retention_days} days",),
                        )
                    conn.commit()
            return int(rec_id), False

    def _list_tracker_signal_records(
        tracker: object,
        *,
        limit: int = 50,
        since: Optional[str] = None,
        status_filter: Optional[str] = None,
    ) -> List[TrackerSignalRecordDto]:
        conn = getattr(tracker, "_conn", None)
        lock = getattr(tracker, "_lock", None)
        if conn is None or lock is None:
            return []

        clauses: List[str] = []
        params: List[object] = []
        if since and since.strip():
            clauses.append("COALESCE(signal_time, created_at) >= ?")
            params.append(since.strip())
        if status_filter and status_filter.strip():
            clauses.append("UPPER(status) = ?")
            params.append(status_filter.strip().upper())

        where_sql = f"WHERE {' AND '.join(clauses)}" if clauses else ""
        sql = f"""
            SELECT
                id,
                ticker,
                verdict,
                power_score,
                current_price,
                entry_price,
                stop_loss,
                take_profit1,
                regime,
                status,
                COALESCE(signal_time, created_at) AS signal_time,
                price_time,
                raw_power,
                veto_reasons,
                app_regime,
                schema_version
            FROM signal_records
            {where_sql}
            ORDER BY id DESC
            LIMIT ?
        """
        params.append(limit)
        with _tracker_muse_lock:
            _ensure_tracker_muse_columns(tracker)
            with lock:
                rows = conn.execute(sql, tuple(params)).fetchall()

        return [
            TrackerSignalRecordDto(
                id=int(r[0]),
                ticker=str(r[1]),
                verdict=r[2],
                powerScore=int(r[3]) if r[3] is not None else None,
                currentPrice=safe_float(r[4]),
                entryPrice=safe_float(r[5]),
                stopLoss=safe_float(r[6]),
                takeProfit1=safe_float(r[7]),
                regime=r[8],
                status=str(r[9] or "PENDING"),
                signalTime=r[10],
                priceTime=r[11],
                rawPower=int(r[12]) if r[12] is not None else None,
                vetoReasons=_parse_veto_reasons_json(r[13]),
                appRegime=r[14],
                schemaVersion=r[15],
            )
            for r in rows
        ]

    @router.get(
        "/api/tracker/report",
        response_model=TrackerReportResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Tracker"],
    )
    def get_tracker_report(svc: IDXMarketDataService = Depends(get_service)) -> TrackerReportResponse:
        return TrackerReportResponse(**svc.tracker.report())

    @router.get(
        "/api/tracker/records",
        response_model=TrackerRecordsResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Tracker"],
    )
    def get_tracker_records(
        limit: int = Query(default=50, ge=1, le=500),
        since: Optional[str] = Query(default=None, max_length=64),
        status_filter: Optional[str] = Query(default=None, alias="status", max_length=32),
        svc: IDXMarketDataService = Depends(get_service),
    ) -> TrackerRecordsResponse:
        records = _list_tracker_signal_records(
            svc.tracker,
            limit=limit,
            since=since,
            status_filter=status_filter,
        )
        return TrackerRecordsResponse(records=records)

    def _get_tracker_overlay_summary(tracker: object) -> TrackerOverlaySummaryResponse:
        conn = getattr(tracker, "_conn", None)
        lock = getattr(tracker, "_lock", None)
        if conn is None or lock is None:
            return TrackerOverlaySummaryResponse(
                schemaVersion="1.0",
                totalEvents=0,
                uniqueTickerDayEvents=0,
                shadowEnforcementMinN=_SHADOW_ENFORCEMENT_MIN_N,
                isReadyForEnforcement=False,
                retentionDays=overlay_events_retention_days,
            )

        with _tracker_muse_lock:
            _ensure_tracker_muse_columns(tracker)
            with lock:
                row = conn.execute(
                    """
                    SELECT
                        COUNT(*),
                        COUNT(
                            DISTINCT UPPER(TRIM(ticker)) || '|' || substr(
                                COALESCE(NULLIF(TRIM(event_time), ''), created_at),
                                1,
                                10
                            )
                        )
                    FROM overlay_events
                    """
                ).fetchone()
        total_events = int(row[0] or 0) if row is not None else 0
        unique_ticker_day = int(row[1] or 0) if row is not None else 0
        return TrackerOverlaySummaryResponse(
            schemaVersion="1.0",
            totalEvents=total_events,
            uniqueTickerDayEvents=unique_ticker_day,
            shadowEnforcementMinN=_SHADOW_ENFORCEMENT_MIN_N,
            isReadyForEnforcement=total_events >= _SHADOW_ENFORCEMENT_MIN_N,
            retentionDays=overlay_events_retention_days,
        )

    @router.get(
        "/api/tracker/overlay-summary",
        response_model=TrackerOverlaySummaryResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_overlay_rate_limit)],
        tags=["Tracker"],
    )
    def get_tracker_overlay_summary(
        svc: IDXMarketDataService = Depends(get_service),
    ) -> TrackerOverlaySummaryResponse:
        return _get_tracker_overlay_summary(svc.tracker)

    @router.post(
        "/api/tracker/record",
        response_model=TrackerActionResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Tracker"],
    )
    def record_tracker(
        request: TrackerRecordRequest,
        svc: IDXMarketDataService = Depends(get_service),
    ) -> TrackerActionResponse:
        validate_ticker(request.ticker)
        payload = request.model_dump() if hasattr(request, "model_dump") else request.dict()
        rec_id, deduped = _record_tracker_signal_with_meta(svc.tracker, payload)
        norm_ticker = normalize_ticker(request.ticker)
        if deduped:
            return TrackerActionResponse(
                status="ok",
                message=f"Sinyal {norm_ticker} sudah tercatat (#{rec_id}, duplikat dilewati).",
                updatedCount=0,
            )
        return TrackerActionResponse(
            status="ok",
            message=f"Sinyal {norm_ticker} tersimpan (#{rec_id}).",
            updatedCount=1,
        )

    @router.post(
        "/api/tracker/evaluate",
        response_model=TrackerActionResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Tracker"],
    )
    def evaluate_tracker(svc: IDXMarketDataService = Depends(get_service)) -> TrackerActionResponse:
        if not tracker_evaluate_lock.acquire(blocking=False):
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail="Evaluasi tracker sedang berjalan. Coba lagi setelah selesai.",
            )
        try:
            updated = svc.tracker.evaluate(svc.get_latest_price)
        finally:
            tracker_evaluate_lock.release()
        return TrackerActionResponse(
            status="ok",
            message=f"Evaluasi selesai ({updated} sinyal diperbarui).",
            updatedCount=updated,
        )


    return router
