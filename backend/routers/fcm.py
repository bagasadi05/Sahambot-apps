"""FCM device registration and scheduled cron push notification routes."""

from __future__ import annotations

import logging
from typing import Callable, Optional

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field

from fcm import FcmPushClient
from providers import IDXMarketDataService, now_wib_iso

logger = logging.getLogger("sahambot.api")


# ---------------------------------------------------------------------------
# FCM Device Registration & Cron Push Schemas
# ---------------------------------------------------------------------------

class DeviceRegisterRequest(BaseModel):
    token: str = Field(..., min_length=1, max_length=512)
    platform: str = Field(default="android", max_length=32)
    appVersion: Optional[str] = Field(default=None, max_length=64)


class DeviceRegisterResponse(BaseModel):
    status: str = "ok"
    registeredDevices: int = 0
    fcmConfigured: bool = False


class CronPushResponse(BaseModel):
    status: str = "ok"
    briefType: str
    title: str
    body: str
    fcmConfigured: bool = False
    sent: int = 0
    failed: int = 0
    removedInvalid: int = 0
    registeredDevices: int = 0
    message: str = ""
    asOf: str


# ---------------------------------------------------------------------------
# Helpers for Cron Push Brief Composition
# ---------------------------------------------------------------------------

def _fmt_price(val: Optional[float]) -> str:
    if val is None:
        return "-"
    return f"{val:,.0f}".replace(",", ".")


def _compose_morning_brief(svc: IDXMarketDataService) -> tuple[str, str, str]:
    regime = svc.get_regime()
    regime_status = str(regime.get("status") or "NEUTRAL")
    regime_label = str(regime.get("label") or regime_status)
    ihsg_close = _fmt_price(regime.get("close"))

    screener = svc.get_screener(syariah_only=True, signal="ALL", query="")
    items = list(screener.get("items") or [])
    items.sort(key=lambda x: (x.get("powerScore") or 0), reverse=True)
    top_items = items[:3]

    if top_items:
        picks = ", ".join(
            f"{it['ticker']} ({it.get('powerScore') or 0})"
            for it in top_items
            if it.get("ticker")
        )
        body = f"IHSG {ihsg_close} ({regime_label}). Pantauan pagi: {picks}."
    else:
        body = f"IHSG {ihsg_close} ({regime_label}). Belum ada kandidat unggulan pagi ini."

    title = f"Morning Brief SahamBot — IHSG {regime_status}"
    return title, body, regime_status


def _compose_closing_brief(svc: IDXMarketDataService) -> tuple[str, str, str]:
    regime = svc.get_regime()
    regime_status = str(regime.get("status") or "NEUTRAL")
    regime_label = str(regime.get("label") or regime_status)
    ihsg_close = _fmt_price(regime.get("close"))

    screener = svc.get_screener(syariah_only=False, signal="ALL", query="")
    items = list(screener.get("items") or [])
    movers = sorted(
        [it for it in items if it.get("changePercent") is not None],
        key=lambda x: abs(float(x.get("changePercent") or 0.0)),
        reverse=True,
    )[:3]

    if movers:
        mover_str = ", ".join(
            f"{it['ticker']} {float(it['changePercent']):+.1f}%"
            for it in movers
            if it.get("ticker")
        )
        body = f"Penutupan IHSG {ihsg_close} ({regime_label}). Top movers: {mover_str}."
    else:
        body = f"Penutupan IHSG {ihsg_close} ({regime_label}). Ringkasan bursa sore siap dicek."

    title = f"Closing Brief SahamBot — IHSG {regime_status}"
    return title, body, regime_status


# ---------------------------------------------------------------------------
# Router Factory
# ---------------------------------------------------------------------------

