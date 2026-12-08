"""Hardened on-demand Stockbit read-only data provider (Exodus API).

Ports confirmed read-only routes from MIT-licensed INo-xious/stockbit-mcp:
- Broker Summary / Bandar Detector: GET /marketdetectors/{SYMBOL}
- Full Orderbook:                   GET /company-price-feed/v2/orderbook/companies/{SYMBOL}
- Lightweight Keystats Ratios:      GET /keystats/ratio/v1/{SYMBOL}

Security & Reliability Hardening (Opsi A-Hardened):
- On-demand ONLY (never invoked by /api/screener)
- Token resolution: X-Stockbit-Token header -> RAM-only runtime token -> STOCKBIT_ACCESS_TOKEN env
- Never persists tokens to disk; supports single-flight /login/refresh auto-refresh (7-day rolling session)
- Strict token redaction for all logs and error messages
- Serialized rate limiter (>=1.0s between live HTTP calls, concurrency=1)
- Aggressive TTL caching (orderbook 30s / 900s after-hours empty, bandar 900s, keystats 21600s)
- 3-state circuit breaker:
    401                       -> TOKEN_EXPIRED (no retry until token changes)
    403 + cf-mitigated header -> CLOUDFLARE_CHALLENGE (30m cooldown)
    429 / 5xx                 -> RATE_LIMITED (10m cooldown)
- Non-breaking overlay: never raises out of enrichment; sets overlayWarning on Bandar distribution
"""

from __future__ import annotations

import base64
import hashlib
import json
import logging
import math
import os
import re
import sqlite3
import threading
import time
from collections import OrderedDict
from datetime import datetime, timezone
from typing import Any, Callable, Optional

import httpx

from cache import TTLCache

logger = logging.getLogger("sahambot.stockbit")

EXODUS_BASE_URL = "https://exodus.stockbit.com"
STOCKBIT_ORIGIN = "https://stockbit.com"
STOCKBIT_REFERER = "https://stockbit.com/"
STOCKBIT_USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)

# Cache TTLs (seconds)
TTL_ORDERBOOK_LIVE = 30.0
TTL_ORDERBOOK_CLOSED = 900.0
TTL_BANDAR = 900.0
TTL_KEYSTATS = 21600.0

# Circuit breaker states & cooldowns (seconds)
CIRCUIT_CLOSED = "CLOSED"
CIRCUIT_TOKEN_EXPIRED = "TOKEN_EXPIRED"
CIRCUIT_PAYMENT_REQUIRED = "PAYMENT_REQUIRED"
CIRCUIT_CLOUDFLARE_CHALLENGE = "CLOUDFLARE_CHALLENGE"
CIRCUIT_RATE_LIMITED = "RATE_LIMITED"

COOLDOWN_CLOUDFLARE_SEC = 1800.0      # 30 minutes
COOLDOWN_PAYMENT_REQUIRED_SEC = 900.0 # 15 minutes
COOLDOWN_RATE_LIMIT_SEC = 600.0       # 10 minutes

DEFAULT_MIN_INTERVAL_SEC = 1.0
DEFAULT_TIMEOUT_SEC = 12.0
REFRESH_EXPIRY_WINDOW_SEC = 1800
RECENT_REFRESH_TTL_SEC = 60.0

_JWT_RE = re.compile(r"eyJ[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}")
_BEARER_RE = re.compile(r"(?i)(Bearer\s+)([A-Za-z0-9._\-+/=]{8,})")
_HEADER_TOKEN_RE = re.compile(r"(?i)(X-Stockbit-(?:Refresh-)?Token\s*[:=]\s*)([^\s,;\"']+)")

_NON_NUMERIC_TOKENS = {"", "-", "--", "n/a", "na", "null", "none", "nan", "inf", "-inf", "∞"}


def normalize_stockbit_token(raw_token: Optional[str]) -> str:
    """Trim whitespace and strip an optional 'Bearer ' prefix."""
    if not raw_token:
        return ""
    cleaned = str(raw_token).strip()
    if cleaned.lower().startswith("bearer "):
        cleaned = cleaned[7:].strip()
    return cleaned


def normalize_stockbit_symbol(raw_ticker: str) -> str:
    """Convert an IDX ticker (e.g. 'BBRI.JK' or 'bbri') to bare Stockbit symbol ('BBRI')."""
    cleaned = raw_ticker.strip().upper()
    if cleaned.endswith(".JK"):
        cleaned = cleaned[:-3]
    if cleaned in {"^JKSE", "JKSE", "COMPOSITE"}:
        return "IHSG"
    return cleaned


def redact_token(text: str, token: Optional[str] = None, *extra_tokens: Optional[str]) -> str:
    """Scrub raw tokens, JWTs, Bearer values, and X-Stockbit-(Refresh-)Token values from any string."""
    if not text:
        return ""
    out = str(text)
    for tok in (token, *extra_tokens):
        if not tok:
            continue
        norm = normalize_stockbit_token(tok)
        if norm and len(norm) >= 6:
            out = out.replace(norm, "[REDACTED]")
        raw = str(tok).strip()
        if raw and len(raw) >= 6 and raw != norm:
            out = out.replace(raw, "[REDACTED]")
    out = _JWT_RE.sub("[REDACTED]", out)
    out = _BEARER_RE.sub(r"\1[REDACTED]", out)
    out = _HEADER_TOKEN_RE.sub(r"\1[REDACTED]", out)
    return out


def _extract_upstream_error_message(resp: Any, token: Optional[str] = None) -> str:
    """Safely extract a short, token-redacted diagnostic message from a non-200 HTTP response."""
    raw_msg = ""
    try:
        body = resp.json()
        if isinstance(body, dict):
            candidates: list[str] = []
            err_type = body.get("error_type") or body.get("code")
            if isinstance(err_type, str) and err_type.strip():
                candidates.append(err_type.strip())
            for key in ("message", "error_message", "detail", "error"):
                val = body.get(key)
                if isinstance(val, str) and val.strip():
                    if val.strip() not in candidates:
                        candidates.append(val.strip())
                    break
            data_node = body.get("data")
            if not candidates and isinstance(data_node, dict):
                for key in ("message", "error", "detail"):
                    val = data_node.get(key)
                    if isinstance(val, str) and val.strip():
                        candidates.append(val.strip())
                        break
            raw_msg = " — ".join(candidates)
    except Exception:
        raw_msg = ""

    if not raw_msg:
        try:
            text = str(getattr(resp, "text", "") or "").strip()
        except Exception:
            text = ""
        if text:
            lower = text.lower()
            if not (lower.startswith("<!doctype") or lower.startswith("<html")):
                raw_msg = text

    if not raw_msg:
        return ""
    compact = " ".join(raw_msg.split())
    safe = redact_token(compact, token)
    if len(safe) > 220:
        safe = safe[:217] + "..."
    return safe


def decode_jwt_exp(token: Optional[str], now: Optional[float] = None) -> dict[str, Any]:
    """Decode JWT payload `exp` claim via base64url only (no signature/secret verification)."""
    norm = normalize_stockbit_token(token)
    if not norm:
        return {
            "parseable": False,
            "exp": None,
            "expiresAt": None,
            "expiresInSeconds": None,
            "expired": True,
        }

    parts = norm.split(".")
    if len(parts) != 3 or not parts[1]:
        return {
            "parseable": False,
            "exp": None,
            "expiresAt": None,
            "expiresInSeconds": None,
            "expired": True,
        }

    try:
        payload_b64 = parts[1]
        padded = payload_b64 + "=" * (-len(payload_b64) % 4)
        raw_bytes = base64.urlsafe_b64decode(padded.encode("ascii"))
        payload = json.loads(raw_bytes.decode("utf-8"))
        if not isinstance(payload, dict):
            raise ValueError("JWT payload is not a JSON object")
    except Exception:
        return {
            "parseable": False,
            "exp": None,
            "expiresAt": None,
            "expiresInSeconds": None,
            "expired": True,
        }

    raw_exp = payload.get("exp")
    if raw_exp is None or isinstance(raw_exp, bool):
        return {
            "parseable": False,
            "exp": None,
            "expiresAt": None,
            "expiresInSeconds": None,
            "expired": True,
        }
    try:
        exp_num = float(raw_exp)
    except (TypeError, ValueError):
        return {
            "parseable": False,
            "exp": None,
            "expiresAt": None,
            "expiresInSeconds": None,
            "expired": True,
        }
    if not math.isfinite(exp_num) or exp_num <= 0:
        return {
            "parseable": False,
            "exp": None,
            "expiresAt": None,
            "expiresInSeconds": None,
            "expired": True,
        }

    exp_epoch = int(exp_num)
    current_ts = time.time() if now is None else float(now)
    remaining = int(exp_epoch - current_ts)
    expires_at_iso = (
        datetime.fromtimestamp(exp_epoch, tz=timezone.utc)
        .isoformat(timespec="seconds")
        .replace("+00:00", "Z")
    )
    return {
        "parseable": True,
        "exp": exp_epoch,
        "expiresAt": expires_at_iso,
        "expiresInSeconds": max(0, remaining),
        "expired": remaining <= 0,
    }


def _find_nested_token(node: Any, kind: str, depth: int = 0) -> Optional[dict[str, Any]]:
    """Recursively locate a nested `{token, ...}` dict under `kind` ('access' or 'refresh')."""
    if depth > 6 or not isinstance(node, dict):
        return None
    direct = node.get(kind)
    if isinstance(direct, dict):
        tok = direct.get("token")
        if isinstance(tok, str) and tok.strip():
            return direct
    opposite = "refresh" if kind == "access" else "access"
    for k, v in node.items():
        if str(k).lower() == opposite:
            continue
        if isinstance(v, dict):
            found = _find_nested_token(v, kind, depth + 1)
            if found is not None:
                return found
    return None


def _find_nested_string_key(node: Any, keys: tuple[str, ...], depth: int = 0) -> Optional[str]:
    """Recursively search nested dicts for any non-empty string under `keys`."""
    if depth > 6 or not isinstance(node, dict):
        return None
    for k in keys:
        val = node.get(k)
        if isinstance(val, str) and val.strip():
            return val.strip()
    for v in node.values():
        if isinstance(v, dict):
            found = _find_nested_string_key(v, keys, depth + 1)
            if found:
                return found
    return None


