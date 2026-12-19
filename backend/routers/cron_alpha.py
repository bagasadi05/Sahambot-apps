"""External Cron endpoints for Alpha Engine daily jobs (Fly.io auto-stop compatible).

Allows external schedulers (e.g., cron-job.org or GitHub Actions) to wake the
Fly.io machine (``min_machines_running = 0``) and trigger idempotent daily jobs:
- ``POST /api/cron/paper-fills`` (09:10 WIB)
- ``POST /api/cron/live-scan``   (17:30 WIB)
"""

from __future__ import annotations

import logging
import threading
import uuid
from typing import Any, Callable, Dict, Optional

from fastapi import APIRouter, Depends, HTTPException, Query, status
from fastapi.responses import JSONResponse

from providers import IDX_UNIVERSE, IDXMarketDataService, now_wib_iso
from stockbit_provider import StockbitProvider

logger = logging.getLogger("sahambot.cron_alpha")

_MAX_CRON_TICKERS = 300


def _is_live_scan_already_done_today(st: Dict[str, Any], today_wib: str) -> bool:
    """Match both legacy snake_case mocks and live camelCase `get_live_scan_status()` output."""
    if str(st.get("status") or "").strip().lower() != "ok":
        return False
    for key in ("last_scan_date", "latestLiveSignalDate", "lastRunAtWib"):
        val = str(st.get(key) or "").strip()
        if val and val[:10] == today_wib:
            return True
    return False


