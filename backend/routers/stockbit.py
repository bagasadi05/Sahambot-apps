"""Stockbit on-demand enrichment, bandarmology, orderbook, and token session routes."""

from __future__ import annotations

import logging
import os
from typing import Callable, List, Optional

from fastapi import APIRouter, Body, Depends, Header, HTTPException, Response, status
from pydantic import BaseModel, Field

from stockbit_provider import (
    CIRCUIT_CLOSED,
    StockbitProvider,
    is_server_session_mode,
    normalize_device_id,
    normalize_stockbit_symbol,
    redact_token,
)

logger = logging.getLogger("sahambot.api")


# ---------------------------------------------------------------------------
# Stockbit On-Demand Enrichment Schemas (1:1 camelCase match with SahamBotDtos.kt)
# ---------------------------------------------------------------------------

class StockbitRefreshedTokensDto(BaseModel):
    accessToken: str
    refreshToken: Optional[str] = None
    expiresAt: Optional[str] = None
    expiresInSeconds: Optional[int] = None


class StockbitStatusResponse(BaseModel):
    configured: bool = False
    valid: bool = False
    expiresAt: Optional[str] = None
    expiresInSeconds: Optional[int] = None
    circuitState: str = CIRCUIT_CLOSED
    retryAfterSeconds: Optional[int] = 0
    ephemeral: bool = True
    source: Optional[str] = "none"
    message: Optional[str] = None
    refreshedTokens: Optional[StockbitRefreshedTokensDto] = None


class StockbitTokenRequest(BaseModel):
    accessToken: str = Field(..., max_length=4096)
    refreshToken: Optional[str] = Field(default=None, max_length=4096)


class StockbitRefreshRequest(BaseModel):
    refreshToken: Optional[str] = Field(default=None, max_length=4096)


class StockbitRefreshResponse(BaseModel):
    refreshed: bool = False
    accessToken: Optional[str] = None
    refreshToken: Optional[str] = None
    expiresAt: Optional[str] = None
    expiresInSeconds: Optional[int] = None
    status: Optional[StockbitStatusResponse] = None
    message: Optional[str] = None


class StockbitBrokerRowDto(BaseModel):
    code: str
    lots: float = 0.0
    value: float = 0.0
    avgPrice: Optional[float] = None
    type: Optional[str] = None


class StockbitBandarDto(BaseModel):
    brokersBuy: List[StockbitBrokerRowDto] = Field(default_factory=list)
    brokersSell: List[StockbitBrokerRowDto] = Field(default_factory=list)
    brokerAccDist: Optional[str] = None
    top1AccDist: Optional[str] = None
    top3AccDist: Optional[str] = None
    top5AccDist: Optional[str] = None
    totalBuyer: Optional[int] = None
    totalSeller: Optional[int] = None
    average: Optional[float] = None
    netForeignValue: Optional[float] = None
    sessionDate: Optional[str] = None


class StockbitOrderbookLevelDto(BaseModel):
    price: float
    volume: int = 0
    frequency: int = 0


class StockbitOrderbookDto(BaseModel):
    bids: List[StockbitOrderbookLevelDto] = Field(default_factory=list)
    offers: List[StockbitOrderbookLevelDto] = Field(default_factory=list)
    lastPrice: Optional[float] = None
    ara: Optional[float] = None
    arb: Optional[float] = None
    foreignBuy: Optional[float] = None
    foreignSell: Optional[float] = None
    netForeign: Optional[float] = None
    marketClosed: bool = False


class StockbitKeystatsDto(BaseModel):
    peRatio: Optional[float] = None
    pbv: Optional[float] = None
    roe: Optional[float] = None
    der: Optional[float] = None
    eps: Optional[float] = None
    netMargin: Optional[float] = None
    dividendYield: Optional[float] = None


