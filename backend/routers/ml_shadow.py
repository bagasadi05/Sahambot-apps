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
) -> APIRouter:
    router = APIRouter(tags=["ML Shadow Mode"])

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

    return router
