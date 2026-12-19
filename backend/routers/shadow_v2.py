"""Additive Shadow v2 Read-Only Router (/api/shadow-v2/*).

Reads `shadow_v2_predictions` (`rule_v1_2` and `hybrid_70ml_30v1_2`) for side-by-side
live tracking against frozen `v1` and `ML Shadow v2.1`. Never modifies user-facing signals
or frozen `backend/providers.py`.
"""

from __future__ import annotations

import logging
from typing import Any, Callable, Dict, Optional

from fastapi import APIRouter, Depends, HTTPException, Query

logger = logging.getLogger("sahambot.shadow_v2")


def create_shadow_v2_router(
    *,
    verify_api_key: Callable[..., None],
    enforce_api_rate_limit: Callable[..., None],
    validate_ticker: Callable[[str], str],
    sanitize_error_detail: Callable[[BaseException | str], str],
) -> APIRouter:
    router = APIRouter(tags=["Shadow v2"])

    @router.get(
        "/api/shadow-v2/report",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
    )
    def shadow_v2_report() -> Dict[str, Any]:
        try:
            from alpha.shadow_v2 import get_shadow_v2_report

            return get_shadow_v2_report()
        except Exception as exc:
            logger.exception("Failed to build Shadow v2 report")
            raise HTTPException(
                status_code=500,
                detail=f"Gagal memuat laporan Shadow v2: {sanitize_error_detail(exc)}",
            )

    @router.get(
        "/api/shadow-v2/rankings",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
    )
    def shadow_v2_rankings(
        engine: str = Query(default="hybrid_70ml_30v1_2"),
        date: Optional[str] = Query(default="latest"),
        limit: int = Query(default=20, ge=1, le=200),
    ) -> Dict[str, Any]:
        from alpha.shadow_v2 import VALID_SHADOW_V2_ENGINES, get_shadow_v2_rankings

        if engine not in VALID_SHADOW_V2_ENGINES:
            raise HTTPException(
                status_code=400,
                detail=f"Engine tidak valid '{engine}'. Pilih salah satu: {', '.join(VALID_SHADOW_V2_ENGINES)}.",
            )
        try:
            return get_shadow_v2_rankings(engine=engine, signal_date=date, limit=limit)
        except Exception as exc:
            logger.exception("Failed to load Shadow v2 rankings for %s", engine)
            raise HTTPException(
                status_code=500,
                detail=f"Gagal memuat peringkat Shadow v2: {sanitize_error_detail(exc)}",
            )

    @router.get(
        "/api/shadow-v2/ticker/{ticker}",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
    )
    def shadow_v2_ticker(ticker: str) -> Dict[str, Any]:
        norm = validate_ticker(ticker)
        try:
            from alpha.shadow_v2 import get_shadow_v2_ticker

            return get_shadow_v2_ticker(norm)
        except Exception as exc:
            logger.exception("Failed to load Shadow v2 prediction for %s", norm)
            raise HTTPException(
                status_code=500,
                detail=f"Gagal memuat prediksi Shadow v2 untuk {norm}: {sanitize_error_detail(exc)}",
            )

    @router.get(
        "/api/shadow-v2/promotion-readiness",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
    )
    def shadow_v2_promotion_readiness() -> Dict[str, Any]:
        try:
            from alpha.post_freeze_gate import get_post_freeze_promotion_readiness

            return get_post_freeze_promotion_readiness()
        except Exception as exc:
            logger.exception("Failed to build post-freeze promotion readiness report")
            raise HTTPException(
                status_code=500,
                detail=f"Gagal memuat kesiapan promosi pasca-freeze: {sanitize_error_detail(exc)}",
            )

    return router