def _parse_expiry_epoch(raw_val: Any) -> Optional[int]:
    """Parse an explicit expiry value (unix sec/ms, numeric string, or ISO-8601 string) to epoch seconds."""
    if raw_val is None or isinstance(raw_val, bool):
        return None
    if isinstance(raw_val, (int, float)):
        if not math.isfinite(raw_val) or raw_val <= 0:
            return None
        epoch = int(raw_val)
        return epoch // 1000 if epoch > 10_000_000_000 else epoch
    if isinstance(raw_val, str):
        s = raw_val.strip()
        if not s:
            return None
        if re.fullmatch(r"\d+", s):
            epoch = int(s)
            if epoch <= 0:
                return None
            return epoch // 1000 if epoch > 10_000_000_000 else epoch
        try:
            iso = s[:-1] + "+00:00" if s.endswith(("Z", "z")) else s
            dt = datetime.fromisoformat(iso)
            if dt.tzinfo is None:
                dt = dt.replace(tzinfo=timezone.utc)
            epoch = int(dt.timestamp())
            return epoch if epoch > 0 else None
        except ValueError:
            return None
    return None


def parse_refresh_response(body: Any, now: Optional[float] = None) -> dict[str, Any]:
    """Structurally parse Stockbit /login/refresh response across envelope shapes.

    Handles:
    - {data: {data: {...}}}, {data: {...}}, or bare object
    - token_data.access.token / token_data.refresh.token (and login.token_data / tokenData)
    - flat access_token / token / accessToken and refresh_token / refreshToken
    - recursive nested search fallback
    Raises ValueError if no access token can be extracted.
    """
    if not isinstance(body, dict):
        raise ValueError("Refresh response missing access token")

    d: dict[str, Any] = body
    if isinstance(d.get("data"), dict):
        d = d["data"]
        if isinstance(d.get("data"), dict):
            d = d["data"]

    login_data = d.get("login") if isinstance(d.get("login"), dict) else None
    token_data: Optional[dict[str, Any]] = None
    for candidate in (
        d.get("token_data"),
        d.get("tokenData"),
        login_data.get("token_data") if login_data else None,
        login_data.get("tokenData") if login_data else None,
    ):
        if isinstance(candidate, dict):
            token_data = candidate
            break

    access_data = (
        token_data.get("access")
        if isinstance(token_data, dict) and isinstance(token_data.get("access"), dict)
        else None
    )
    refresh_data = (
        token_data.get("refresh")
        if isinstance(token_data, dict) and isinstance(token_data.get("refresh"), dict)
        else None
    )
    nested_access = _find_nested_token(d, "access")
    nested_refresh = _find_nested_token(d, "refresh")

    access_raw: Optional[str] = None
    for cand in (
        d.get("access_token"),
        d.get("token"),
        d.get("accessToken"),
        access_data.get("token") if access_data else None,
        nested_access.get("token") if nested_access else None,
        _find_nested_string_key(d, ("access_token", "accessToken")),
    ):
        if isinstance(cand, str) and normalize_stockbit_token(cand):
            access_raw = normalize_stockbit_token(cand)
            break

    if not access_raw:
        raise ValueError("Refresh response missing access token")

    refresh_raw: Optional[str] = None
    for cand in (
        d.get("refresh_token"),
        d.get("refreshToken"),
        refresh_data.get("token") if refresh_data else None,
        nested_refresh.get("token") if nested_refresh else None,
        _find_nested_string_key(d, ("refresh_token", "refreshToken")),
    ):
        if isinstance(cand, str) and normalize_stockbit_token(cand):
            refresh_raw = normalize_stockbit_token(cand)
            break

    exp_epoch: Optional[int] = None
    for exp_cand in (
        d.get("expired_at"),
        d.get("expires_at"),
        d.get("expiresAt"),
        access_data.get("expired_at") if access_data else None,
        access_data.get("expires_at") if access_data else None,
        access_data.get("expiresAt") if access_data else None,
        nested_access.get("expired_at") if nested_access else None,
        nested_access.get("expires_at") if nested_access else None,
        nested_access.get("expiresAt") if nested_access else None,
    ):
        exp_epoch = _parse_expiry_epoch(exp_cand)
        if exp_epoch is not None:
            break

    if exp_epoch is None:
        current_ts_rel = time.time() if now is None else float(now)
        for rel_cand in (
            d.get("expires_in"),
            d.get("expiresIn"),
            d.get("expires_in_seconds"),
            d.get("expiresInSeconds"),
            access_data.get("expires_in") if access_data else None,
            access_data.get("expiresIn") if access_data else None,
            access_data.get("expires_in_seconds") if access_data else None,
            access_data.get("expiresInSeconds") if access_data else None,
            nested_access.get("expires_in") if nested_access else None,
            nested_access.get("expiresIn") if nested_access else None,
            nested_access.get("expires_in_seconds") if nested_access else None,
            nested_access.get("expiresInSeconds") if nested_access else None,
        ):
            if rel_cand is None or isinstance(rel_cand, bool):
                continue
            try:
                rel_sec = float(rel_cand)
            except (TypeError, ValueError):
                continue
            if math.isfinite(rel_sec) and rel_sec > 0:
                exp_epoch = int(current_ts_rel + rel_sec)
                break

    if exp_epoch is None:
        jwt_info = decode_jwt_exp(access_raw, now=now)
        exp_epoch = jwt_info["exp"]

    expires_at_iso: Optional[str] = None
    expires_in_sec: Optional[int] = None
    if exp_epoch is not None and exp_epoch > 0:
        current_ts = time.time() if now is None else float(now)
        expires_at_iso = (
            datetime.fromtimestamp(exp_epoch, tz=timezone.utc)
            .isoformat(timespec="seconds")
            .replace("+00:00", "Z")
        )
        expires_in_sec = max(0, int(exp_epoch - current_ts))

    return {
        "accessToken": access_raw,
        "refreshToken": refresh_raw,
        "expiresAt": expires_at_iso,
        "expiresInSeconds": expires_in_sec,
    }


_UNIT_MULTIPLIERS = {
    "k": 1e3,
    "m": 1e6,
    "b": 1e9,
    "t": 1e12,
}


def _parse_strict_number(value: Any, digits: Optional[int] = 4) -> Optional[float]:
    """Strictly extract a finite float from raw Stockbit values; return None on non-numeric.

    Supports K/M/B/T suffixes ('12.5B' -> 12.5e9), Indonesian dot-thousands / comma-decimal
    ('Rp 4.500' -> 4500.0, '1.500,25' -> 1500.25), and English decimals ('12.5' -> 12.5, '4,200' -> 4200.0).
    """
    if value is None or isinstance(value, bool):
        return None
    if isinstance(value, dict):
        if "value" in value:
            return _parse_strict_number(value.get("value"), digits=digits)
        return None
    if isinstance(value, (int, float)):
        num = float(value)
        if not math.isfinite(num):
            return None
        return round(num, digits) if digits is not None else num
    if isinstance(value, str):
        s = value.strip()
        if s.lower() in _NON_NUMERIC_TOKENS:
            return None
        negative = False
        if s.startswith("(") and s.endswith(")"):
            negative = True
            s = s[1:-1].strip()
        has_idr_prefix = bool(re.match(r"(?i)^(rp\.?|idr)\s*", s))
        has_ratio_suffix = bool(re.search(r"(?i)\s*(%|x)$", s))
        # Strip optional currency prefixes and unit suffixes
        s = re.sub(r"(?i)^(rp\.?|idr)\s*", "", s)
        s = re.sub(r"(?i)\s*(%|x)$", "", s)
        s = s.strip()
        multiplier = 1.0
        unit_match = re.search(r"\s*([kmbt])$", s, re.IGNORECASE)
        if unit_match:
            multiplier = _UNIT_MULTIPLIERS[unit_match.group(1).lower()]
            s = s[: unit_match.start()].strip()
        if s.lower() in _NON_NUMERIC_TOKENS:
            return None
        # Disambiguate thousands vs decimal separators across ID and EN locales
        has_dot = "." in s
        has_comma = "," in s
        if has_dot and has_comma:
            if s.rfind(",") > s.rfind("."):
                # Indonesian/European: '1.500,25'
                s = s.replace(".", "").replace(",", ".")
            else:
                # English: '1,500.25'
                s = s.replace(",", "")
        elif has_comma:
            if s.count(",") > 1 or re.fullmatch(r"[+-]?\d{1,3},\d{3}", s):
                # English thousands: '4,200', '1,250,000'
                s = s.replace(",", "")
            else:
                # Indonesian comma-decimal: '12,5', '85,4', '1500,25'
                s = s.replace(",", ".")
        elif has_dot:
            if s.count(".") > 1:
                # Indonesian dot-thousands: '1.250.000'
                s = s.replace(".", "")
            elif (
                multiplier == 1.0
                and not has_ratio_suffix
                and has_idr_prefix
                and re.fullmatch(r"[+-]?\d{1,3}\.\d{3}", s)
            ):
                # Indonesian dot-thousands with explicit IDR/Rp prefix: 'Rp 4.500'
                s = s.replace(".", "")
        s = s.strip()
        if s.lower() in _NON_NUMERIC_TOKENS:
            return None
        try:
            num = float(s) * multiplier
        except ValueError:
            return None
        if not math.isfinite(num):
            return None
        if negative and num > 0:
            num = -num
        return round(num, digits) if digits is not None else num
    return None


def _parse_strict_int(value: Any) -> Optional[int]:
    num = _parse_strict_number(value, digits=None)
    if num is None:
        return None
    return int(round(num))


def _extract_accdist_label(node: Any) -> Optional[str]:
    if isinstance(node, dict):
        raw = node.get("accdist")
        if raw is None:
            return None
        text = str(raw).strip()
        return text or None
    if isinstance(node, str):
        text = node.strip()
        return text or None
    return None


