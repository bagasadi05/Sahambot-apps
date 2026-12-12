"""Stockbit on-demand enrichment, bandarmology, orderbook, and token session routes."""

from __future__ import annotations

from collections import Counter
from datetime import datetime, timedelta, timezone
import json
import logging
import math
import os
import re
import sqlite3
from typing import Any, Callable, List, Optional

from fastapi import APIRouter, Body, Depends, Header, HTTPException, Query, Response, status
from pydantic import BaseModel, Field

from cache import BaseTTLCache, TTLCache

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


_WIB_TZ = timezone(timedelta(hours=7))
_BROKER_TREND_TICKER_RE = re.compile(r"^[A-Z0-9]{4,5}$")
BROKER_TREND_TTL_MARKET_HOURS = 900.0   # 15 minutes during IDX hours
BROKER_TREND_TTL_OFF_HOURS = 21600.0    # 6 hours outside IDX hours


class StockbitBrokerTrendResponse(BaseModel):
    schemaVersion: str = "1.0"
    ticker: str
    daysRequested: int = 5
    dataStatus: str = "UNAVAILABLE"
    sessionsAvailable: int = 0
    accSessionsCount: int = 0
    distSessionsCount: int = 0
    cumulativeNetForeignIdr: Optional[float] = None
    top3ConsistencyPct: Optional[float] = None
    latestBrokerAvgPrice: Optional[float] = None
    latestBrokerAccDist: Optional[str] = None
    trendLabel: str = "NETRAL"
    summaryNote: Optional[str] = None


def _validate_broker_trend_ticker(ticker: str) -> str:
    cleaned = (ticker or "").strip().upper()
    if cleaned.endswith(".JK"):
        cleaned = cleaned[:-3]
    if not _BROKER_TREND_TICKER_RE.match(cleaned):
        raise HTTPException(
            status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
            detail=f"Ticker IDX tidak valid (harus 4-5 karakter alfanumerik): {ticker}",
        )
    return cleaned


def _broker_trend_cache_ttl(now_wib: Optional[datetime] = None) -> float:
    """Return 15m TTL during IDX trading hours (Mon-Fri 08:30-16:30 WIB), 6h off-hours."""
    dt = now_wib if now_wib is not None else datetime.now(_WIB_TZ)
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=_WIB_TZ)
    else:
        dt = dt.astimezone(_WIB_TZ)
    if dt.weekday() < 5:
        minutes = dt.hour * 60 + dt.minute
        if 8 * 60 + 30 <= minutes <= 16 * 60 + 30:
            return BROKER_TREND_TTL_MARKET_HOURS
    return BROKER_TREND_TTL_OFF_HOURS


def _finite_float(val: Any) -> Optional[float]:
    if val is None or isinstance(val, bool):
        return None
    try:
        num = float(val)
    except (TypeError, ValueError):
        return None
    return num if math.isfinite(num) else None


def _fmt_idr_billions(val: float) -> str:
    sign = "-" if val < 0 else "+"
    abs_val = abs(val)
    if abs_val >= 1e9:
        return f"{sign}Rp {abs_val / 1e9:.1f} M"
    if abs_val >= 1e6:
        return f"{sign}Rp {abs_val / 1e6:.0f} Jt"
    return f"{sign}Rp {abs_val:,.0f}"


