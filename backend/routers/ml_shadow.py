"""Additive Fase 2 ML Shadow Mode Router (/api/ml-shadow/*).

Zero-touch wrapper reading `ml_shadow_predictions` and `alpha/models/shadow_ranker_v2.json.gz`.
Never modifies frozen `backend/providers.py` or `v1` signal verdicts.
"""

from __future__ import annotations

import logging
from typing import Any, Callable, Dict, Optional

from fastapi import APIRouter, Depends, HTTPException, Query

logger = logging.getLogger("sahambot.ml_shadow")


def create_ml_shadow_router(
    *,
    verify_api_key: Callable[..., None],
    enforce_api_rate_limit: Callable[..., None],
    validate_ticker: Callable[[str], str],
    sanitize_error_detail: Callable[[BaseException | str], str],
    get_gemini: Optional[Callable[[], Any]] = None,
    enforce_ai_rate_limit: Optional[Callable[..., None]] = None,
) -> APIRouter:
    router = APIRouter(tags=["ML Shadow Mode"])
    ai_rate_dep = enforce_ai_rate_limit or enforce_api_rate_limit

    @router.get(
        "/api/ml-shadow/report",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
    )
    def ml_shadow_report() -> Dict[str, Any]:
        try:
            from alpha.ml_shadow import get_ml_shadow_report

            return get_ml_shadow_report()
        except Exception as exc:
            logger.exception("Failed to build ML shadow report")
            raise HTTPException(
                status_code=500,
                detail=f"Gagal memuat laporan ML shadow: {sanitize_error_detail(exc)}",
            )

    @router.get(
        "/api/ml-shadow/rankings",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
    )
    def ml_shadow_rankings(
        date: Optional[str] = Query(default="latest"),
        limit: int = Query(default=20, ge=1, le=200),
    ) -> Dict[str, Any]:
        try:
            from alpha.ml_shadow import get_ml_shadow_rankings

            return get_ml_shadow_rankings(signal_date=date, limit=limit)
        except Exception as exc:
            logger.exception("Failed to load ML shadow rankings")
            raise HTTPException(
                status_code=500,
                detail=f"Gagal memuat peringkat ML shadow: {sanitize_error_detail(exc)}",
            )

    @router.get(
        "/api/ml-shadow/ticker/{ticker}",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
    )
    def ml_shadow_ticker(ticker: str) -> Dict[str, Any]:
        norm = validate_ticker(ticker)
        try:
            from alpha.ml_shadow import get_ml_shadow_ticker

            return get_ml_shadow_ticker(norm)
        except Exception as exc:
            logger.exception("Failed to load ML shadow prediction for %s", norm)
            raise HTTPException(
                status_code=500,
                detail=f"Gagal memuat prediksi ML shadow untuk {norm}: {sanitize_error_detail(exc)}",
            )

    @router.get(
        "/api/ml-shadow/catalysts",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
    )
    def ml_shadow_catalysts(
        date: Optional[str] = Query(default="latest"),
        limit: int = Query(default=20, ge=1, le=100),
    ) -> Dict[str, Any]:
        try:
            from alpha.catalyst_auditor import list_catalyst_audits

            return list_catalyst_audits(audit_date=date, limit=limit)
        except Exception as exc:
            logger.exception("Failed to list catalyst audits")
            raise HTTPException(
                status_code=500,
                detail=f"Gagal memuat daftar audit katalis: {sanitize_error_detail(exc)}",
            )

    @router.get(
        "/api/ml-shadow/catalyst/{ticker}",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
    )
    def ml_shadow_catalyst_ticker(ticker: str) -> Dict[str, Any]:
        norm = validate_ticker(ticker)
        try:
            from alpha.catalyst_auditor import get_cached_catalyst_audit

            audit = get_cached_catalyst_audit(norm)
            return {
                "status": "OK" if audit is not None else "NOT_FOUND",
                "ticker": norm,
                "audit": audit,
            }
        except Exception as exc:
            logger.exception("Failed to load catalyst audit for %s", norm)
            raise HTTPException(
                status_code=500,
                detail=f"Gagal memuat audit katalis untuk {norm}: {sanitize_error_detail(exc)}",
            )

    @router.post(
        "/api/ml-shadow/catalyst/{ticker}/audit",
        dependencies=[Depends(verify_api_key), Depends(ai_rate_dep)],
    )
    def ml_shadow_catalyst_audit_now(
        ticker: str,
        force: bool = Query(default=False),
    ) -> Dict[str, Any]:
        norm = validate_ticker(ticker)
        try:
            from alpha.catalyst_auditor import audit_ticker_catalyst

            gemini = get_gemini() if get_gemini is not None else None
            audit = audit_ticker_catalyst(norm, gemini_client=gemini, force=force)
            return {
                "status": "OK",
                "ticker": norm,
                "audit": audit,
            }
        except Exception as exc:
            logger.exception("Failed to run on-demand catalyst audit for %s", norm)
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menjalankan audit katalis AI untuk {norm}: {sanitize_error_detail(exc)}",
            )

    return router