def parse_market_detectors(payload: Any) -> dict[str, Any]:
    """Parse GET /marketdetectors/{SYMBOL} payload into StockbitBandarDto shape."""
    if not isinstance(payload, dict):
        payload = {}
    data = payload.get("data") if isinstance(payload.get("data"), dict) else payload
    broker_summary = (
        data.get("broker_summary") if isinstance(data.get("broker_summary"), dict) else {}
    )
    raw_buy = broker_summary.get("brokers_buy")
    raw_sell = broker_summary.get("brokers_sell")
    if not isinstance(raw_buy, list):
        raw_buy = []
    if not isinstance(raw_sell, list):
        raw_sell = []

    all_buy: list[dict[str, Any]] = []
    for row in raw_buy:
        if not isinstance(row, dict):
            continue
        code = str(row.get("netbs_broker_code") or row.get("broker_code") or "").strip().upper()
        if not code:
            continue
        lots_val = _parse_strict_number(row.get("blot"), digits=2)
        val_idr = _parse_strict_number(row.get("bval"), digits=2)
        avg_price = _parse_strict_number(row.get("netbs_buy_avg_price"), digits=2)
        b_type = str(row.get("type") or "").strip() or None
        all_buy.append(
            {
                "code": code,
                "lots": abs(lots_val) if lots_val is not None else 0.0,
                "value": abs(val_idr) if val_idr is not None else 0.0,
                "avgPrice": avg_price,
                "type": b_type,
            }
        )

    all_sell: list[dict[str, Any]] = []
    for row in raw_sell:
        if not isinstance(row, dict):
            continue
        code = str(row.get("netbs_broker_code") or row.get("broker_code") or "").strip().upper()
        if not code:
            continue
        lots_val = _parse_strict_number(row.get("slot"), digits=2)
        val_idr = _parse_strict_number(row.get("sval"), digits=2)
        avg_price = _parse_strict_number(row.get("netbs_sell_avg_price"), digits=2)
        b_type = str(row.get("type") or "").strip() or None
        all_sell.append(
            {
                "code": code,
                "lots": abs(lots_val) if lots_val is not None else 0.0,
                "value": abs(val_idr) if val_idr is not None else 0.0,
                "avgPrice": avg_price,
                "type": b_type,
            }
        )

    foreign_buy_sum = sum(
        r["value"] for r in all_buy if (r.get("type") or "").lower() in ("asing", "foreign")
    )
    foreign_sell_sum = sum(
        r["value"] for r in all_sell if (r.get("type") or "").lower() in ("asing", "foreign")
    )
    net_foreign_value = round(foreign_buy_sum - foreign_sell_sum, 2)

    bd = data.get("bandar_detector") if isinstance(data.get("bandar_detector"), dict) else {}
    raw_broker_accdist = bd.get("broker_accdist")
    broker_acc_dist = (
        str(raw_broker_accdist).strip() or None if raw_broker_accdist is not None else None
    )

    session_date_raw = data.get("to") or data.get("from")
    session_date = str(session_date_raw).strip() or None if session_date_raw is not None else None

    return {
        "brokersBuy": all_buy[:10],
        "brokersSell": all_sell[:10],
        "brokerAccDist": broker_acc_dist,
        "top1AccDist": _extract_accdist_label(bd.get("top1")),
        "top3AccDist": _extract_accdist_label(bd.get("top3")),
        "top5AccDist": _extract_accdist_label(bd.get("top5")),
        "totalBuyer": _parse_strict_int(bd.get("total_buyer")),
        "totalSeller": _parse_strict_int(bd.get("total_seller")),
        "average": _parse_strict_number(bd.get("average"), digits=2),
        "netForeignValue": net_foreign_value,
        "sessionDate": session_date,
    }


def compute_overlay_warning(bandar: Optional[dict[str, Any]]) -> Optional[str]:
    """Return a non-breaking overlay warning when Bandar distribution is detected."""
    if not isinstance(bandar, dict):
        return None
    acc_dist = bandar.get("brokerAccDist")
    if not acc_dist:
        return None
    label = str(acc_dist).strip()
    lowered = label.lower()
    if "big dist" in lowered or "dist" in lowered:
        return f"Distribusi Bandar Terdeteksi ({label})"
    return None


def parse_orderbook(payload: Any) -> dict[str, Any]:
    """Parse GET /company-price-feed/v2/orderbook/companies/{SYMBOL} payload."""
    if not isinstance(payload, dict):
        payload = {}
    data = payload.get("data") if isinstance(payload.get("data"), dict) else payload

    def _parse_levels(raw_levels: Any) -> list[dict[str, Any]]:
        if not isinstance(raw_levels, list):
            return []
        parsed: list[dict[str, Any]] = []
        for item in raw_levels:
            if not isinstance(item, dict):
                continue
            price = _parse_strict_number(item.get("price"), digits=2)
            raw_vol = (
                item.get("volume")
                if item.get("volume") is not None
                else item.get("vol")
                if item.get("vol") is not None
                else item.get("lot")
            )
            volume = _parse_strict_int(raw_vol)
            raw_freq = (
                item.get("que_num")
                if item.get("que_num") is not None
                else item.get("frequency")
                if item.get("frequency") is not None
                else item.get("freq")
            )
            frequency = _parse_strict_int(raw_freq)
            if price is None or price <= 0:
                continue
            parsed.append(
                {
                    "price": price,
                    "volume": volume if volume is not None else 0,
                    "frequency": frequency if frequency is not None else 0,
                }
            )
            if len(parsed) >= 10:
                break
        return parsed

    bids = _parse_levels(data.get("bid") if data.get("bid") is not None else data.get("bids"))
    offers = _parse_levels(
        data.get("offer") if data.get("offer") is not None else data.get("offers")
    )

    last_price = _parse_strict_number(
        data.get("lastprice")
        if data.get("lastprice") is not None
        else data.get("close")
        if data.get("close") is not None
        else data.get("price"),
        digits=2,
    )
    ara = _parse_strict_number(data.get("ara"), digits=2)
    arb = _parse_strict_number(data.get("arb"), digits=2)

    foreign_buy = _parse_strict_number(
        data.get("fbuy") if data.get("fbuy") is not None else data.get("foreign_buy"),
        digits=2,
    )
    foreign_sell = _parse_strict_number(
        data.get("fsell") if data.get("fsell") is not None else data.get("foreign_sell"),
        digits=2,
    )
    net_foreign = _parse_strict_number(
        data.get("fnet") if data.get("fnet") is not None else data.get("net_foreign"),
        digits=2,
    )
    if net_foreign is None and foreign_buy is not None and foreign_sell is not None:
        net_foreign = round(foreign_buy - foreign_sell, 2)

    market_closed = len(bids) == 0 and len(offers) == 0

    return {
        "bids": bids,
        "offers": offers,
        "lastPrice": last_price,
        "ara": ara,
        "arb": arb,
        "foreignBuy": foreign_buy,
        "foreignSell": foreign_sell,
        "netForeign": net_foreign,
        "marketClosed": market_closed,
    }


def parse_keystats(payload: Any) -> dict[str, Optional[float]]:
    """Strictly parse GET /keystats/ratio/v1/{SYMBOL} into StockbitKeystatsDto shape."""
    if not isinstance(payload, dict):
        payload = {}
    data = payload.get("data") if isinstance(payload.get("data"), dict) else payload

    lookup: dict[str, Any] = {}

    def _register(key: Any, val: Any) -> None:
        if not key:
            return
        norm_key = re.sub(r"\s+", " ", str(key).strip().lower())
        if not norm_key:
            return
        # Skip non-numeric placeholders (e.g. '-', 'N/A') if a valid duplicate arrives later
        if _parse_strict_number(val, digits=4) is None:
            return
        if norm_key not in lookup:
            lookup[norm_key] = val

    # 1) Standard Stockbit closure_fin_items_results structure
    sections = data.get("closure_fin_items_results")
    if isinstance(sections, list):
        for section in sections:
            if not isinstance(section, dict):
                continue
            items = section.get("fin_name_results")
            if not isinstance(items, list):
                continue
            for entry in items:
                if not isinstance(entry, dict):
                    continue
                fitem = entry.get("fitem")
                if isinstance(fitem, dict):
                    _register(fitem.get("name"), fitem.get("value"))
                else:
                    _register(entry.get("name"), entry.get("value"))

    # 2) Flat / nested dict keys fallback
    for container in (data, data.get("ratios") if isinstance(data.get("ratios"), dict) else None):
        if isinstance(container, dict):
            for k, v in container.items():
                if not isinstance(v, (list,)):
                    _register(k, v)

    def _pick_with_raw(candidates: tuple[str, ...]) -> tuple[Optional[float], Any]:
        for name in candidates:
            if name in lookup:
                raw_val = lookup[name]
                parsed = _parse_strict_number(raw_val, digits=4)
                if parsed is not None:
                    return parsed, raw_val
        return None, None

    def _pick(candidates: tuple[str, ...]) -> Optional[float]:
        parsed, _ = _pick_with_raw(candidates)
        return parsed

    der_val, der_raw = _pick_with_raw(
        (
            "debt to equity ratio (quarter)",
            "debt to equity ratio (ttm)",
            "debt to equity ratio (annualized)",
            "debt to equity ratio (annualised)",
            "debt to equity ratio",
            "debt_to_equity",
            "der",
        )
    )
    if der_val is not None:
        raw_str = der_raw.get("value") if isinstance(der_raw, dict) else der_raw
        if isinstance(raw_str, str) and "%" in raw_str:
            der_val = round(der_val / 100.0, 4)

    return {
        "peRatio": _pick(
            (
                "current pe ratio (ttm)",
                "current pe ratio (annualized)",
                "current pe ratio (annualised)",
                "pe ratio (ttm)",
                "pe ratio (annualized)",
                "pe ratio (annualised)",
                "pe ratio",
                "pe_ratio",
                "peratio",
                "per",
            )
        ),
        "pbv": _pick(
            (
                "current price to book value",
                "price to book value",
                "price_to_book",
                "pbv",
            )
        ),
        "roe": _pick(
            (
                "return on equity (ttm)",
                "return on equity (annualized)",
                "return on equity (annualised)",
                "return on equity",
                "roe_pct",
                "roe",
            )
        ),
        "der": der_val,
        "eps": _pick(
            (
                "current eps (ttm)",
                "current eps (annualized)",
                "current eps (annualised)",
                "eps (ttm)",
                "eps (annualized)",
                "eps (annualised)",
                "eps",
            )
        ),
        "netMargin": _pick(
            (
                "net profit margin (quarter)",
                "net profit margin (ttm)",
                "net profit margin (annualized)",
                "net profit margin (annualised)",
                "net profit margin",
                "net_margin",
                "netmargin",
                "npm",
            )
        ),
        "dividendYield": _pick(
            (
                "dividend yield (ttm)",
                "dividend yield (annualized)",
                "dividend yield (annualised)",
                "dividend yield",
                "dividend_yield",
                "dividendyield",
            )
        ),
    }


def _token_fingerprint(token: str) -> str:
    if not token:
        return ""
    return hashlib.sha256(token.encode("utf-8")).hexdigest()[:16]



def is_server_session_mode() -> bool:
    """Return True when STOCKBIT_SERVER_SESSION_MODE=true (OCI persistent device-bound sessions)."""
    return os.getenv("STOCKBIT_SERVER_SESSION_MODE", "false").strip().lower() == "true"


def normalize_device_id(raw_device_id: Optional[str]) -> str:
    """Normalize X-Device-Id header (trim whitespace, cap at 128 chars)."""
    if not raw_device_id:
        return ""
    cleaned = str(raw_device_id).strip()
    if len(cleaned) > 128:
        cleaned = cleaned[:128]
    return cleaned