def create_fcm_router(
    *,
    get_service: Callable[[], IDXMarketDataService],
    get_fcm: Callable[[], FcmPushClient],
    verify_api_key: Callable[..., None],
    verify_admin_key: Callable[..., None],
    enforce_api_rate_limit: Callable[..., None],
    sanitize_error_detail: Callable[[BaseException | str], str],
) -> APIRouter:
    router = APIRouter()

    @router.post(
        "/api/devices/register",
        response_model=DeviceRegisterResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Push FCM"],
    )
    def register_device(
        request: DeviceRegisterRequest,
        fcm: FcmPushClient = Depends(get_fcm),
    ) -> DeviceRegisterResponse:
        token = (request.token or "").strip()
        if not token:
            raise HTTPException(
                status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
                detail="Token FCM tidak boleh kosong",
            )
        fcm.token_store.register(
            token=token,
            platform=request.platform,
            app_version=request.appVersion,
        )
        return DeviceRegisterResponse(
            status="ok",
            registeredDevices=fcm.token_store.count(),
            fcmConfigured=fcm.is_configured(),
        )

    @router.get(
        "/api/devices/tokens",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Push FCM"],
    )
    def list_registered_devices(
        fcm: FcmPushClient = Depends(get_fcm),
    ) -> dict:
        return {
            "status": "ok",
            "registeredDevices": fcm.token_store.count(),
            "fcmConfigured": fcm.is_configured(),
        }

    @router.post(
        "/api/cron/morning-brief",
        response_model=CronPushResponse,
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Cron Push"],
    )
    def cron_morning_brief(
        svc: IDXMarketDataService = Depends(get_service),
        fcm: FcmPushClient = Depends(get_fcm),
    ) -> CronPushResponse:
        try:
            title, body, regime_status = _compose_morning_brief(svc)
        except Exception as exc:
            logger.exception("Failed composing morning brief")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menyusun morning brief: {sanitize_error_detail(exc)}",
            )

        as_of = now_wib_iso()
        res = fcm.send_to_all(
            title=title,
            body=body,
            data={"type": "morning_brief", "regime": regime_status, "asOf": as_of},
        )
        return CronPushResponse(
            status="ok",
            briefType="morning_brief",
            title=title,
            body=body,
            fcmConfigured=bool(res.get("fcmConfigured", False)),
            sent=int(res.get("sent", 0)),
            failed=int(res.get("failed", 0)),
            removedInvalid=int(res.get("removedInvalid", 0)),
            registeredDevices=int(res.get("registeredDevices", 0)),
            message=str(res.get("message", "")),
            asOf=as_of,
        )

    @router.post(
        "/api/cron/closing-brief",
        response_model=CronPushResponse,
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Cron Push"],
    )
    def cron_closing_brief(
        svc: IDXMarketDataService = Depends(get_service),
        fcm: FcmPushClient = Depends(get_fcm),
    ) -> CronPushResponse:
        try:
            title, body, regime_status = _compose_closing_brief(svc)
        except Exception as exc:
            logger.exception("Failed composing closing brief")
            raise HTTPException(
                status_code=502,
                detail=f"Gagal menyusun closing brief: {sanitize_error_detail(exc)}",
            )

        as_of = now_wib_iso()
        res = fcm.send_to_all(
            title=title,
            body=body,
            data={"type": "closing_brief", "regime": regime_status, "asOf": as_of},
        )
        return CronPushResponse(
            status="ok",
            briefType="closing_brief",
            title=title,
            body=body,
            fcmConfigured=bool(res.get("fcmConfigured", False)),
            sent=int(res.get("sent", 0)),
            failed=int(res.get("failed", 0)),
            removedInvalid=int(res.get("removedInvalid", 0)),
            registeredDevices=int(res.get("registeredDevices", 0)),
            message=str(res.get("message", "")),
            asOf=as_of,
        )

    @router.post(
        "/api/cron/test-push",
        response_model=CronPushResponse,
        dependencies=[Depends(verify_admin_key), Depends(enforce_api_rate_limit)],
        tags=["Cron Push"],
    )
    def cron_test_push(
        fcm: FcmPushClient = Depends(get_fcm),
    ) -> CronPushResponse:
        as_of = now_wib_iso()
        title = "SahamBot Push Aktif"
        body = "Notifikasi push Firebase dari server SahamBot berjalan normal."
        res = fcm.send_to_all(
            title=title,
            body=body,
            data={"type": "test_push", "asOf": as_of},
        )
        return CronPushResponse(
            status="ok",
            briefType="test_push",
            title=title,
            body=body,
            fcmConfigured=bool(res.get("fcmConfigured", False)),
            sent=int(res.get("sent", 0)),
            failed=int(res.get("failed", 0)),
            removedInvalid=int(res.get("removedInvalid", 0)),
            registeredDevices=int(res.get("registeredDevices", 0)),
            message=str(res.get("message", "")),
            asOf=as_of,
        )

    return router