class StockbitEnrichmentResponse(BaseModel):
    ticker: str
    available: bool = False
    reason: Optional[str] = None
    status: Optional[StockbitStatusResponse] = None
    bandar: Optional[StockbitBandarDto] = None
    orderbook: Optional[StockbitOrderbookDto] = None
    keystats: Optional[StockbitKeystatsDto] = None
    overlayWarning: Optional[str] = None
    refreshedTokens: Optional[StockbitRefreshedTokensDto] = None


class StockbitBandarAliasResponse(BaseModel):
    ticker: str
    available: bool = False
    reason: Optional[str] = None
    status: Optional[StockbitStatusResponse] = None
    bandar: Optional[StockbitBandarDto] = None
    overlayWarning: Optional[str] = None
    refreshedTokens: Optional[StockbitRefreshedTokensDto] = None


class StockbitOrderbookAliasResponse(BaseModel):
    ticker: str
    available: bool = False
    reason: Optional[str] = None
    status: Optional[StockbitStatusResponse] = None
    orderbook: Optional[StockbitOrderbookDto] = None
    refreshedTokens: Optional[StockbitRefreshedTokensDto] = None


# ---------------------------------------------------------------------------
# Router Factory
# ---------------------------------------------------------------------------

def create_stockbit_router(
    *,
    get_stockbit: Callable[[], StockbitProvider],
    verify_api_key: Callable[..., None],
    enforce_stockbit_rate_limit: Callable[..., None],
    validate_ticker: Callable[[str], str],
) -> APIRouter:
    router = APIRouter()

    @router.get(
        "/api/stockbit/status",
        response_model=StockbitStatusResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def stockbit_status(
        response: Response,
        x_stockbit_token: Optional[str] = Header(default=None, alias="X-Stockbit-Token"),
        x_stockbit_refresh_token: Optional[str] = Header(default=None, alias="X-Stockbit-Refresh-Token"),
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitStatusResponse:
        result = StockbitStatusResponse(
            **sb.get_status(
                header_token=x_stockbit_token,
                refresh_token=x_stockbit_refresh_token,
                device_id=x_device_id,
            )
        )
        if result.refreshedTokens is not None:
            response.headers["Cache-Control"] = "no-store"
        return result

    @router.post(
        "/api/stockbit/refresh",
        response_model=StockbitRefreshResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def stockbit_refresh_token(
        response: Response,
        x_stockbit_refresh_token: Optional[str] = Header(default=None, alias="X-Stockbit-Refresh-Token"),
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        body: Optional[StockbitRefreshRequest] = Body(default=None),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitRefreshResponse:
        response.headers["Cache-Control"] = "no-store"
        server_mode = is_server_session_mode()
        dev_id = normalize_device_id(x_device_id)
        if server_mode and not dev_id:
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                detail="Header X-Device-Id wajib diisi saat STOCKBIT_SERVER_SESSION_MODE=true",
            )
        explicit_refresh = (
            x_stockbit_refresh_token
            or (body.refreshToken if body is not None else None)
            or ""
        ).strip()
        raw_refresh = explicit_refresh
        if not raw_refresh and server_mode and dev_id:
            sess = sb._device_sessions.get(dev_id)
            if sess and sess.get("refreshToken"):
                raw_refresh = str(sess["refreshToken"]).strip()
        if not raw_refresh:
            return StockbitRefreshResponse(
                refreshed=False,
                status=StockbitStatusResponse(**sb.get_status(device_id=dev_id, allow_refresh=False)),
                message="Refresh token tidak tersedia.",
            )
        try:
            refreshed, err = sb.refresh_access_token(raw_refresh)
        except Exception as exc:
            safe_msg = redact_token(str(exc), raw_refresh)
            logger.warning("Stockbit manual refresh error: %s", safe_msg)
            return StockbitRefreshResponse(
                refreshed=False,
                status=StockbitStatusResponse(**sb.get_status(device_id=dev_id, allow_refresh=False)),
                message="Gagal memperbarui sesi Stockbit (INTERNAL_ERROR).",
            )
        if refreshed is None:
            return StockbitRefreshResponse(
                refreshed=False,
                status=StockbitStatusResponse(**sb.get_status(device_id=dev_id, allow_refresh=False)),
                message=f"Gagal memperbarui sesi Stockbit ({err or 'REFRESH_FAILED'}).",
            )
        if server_mode:
            sb.set_device_session(
                dev_id,
                access_token=refreshed["accessToken"],
                refresh_token=refreshed.get("refreshToken") or raw_refresh,
                expires_at=refreshed.get("expiresAt"),
            )
            st = sb.get_status(
                header_token=None,
                device_id=dev_id,
                allow_refresh=False,
            )
            return StockbitRefreshResponse(
                refreshed=True,
                accessToken=None,
                refreshToken=None,
                expiresAt=refreshed.get("expiresAt"),
                expiresInSeconds=refreshed.get("expiresInSeconds"),
                status=StockbitStatusResponse(**st),
                message="Sesi Stockbit berhasil diperbarui (server-session mode).",
            )
        st = sb.get_status(header_token=refreshed["accessToken"], allow_refresh=False)
        return StockbitRefreshResponse(
            refreshed=True,
            accessToken=refreshed["accessToken"],
            refreshToken=refreshed.get("refreshToken"),
            expiresAt=refreshed.get("expiresAt"),
            expiresInSeconds=refreshed.get("expiresInSeconds"),
            status=StockbitStatusResponse(**st),
            message="Sesi Stockbit berhasil diperbarui.",
        )

    @router.post(
        "/api/stockbit/token",
        response_model=StockbitStatusResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def stockbit_set_token(
        request: StockbitTokenRequest,
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitStatusResponse:
        raw_token = (request.accessToken or "").strip()
        if not raw_token:
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                detail="accessToken tidak boleh kosong",
            )
        if is_server_session_mode():
            dev_id = normalize_device_id(x_device_id)
            if not dev_id:
                raise HTTPException(
                    status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                    detail="Header X-Device-Id wajib diisi saat STOCKBIT_SERVER_SESSION_MODE=true",
                )
            return StockbitStatusResponse(
                **sb.set_device_session(
                    dev_id,
                    access_token=raw_token,
                    refresh_token=request.refreshToken,
                )
            )
        if os.getenv("ALLOW_SHARED_STOCKBIT_TOKEN", "").strip().lower() != "true":
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail=(
                    "Penyimpanan token Stockbit global dinonaktifkan (ALLOW_SHARED_STOCKBIT_TOKEN != 'true'). "
                    "Gunakan header per-request X-Stockbit-Token."
                ),
            )
        return StockbitStatusResponse(**sb.set_runtime_token(raw_token))

    @router.delete(
        "/api/stockbit/token",
        response_model=StockbitStatusResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def stockbit_delete_token(
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitStatusResponse:
        if is_server_session_mode():
            dev_id = normalize_device_id(x_device_id)
            if not dev_id:
                raise HTTPException(
                    status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                    detail="Header X-Device-Id wajib diisi saat STOCKBIT_SERVER_SESSION_MODE=true",
                )
            return StockbitStatusResponse(**sb.clear_device_session(dev_id))
        if os.getenv("ALLOW_SHARED_STOCKBIT_TOKEN", "").strip().lower() != "true":
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail=(
                    "Penghapusan token Stockbit global dinonaktifkan (ALLOW_SHARED_STOCKBIT_TOKEN != 'true')."
                ),
            )
        return StockbitStatusResponse(**sb.clear_runtime_token())

    @router.get(
        "/api/stocks/{ticker}/stockbit",
        response_model=StockbitEnrichmentResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def get_stock_stockbit_enrichment(
        ticker: str,
        response: Response,
        x_stockbit_token: Optional[str] = Header(default=None, alias="X-Stockbit-Token"),
        x_stockbit_refresh_token: Optional[str] = Header(default=None, alias="X-Stockbit-Refresh-Token"),
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitEnrichmentResponse:
        norm = validate_ticker(ticker)
        try:
            payload = sb.get_enrichment(
                norm,
                header_token=x_stockbit_token,
                refresh_token=x_stockbit_refresh_token,
                device_id=x_device_id,
            )
            result = StockbitEnrichmentResponse(**payload)
            if result.refreshedTokens is not None:
                response.headers["Cache-Control"] = "no-store"
            return result
        except Exception as exc:
            safe_msg = redact_token(str(exc), x_stockbit_token, x_stockbit_refresh_token)
            logger.warning("Stockbit enrichment error for %s: %s", norm, safe_msg)
            return StockbitEnrichmentResponse(
                ticker=normalize_stockbit_symbol(norm),
                available=False,
                reason="INTERNAL_ERROR",
                status=StockbitStatusResponse(
                    **sb.get_status(header_token=x_stockbit_token, device_id=x_device_id, allow_refresh=False)
                ),
            )

    @router.get(
        "/api/stocks/{ticker}/bandar",
        response_model=StockbitBandarAliasResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def get_stock_bandar(
        ticker: str,
        response: Response,
        x_stockbit_token: Optional[str] = Header(default=None, alias="X-Stockbit-Token"),
        x_stockbit_refresh_token: Optional[str] = Header(default=None, alias="X-Stockbit-Refresh-Token"),
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitBandarAliasResponse:
        norm = validate_ticker(ticker)
        symbol = normalize_stockbit_symbol(norm)
        try:
            payload = sb.get_bandar_with_refresh(
                symbol,
                header_token=x_stockbit_token,
                refresh_token=x_stockbit_refresh_token,
                device_id=x_device_id,
            )
            result = StockbitBandarAliasResponse(**payload)
            if result.refreshedTokens is not None:
                response.headers["Cache-Control"] = "no-store"
            return result
        except Exception as exc:
            safe_msg = redact_token(str(exc), x_stockbit_token, x_stockbit_refresh_token)
            logger.warning("Stockbit bandar error for %s: %s", symbol, safe_msg)
            return StockbitBandarAliasResponse(
                ticker=symbol,
                available=False,
                reason="INTERNAL_ERROR",
                status=StockbitStatusResponse(
                    **sb.get_status(header_token=x_stockbit_token, device_id=x_device_id, allow_refresh=False)
                ),
            )

    @router.get(
        "/api/stocks/{ticker}/orderbook",
        response_model=StockbitOrderbookAliasResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_stockbit_rate_limit)],
        tags=["Stockbit"],
    )
    def get_stock_orderbook(
        ticker: str,
        response: Response,
        x_stockbit_token: Optional[str] = Header(default=None, alias="X-Stockbit-Token"),
        x_stockbit_refresh_token: Optional[str] = Header(default=None, alias="X-Stockbit-Refresh-Token"),
        x_device_id: Optional[str] = Header(default=None, alias="X-Device-Id"),
        sb: StockbitProvider = Depends(get_stockbit),
    ) -> StockbitOrderbookAliasResponse:
        norm = validate_ticker(ticker)
        symbol = normalize_stockbit_symbol(norm)
        try:
            payload = sb.get_orderbook_with_refresh(
                symbol,
                header_token=x_stockbit_token,
                refresh_token=x_stockbit_refresh_token,
                device_id=x_device_id,
            )
            result = StockbitOrderbookAliasResponse(**payload)
            if result.refreshedTokens is not None:
                response.headers["Cache-Control"] = "no-store"
            return result
        except Exception as exc:
            safe_msg = redact_token(str(exc), x_stockbit_token, x_stockbit_refresh_token)
            logger.warning("Stockbit orderbook error for %s: %s", symbol, safe_msg)
            return StockbitOrderbookAliasResponse(
                ticker=symbol,
                available=False,
                reason="INTERNAL_ERROR",
                status=StockbitStatusResponse(
                    **sb.get_status(header_token=x_stockbit_token, device_id=x_device_id, allow_refresh=False)
                ),
            )

    return router