class _DeviceSessionStore:
    """Thread-safe per-device Stockbit session store (RAM or optional SQLite) with LRU cap."""

    DEFAULT_MAX_SESSIONS = 500

    def __init__(
        self,
        sqlite_path: Optional[str] = None,
        max_sessions: int = DEFAULT_MAX_SESSIONS,
    ) -> None:
        self._lock = threading.Lock()
        self._max_sessions = max(1, int(max_sessions))
        self._sessions: OrderedDict[str, dict[str, Any]] = OrderedDict()
        self._sqlite_path = (sqlite_path or "").strip() or None
        self._conn: Optional[sqlite3.Connection] = None
        if self._sqlite_path:
            if self._sqlite_path != ":memory:":
                parent = os.path.dirname(os.path.abspath(self._sqlite_path))
                if parent:
                    os.makedirs(parent, exist_ok=True)
            self._conn = sqlite3.connect(self._sqlite_path, check_same_thread=False)
            self._conn.execute("PRAGMA journal_mode=WAL;")
            self._conn.execute("PRAGMA busy_timeout = 5000;")
            self._conn.execute(
                """
                CREATE TABLE IF NOT EXISTS stockbit_device_sessions (
                    device_id TEXT PRIMARY KEY,
                    access_token TEXT NOT NULL DEFAULT '',
                    refresh_token TEXT NOT NULL DEFAULT '',
                    expires_at TEXT,
                    updated_at REAL NOT NULL
                )
                """
            )
            self._conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_stockbit_sessions_updated ON stockbit_device_sessions(updated_at)"
            )
            self._conn.commit()
            self._tighten_sqlite_permissions()

    def _tighten_sqlite_permissions(self) -> None:
        if not self._sqlite_path or self._sqlite_path == ":memory:":
            return
        for suffix in ("", "-wal", "-shm"):
            path = f"{self._sqlite_path}{suffix}"
            if os.path.exists(path):
                try:
                    os.chmod(path, 0o600)
                except OSError:
                    pass

    LRU_TOUCH_THROTTLE_SEC = 60.0

    def get(self, device_id: str, *, now: Optional[float] = None) -> Optional[dict[str, Any]]:
        dev_id = normalize_device_id(device_id)
        if not dev_id:
            return None
        with self._lock:
            if self._conn is not None:
                row = self._conn.execute(
                    "SELECT access_token, refresh_token, expires_at, updated_at FROM stockbit_device_sessions WHERE device_id = ?",
                    (dev_id,),
                ).fetchone()
                if not row:
                    return None
                updated_at = float(row[3]) if row[3] is not None else 0.0
                ts = time.time() if now is None else float(now)
                if (ts - updated_at) > self.LRU_TOUCH_THROTTLE_SEC:
                    self._conn.execute(
                        "UPDATE stockbit_device_sessions SET updated_at = ? WHERE device_id = ?",
                        (ts, dev_id),
                    )
                    self._conn.commit()
                    updated_at = ts
                return {
                    "accessToken": row[0] or "",
                    "refreshToken": row[1] or "",
                    "expiresAt": row[2],
                    "updatedAt": updated_at,
                }
            entry = self._sessions.get(dev_id)
            if entry is not None:
                self._sessions.move_to_end(dev_id)
                return dict(entry)
            return None

    def save(
        self,
        device_id: str,
        *,
        access_token: Optional[str] = None,
        refresh_token: Optional[str] = None,
        expires_at: Optional[str] = None,
        now: Optional[float] = None,
    ) -> dict[str, Any]:
        dev_id = normalize_device_id(device_id)
        if not dev_id:
            raise ValueError("device_id is required")
        ts = time.time() if now is None else float(now)
        norm_acc = normalize_stockbit_token(access_token) if access_token is not None else None
        norm_ref = normalize_stockbit_token(refresh_token) if refresh_token is not None else None
        with self._lock:
            existing: Optional[dict[str, Any]] = None
            if self._conn is not None:
                row = self._conn.execute(
                    "SELECT access_token, refresh_token, expires_at FROM stockbit_device_sessions WHERE device_id = ?",
                    (dev_id,),
                ).fetchone()
                if row:
                    existing = {"accessToken": row[0] or "", "refreshToken": row[1] or "", "expiresAt": row[2]}
            else:
                existing = self._sessions.get(dev_id)

            final_acc = norm_acc if norm_acc else (existing.get("accessToken", "") if existing else "")
            final_ref = norm_ref if norm_ref else (existing.get("refreshToken", "") if existing else "")
            final_exp = expires_at if expires_at is not None else (existing.get("expiresAt") if existing else None)
            record = {
                "accessToken": final_acc,
                "refreshToken": final_ref,
                "expiresAt": final_exp,
                "updatedAt": ts,
            }
            if self._conn is not None:
                self._conn.execute(
                    """
                    INSERT INTO stockbit_device_sessions (device_id, access_token, refresh_token, expires_at, updated_at)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT(device_id) DO UPDATE SET
                        access_token = excluded.access_token,
                        refresh_token = excluded.refresh_token,
                        expires_at = excluded.expires_at,
                        updated_at = excluded.updated_at
                    """,
                    (dev_id, final_acc, final_ref, final_exp, ts),
                )
                self._conn.execute(
                    """
                    DELETE FROM stockbit_device_sessions
                    WHERE device_id IN (
                        SELECT device_id FROM stockbit_device_sessions
                        ORDER BY updated_at DESC, rowid DESC
                        LIMIT -1 OFFSET ?
                    )
                    """,
                    (self._max_sessions,),
                )
                self._conn.commit()
                self._tighten_sqlite_permissions()
            else:
                self._sessions[dev_id] = record
                self._sessions.move_to_end(dev_id)
                while len(self._sessions) > self._max_sessions:
                    self._sessions.popitem(last=False)
            return dict(record)

    def delete(self, device_id: str) -> None:
        dev_id = normalize_device_id(device_id)
        if not dev_id:
            return
        with self._lock:
            if self._conn is not None:
                self._conn.execute("DELETE FROM stockbit_device_sessions WHERE device_id = ?", (dev_id,))
                self._conn.commit()
            else:
                self._sessions.pop(dev_id, None)

    def close(self) -> None:
        with self._lock:
            if self._conn is not None:
                self._conn.close()
                self._conn = None