def create_cron_alpha_router(
    *,
    admin_job_locks: Dict[str, threading.Lock],
    get_service: Callable[[], IDXMarketDataService],
    get_stockbit: Callable[[], StockbitProvider],
    verify_admin_key: Callable[..., None],
    enforce_api_rate_limit: Callable[..., None],
    safe_int_env: Callable[..., int],
    sanitize_error_detail: Callable[[BaseException | str], str],
    get_gemini: Optional[Callable[[], Any]] = None,
) -> APIRouter:
    router = APIRouter(tags=["Cron Alpha"])

    @router.post(
        "/api/cron/paper-fills",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
    )
    def cron_paper_fills() -> Dict[str, Any]:
        """Idempotent external cron trigger for 09:10 WIB paper-fill processing."""
        lock = admin_job_locks["paper-fills"]
        if not lock.acquire(blocking=False):
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail="Job 'paper-fills' sedang berjalan. Tunggu sampai selesai.",
            )
        try:
            from alpha.paper_fill_job import process_pending_paper_fills

            res = process_pending_paper_fills()
            return {
                "status": "ok",
                "job": "paper-fills",
                "serverTimeWib": now_wib_iso(),
                "result": res,
            }
        except Exception as exc:
            logger.exception("Cron paper-fills failed")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menjalankan cron paper-fills: {sanitize_error_detail(exc)}",
            )
        finally:
            lock.release()

    @router.post(
        "/api/cron/live-scan",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
    )
    def cron_live_scan(
        force: bool = Query(default=False),
        limit: int = Query(default=0, ge=0, le=_MAX_CRON_TICKERS),
        async_mode: bool = Query(default=False, description="Jalankan di background dan kembalikan 202 Accepted"),
        svc: IDXMarketDataService = Depends(get_service),
        sb: StockbitProvider = Depends(get_stockbit),
    ):
        """Idempotent external cron trigger for 17:30 WIB daily live scan."""
        lock = admin_job_locks["live-scan"]
        if not lock.acquire(blocking=False):
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail="Job 'live-scan' sedang berjalan. Tunggu sampai selesai.",
            )
        released_by_bg = False
        try:
            from alpha.daily_live_scan import get_live_scan_status, run_daily_live_scan

            if not force:
                st = get_live_scan_status()
                today_wib = now_wib_iso()[:10]
                if _is_live_scan_already_done_today(st, today_wib):
                    return {
                        "status": "skipped",
                        "job": "live-scan",
                        "reason": f"Live scan sudah selesai hari ini ({today_wib}).",
                        "serverTimeWib": now_wib_iso(),
                        "lastStatus": st,
                    }

            scan_lim = (
                limit
                if limit > 0
                else safe_int_env("LIVE_SCAN_LIMIT", 120, minimum=1, maximum=_MAX_CRON_TICKERS)
            )
            tickers_live = [t for t, meta in IDX_UNIVERSE.items() if meta.get("isSyariah")][:scan_lim]

            if async_mode:
                job_id = f"cron-live-scan-{uuid.uuid4().hex[:12]}"

                def _bg_live_scan() -> None:
                    try:
                        run_daily_live_scan(
                            tickers_live,
                            svc,
                            engine_version="v1",
                            refresh_first=True,
                            stockbit_provider=sb,
                        )
                    except Exception:
                        logger.exception("Async cron live-scan (%s) failed", job_id)
                    finally:
                        lock.release()

                worker = threading.Thread(target=_bg_live_scan, name=f"sahambot-{job_id}", daemon=True)
                worker.start()
                released_by_bg = True
                return JSONResponse(
                    status_code=status.HTTP_202_ACCEPTED,
                    content={
                        "status": "accepted",
                        "job": "live-scan",
                        "jobId": job_id,
                        "scannedTickers": len(tickers_live),
                        "statusUrl": "/admin/live-scan-status",
                        "serverTimeWib": now_wib_iso(),
                    },
                )

            res = run_daily_live_scan(
                tickers_live,
                svc,
                engine_version="v1",
                refresh_first=True,
                stockbit_provider=sb,
            )
            return {
                "status": "ok",
                "job": "live-scan",
                "scannedTickers": len(tickers_live),
                "serverTimeWib": now_wib_iso(),
                "result": res,
            }
        except Exception as exc:
            logger.exception("Cron live-scan failed")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menjalankan cron live-scan: {sanitize_error_detail(exc)}",
            )
        finally:
            if not released_by_bg:
                lock.release()

    @router.post(
        "/api/cron/stockbit-backfill",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
    )
    def cron_stockbit_backfill(
        signal_date: Optional[str] = Query(default=None),
        budget_sec: float = Query(default=200.0, ge=5.0, le=360.0),
        max_tickers: int = Query(default=120, ge=1, le=250),
        async_mode: bool = Query(default=False),
        sb: StockbitProvider = Depends(get_stockbit),
    ):
        """Second-pass idempotent Stockbit snapshot capture for LIVE tickers missing broker_snapshot."""
        lock = admin_job_locks.setdefault("stockbit-backfill", threading.Lock())
        if not lock.acquire(blocking=False):
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail="Job 'stockbit-backfill' sedang berjalan. Tunggu sampai selesai.",
            )
        released_by_bg = False
        try:
            from alpha.daily_live_scan import backfill_missing_stockbit_snapshots

            if async_mode:
                job_id = f"cron-sb-backfill-{uuid.uuid4().hex[:12]}"

                def _bg_backfill() -> None:
                    try:
                        backfill_missing_stockbit_snapshots(
                            sb,
                            signal_date=signal_date,
                            budget_sec=budget_sec,
                            max_tickers=max_tickers,
                        )
                    except Exception:
                        logger.exception("Async stockbit-backfill (%s) failed", job_id)
                    finally:
                        lock.release()

                worker = threading.Thread(target=_bg_backfill, name=f"sahambot-{job_id}", daemon=True)
                worker.start()
                released_by_bg = True
                return JSONResponse(
                    status_code=status.HTTP_202_ACCEPTED,
                    content={
                        "status": "accepted",
                        "job": "stockbit-backfill",
                        "jobId": job_id,
                        "statusUrl": "/admin/live-scan-status",
                        "serverTimeWib": now_wib_iso(),
                    },
                )

            res = backfill_missing_stockbit_snapshots(
                sb,
                signal_date=signal_date,
                budget_sec=budget_sec,
                max_tickers=max_tickers,
            )
            return {
                "status": "ok",
                "job": "stockbit-backfill",
                "serverTimeWib": now_wib_iso(),
                "result": res,
            }
        except Exception as exc:
            logger.exception("Cron stockbit-backfill failed")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menjalankan stockbit-backfill: {sanitize_error_detail(exc)}",
            )
        finally:
            if not released_by_bg:
                lock.release()

    @router.post(
        "/api/cron/warehouse-sync",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
    )
    def cron_warehouse_sync(
        limit: int = Query(default=120, ge=1, le=_MAX_CRON_TICKERS),
        ipot_max: int = Query(default=30, ge=0, le=120),
        include_ipot: bool = Query(default=True),
        include_macro: bool = Query(default=True),
        include_news: bool = Query(default=True),
        include_catalysts: bool = Query(default=False),
        svc: IDXMarketDataService = Depends(get_service),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> Dict[str, Any]:
        """On-demand/scheduled Fase 0 warehouse sync (ARA/ARB 7%, IPOT flow, macro, news RSS)."""
        lock = admin_job_locks.setdefault("warehouse-sync", threading.Lock())
        if not lock.acquire(blocking=False):
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail="Job 'warehouse-sync' sedang berjalan. Tunggu sampai selesai.",
            )
        try:
            from alpha.warehouse import capture_daily_warehouse

            tickers_live = [t for t, meta in IDX_UNIVERSE.items() if meta.get("isSyariah")][:limit]
            res = capture_daily_warehouse(
                tickers_live,
                market_service=svc,
                stockbit_provider=sb,
                capture_catalysts=include_catalysts,
                capture_ipot=include_ipot,
                capture_macro=include_macro,
                capture_news=include_news,
                ipot_max_tickers=ipot_max,
            )
            return {
                "status": "ok",
                "job": "warehouse-sync",
                "tickersChecked": len(tickers_live),
                "serverTimeWib": now_wib_iso(),
                "result": res,
            }
        except Exception as exc:
            logger.exception("Cron warehouse-sync failed")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menjalankan warehouse-sync: {sanitize_error_detail(exc)}",
            )
        finally:
            lock.release()

    @router.post(
        "/api/cron/ml-shadow-run",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
    )
    def cron_ml_shadow_run(
        limit: int = Query(default=120, ge=1, le=_MAX_CRON_TICKERS),
    ) -> Dict[str, Any]:
        """Run Fase 2 zero-dependency LightGBM Shadow Mode scoring on cached alpha.db bars."""
        lock = admin_job_locks.setdefault("ml-shadow", threading.Lock())
        if not lock.acquire(blocking=False):
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail="Job 'ml-shadow' sedang berjalan. Tunggu sampai selesai.",
            )
        try:
            from alpha.ml_shadow import run_ml_shadow_scoring

            tickers_live = [t for t, meta in IDX_UNIVERSE.items() if meta.get("isSyariah")][:limit]
            res = run_ml_shadow_scoring(tickers_live)
            return {
                "status": "ok",
                "job": "ml-shadow-run",
                "tickersChecked": len(tickers_live),
                "serverTimeWib": now_wib_iso(),
                "result": res,
            }
        except Exception as exc:
            logger.exception("Cron ml-shadow-run failed")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menjalankan ml-shadow-run: {sanitize_error_detail(exc)}",
            )
        finally:
            lock.release()

    @router.post(
        "/api/cron/shadow-v2-run",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
    )
    def cron_shadow_v2_run(
        limit: int = Query(default=120, ge=1, le=_MAX_CRON_TICKERS),
    ) -> Dict[str, Any]:
        """Run additive Shadow v2 (Rule v1.2 + Hybrid 70/30) scoring on cached alpha.db bars."""
        lock = admin_job_locks.setdefault("shadow-v2", threading.Lock())
        if not lock.acquire(blocking=False):
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail="Job 'shadow-v2' sedang berjalan. Tunggu sampai selesai.",
            )
        try:
            from alpha.shadow_v2 import run_shadow_v2_scoring

            tickers_live = [t for t, meta in IDX_UNIVERSE.items() if meta.get("isSyariah")][:limit]
            res = run_shadow_v2_scoring(tickers_live)
            return {
                "status": "ok",
                "job": "shadow-v2-run",
                "tickersChecked": len(tickers_live),
                "serverTimeWib": now_wib_iso(),
                "result": res,
            }
        except Exception as exc:
            logger.exception("Cron shadow-v2-run failed")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menjalankan shadow-v2-run: {sanitize_error_detail(exc)}",
            )
        finally:
            lock.release()

    @router.post(
        "/api/cron/catalyst-audit",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
    )
    def cron_catalyst_audit(
        limit: int = Query(default=10, ge=1, le=30),
        force: bool = Query(default=False),
    ) -> Dict[str, Any]:
        """Run Fase 4 Gemini Bull-vs-Bear Catalyst Auditor for Top-N ML Shadow candidates."""
        lock = admin_job_locks.setdefault("catalyst-audit", threading.Lock())
        if not lock.acquire(blocking=False):
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail="Job 'catalyst-audit' sedang berjalan. Tunggu sampai selesai.",
            )
        try:
            from alpha.catalyst_auditor import run_top_catalyst_audits

            gemini = get_gemini() if get_gemini is not None else None
            res = run_top_catalyst_audits(
                gemini_client=gemini,
                limit=limit,
                force=force,
            )
            return {
                "status": "ok",
                "job": "catalyst-audit",
                "serverTimeWib": now_wib_iso(),
                "result": res,
            }
        except Exception as exc:
            logger.exception("Cron catalyst-audit failed")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menjalankan catalyst-audit: {sanitize_error_detail(exc)}",
            )
        finally:
            lock.release()

    @router.post(
        "/api/cron/catalyst-reaudit",
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
    )
    def cron_catalyst_reaudit(
        lookback_days: int = Query(default=3, ge=1, le=14),
        limit: int = Query(default=15, ge=1, le=30),
    ) -> Dict[str, Any]:
        """Upgrade recent heuristic fallback catalyst audits (`audit_source != 'gemini'`) via Gemini."""
        lock = admin_job_locks.setdefault("catalyst-reaudit", threading.Lock())
        if not lock.acquire(blocking=False):
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail="Job 'catalyst-reaudit' sedang berjalan. Tunggu sampai selesai.",
            )
        try:
            from alpha.catalyst_auditor import reaudit_fallback_catalyst_audits

            gemini = get_gemini() if get_gemini is not None else None
            res = reaudit_fallback_catalyst_audits(
                gemini_client=gemini,
                lookback_days=lookback_days,
                limit=limit,
            )
            return {
                "status": "ok",
                "job": "catalyst-reaudit",
                "serverTimeWib": now_wib_iso(),
                "result": res,
            }
        except Exception as exc:
            logger.exception("Cron catalyst-reaudit failed")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menjalankan catalyst-reaudit: {sanitize_error_detail(exc)}",
            )
        finally:
            lock.release()

    return router
