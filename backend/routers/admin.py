"""Admin Alpha Engine endpoints, NDJSON live-scan streaming, locks, and validators."""

from __future__ import annotations

import inspect
import json
import queue
import re
import threading
import uuid
from typing import Any, Callable, Dict, List, Optional

from fastapi import APIRouter, BackgroundTasks, Body, Depends, HTTPException, Query, status
from fastapi.responses import FileResponse, JSONResponse, StreamingResponse
from pydantic import BaseModel, Field
from starlette.background import BackgroundTask

from providers import IDX_UNIVERSE, IDXMarketDataService, normalize_ticker, now_wib_iso
from stockbit_provider import StockbitProvider

_TICKER_RE = re.compile(r"^[A-Za-z0-9^.\-]{2,12}$")
_VALID_ADMIN_PERIODS = {"1mo", "3mo", "6mo", "1y", "2y", "3y", "5y", "10y", "max"}
_MAX_ADMIN_TICKERS = 200
ADMIN_JOB_NAMES = (
    "refresh-data",
    "backfill",
    "backfill-outcomes",
    "paper-fills",
    "live-scan",
    "stockbit-backfill",
    "warehouse-sync",
    "ml-shadow",
    "shadow-v2",
    "catalyst-audit",
    "catalyst-reaudit",
)


# ---------------------------------------------------------------------------
# Admin Alpha Engine Schemas
# ---------------------------------------------------------------------------

class AlphaRefreshRequest(BaseModel):
    tickers: List[str] = Field(default_factory=list)
    period: str = Field(default="3y")
    sleepSeconds: float = Field(default=0.6, ge=0.0, le=5.0)


class AlphaBackfillRequest(BaseModel):
    tickers: List[str] = Field(default_factory=list)
    months: int = Field(default=12, ge=1, le=36)
    stepBars: int = Field(default=1, ge=1, le=20)


# ---------------------------------------------------------------------------
# Admin Validators, Universe Helpers & Job Locks
# ---------------------------------------------------------------------------

def _validate_single_ticker(ticker: str) -> str:
    cleaned = ticker.strip()
    if not _TICKER_RE.match(cleaned):
        raise HTTPException(
            status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
            detail=f"Ticker tidak valid: {ticker}",
        )
    return normalize_ticker(cleaned)


def _validate_admin_tickers(raw_tickers: List[str], max_count: int = _MAX_ADMIN_TICKERS) -> List[str]:
    """Validate and deduplicate admin request tickers, enforcing a hard cap."""
    if len(raw_tickers) > max_count:
        raise HTTPException(
            status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
            detail=f"Maksimal {max_count} ticker per permintaan (diterima {len(raw_tickers)})",
        )
    validated: List[str] = []
    seen: set[str] = set()
    for raw in raw_tickers:
        norm = _validate_single_ticker(raw)
        if norm not in seen:
            seen.add(norm)
            validated.append(norm)
    return validated


def _default_syariah_core_tickers(limit: int = 60) -> List[str]:
    return [t for t, meta in IDX_UNIVERSE.items() if meta.get("isSyariah")][:limit]


def create_admin_job_locks() -> Dict[str, threading.Lock]:
    return {name: threading.Lock() for name in ADMIN_JOB_NAMES}


def _acquire_admin_job(admin_job_locks: Dict[str, threading.Lock], job_name: str) -> threading.Lock:
    lock = admin_job_locks[job_name]
    if not lock.acquire(blocking=False):
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail=f"Job admin '{job_name}' sedang berjalan. Coba lagi setelah selesai.",
        )
    return lock


def _run_locked_admin_job(lock: threading.Lock, fn: Callable[..., Any], *args: Any, **kwargs: Any) -> None:
    try:
        fn(*args, **kwargs)
    finally:
        lock.release()


# ---------------------------------------------------------------------------
# Router Factory
# ---------------------------------------------------------------------------