class StockbitProvider:
    """Hardened on-demand Stockbit Exodus client with rate limiter, TTL cache, and circuit breaker."""

    def __init__(
        self,
        cache: Optional[TTLCache] = None,
        http_client: Optional[httpx.Client] = None,
        min_interval_sec: float = DEFAULT_MIN_INTERVAL_SEC,
        timeout_sec: float = DEFAULT_TIMEOUT_SEC,
        clock: Callable[[], float] = time.time,
        mono_clock: Callable[[], float] = time.monotonic,
        sleeper: Callable[[float], None] = time.sleep,
        session_sqlite_path: Optional[str] = None,
    ) -> None:
        self.cache = cache or TTLCache(default_ttl=TTL_BANDAR, max_entries=512)
        self._timeout_sec = float(timeout_sec)
        self._min_interval_sec = max(0.0, float(min_interval_sec))
        self._clock = clock
        self._mono_clock = mono_clock
        self._sleeper = sleeper

        self._client = http_client or httpx.Client(
            base_url=EXODUS_BASE_URL,
            trust_env=False,
            timeout=self._timeout_sec,
            headers={
                "Origin": STOCKBIT_ORIGIN,
                "Referer": STOCKBIT_REFERER,
                "User-Agent": STOCKBIT_USER_AGENT,
                "Accept": "application/json, text/plain, */*",
            },
        )
        self._owns_client = http_client is None

        self._state_lock = threading.Lock()
        self._http_lock = threading.Lock()
        self._refresh_lock = threading.Lock()
        self._recent_refreshes: dict[str, tuple[float, dict[str, Any]]] = {}
        self._last_live_call_mono: Optional[float] = None

        # RAM-only runtime token (never persisted to disk)
        self._runtime_token: str = ""

        # Per-device session store for optional STOCKBIT_SERVER_SESSION_MODE=true
        resolved_session_db = (
            session_sqlite_path
            if session_sqlite_path is not None
            else (os.getenv("STOCKBIT_SESSION_SQLITE_PATH", "").strip() or None)
        )
        self._device_sessions = _DeviceSessionStore(sqlite_path=resolved_session_db)

        # Circuit breaker & bounded per-token metadata
        self._circuit_state: str = CIRCUIT_CLOSED
        self._circuit_until_mono: float = 0.0
        self._expired_token_fps: OrderedDict[str, float] = OrderedDict()
        self._payment_required_fps: OrderedDict[str, tuple[float, str]] = OrderedDict()
        self._opaque_token_exp: OrderedDict[str, int] = OrderedDict()

    def close(self) -> None:
        self._device_sessions.close()
        if self._owns_client:
            self._client.close()

    def _record_expired_token_locked(self, token: str) -> None:
        fp = _token_fingerprint(normalize_stockbit_token(token))
        if not fp:
            return
        self._expired_token_fps[fp] = self._mono_clock()
        self._expired_token_fps.move_to_end(fp)
        while len(self._expired_token_fps) > 1024:
            self._expired_token_fps.popitem(last=False)

    def _record_payment_required_locked(
        self,
        token: str,
        cooldown_sec: float = COOLDOWN_PAYMENT_REQUIRED_SEC,
        message: str = "",
    ) -> None:
        fp = _token_fingerprint(normalize_stockbit_token(token))
        if not fp:
            return
        until_mono = self._mono_clock() + max(1.0, float(cooldown_sec))
        self._payment_required_fps[fp] = (until_mono, message)
        self._payment_required_fps.move_to_end(fp)
        while len(self._payment_required_fps) > 1024:
            self._payment_required_fps.popitem(last=False)

    def _clear_expired_token_locked(self, *tokens: Optional[str]) -> None:
        for tok in tokens:
            fp = _token_fingerprint(normalize_stockbit_token(tok))
            if fp:
                self._expired_token_fps.pop(fp, None)
                self._payment_required_fps.pop(fp, None)

    def _record_opaque_expiry_locked(self, token: Optional[str], expires_at: Optional[str]) -> None:
        norm = normalize_stockbit_token(token)
        if not norm:
            return
        if decode_jwt_exp(norm, now=self._clock())["parseable"]:
            return
        exp_epoch = _parse_expiry_epoch(expires_at)
        if exp_epoch is None or exp_epoch <= 0:
            return
        fp = _token_fingerprint(norm)
        if not fp:
            return
        self._opaque_token_exp[fp] = exp_epoch
        self._opaque_token_exp.move_to_end(fp)
        while len(self._opaque_token_exp) > 1024:
            self._opaque_token_exp.popitem(last=False)

    def _resolve_token_expiry(
        self,
        token: Optional[str],
        *,
        device_id: Optional[str] = None,
        expires_at_hint: Optional[str] = None,
    ) -> dict[str, Any]:
        """Resolve expiry for JWTs or known opaque refreshed tokens with valid expiresAt."""
        now_ts = self._clock()
        jwt_info = decode_jwt_exp(token, now=now_ts)
        if jwt_info["parseable"]:
            return jwt_info
        norm = normalize_stockbit_token(token)
        if not norm:
            return jwt_info
        exp_epoch = _parse_expiry_epoch(expires_at_hint)
        if exp_epoch is None:
            fp = _token_fingerprint(norm)
            if fp:
                with self._state_lock:
                    exp_epoch = self._opaque_token_exp.get(fp)
        if exp_epoch is None and device_id:
            sess = self._device_sessions.get(device_id)
            if (
                sess
                and normalize_stockbit_token(sess.get("accessToken")) == norm
                and sess.get("expiresAt")
            ):
                exp_epoch = _parse_expiry_epoch(sess.get("expiresAt"))
        if exp_epoch is not None and exp_epoch > 0:
            remaining = int(exp_epoch - now_ts)
            expires_at_iso = (
                datetime.fromtimestamp(exp_epoch, tz=timezone.utc)
                .isoformat(timespec="seconds")
                .replace("+00:00", "Z")
            )
            return {
                "parseable": True,
                "exp": exp_epoch,
                "expiresAt": expires_at_iso,
                "expiresInSeconds": max(0, remaining),
                "expired": remaining <= 0,
            }
        return jwt_info

    # ------------------------------------------------------------------
    # Token Management (RAM-only, no disk storage, no auto-refresh)
    # ------------------------------------------------------------------

    def _resolve_token(
        self,
        header_token: Optional[str] = None,
        *,
        device_id: Optional[str] = None,
        server_session_mode: Optional[bool] = None,
        has_explicit_refresh: bool = False,
    ) -> tuple[str, str]:
        hdr = normalize_stockbit_token(header_token)
        server_mode = is_server_session_mode() if server_session_mode is None else bool(server_session_mode)
        dev_id = normalize_device_id(device_id)

        if server_mode:
            if hdr:
                if dev_id:
                    self._device_sessions.save(dev_id, access_token=hdr, now=self._clock())
                    return hdr, "device_session"
                return hdr, "header"
            if dev_id:
                sess = self._device_sessions.get(dev_id)
                if sess and sess.get("accessToken"):
                    return str(sess["accessToken"]), "device_session"
            # Strict isolation in server session mode: never fall back to global runtime/env tokens
            return "", "none"

        if hdr:
            return hdr, "header"
        if has_explicit_refresh:
            # Strict isolation: when caller explicitly passes X-Stockbit-Refresh-Token without
            # X-Stockbit-Token, never fall back to global runtime/env tokens.
            return "", "none"
        with self._state_lock:
            runtime = self._runtime_token
        if runtime:
            return runtime, "runtime"
        env_tok = normalize_stockbit_token(os.getenv("STOCKBIT_ACCESS_TOKEN", ""))
        if env_tok:
            return env_tok, "env"
        return "", "none"

    def _resolve_refresh_token(
        self,
        refresh_token: Optional[str] = None,
        *,
        device_id: Optional[str] = None,
        server_session_mode: Optional[bool] = None,
    ) -> tuple[str, bool]:
        """Return (normalized_refresh_token, caller_explicit).

        NEVER falls back to any env or global refresh token.
        In server-session mode with X-Device-Id, may use the device's own stored refresh token.
        """
        norm_refresh = normalize_stockbit_token(refresh_token)
        server_mode = is_server_session_mode() if server_session_mode is None else bool(server_session_mode)
        dev_id = normalize_device_id(device_id)
        if norm_refresh:
            if server_mode and dev_id:
                self._device_sessions.save(dev_id, refresh_token=norm_refresh, now=self._clock())
            return norm_refresh, True
        if server_mode and dev_id:
            sess = self._device_sessions.get(dev_id)
            if sess and sess.get("refreshToken"):
                return str(sess["refreshToken"]), False
        return "", False

    def set_device_session(
        self,
        device_id: str,
        access_token: Optional[str] = None,
        refresh_token: Optional[str] = None,
        expires_at: Optional[str] = None,
    ) -> dict[str, Any]:
        dev_id = normalize_device_id(device_id)
        if not dev_id:
            raise ValueError("X-Device-Id wajib diisi pada STOCKBIT_SERVER_SESSION_MODE=true")
        self._device_sessions.save(
            dev_id,
            access_token=access_token,
            refresh_token=refresh_token,
            expires_at=expires_at,
            now=self._clock(),
        )
        with self._state_lock:
            self._clear_expired_token_locked(access_token, refresh_token)
            if access_token and expires_at:
                self._record_opaque_expiry_locked(access_token, expires_at)
        return self.get_status(device_id=dev_id, force_ephemeral=False, allow_refresh=False)

    def clear_device_session(self, device_id: str) -> dict[str, Any]:
        dev_id = normalize_device_id(device_id)
        if dev_id:
            self._device_sessions.delete(dev_id)
        return self.get_status(device_id=dev_id, force_ephemeral=False, allow_refresh=False)

    def set_runtime_token(self, access_token: str) -> dict[str, Any]:
        norm = normalize_stockbit_token(access_token)
        with self._state_lock:
            self._runtime_token = norm
            self._clear_expired_token_locked(norm)
        return self.get_status(force_ephemeral=True)

    def clear_runtime_token(self) -> dict[str, Any]:
        with self._state_lock:
            old_tok = self._runtime_token
            self._runtime_token = ""
            if old_tok:
                self._clear_expired_token_locked(old_tok)
        return self.get_status(force_ephemeral=True)

    # ------------------------------------------------------------------
    # Circuit Breaker & Status
    # ------------------------------------------------------------------

    def _circuit_snapshot_locked(self, token: str) -> tuple[str, int]:
        now_mono = self._mono_clock()
        if self._circuit_state in {CIRCUIT_CLOUDFLARE_CHALLENGE, CIRCUIT_RATE_LIMITED}:
            remaining = self._circuit_until_mono - now_mono
            if remaining <= 0:
                self._circuit_state = CIRCUIT_CLOSED
                self._circuit_until_mono = 0.0
            else:
                return self._circuit_state, max(1, int(math.ceil(remaining)))
        fp = _token_fingerprint(normalize_stockbit_token(token))
        if fp and fp in self._expired_token_fps:
            return CIRCUIT_TOKEN_EXPIRED, 0
        if fp and fp in self._payment_required_fps:
            until_mono, _ = self._payment_required_fps[fp]
            remaining = until_mono - now_mono
            if remaining <= 0:
                self._payment_required_fps.pop(fp, None)
            else:
                return CIRCUIT_PAYMENT_REQUIRED, max(1, int(math.ceil(remaining)))
        return CIRCUIT_CLOSED, 0

    def _circuit_message_locked(self, token: str) -> Optional[str]:
        fp = _token_fingerprint(normalize_stockbit_token(token))
        if not fp:
            return None
        entry = self._payment_required_fps.get(fp)
        if entry is None:
            return None
        until_mono, message = entry
        if (until_mono - self._mono_clock()) <= 0:
            self._payment_required_fps.pop(fp, None)
            return None
        return message or None

    def _trip_circuit(
        self,
        state: str,
        cooldown_sec: float = 0.0,
        token: str = "",
        message: str = "",
    ) -> None:
        with self._state_lock:
            if state == CIRCUIT_TOKEN_EXPIRED:
                self._record_expired_token_locked(token)
                return
            if state == CIRCUIT_PAYMENT_REQUIRED:
                self._record_payment_required_locked(
                    token,
                    cooldown_sec=cooldown_sec or COOLDOWN_PAYMENT_REQUIRED_SEC,
                    message=message,
                )
                return
            self._circuit_state = state
            if cooldown_sec > 0:
                self._circuit_until_mono = self._mono_clock() + cooldown_sec
            else:
                self._circuit_until_mono = 0.0

    def refresh_access_token(
        self,
        refresh_token: str,
    ) -> tuple[Optional[dict[str, Any]], Optional[str]]:
        """Single-flight locked POST /login/refresh to rotate Stockbit access/refresh tokens.

        Never persists tokens to disk and never logs raw tokens.
        Respects 3-state circuit breaker (401 -> TOKEN_EXPIRED, 403 cf-mitigated -> CLOUDFLARE_CHALLENGE,
        429/5xx -> RATE_LIMITED). Coalesces concurrent/duplicate refresh calls for the same refresh
        token within RECENT_REFRESH_TTL_SEC so one-time refresh tokens are never double-spent.
        """
        norm_refresh = normalize_stockbit_token(refresh_token)
        if not norm_refresh:
            return None, "REFRESH_TOKEN_MISSING"

        rfp = _token_fingerprint(norm_refresh)
        with self._refresh_lock:
            now_mono = self._mono_clock()
            # Prune expired coalescing entries
            stale_keys = [
                k for k, (ts, _) in self._recent_refreshes.items()
                if (now_mono - ts) >= RECENT_REFRESH_TTL_SEC
            ]
            for k in stale_keys:
                self._recent_refreshes.pop(k, None)

            cached_entry = self._recent_refreshes.get(rfp)
            if cached_entry is not None:
                return dict(cached_entry[1]), None

            with self._state_lock:
                c_state, _ = self._circuit_snapshot_locked(norm_refresh)
            if c_state != CIRCUIT_CLOSED:
                return None, c_state

            with self._http_lock:
                with self._state_lock:
                    c_state, _ = self._circuit_snapshot_locked(norm_refresh)
                if c_state != CIRCUIT_CLOSED:
                    return None, c_state

                now_mono = self._mono_clock()
                if self._last_live_call_mono is not None and self._min_interval_sec > 0:
                    elapsed = now_mono - self._last_live_call_mono
                    if elapsed < self._min_interval_sec:
                        self._sleeper(self._min_interval_sec - elapsed)
                self._last_live_call_mono = self._mono_clock()

                url = f"{EXODUS_BASE_URL}/login/refresh"
                headers = {
                    "Authorization": f"Bearer {norm_refresh}",
                    "Origin": STOCKBIT_ORIGIN,
                    "Referer": STOCKBIT_REFERER,
                    "User-Agent": STOCKBIT_USER_AGENT,
                    "Accept": "application/json, text/plain, */*",
                }

                try:
                    resp = self._client.post(url, content=b"", headers=headers)
                except Exception as exc:
                    safe_err = redact_token(str(exc), norm_refresh)
                    logger.warning("Stockbit refresh request error: %s", safe_err)
                    return None, "NETWORK_ERROR"

            status_code = resp.status_code
            if status_code == 401:
                self._trip_circuit(CIRCUIT_TOKEN_EXPIRED, cooldown_sec=0.0, token=norm_refresh)
                logger.warning("Stockbit 401 Unauthorized on /login/refresh -> circuit TOKEN_EXPIRED")
                return None, CIRCUIT_TOKEN_EXPIRED

            if status_code == 403:
                cf_mitigated = resp.headers.get("cf-mitigated")
                if cf_mitigated:
                    self._trip_circuit(
                        CIRCUIT_CLOUDFLARE_CHALLENGE,
                        cooldown_sec=COOLDOWN_CLOUDFLARE_SEC,
                        token=norm_refresh,
                    )
                    logger.warning(
                        "Stockbit 403 Cloudflare challenge (%s) on /login/refresh -> circuit 30m",
                        redact_token(str(cf_mitigated), norm_refresh),
                    )
                    return None, CIRCUIT_CLOUDFLARE_CHALLENGE
                self._trip_circuit(CIRCUIT_TOKEN_EXPIRED, cooldown_sec=0.0, token=norm_refresh)
                logger.warning("Stockbit 403 Forbidden on /login/refresh -> circuit TOKEN_EXPIRED")
                return None, CIRCUIT_TOKEN_EXPIRED

            if status_code == 429 or 500 <= status_code < 600:
                self._trip_circuit(
                    CIRCUIT_RATE_LIMITED,
                    cooldown_sec=COOLDOWN_RATE_LIMIT_SEC,
                    token=norm_refresh,
                )
                logger.warning("Stockbit HTTP %s on /login/refresh -> circuit RATE_LIMITED 10m", status_code)
                return None, CIRCUIT_RATE_LIMITED

            if status_code != 200:
                upstream_msg = _extract_upstream_error_message(resp, norm_refresh)
                logger.warning(
                    "Stockbit unexpected HTTP %s on /login/refresh (%s)",
                    status_code,
                    upstream_msg or "no body",
                )
                return None, f"HTTP_{status_code}"

            try:
                body = resp.json()
                parsed = parse_refresh_response(body, now=self._clock())
            except Exception as exc:
                safe_err = redact_token(str(exc), norm_refresh)
                logger.warning("Stockbit invalid refresh response: %s", safe_err)
                return None, "INVALID_REFRESH_RESPONSE"

            with self._state_lock:
                self._clear_expired_token_locked(
                    norm_refresh,
                    parsed.get("accessToken"),
                    parsed.get("refreshToken"),
                )
                self._record_opaque_expiry_locked(
                    parsed.get("accessToken"),
                    parsed.get("expiresAt"),
                )

            if len(self._recent_refreshes) >= 32:
                oldest_key = min(self._recent_refreshes, key=lambda k: self._recent_refreshes[k][0])
                self._recent_refreshes.pop(oldest_key, None)
            self._recent_refreshes[rfp] = (self._mono_clock(), dict(parsed))
            return parsed, None

    def _needs_proactive_refresh(
        self,
        token: str,
        jwt_info: dict[str, Any],
        circuit_state: str,
    ) -> bool:
        if circuit_state in {
            CIRCUIT_CLOUDFLARE_CHALLENGE,
            CIRCUIT_RATE_LIMITED,
            CIRCUIT_PAYMENT_REQUIRED,
        }:
            return False
        if not token:
            return True
        if circuit_state == CIRCUIT_TOKEN_EXPIRED:
            return True
        if not jwt_info["parseable"] or jwt_info["expired"]:
            return True
        rem = jwt_info.get("expiresInSeconds")
        if rem is not None and rem <= REFRESH_EXPIRY_WINDOW_SEC:
            return True
        return False

    def _get_status_internal(
        self,
        header_token: Optional[str] = None,
        refresh_token: Optional[str] = None,
        *,
        access_token: Optional[str] = None,
        device_id: Optional[str] = None,
        force_ephemeral: Optional[bool] = None,
        allow_refresh: bool = True,
    ) -> tuple[dict[str, Any], bool]:
        server_mode = is_server_session_mode()
        dev_id = normalize_device_id(device_id)
        effective_header = access_token if access_token is not None else header_token
        effective_refresh, caller_explicit_refresh = self._resolve_refresh_token(
            refresh_token, device_id=dev_id, server_session_mode=server_mode
        )
        token, source = self._resolve_token(
            effective_header,
            device_id=dev_id,
            server_session_mode=server_mode,
            has_explicit_refresh=caller_explicit_refresh,
        )
        jwt_info = self._resolve_token_expiry(token, device_id=dev_id)
        with self._state_lock:
            circuit_state, retry_after = self._circuit_snapshot_locked(token)
            circuit_message = self._circuit_message_locked(token) if circuit_state == CIRCUIT_PAYMENT_REQUIRED else None

        refreshed_tokens: Optional[dict[str, Any]] = None
        did_refresh = False
        can_store_or_return_refresh = (not server_mode) or bool(dev_id)
        if (
            allow_refresh
            and can_store_or_return_refresh
            and effective_refresh
            and self._needs_proactive_refresh(token, jwt_info, circuit_state)
        ):
            did_refresh = True
            refreshed, _ = self.refresh_access_token(effective_refresh)
            if refreshed is not None:
                token = refreshed["accessToken"]
                if server_mode and dev_id:
                    self._device_sessions.save(
                        dev_id,
                        access_token=token,
                        refresh_token=refreshed.get("refreshToken") or effective_refresh,
                        expires_at=refreshed.get("expiresAt"),
                        now=self._clock(),
                    )
                    source = "device_session"
                    # Omit raw refreshedTokens in server-session mode
                    refreshed_tokens = None
                elif not server_mode and caller_explicit_refresh:
                    # Only return refreshedTokens when caller explicitly supplied refresh_token
                    refreshed_tokens = refreshed
                    if source == "none":
                        source = "header"
                jwt_info = self._resolve_token_expiry(
                    token,
                    device_id=dev_id,
                    expires_at_hint=refreshed.get("expiresAt"),
                )
                with self._state_lock:
                    circuit_state, retry_after = self._circuit_snapshot_locked(token)
                    circuit_message = (
                        self._circuit_message_locked(token)
                        if circuit_state == CIRCUIT_PAYMENT_REQUIRED
                        else None
                    )
            else:
                with self._state_lock:
                    circuit_state, retry_after = self._circuit_snapshot_locked(effective_refresh)
                    circuit_message = (
                        self._circuit_message_locked(effective_refresh)
                        if circuit_state == CIRCUIT_PAYMENT_REQUIRED
                        else None
                    )

        configured = bool(token)
        expires_at = jwt_info["expiresAt"]
        expires_in = jwt_info["expiresInSeconds"]
        if refreshed_tokens is not None and not jwt_info["parseable"]:
            expires_at = refreshed_tokens.get("expiresAt")
            expires_in = refreshed_tokens.get("expiresInSeconds")
            valid = configured and circuit_state != CIRCUIT_TOKEN_EXPIRED
        else:
            valid = (
                configured
                and jwt_info["parseable"]
                and (not jwt_info["expired"])
                and circuit_state != CIRCUIT_TOKEN_EXPIRED
            )
        ephemeral = (
            bool(force_ephemeral)
            if force_ephemeral is not None
            else (source in {"header", "runtime"})
        )
        result: dict[str, Any] = {
            "configured": configured,
            "valid": valid,
            "expiresAt": expires_at,
            "expiresInSeconds": expires_in,
            "circuitState": circuit_state,
            "retryAfterSeconds": retry_after,
            "ephemeral": ephemeral,
            "source": source,
            "message": circuit_message,
        }
        if refreshed_tokens is not None and not server_mode and caller_explicit_refresh:
            result["refreshedTokens"] = refreshed_tokens
        return result, did_refresh

    def get_status(
        self,
        header_token: Optional[str] = None,
        refresh_token: Optional[str] = None,
        *,
        access_token: Optional[str] = None,
        device_id: Optional[str] = None,
        force_ephemeral: Optional[bool] = None,
        allow_refresh: bool = True,
    ) -> dict[str, Any]:
        result, _ = self._get_status_internal(
            header_token=header_token,
            refresh_token=refresh_token,
            access_token=access_token,
            device_id=device_id,
            force_ephemeral=force_ephemeral,
            allow_refresh=allow_refresh,
        )
        return result

    # ------------------------------------------------------------------
    # Rate-Limited Live HTTP Transport
    # ------------------------------------------------------------------

    def _request_json(
        self,
        path: str,
        token: str,
        params: Optional[dict[str, Any]] = None,
    ) -> tuple[Optional[dict[str, Any]], Optional[str]]:
        """Execute a single serialized, rate-limited GET against Exodus API.

        Returns (parsed_json, error_reason). Never logs or returns raw tokens.
        """
        with self._state_lock:
            c_state, _ = self._circuit_snapshot_locked(token)
            c_msg = self._circuit_message_locked(token) if c_state == CIRCUIT_PAYMENT_REQUIRED else None
        if c_state != CIRCUIT_CLOSED:
            return None, (f"{c_state}: {c_msg}" if c_msg else c_state)

        with self._http_lock:
            # Re-check circuit after acquiring lock
            with self._state_lock:
                c_state, _ = self._circuit_snapshot_locked(token)
                c_msg = self._circuit_message_locked(token) if c_state == CIRCUIT_PAYMENT_REQUIRED else None
            if c_state != CIRCUIT_CLOSED:
                return None, (f"{c_state}: {c_msg}" if c_msg else c_state)

            # Enforce >= min_interval_sec between live HTTP calls
            now_mono = self._mono_clock()
            if self._last_live_call_mono is not None and self._min_interval_sec > 0:
                elapsed = now_mono - self._last_live_call_mono
                if elapsed < self._min_interval_sec:
                    self._sleeper(self._min_interval_sec - elapsed)
            self._last_live_call_mono = self._mono_clock()

            url = path if path.startswith("http") else f"{EXODUS_BASE_URL}{path}"
            headers = {
                "Authorization": f"Bearer {token}",
                "Origin": STOCKBIT_ORIGIN,
                "Referer": STOCKBIT_REFERER,
                "User-Agent": STOCKBIT_USER_AGENT,
                "Accept": "application/json, text/plain, */*",
            }

            try:
                resp = self._client.get(url, params=params, headers=headers)
            except Exception as exc:
                safe_err = redact_token(str(exc), token)
                logger.warning("Stockbit request error on %s: %s", path, safe_err)
                return None, "NETWORK_ERROR"

        status_code = resp.status_code
        if status_code == 401:
            self._trip_circuit(CIRCUIT_TOKEN_EXPIRED, cooldown_sec=0.0, token=token)
            logger.warning("Stockbit 401 Unauthorized on %s -> circuit TOKEN_EXPIRED", path)
            return None, CIRCUIT_TOKEN_EXPIRED

        if status_code == 402:
            upstream_msg = _extract_upstream_error_message(resp, token)
            display_msg = (
                f"Stockbit 402 Payment Required: {upstream_msg}"
                if upstream_msg
                else "Stockbit 402 Payment Required: Akun Stockbit butuh akses Pro / RDN aktif untuk data ini."
            )
            self._trip_circuit(
                CIRCUIT_PAYMENT_REQUIRED,
                cooldown_sec=COOLDOWN_PAYMENT_REQUIRED_SEC,
                token=token,
                message=display_msg,
            )
            logger.warning(
                "Stockbit 402 Payment Required on %s -> circuit PAYMENT_REQUIRED 15m (%s)",
                path,
                upstream_msg or "no body",
            )
            return None, f"{CIRCUIT_PAYMENT_REQUIRED}: {upstream_msg}" if upstream_msg else CIRCUIT_PAYMENT_REQUIRED

        if status_code == 403:
            cf_mitigated = resp.headers.get("cf-mitigated")
            if cf_mitigated:
                self._trip_circuit(
                    CIRCUIT_CLOUDFLARE_CHALLENGE,
                    cooldown_sec=COOLDOWN_CLOUDFLARE_SEC,
                    token=token,
                )
                logger.warning(
                    "Stockbit 403 Cloudflare challenge (%s) on %s -> circuit 30m",
                    redact_token(str(cf_mitigated), token),
                    path,
                )
                return None, CIRCUIT_CLOUDFLARE_CHALLENGE
            self._trip_circuit(CIRCUIT_TOKEN_EXPIRED, cooldown_sec=0.0, token=token)
            logger.warning("Stockbit 403 Forbidden on %s -> circuit TOKEN_EXPIRED", path)
            return None, CIRCUIT_TOKEN_EXPIRED

        if status_code == 429 or 500 <= status_code < 600:
            self._trip_circuit(
                CIRCUIT_RATE_LIMITED,
                cooldown_sec=COOLDOWN_RATE_LIMIT_SEC,
                token=token,
            )
            logger.warning("Stockbit HTTP %s on %s -> circuit RATE_LIMITED 10m", status_code, path)
            return None, CIRCUIT_RATE_LIMITED

        if status_code != 200:
            upstream_msg = _extract_upstream_error_message(resp, token)
            logger.warning(
                "Stockbit unexpected HTTP %s on %s (%s)",
                status_code,
                path,
                upstream_msg or "no body",
            )
            return None, f"HTTP_{status_code}"

        try:
            body = resp.json()
        except Exception as exc:
            logger.warning("Stockbit invalid JSON on %s: %s", path, redact_token(str(exc), token))
            return None, "INVALID_JSON"

        if not isinstance(body, dict):
            return None, "INVALID_JSON"
        return body, None

    # ------------------------------------------------------------------
    # Individual Read-Only Routes (with TTL Cache)
    # ------------------------------------------------------------------

    def _validate_fetch_token(
        self,
        header_token: Optional[str] = None,
        *,
        device_id: Optional[str] = None,
    ) -> tuple[Optional[str], Optional[str]]:
        """Validate caller's Stockbit token BEFORE serving shared cache or hitting upstream."""
        token, _ = self._resolve_token(header_token, device_id=device_id)
        if not token:
            return None, "TOKEN_MISSING"
        token_info = self._resolve_token_expiry(token, device_id=device_id)
        if not token_info["parseable"] or token_info["expired"]:
            return None, CIRCUIT_TOKEN_EXPIRED
        with self._state_lock:
            c_state, _ = self._circuit_snapshot_locked(token)
            c_msg = self._circuit_message_locked(token) if c_state == CIRCUIT_PAYMENT_REQUIRED else None
        if c_state == CIRCUIT_TOKEN_EXPIRED:
            return None, CIRCUIT_TOKEN_EXPIRED
        if c_state == CIRCUIT_PAYMENT_REQUIRED:
            return None, (c_msg or CIRCUIT_PAYMENT_REQUIRED)
        return token, None

    def fetch_bandar(
        self,
        ticker: str,
        header_token: Optional[str] = None,
        *,
        device_id: Optional[str] = None,
    ) -> tuple[Optional[dict[str, Any]], Optional[str]]:
        token, tok_err = self._validate_fetch_token(header_token, device_id=device_id)
        if tok_err or not token:
            return None, tok_err or "TOKEN_MISSING"

        symbol = normalize_stockbit_symbol(ticker)
        cache_key = f"stockbit:bandar:{symbol}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached, None

        params = {
            "transaction_type": "TRANSACTION_TYPE_NET",
            "market_board": "MARKET_BOARD_REGULER",
            "investor_type": "INVESTOR_TYPE_ALL",
            "limit": 100,
            "period": "BROKER_SUMMARY_PERIOD_LATEST",
        }
        body, err = self._request_json(f"/marketdetectors/{symbol}", token=token, params=params)
        if err or body is None:
            return None, err

        parsed = parse_market_detectors(body)
        self.cache.set(cache_key, parsed, ttl=TTL_BANDAR)
        return parsed, None

    def fetch_orderbook(
        self,
        ticker: str,
        header_token: Optional[str] = None,
        *,
        device_id: Optional[str] = None,
    ) -> tuple[Optional[dict[str, Any]], Optional[str]]:
        token, tok_err = self._validate_fetch_token(header_token, device_id=device_id)
        if tok_err or not token:
            return None, tok_err or "TOKEN_MISSING"

        symbol = normalize_stockbit_symbol(ticker)
        cache_key = f"stockbit:orderbook:{symbol}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached, None

        body, err = self._request_json(
            f"/company-price-feed/v2/orderbook/companies/{symbol}",
            token=token,
        )
        if err or body is None:
            return None, err

        parsed = parse_orderbook(body)
        ttl = TTL_ORDERBOOK_CLOSED if parsed.get("marketClosed") else TTL_ORDERBOOK_LIVE
        self.cache.set(cache_key, parsed, ttl=ttl)
        return parsed, None

    def fetch_keystats(
        self,
        ticker: str,
        header_token: Optional[str] = None,
        *,
        device_id: Optional[str] = None,
    ) -> tuple[Optional[dict[str, Optional[float]]], Optional[str]]:
        token, tok_err = self._validate_fetch_token(header_token, device_id=device_id)
        if tok_err or not token:
            return None, tok_err or "TOKEN_MISSING"

        symbol = normalize_stockbit_symbol(ticker)
        cache_key = f"stockbit:keystats:{symbol}"
        cached = self.cache.get(cache_key)
        if cached is not None:
            return cached, None

        body, err = self._request_json(
            f"/keystats/ratio/v1/{symbol}",
            token=token,
        )
        if err or body is None:
            return None, err

        parsed = parse_keystats(body)
        self.cache.set(cache_key, parsed, ttl=TTL_KEYSTATS)
        return parsed, None

    # ------------------------------------------------------------------
    # Combined On-Demand Enrichment (Non-Breaking)
    # ------------------------------------------------------------------

    def _try_reactive_refresh(
        self,
        err: Optional[str],
        norm_refresh: str,
        did_refresh: bool,
        *,
        can_refresh: bool = True,
    ) -> tuple[Optional[dict[str, Any]], bool]:
        """If upstream returned 401 (TOKEN_EXPIRED) and we haven't refreshed yet, refresh once."""
        if err == CIRCUIT_TOKEN_EXPIRED and can_refresh and norm_refresh and not did_refresh:
            refreshed, _ = self.refresh_access_token(norm_refresh)
            if refreshed is not None:
                return refreshed, True
            return None, True
        return None, did_refresh

    def _apply_reactive_refresh(
        self,
        new_refreshed: dict[str, Any],
        *,
        effective_refresh: str,
        caller_explicit_refresh: bool,
        server_mode: bool,
        dev_id: str,
    ) -> tuple[Optional[dict[str, Any]], Optional[str]]:
        """Persist rotated tokens to device session if server_mode; only expose refreshedTokens if ephemeral + explicit."""
        active_token = new_refreshed["accessToken"]
        if server_mode and dev_id:
            self._device_sessions.save(
                dev_id,
                access_token=active_token,
                refresh_token=new_refreshed.get("refreshToken") or effective_refresh,
                expires_at=new_refreshed.get("expiresAt"),
                now=self._clock(),
            )
            return None, None
        if not server_mode and caller_explicit_refresh:
            return new_refreshed, active_token
        return None, active_token

    def get_bandar_with_refresh(
        self,
        ticker: str,
        header_token: Optional[str] = None,
        refresh_token: Optional[str] = None,
        *,
        access_token: Optional[str] = None,
        device_id: Optional[str] = None,
    ) -> dict[str, Any]:
        symbol = normalize_stockbit_symbol(ticker)
        server_mode = is_server_session_mode()
        dev_id = normalize_device_id(device_id)
        can_refresh = (not server_mode) or bool(dev_id)
        effective_header = access_token if access_token is not None else header_token
        effective_refresh, caller_explicit_refresh = self._resolve_refresh_token(
            refresh_token, device_id=dev_id, server_session_mode=server_mode
        )

        status_info, did_refresh = self._get_status_internal(
            header_token=effective_header,
            refresh_token=refresh_token,
            device_id=dev_id,
        )
        refreshed_tokens: Optional[dict[str, Any]] = status_info.pop("refreshedTokens", None)
        active_token = None if (server_mode and dev_id) else (refreshed_tokens["accessToken"] if refreshed_tokens else effective_header)

        def _early_return(reason_str: str) -> dict[str, Any]:
            out: dict[str, Any] = {
                "ticker": symbol,
                "available": False,
                "reason": reason_str,
                "status": status_info,
                "bandar": None,
                "overlayWarning": None,
            }
            if refreshed_tokens is not None and not server_mode and caller_explicit_refresh:
                out["refreshedTokens"] = refreshed_tokens
            return out

        if not status_info["configured"]:
            return _early_return("TOKEN_MISSING")
        if status_info["circuitState"] != CIRCUIT_CLOSED:
            return _early_return(
                status_info.get("message") or status_info["circuitState"]
                if status_info["circuitState"] == CIRCUIT_PAYMENT_REQUIRED
                else status_info["circuitState"]
            )
        if not status_info["valid"]:
            return _early_return(CIRCUIT_TOKEN_EXPIRED)

        bandar, err = self.fetch_bandar(symbol, header_token=active_token, device_id=dev_id)
        if bandar is None:
            new_refreshed, did_refresh = self._try_reactive_refresh(
                err, effective_refresh, did_refresh, can_refresh=can_refresh
            )
            if new_refreshed is not None:
                refreshed_tokens, active_token = self._apply_reactive_refresh(
                    new_refreshed,
                    effective_refresh=effective_refresh,
                    caller_explicit_refresh=caller_explicit_refresh,
                    server_mode=server_mode,
                    dev_id=dev_id,
                )
                bandar, err = self.fetch_bandar(symbol, header_token=active_token, device_id=dev_id)

        final_status = self.get_status(header_token=active_token, device_id=dev_id, allow_refresh=False)
        bandar_reason: Optional[str] = None
        if bandar is None:
            if final_status.get("circuitState") == CIRCUIT_PAYMENT_REQUIRED:
                bandar_reason = final_status.get("message") or CIRCUIT_PAYMENT_REQUIRED
            else:
                bandar_reason = err or final_status.get("circuitState") or "UNAVAILABLE"
        result: dict[str, Any] = {
            "ticker": symbol,
            "available": bandar is not None,
            "reason": bandar_reason,
            "status": final_status,
            "bandar": bandar,
            "overlayWarning": compute_overlay_warning(bandar),
        }
        if refreshed_tokens is not None and not server_mode and caller_explicit_refresh:
            result["refreshedTokens"] = refreshed_tokens
        return result

    def get_orderbook_with_refresh(
        self,
        ticker: str,
        header_token: Optional[str] = None,
        refresh_token: Optional[str] = None,
        *,
        access_token: Optional[str] = None,
        device_id: Optional[str] = None,
    ) -> dict[str, Any]:
        symbol = normalize_stockbit_symbol(ticker)
        server_mode = is_server_session_mode()
        dev_id = normalize_device_id(device_id)
        can_refresh = (not server_mode) or bool(dev_id)
        effective_header = access_token if access_token is not None else header_token
        effective_refresh, caller_explicit_refresh = self._resolve_refresh_token(
            refresh_token, device_id=dev_id, server_session_mode=server_mode
        )

        status_info, did_refresh = self._get_status_internal(
            header_token=effective_header,
            refresh_token=refresh_token,
            device_id=dev_id,
        )
        refreshed_tokens: Optional[dict[str, Any]] = status_info.pop("refreshedTokens", None)
        active_token = None if (server_mode and dev_id) else (refreshed_tokens["accessToken"] if refreshed_tokens else effective_header)

        def _early_return(reason_str: str) -> dict[str, Any]:
            out: dict[str, Any] = {
                "ticker": symbol,
                "available": False,
                "reason": reason_str,
                "status": status_info,
                "orderbook": None,
            }
            if refreshed_tokens is not None and not server_mode and caller_explicit_refresh:
                out["refreshedTokens"] = refreshed_tokens
            return out

        if not status_info["configured"]:
            return _early_return("TOKEN_MISSING")
        if status_info["circuitState"] != CIRCUIT_CLOSED:
            return _early_return(
                status_info.get("message") or status_info["circuitState"]
                if status_info["circuitState"] == CIRCUIT_PAYMENT_REQUIRED
                else status_info["circuitState"]
            )
        if not status_info["valid"]:
            return _early_return(CIRCUIT_TOKEN_EXPIRED)

        ob, err = self.fetch_orderbook(symbol, header_token=active_token, device_id=dev_id)
        if ob is None:
            new_refreshed, did_refresh = self._try_reactive_refresh(
                err, effective_refresh, did_refresh, can_refresh=can_refresh
            )
            if new_refreshed is not None:
                refreshed_tokens, active_token = self._apply_reactive_refresh(
                    new_refreshed,
                    effective_refresh=effective_refresh,
                    caller_explicit_refresh=caller_explicit_refresh,
                    server_mode=server_mode,
                    dev_id=dev_id,
                )
                ob, err = self.fetch_orderbook(symbol, header_token=active_token, device_id=dev_id)

        final_status = self.get_status(header_token=active_token, device_id=dev_id, allow_refresh=False)
        ob_reason: Optional[str] = None
        if ob is None:
            if final_status.get("circuitState") == CIRCUIT_PAYMENT_REQUIRED:
                ob_reason = final_status.get("message") or CIRCUIT_PAYMENT_REQUIRED
            else:
                ob_reason = err or final_status.get("circuitState") or "UNAVAILABLE"
        result: dict[str, Any] = {
            "ticker": symbol,
            "available": ob is not None,
            "reason": ob_reason,
            "status": final_status,
            "orderbook": ob,
        }
        if refreshed_tokens is not None and not server_mode and caller_explicit_refresh:
            result["refreshedTokens"] = refreshed_tokens
        return result

    def get_enrichment(
        self,
        ticker: str,
        header_token: Optional[str] = None,
        refresh_token: Optional[str] = None,
        *,
        access_token: Optional[str] = None,
        device_id: Optional[str] = None,
    ) -> dict[str, Any]:
        symbol = normalize_stockbit_symbol(ticker)
        server_mode = is_server_session_mode()
        dev_id = normalize_device_id(device_id)
        can_refresh = (not server_mode) or bool(dev_id)
        effective_header = access_token if access_token is not None else header_token
        effective_refresh, caller_explicit_refresh = self._resolve_refresh_token(
            refresh_token, device_id=dev_id, server_session_mode=server_mode
        )

        status_info, did_refresh = self._get_status_internal(
            header_token=effective_header,
            refresh_token=refresh_token,
            device_id=dev_id,
        )
        refreshed_tokens: Optional[dict[str, Any]] = status_info.pop("refreshedTokens", None)
        active_token = None if (server_mode and dev_id) else (refreshed_tokens["accessToken"] if refreshed_tokens else effective_header)

        def _early_return(reason_str: str) -> dict[str, Any]:
            out: dict[str, Any] = {
                "ticker": symbol,
                "available": False,
                "reason": reason_str,
                "status": status_info,
                "bandar": None,
                "orderbook": None,
                "keystats": None,
                "overlayWarning": None,
            }
            if refreshed_tokens is not None and not server_mode and caller_explicit_refresh:
                out["refreshedTokens"] = refreshed_tokens
            return out

        if not status_info["configured"]:
            return _early_return("TOKEN_MISSING")

        if status_info["circuitState"] != CIRCUIT_CLOSED:
            return _early_return(
                status_info.get("message") or status_info["circuitState"]
                if status_info["circuitState"] == CIRCUIT_PAYMENT_REQUIRED
                else status_info["circuitState"]
            )

        if not status_info["valid"]:
            return _early_return(CIRCUIT_TOKEN_EXPIRED)

        bandar, err_bandar = self.fetch_bandar(symbol, header_token=active_token, device_id=dev_id)
        if bandar is None:
            new_refreshed, did_refresh = self._try_reactive_refresh(
                err_bandar, effective_refresh, did_refresh, can_refresh=can_refresh
            )
            if new_refreshed is not None:
                refreshed_tokens, active_token = self._apply_reactive_refresh(
                    new_refreshed,
                    effective_refresh=effective_refresh,
                    caller_explicit_refresh=caller_explicit_refresh,
                    server_mode=server_mode,
                    dev_id=dev_id,
                )
                bandar, err_bandar = self.fetch_bandar(symbol, header_token=active_token, device_id=dev_id)

        orderbook: Optional[dict[str, Any]] = None
        keystats: Optional[dict[str, Optional[float]]] = None
        err_ob: Optional[str] = None
        err_ks: Optional[str] = None

        # Short-circuit remaining calls if circuit tripped
        post_bandar_status = self.get_status(header_token=active_token, device_id=dev_id, allow_refresh=False)
        if post_bandar_status["circuitState"] == CIRCUIT_CLOSED:
            orderbook, err_ob = self.fetch_orderbook(symbol, header_token=active_token, device_id=dev_id)
            if orderbook is None:
                new_refreshed, did_refresh = self._try_reactive_refresh(
                    err_ob, effective_refresh, did_refresh, can_refresh=can_refresh
                )
                if new_refreshed is not None:
                    refreshed_tokens, active_token = self._apply_reactive_refresh(
                        new_refreshed,
                        effective_refresh=effective_refresh,
                        caller_explicit_refresh=caller_explicit_refresh,
                        server_mode=server_mode,
                        dev_id=dev_id,
                    )
                    orderbook, err_ob = self.fetch_orderbook(symbol, header_token=active_token, device_id=dev_id)

        post_ob_status = self.get_status(header_token=active_token, device_id=dev_id, allow_refresh=False)
        if post_ob_status["circuitState"] == CIRCUIT_CLOSED:
            keystats, err_ks = self.fetch_keystats(symbol, header_token=active_token, device_id=dev_id)
            if keystats is None:
                new_refreshed, did_refresh = self._try_reactive_refresh(
                    err_ks, effective_refresh, did_refresh, can_refresh=can_refresh
                )
                if new_refreshed is not None:
                    refreshed_tokens, active_token = self._apply_reactive_refresh(
                        new_refreshed,
                        effective_refresh=effective_refresh,
                        caller_explicit_refresh=caller_explicit_refresh,
                        server_mode=server_mode,
                        dev_id=dev_id,
                    )
                    keystats, err_ks = self.fetch_keystats(symbol, header_token=active_token, device_id=dev_id)

        final_status = self.get_status(header_token=active_token, device_id=dev_id, allow_refresh=False)
        available = any(item is not None for item in (bandar, orderbook, keystats))
        overlay_warning = compute_overlay_warning(bandar)

        reason: Optional[str] = None
        if not available:
            if final_status["circuitState"] == CIRCUIT_PAYMENT_REQUIRED:
                reason = final_status.get("message") or CIRCUIT_PAYMENT_REQUIRED
            elif final_status["circuitState"] != CIRCUIT_CLOSED:
                reason = final_status["circuitState"]
            else:
                reason = err_bandar or err_ob or err_ks or "UNAVAILABLE"

        result: dict[str, Any] = {
            "ticker": symbol,
            "available": available,
            "reason": reason,
            "status": final_status,
            "bandar": bandar,
            "orderbook": orderbook,
            "keystats": keystats,
            "overlayWarning": overlay_warning,
        }
        if refreshed_tokens is not None and not server_mode and caller_explicit_refresh:
            result["refreshedTokens"] = refreshed_tokens
        return result
