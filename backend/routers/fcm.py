"""FCM device registration and scheduled cron push notification routes."""

from __future__ import annotations

import logging
from typing import Callable, Optional

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field

from fcm import FcmPushClient
from providers import IDXMarketDataService, now_wib_iso
from webpush import WebPushClient

logger = logging.getLogger("sahambot.api")


# ---------------------------------------------------------------------------
# FCM & Web Push Registration & Cron Push Schemas
# ---------------------------------------------------------------------------

class DeviceRegisterRequest(BaseModel):
    token: str = Field(..., min_length=1, max_length=512)
    platform: str = Field(default="android", max_length=32)
    appVersion: Optional[str] = Field(default=None, max_length=64)


class DeviceRegisterResponse(BaseModel):
    status: str = "ok"
    registeredDevices: int = 0
    fcmConfigured: bool = False


class WebPushKeys(BaseModel):
    p256dh: str = Field(..., min_length=16, max_length=512)
    auth: str = Field(..., min_length=12, max_length=256)


class WebPushSubscribeRequest(BaseModel):
    endpoint: str = Field(..., min_length=10, max_length=2048)
    keys: WebPushKeys
    userAgent: Optional[str] = Field(default="", max_length=256)


class WebPushUnsubscribeRequest(BaseModel):
    endpoint: str = Field(..., min_length=10, max_length=2048)


class CronPushResponse(BaseModel):
    status: str = "ok"
    briefType: str
    title: str
    body: str
    fcmConfigured: bool = False
    webPushConfigured: bool = False
    sent: int = 0
    webPushSent: int = 0
    failed: int = 0
    removedInvalid: int = 0
    registeredDevices: int = 0
    webPushSubscribers: int = 0
    message: str = ""
    asOf: str


# ---------------------------------------------------------------------------
# Helpers for Cron Push Brief Composition
# ---------------------------------------------------------------------------

def _fmt_price(val: Optional[float]) -> str:
    if val is None:
        return "-"
    return f"{val:,.0f}".replace(",", ".")


_TOKEN_EXPIRY_ALERT_DAY: Optional[str] = None
_OPS_HEALTH_ALERT_DAY: Optional[str] = None


def _compose_ml_shadow_brief_suffix(limit: int = 3) -> str:
    """Return concise 1-line Top-3 ML Shadow v2.1 + Catalyst verdict highlight if available."""
    try:
        from alpha.ml_shadow import get_ml_shadow_rankings

        res = get_ml_shadow_rankings(signal_date="latest", limit=limit)
        ranks = res.get("rankings") or []
        if not ranks:
            return ""
        parts: list[str] = []
        for item in ranks[:limit]:
            tk = str(item.get("ticker") or "").strip()
            if not tk:
                continue
            rank_pct = float(item.get("csRankPct") or 0.0)
            verdict = str(item.get("catalystVerdict") or "").strip().upper()
            if verdict:
                parts.append(f"{tk}({rank_pct:.0f}%·{verdict})")
            else:
                parts.append(f"{tk}({rank_pct:.0f}%)")
        return f" ML Top: {', '.join(parts)}." if parts else ""
    except Exception:
        return ""


def _maybe_send_stockbit_renewal_push(
    fcm: FcmPushClient,
    as_of: str,
    webpush: Optional[WebPushClient] = None,
) -> None:
    """Send at most 1 push alert per WIB day when server Stockbit session is revoked or expires within <36h."""
    global _TOKEN_EXPIRY_ALERT_DAY
    try:
        has_fcm = fcm.is_configured()
        has_wp = bool(webpush and webpush.is_configured() and webpush.store.count() > 0)
        if not has_fcm and not has_wp:
            return
        from alpha.stockbit_cron_session import get_cron_stockbit_session_status

        st = get_cron_stockbit_session_status()
        if not st.get("configured") or not st.get("needsRenewalSoon"):
            return
        today_wib = as_of[:10]
        if _TOKEN_EXPIRY_ALERT_DAY == today_wib:
            return
        rem_h = st.get("refreshRemainingHours")
        if st.get("revoked"):
            reason = st.get("lastError") or "TOKEN_EXPIRED"
            msg = (
                f"Sesi Stockbit server ditolak/terotasi ({reason}). "
                "Login ulang Stockbit di tab Incognito khusus server lalu update secrets di Fly.io."
            )
        elif not st.get("refreshValid"):
            msg = "Token Stockbit server sudah expired. Segera perbarui STOCKBIT_ACCESS_TOKEN & STOCKBIT_REFRESH_TOKEN di Fly.io."
        else:
            msg = f"Refresh token Stockbit server tersisa ~{rem_h:.0f} jam. Segera perbarui secrets di Fly.io agar bandarmologi tetap terekam."
        if has_fcm:
            fcm.send_to_all(
                title="Peringatan Token Stockbit SahamBot",
                body=msg,
                data={"type": "stockbit_token_alert", "target_tab": "RESEARCH", "asOf": as_of},
            )
        if has_wp and webpush is not None:
            webpush.send_to_all(
                title="Peringatan Token Stockbit SahamBot",
                body=msg,
                data={"type": "stockbit_token_alert", "target_tab": "lab", "asOf": as_of},
                tag="stockbit-token-alert",
                urgency="high",
            )
        _TOKEN_EXPIRY_ALERT_DAY = today_wib
    except Exception as exc:
        logger.debug("Stockbit token expiry push skipped: %s", exc)