def create_admin_router(
    *,
    admin_job_locks: Dict[str, threading.Lock],
    get_service: Callable[[], IDXMarketDataService],
    get_stockbit: Callable[[], StockbitProvider],
    verify_admin_key: Callable[..., None],
    enforce_api_rate_limit: Callable[..., None],
    safe_int_env: Callable[..., int],
    sanitize_error_detail: Callable[[BaseException | str], str],
) -> APIRouter:
    router = APIRouter()

    @router.post(
        "/admin/refresh-data",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_refresh_alpha_data(
        req: AlphaRefreshRequest,
        bg: BackgroundTasks,
    ) -> dict:
        from alpha.market_data import refresh_universe

        period = (req.period or "").strip()
        if period not in _VALID_ADMIN_PERIODS:
            raise HTTPException(
                status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
                detail=f"Period tidak valid: {req.period!r}. Pilih salah satu: {sorted(_VALID_ADMIN_PERIODS)}",
            )
        tickers = _validate_admin_tickers(req.tickers) if req.tickers else _default_syariah_core_tickers(60)
        lock = _acquire_admin_job(admin_job_locks, "refresh-data")
        bg.add_task(_run_locked_admin_job, lock, refresh_universe, tickers, req.sleepSeconds, period)
        return {"status": "refresh_started", "n_tickers": len(tickers), "period": period}

    @router.post(
        "/admin/backfill",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_run_alpha_backfill(
        req: AlphaBackfillRequest,
        bg: BackgroundTasks,
        svc: IDXMarketDataService = Depends(get_service),
    ) -> dict:
        from alpha.backfiller import replay_history
        from alpha.engine_adapter import SahamBotEngine

        tickers = _validate_admin_tickers(req.tickers) if req.tickers else _default_syariah_core_tickers(60)
        lock = _acquire_admin_job(admin_job_locks, "backfill")
        try:
            engine = SahamBotEngine(svc)
            bg.add_task(_run_locked_admin_job, lock, replay_history, tickers, engine, req.months, req.stepBars)
        except Exception:
            lock.release()
            raise
        return {
            "status": "backfill_started",
            "n_tickers": len(tickers),
            "months": req.months,
            "step_bars": req.stepBars,
        }

    @router.post(
        "/admin/backfill-outcomes",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_run_alpha_outcomes(bg: BackgroundTasks) -> dict:
        from alpha.backfiller import backfill_outcomes

        lock = _acquire_admin_job(admin_job_locks, "backfill-outcomes")
        bg.add_task(_run_locked_admin_job, lock, backfill_outcomes)
        return {"status": "outcomes_started"}

    @router.post(
        "/admin/paper-fills",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_run_alpha_paper_fills() -> dict:
        from alpha.paper_fill_job import process_pending_paper_fills

        lock = _acquire_admin_job(admin_job_locks, "paper-fills")
        try:
            res = process_pending_paper_fills()
            return {"status": "ok", "result": res}
        finally:
            lock.release()

    @router.post(
        "/admin/live-scan",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_run_alpha_live_scan(
        bg: BackgroundTasks,
        req: AlphaRefreshRequest = Body(default_factory=AlphaRefreshRequest),
        sync: bool = Query(default=False),
        svc: IDXMarketDataService = Depends(get_service),
        sb: StockbitProvider = Depends(get_stockbit),
    ):
        from alpha.daily_live_scan import run_daily_live_scan

        period = (req.period or "").strip()
        if period not in _VALID_ADMIN_PERIODS:
            raise HTTPException(
                status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
                detail=f"Period tidak valid: {req.period!r}. Pilih salah satu: {sorted(_VALID_ADMIN_PERIODS)}",
            )
        scan_lim = safe_int_env("LIVE_SCAN_LIMIT", 120, minimum=1, maximum=_MAX_ADMIN_TICKERS)
        tickers = _validate_admin_tickers(req.tickers) if req.tickers else _default_syariah_core_tickers(scan_lim)
        lock = _acquire_admin_job(admin_job_locks, "live-scan")
        job_id = f"live-scan-{uuid.uuid4().hex[:12]}"
        try:
            effective_sb = sb or StockbitProvider()
        except Exception:
            lock.release()
            raise

        if sync:
            ev_q: queue.Queue[Optional[dict[str, Any]]] = queue.Queue(maxsize=256)
            heartbeat_sec = float(safe_int_env("LIVE_SCAN_HEARTBEAT_SECONDS", 15, minimum=1, maximum=45))
            supports_cb = False
            try:
                sig = inspect.signature(run_daily_live_scan)
                supports_cb = "progress_callback" in sig.parameters or any(
                    p.kind == inspect.Parameter.VAR_KEYWORD for p in sig.parameters.values()
                )
            except (TypeError, ValueError):
                supports_cb = False

            def _put_progress_nonblocking(ev: dict[str, Any]) -> None:
                try:
                    ev_q.put_nowait(ev)
                except queue.Full:
                    pass

            def _put_terminal_nonblocking(item: Optional[dict[str, Any]]) -> None:
                try:
                    ev_q.put_nowait(item)
                except queue.Full:
                    try:
                        ev_q.get_nowait()
                    except queue.Empty:
                        pass
                    try:
                        ev_q.put_nowait(item)
                    except queue.Full:
                        pass

            def _sync_worker() -> None:
                try:
                    kwargs: Dict[str, Any] = {"stockbit_provider": effective_sb}
                    if supports_cb:
                        kwargs["progress_callback"] = _put_progress_nonblocking
                    res = run_daily_live_scan(tickers, svc, **kwargs)
                    _put_terminal_nonblocking(
                        {
                            "event": "completed",
                            "status": "live_scan_completed",
                            "job_id": job_id,
                            "n_tickers": len(tickers),
                            "result": res,
                        }
                    )
                except Exception as exc:
                    _put_terminal_nonblocking(
                        {
                            "event": "error",
                            "status": "live_scan_error",
                            "job_id": job_id,
                            "detail": sanitize_error_detail(exc),
                        }
                    )
                finally:
                    _put_terminal_nonblocking(None)
                    lock.release()

            worker_thread = threading.Thread(
                target=_sync_worker, name=f"sahambot-{job_id}", daemon=True
            )
            try:
                worker_thread.start()
            except Exception:
                lock.release()
                raise

            def _ndjson_stream():
                try:
                    yield json.dumps(
                        {
                            "event": "accepted",
                            "job_id": job_id,
                            "n_tickers": len(tickers),
                            "ts": now_wib_iso(),
                        },
                        ensure_ascii=False,
                    ) + "\n"
                    while True:
                        try:
                            item = ev_q.get(timeout=heartbeat_sec)
                        except queue.Empty:
                            yield json.dumps(
                                {
                                    "event": "heartbeat",
                                    "job_id": job_id,
                                    "ts": now_wib_iso(),
                                },
                                ensure_ascii=False,
                            ) + "\n"
                            continue
                        if item is None:
                            break
                        yield json.dumps(item, ensure_ascii=False) + "\n"
                finally:
                    worker_thread.join(timeout=5.0)

            return StreamingResponse(
                _ndjson_stream(),
                media_type="application/x-ndjson",
                headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
            )

        try:
            bg.add_task(
                _run_locked_admin_job,
                lock,
                run_daily_live_scan,
                tickers,
                svc,
                stockbit_provider=effective_sb,
            )
        except Exception:
            lock.release()
            raise
        return JSONResponse(
            status_code=status.HTTP_202_ACCEPTED,
            content={
                "status": "live_scan_started",
                "job_id": job_id,
                "n_tickers": len(tickers),
                "status_url": "/admin/live-scan-status",
            },
        )

    @router.get(
        "/admin/live-scan-status",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_live_scan_status() -> dict:
        from alpha.daily_live_scan import get_live_scan_status

        return get_live_scan_status()

    @router.get(
        "/admin/ops-health",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_ops_health() -> dict:
        from alpha.ops_health import get_ops_health

        return get_ops_health()

    @router.get(
        "/admin/backup-db",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Alpha Engine"],
    )
    def admin_backup_db(
        name: str = Query(default="alpha", description="Database target: alpha | tracker | ohlcv_backup"),
    ) -> FileResponse:
        from alpha.ops_health import create_consistent_sqlite_backup_gz

        try:
            gz_path, download_name = create_consistent_sqlite_backup_gz(name)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc))
        except FileNotFoundError as exc:
            raise HTTPException(status_code=404, detail=str(exc))
        except Exception as exc:
            raise HTTPException(
                status_code=500,
                detail=f"Gagal membuat backup database '{name}': {sanitize_error_detail(exc)}",
            )

        def _cleanup_tmp(path_to_remove: Any) -> None:
            try:
                path_to_remove.unlink(missing_ok=True)
            except OSError:
                pass

        return FileResponse(
            path=str(gz_path),
            filename=download_name,
            media_type="application/gzip",
            background=BackgroundTask(_cleanup_tmp, gz_path),
        )

    return router
