"""Pure parsing, normalization, JWT, and redaction helpers for Stockbit Exodus API."""

from __future__ import annotations

import base64
import hashlib
import json
import math
import os
import re
import time
from datetime import datetime, timezone
from typing import Any, Optional

_JWT_RE = re.compile(r"eyJ[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}")
_BEARER_RE = re.compile(r"(?i)(Bearer\s+)([A-Za-z0-9._\-+/=]{8,})")
_HEADER_TOKEN_RE = re.compile(r"(?i)(X-Stockbit-(?:Refresh-)?Token\s*[:=]\s*)([^\s,;\"']+)")

_NON_NUMERIC_TOKENS = {"", "-", "--", "n/a", "na", "null", "none", "nan", "inf", "-inf", "∞"}


def normalize_stockbit_token(raw_token: Optional[str]) -> str:
    """Normalize pasted Stockbit token (strip quotes, Authorization/Bearer prefixes, and whitespace)."""
    if not raw_token:
        return ""
    cleaned = str(raw_token).strip().strip('"\' `')
    if cleaned.lower().startswith("authorization:"):
        cleaned = cleaned[len("authorization:") :].strip().strip('"\' `')
    if cleaned.lower().startswith("bearer "):
        cleaned = cleaned[7:].strip().strip('"\' `')
    cleaned = re.sub(r"\s+", "", cleaned)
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