def evaluate_broker_trend_sessions(
    ticker: str,
    days_requested: int,
    sessions: List[dict[str, Any]],
) -> StockbitBrokerTrendResponse:
    """Evaluate multi-session broker snapshots using Section 4.1 quantitative thresholds.

    `sessions` must be ordered newest-first.
    """
    sessions_available = len(sessions)
    if sessions_available == 0:
        return StockbitBrokerTrendResponse(
            schemaVersion="1.0",
            ticker=ticker,
            daysRequested=days_requested,
            dataStatus="UNAVAILABLE",
            sessionsAvailable=0,
            accSessionsCount=0,
            distSessionsCount=0,
            cumulativeNetForeignIdr=None,
            top3ConsistencyPct=None,
            latestBrokerAvgPrice=None,
            latestBrokerAccDist=None,
            trendLabel="NETRAL",
            summaryNote="Data broker historis belum tersedia untuk emiten ini.",
        )

    acc_count = 0
    dist_count = 0
    foreign_vals: list[float] = []
    broker_appearances: Counter[str] = Counter()
    sessions_with_buyers = 0

    for sess in sessions:
        acc_dist = str(sess.get("brokerAccDist") or "").strip()
        acc_dist_l = acc_dist.lower()
        if "acc" in acc_dist_l:
            acc_count += 1
        elif "dist" in acc_dist_l:
            dist_count += 1

        nf = _finite_float(sess.get("netForeignValue"))
        if nf is not None:
            foreign_vals.append(nf)

        buyers = sess.get("brokersBuy") or []
        if isinstance(buyers, list) and buyers:
            top3_codes: set[str] = set()
            for row in buyers[:3]:
                if isinstance(row, dict):
                    code = str(row.get("code") or "").strip().upper()
                    if code:
                        top3_codes.add(code)
            if top3_codes:
                sessions_with_buyers += 1
                for code in top3_codes:
                    broker_appearances[code] += 1

    cumulative_net_foreign = round(sum(foreign_vals), 2) if foreign_vals else None

    top3_consistency_pct: Optional[float] = None
    if sessions_with_buyers > 0 and broker_appearances:
        top3_counts = [cnt for _, cnt in broker_appearances.most_common(3)]
        denom = len(top3_counts) * sessions_with_buyers
        top3_consistency_pct = round(min(100.0, (sum(top3_counts) / denom) * 100.0), 1)

    latest = sessions[0]
    latest_acc_dist_raw = latest.get("brokerAccDist")
    latest_acc_dist = str(latest_acc_dist_raw).strip() if latest_acc_dist_raw else None
    latest_acc_dist_l = (latest_acc_dist or "").lower()
    latest_is_big_dist = "big dist" in latest_acc_dist_l
    latest_is_acc = "acc" in latest_acc_dist_l

    latest_avg_price = _finite_float(latest.get("average"))
    if latest_avg_price is None:
        buyers0 = latest.get("brokersBuy") or []
        w_sum = 0.0
        v_sum = 0.0
        for row in buyers0[:3]:
            if isinstance(row, dict):
                ap = _finite_float(row.get("avgPrice"))
                val = _finite_float(row.get("value"))
                if ap is not None and ap > 0 and val is not None and val > 0:
                    w_sum += ap * val
                    v_sum += val
        if v_sum > 0:
            latest_avg_price = round(w_sum / v_sum, 2)

    data_status = "COMPLETE" if sessions_available >= 3 else "INSUFFICIENT_HISTORY"

    # Section 4.1 quantitative thresholds
    is_distribusi_berat = (
        (
            sessions_available >= 3
            and (dist_count / sessions_available) >= 0.60
            and cumulative_net_foreign is not None
            and cumulative_net_foreign < 0.0
        )
        or latest_is_big_dist
    )
    is_akumulasi_konsisten = (
        sessions_available >= 3
        and (acc_count / sessions_available) >= 0.75
        and cumulative_net_foreign is not None
        and cumulative_net_foreign >= 0.0
        and top3_consistency_pct is not None
        and top3_consistency_pct >= 60.0
    )
    is_akumulasi_awal = (
        sessions_available >= 3
        and acc_count > dist_count
        and (latest_is_acc or (cumulative_net_foreign is not None and cumulative_net_foreign > 0.0))
    )

    if is_distribusi_berat:
        trend_label = "DISTRIBUSI_BERAT"
    elif is_akumulasi_konsisten:
        trend_label = "AKUMULASI_KONSISTEN"
    elif is_akumulasi_awal:
        trend_label = "AKUMULASI_AWAL"
    else:
        trend_label = "NETRAL"

    if data_status == "INSUFFICIENT_HISTORY" and trend_label != "DISTRIBUSI_BERAT":
        summary_note = (
            f"Data broker belum cukup ({sessions_available}/3 hari) — "
            "menunggu histori minimal 3 sesi bursa."
        )
    elif trend_label == "DISTRIBUSI_BERAT":
        nf_txt = (
            f" dengan net foreign {_fmt_idr_billions(cumulative_net_foreign)}"
            if cumulative_net_foreign is not None
            else ""
        )
        if latest_is_big_dist and sessions_available < 3:
            summary_note = (
                f"Hindari masuk agresif: sesi terakhir menunjukkan Big Dist "
                f"(histori {sessions_available}/3 hari){nf_txt}."
            )
        else:
            summary_note = (
                f"Hindari masuk agresif: dalam {sessions_available} sesi terakhir "
                f"broker top mengalami distribusi {dist_count}/{sessions_available} hari{nf_txt}."
            )
    elif trend_label == "AKUMULASI_KONSISTEN":
        nf_txt = (
            f" dan net foreign {_fmt_idr_billions(cumulative_net_foreign)}"
            if cumulative_net_foreign is not None
            else ""
        )
        summary_note = (
            f"Akumulasi broker konsisten pada {acc_count}/{sessions_available} sesi "
            f"(konsistensi top-3 {top3_consistency_pct:.0f}%{nf_txt})."
        )
    elif trend_label == "AKUMULASI_AWAL":
        summary_note = (
            f"Akumulasi awal terdeteksi ({acc_count} sesi akumulasi vs {dist_count} sesi distribusi "
            f"dalam {sessions_available} sesi terakhir)."
        )
    else:
        summary_note = (
            f"Aliran broker cenderung netral dalam {sessions_available} sesi terakhir "
            f"({acc_count} akumulasi, {dist_count} distribusi)."
        )

    return StockbitBrokerTrendResponse(
        schemaVersion="1.0",
        ticker=ticker,
        daysRequested=days_requested,
        dataStatus=data_status,
        sessionsAvailable=sessions_available,
        accSessionsCount=acc_count,
        distSessionsCount=dist_count,
        cumulativeNetForeignIdr=cumulative_net_foreign,
        top3ConsistencyPct=top3_consistency_pct,
        latestBrokerAvgPrice=latest_avg_price,
        latestBrokerAccDist=latest_acc_dist,
        trendLabel=trend_label,
        summaryNote=summary_note,
    )