def _maybe_send_ops_health_push(
    fcm: FcmPushClient,
    as_of: str,
    webpush: Optional[WebPushClient] = None,
) -> None:
    """Send at most 1 ops alert per WIB day for high SQLite disk usage (>=80%) or imminent ARB rule expiry (<=7d)."""
    global _OPS_HEALTH_ALERT_DAY
    try:
        has_fcm = fcm.is_configured()
        has_wp = bool(webpush and webpush.is_configured() and webpush.store.count() > 0)
        if not has_fcm and not has_wp:
            return
        from alpha.ops_health import get_volume_disk_health
        from alpha.bei_rules import describe_active_arb_rule

        today_wib = as_of[:10]
        if _OPS_HEALTH_ALERT_DAY == today_wib:
            return

        notes: list[str] = []
        disk = get_volume_disk_health()
        if disk.get("diskWarning"):
            notes.append(f"Disk volume SQLite {disk['usedPct']:.0f}% penuh (sisa {disk['freeMb']:.0f} MB)")

        arb = describe_active_arb_rule(today_wib)
        days_rem = arb.get("days_remaining")
        if isinstance(days_rem, int) and 0 <= days_rem <= 7:
            notes.append(f"Jadwal ARB 7% BEI berakhir dalam {days_rem} hari")

        if not notes:
            return
        body = "; ".join(notes) + "."
        if has_fcm:
            fcm.send_to_all(
                title="Peringatan Operasional SahamBot",
                body=body,
                data={"type": "ops_health_alert", "target_tab": "RESEARCH", "asOf": as_of},
            )
        if has_wp and webpush is not None:
            webpush.send_to_all(
                title="Peringatan Operasional SahamBot",
                body=body,
                data={"type": "ops_health_alert", "target_tab": "lab", "asOf": as_of},
                tag="ops-health-alert",
                urgency="high",
            )
        _OPS_HEALTH_ALERT_DAY = today_wib
    except Exception as exc:
        logger.debug("Ops health push skipped: %s", exc)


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

    body += _compose_ml_shadow_brief_suffix(limit=3)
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

    body += _compose_ml_shadow_brief_suffix(limit=3)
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
    get_webpush: Optional[Callable[[], WebPushClient]] = None,
) -> APIRouter:
    router = APIRouter()

    def _resolve_webpush() -> Optional[WebPushClient]:
        return get_webpush() if get_webpush is not None else None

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
        wp = _resolve_webpush()
        return {
            "status": "ok",
            "registeredDevices": fcm.token_store.count(),
            "fcmConfigured": fcm.is_configured(),
            "webPushConfigured": bool(wp and wp.is_configured()),
            "webPushSubscribers": wp.store.count() if wp else 0,
        }

    # --- Standards-based Web Push (VAPID) for SahamBot Lite PWA ---

    @router.get(
        "/api/push/vapid-public-key",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Web Push PWA"],
    )
    def get_vapid_public_key() -> dict:
        wp = _resolve_webpush()
        if wp is None or not wp.is_configured():
            return {
                "configured": False,
                "publicKey": "",
                "subscribedBrowsers": 0,
            }
        return {
            "configured": True,
            "publicKey": wp.public_key,
            "subscribedBrowsers": wp.store.count(),
        }

    @router.post(
        "/api/push/subscribe",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Web Push PWA"],
    )
    def subscribe_web_push(request: WebPushSubscribeRequest) -> dict:
        wp = _resolve_webpush()
        if wp is None or not wp.is_configured():
            raise HTTPException(status_code=503, detail="Web Push VAPID belum aktif di server")
        try:
            total = wp.store.register(
                endpoint=request.endpoint,
                p256dh=request.keys.p256dh,
                auth=request.keys.auth,
                user_agent=request.userAgent or "",
            )
        except ValueError as exc:
            raise HTTPException(status_code=422, detail=str(exc))
        return {
            "status": "ok",
            "configured": True,
            "subscribedBrowsers": total,
        }

    @router.post(
        "/api/push/unsubscribe",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Web Push PWA"],
    )
    def unsubscribe_web_push(request: WebPushUnsubscribeRequest) -> dict:
        wp = _resolve_webpush()
        removed = wp.store.unregister(request.endpoint) if wp else False
        return {
            "status": "ok",
            "removed": removed,
            "subscribedBrowsers": wp.store.count() if wp else 0,
        }

    @router.post(
        "/api/push/test",
        dependencies=[Depends(verify_api_key), Depends(enforce_api_rate_limit)],
        tags=["Web Push PWA"],
    )
    def test_web_push() -> dict:
        wp = _resolve_webpush()
        if wp is None or not wp.is_configured():
            return {
                "status": "ok",
                "webPushConfigured": False,
                "sent": 0,
                "failed": 0,
                "subscribedBrowsers": 0,
                "message": "Web Push VAPID belum aktif di server",
            }
        as_of = now_wib_iso()
        res = wp.send_to_all(
            title="SahamBot Lite Push Aktif",
            body="Notifikasi background PWA dari server Fly.io berjalan normal.",
            data={"type": "test_push", "asOf": as_of},
            tag="sahambot-test-push",
            url="/lite/",
        )
        return {"status": "ok", **res, "asOf": as_of}

    # --- Scheduled Cron Brief Endpoints (Dual-Channel: FCM + Web Push) ---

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
        wp = _resolve_webpush()
        res = fcm.send_to_all(
            title=title,
            body=body,
            data={"type": "morning_brief", "regime": regime_status, "asOf": as_of},
        )
        wp_res = (
            wp.send_to_all(
                title=title,
                body=body,
                data={"type": "morning_brief", "regime": regime_status, "asOf": as_of},
                tag="morning-brief",
            )
            if wp is not None
            else {}
        )
        _maybe_send_stockbit_renewal_push(fcm, as_of, webpush=wp)
        _maybe_send_ops_health_push(fcm, as_of, webpush=wp)
        return CronPushResponse(
            status="ok",
            briefType="morning_brief",
            title=title,
            body=body,
            fcmConfigured=bool(res.get("fcmConfigured", False)),
            webPushConfigured=bool(wp_res.get("webPushConfigured", False)),
            sent=int(res.get("sent", 0)),
            webPushSent=int(wp_res.get("sent", 0)),
            failed=int(res.get("failed", 0)) + int(wp_res.get("failed", 0)),
            removedInvalid=int(res.get("removedInvalid", 0)) + int(wp_res.get("removedInvalid", 0)),
            registeredDevices=int(res.get("registeredDevices", 0)),
            webPushSubscribers=int(wp_res.get("subscribedBrowsers", 0)),
            message=str(wp_res.get("message") if int(wp_res.get("sent", 0)) > 0 else res.get("message", "")),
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
        wp = _resolve_webpush()
        res = fcm.send_to_all(
            title=title,
            body=body,
            data={"type": "closing_brief", "regime": regime_status, "asOf": as_of},
        )
        wp_res = (
            wp.send_to_all(
                title=title,
                body=body,
                data={"type": "closing_brief", "regime": regime_status, "asOf": as_of},
                tag="closing-brief",
            )
            if wp is not None
            else {}
        )
        _maybe_send_stockbit_renewal_push(fcm, as_of, webpush=wp)
        _maybe_send_ops_health_push(fcm, as_of, webpush=wp)
        return CronPushResponse(
            status="ok",
            briefType="closing_brief",
            title=title,
            body=body,
            fcmConfigured=bool(res.get("fcmConfigured", False)),
            webPushConfigured=bool(wp_res.get("webPushConfigured", False)),
            sent=int(res.get("sent", 0)),
            webPushSent=int(wp_res.get("sent", 0)),
            failed=int(res.get("failed", 0)) + int(wp_res.get("failed", 0)),
            removedInvalid=int(res.get("removedInvalid", 0)) + int(wp_res.get("removedInvalid", 0)),
            registeredDevices=int(res.get("registeredDevices", 0)),
            webPushSubscribers=int(wp_res.get("subscribedBrowsers", 0)),
            message=str(wp_res.get("message") if int(wp_res.get("sent", 0)) > 0 else res.get("message", "")),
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
        wp = _resolve_webpush()
        title = "SahamBot Push Aktif"
        body = "Notifikasi push dari server SahamBot berjalan normal."
        res = fcm.send_to_all(
            title=title,
            body=body,
            data={"type": "test_push", "asOf": as_of},
        )
        wp_res = (
            wp.send_to_all(
                title=title,
                body=body,
                data={"type": "test_push", "asOf": as_of},
                tag="test-push",
            )
            if wp is not None
            else {}
        )
        return CronPushResponse(
            status="ok",
            briefType="test_push",
            title=title,
            body=body,
            fcmConfigured=bool(res.get("fcmConfigured", False)),
            webPushConfigured=bool(wp_res.get("webPushConfigured", False)),
            sent=int(res.get("sent", 0)),
            webPushSent=int(wp_res.get("sent", 0)),
            failed=int(res.get("failed", 0)) + int(wp_res.get("failed", 0)),
            removedInvalid=int(res.get("removedInvalid", 0)) + int(wp_res.get("removedInvalid", 0)),
            registeredDevices=int(res.get("registeredDevices", 0)),
            webPushSubscribers=int(wp_res.get("subscribedBrowsers", 0)),
            message=str(wp_res.get("message") if int(wp_res.get("sent", 0)) > 0 else res.get("message", "")),
            asOf=as_of,
        )

    return router