def _load_broker_sessions_from_alpha_db(ticker: str, days: int) -> List[dict[str, Any]]:
    """Read latest `days` distinct sessions from broker_snapshot & daily_foreign_flow in alpha.db."""
    from alpha.db import resolve_db_path

    db_path = resolve_db_path()
    if not db_path.exists():
        return []

    conn: Optional[sqlite3.Connection] = None
    try:
        conn = sqlite3.connect(str(db_path), timeout=5.0)
        conn.row_factory = sqlite3.Row

        # Read daily_foreign_flow fallback map if table exists
        ff_by_date: dict[str, float] = {}
        try:
            ff_rows = conn.execute(
                """
                SELECT trade_date, foreign_net
                FROM daily_foreign_flow
                WHERE UPPER(REPLACE(ticker, '.JK', '')) = ?
                ORDER BY trade_date DESC
                LIMIT ?
                """,
                (ticker, max(days * 2, 10)),
            ).fetchall()
            for r in ff_rows:
                val = _finite_float(r["foreign_net"])
                if val is not None and r["trade_date"]:
                    ff_by_date[str(r["trade_date"])[:10]] = val
        except sqlite3.OperationalError:
            pass

        try:
            snap_rows = conn.execute(
                """
                SELECT signal_date, snapshot_json
                FROM broker_snapshot
                WHERE UPPER(REPLACE(ticker, '.JK', '')) = ?
                ORDER BY signal_date DESC, id DESC
                LIMIT ?
                """,
                (ticker, max(days * 3, 15)),
            ).fetchall()
        except sqlite3.OperationalError:
            return []

        sessions: list[dict[str, Any]] = []
        seen_dates: set[str] = set()
        for row in snap_rows:
            sdate = str(row["signal_date"] or "")[:10]
            if not sdate or sdate in seen_dates:
                continue
            raw_json = row["snapshot_json"]
            if not raw_json:
                continue
            try:
                payload = json.loads(raw_json)
            except Exception:
                continue
            if not isinstance(payload, dict):
                continue

            bandar = payload.get("bandar") if isinstance(payload.get("bandar"), dict) else payload
            orderbook = payload.get("orderbook") if isinstance(payload.get("orderbook"), dict) else {}

            net_foreign = _finite_float(bandar.get("netForeignValue"))
            if net_foreign is None:
                net_foreign = _finite_float(orderbook.get("netForeign"))
            if net_foreign is None:
                net_foreign = _finite_float(orderbook.get("foreignNet"))
            if net_foreign is None:
                net_foreign = ff_by_date.get(sdate)

            sessions.append(
                {
                    "sessionDate": sdate,
                    "brokerAccDist": bandar.get("brokerAccDist"),
                    "brokersBuy": bandar.get("brokersBuy") or [],
                    "brokersSell": bandar.get("brokersSell") or [],
                    "average": _finite_float(bandar.get("average")),
                    "netForeignValue": net_foreign,
                }
            )
            seen_dates.add(sdate)
            if len(sessions) >= days:
                break

        return sessions
    except Exception as exc:
        logger.warning("Failed reading broker_snapshot for %s: %s", ticker, exc)
        return []
    finally:
        if conn is not None:
            try:
                conn.close()
            except Exception:
                pass


# ---------------------------------------------------------------------------
# Router Factory
# ---------------------------------------------------------------------------

def create_stockbit_router(
    *,
    get_stockbit: Callable[[], StockbitProvider],
    verify_api_key: Callable[..., None],
    enforce_stockbit_rate_limit: Callable[..., None],
    validate_ticker: Callable[[str], str],
    enforce_broker_trend_rate_limit: Optional[Callable[..., None]] = None,
    broker_trend_cache: Optional[BaseTTLCache] = None,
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
                status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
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
            fail_msg = (
                "Refresh Token ditolak Stockbit (sesi terputus/terotasi di browser lain). "
                "Login ulang Stockbit di tab Incognito lalu salin ulang pasangan Access & Refresh Token baru."
                if err == "TOKEN_EXPIRED"
                else f"Gagal memperbarui sesi Stockbit ({err or 'REFRESH_FAILED'})."
            )
            st_dict = sb.get_status(device_id=dev_id, allow_refresh=False)
            if err in {"TOKEN_EXPIRED", "CLOUDFLARE_CHALLENGE", "RATE_LIMITED", "PAYMENT_REQUIRED"}:
                st_dict["circuitState"] = err
            st_dict["valid"] = False
            st_dict["configured"] = True
            st_dict["message"] = fail_msg
            return StockbitRefreshResponse(
                refreshed=False,
                status=StockbitStatusResponse(**st_dict),
                message=fail_msg,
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
                status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
                detail="accessToken tidak boleh kosong",
            )
        if is_server_session_mode():
            dev_id = normalize_device_id(x_device_id)
            if not dev_id:
                raise HTTPException(
                    status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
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
                    status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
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

    trend_rate_limit = enforce_broker_trend_rate_limit or enforce_stockbit_rate_limit
    trend_cache = broker_trend_cache or TTLCache(default_ttl=BROKER_TREND_TTL_MARKET_HOURS, max_entries=512)

    @router.get(
        "/api/stockbit/broker-trend/{ticker}",
        response_model=StockbitBrokerTrendResponse,
        dependencies=[Depends(verify_api_key), Depends(trend_rate_limit)],
        tags=["Stockbit"],
    )
    def get_stockbit_broker_trend(
        ticker: str,
        days: int = Query(default=5, ge=1, le=20),
    ) -> StockbitBrokerTrendResponse:
        from alpha.db import resolve_db_path

        symbol = _validate_broker_trend_ticker(ticker)
        db_key = str(resolve_db_path())
        cache_key = f"broker_trend:v1:{db_key}:{symbol}:{days}"
        cached = trend_cache.get(cache_key)
        if isinstance(cached, dict):
            return StockbitBrokerTrendResponse(**cached)

        sessions = _load_broker_sessions_from_alpha_db(symbol, days=days)
        result = evaluate_broker_trend_sessions(
            ticker=symbol,
            days_requested=days,
            sessions=sessions,
        )
        ttl = _broker_trend_cache_ttl()
        payload = result.model_dump() if hasattr(result, "model_dump") else result.dict()
        trend_cache.set(cache_key, payload, ttl=ttl)
        return result

    return router
