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

from stockbit_parsers import (  # noqa: F401
    _BEARER_RE,
    _HEADER_TOKEN_RE,
    _JWT_RE,
    _NON_NUMERIC_TOKENS,
    _extract_accdist_label,
    _extract_upstream_error_message,
    _find_nested_string_key,
    _find_nested_token,
    _parse_expiry_epoch,
    _parse_strict_int,
    _parse_strict_number,
    _token_fingerprint,
    compute_overlay_warning,
    decode_jwt_exp,
    is_server_session_mode,
    normalize_device_id,
    normalize_stockbit_symbol,
    normalize_stockbit_token,
    parse_keystats,
    parse_market_detectors,
    parse_orderbook,
    parse_refresh_response,
    redact_token,
)
from stockbit_session import _DeviceSessionStore  # noqa: F401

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

    def _load_env_managed_session(self) -> tuple[str, str, Optional[str]]:
        """Load Fly.io/server env Stockbit session, preferring rotated tokens in stockbit_cron_session.db."""
        env_acc = normalize_stockbit_token(os.getenv("STOCKBIT_ACCESS_TOKEN", ""))
        env_ref = normalize_stockbit_token(os.getenv("STOCKBIT_REFRESH_TOKEN", ""))
        if not env_acc and not env_ref:
            return "", "", None
        try:
            from alpha.stockbit_cron_session import load_cron_stockbit_tokens

            acc, ref, seed_key = load_cron_stockbit_tokens()
            return normalize_stockbit_token(acc), normalize_stockbit_token(ref), seed_key
        except Exception as exc:
            logger.debug("Falling back to raw env Stockbit tokens: %s", exc)
            return env_acc, env_ref, None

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
        env_tok, _, _ = self._load_env_managed_session()
        if env_tok:
            return env_tok, "env"
        return "", "none"

    def _resolve_refresh_token(
        self,
        refresh_token: Optional[str] = None,
        *,
        device_id: Optional[str] = None,
        server_session_mode: Optional[bool] = None,
        header_token: Optional[str] = None,
    ) -> tuple[str, bool, Optional[str]]:
        """Return (normalized_refresh_token, caller_explicit, env_seed_key).

        - Explicit X-Stockbit-Refresh-Token: returns (token, True, None).
        - Server-session mode with X-Device-Id: returns device's own stored refresh token.
        - Default mode with NO client headers and NO runtime token: falls back to server env
          STOCKBIT_REFRESH_TOKEN (via stockbit_cron_session.db) with caller_explicit=False
          so rotated tokens are persisted server-side and NEVER echoed in JSON responses.
        """
        norm_refresh = normalize_stockbit_token(refresh_token)
        server_mode = is_server_session_mode() if server_session_mode is None else bool(server_session_mode)
        dev_id = normalize_device_id(device_id)
        if norm_refresh:
            if server_mode and dev_id:
                self._device_sessions.save(dev_id, refresh_token=norm_refresh, now=self._clock())
            return norm_refresh, True, None
        if server_mode and dev_id:
            sess = self._device_sessions.get(dev_id)
            if sess and sess.get("refreshToken"):
                return str(sess["refreshToken"]), False, None
            return "", False, None
        if not server_mode and not normalize_stockbit_token(header_token):
            with self._state_lock:
                has_runtime = bool(self._runtime_token)
            if not has_runtime:
                _, env_ref, seed_key = self._load_env_managed_session()
                if env_ref and seed_key:
                    return env_ref, False, seed_key
        return "", False, None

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
        effective_refresh, caller_explicit_refresh, env_seed_key = self._resolve_refresh_token(
            refresh_token,
            device_id=dev_id,
            server_session_mode=server_mode,
            header_token=effective_header,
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
        refresh_err: Optional[str] = None
        can_store_or_return_refresh = (not server_mode) or bool(dev_id)
        if (
            allow_refresh
            and can_store_or_return_refresh
            and effective_refresh
            and self._needs_proactive_refresh(token, jwt_info, circuit_state)
        ):
            did_refresh = True
            refreshed, refresh_err = self.refresh_access_token(effective_refresh)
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
                elif not server_mode and env_seed_key:
                    # Persist rotated server env token in chmod-0600 SQLite store; never echo raw tokens in JSON
                    try:
                        from alpha.stockbit_cron_session import save_cron_stockbit_tokens

                        save_cron_stockbit_tokens(
                            env_seed_key,
                            access_token=token,
                            refresh_token=refreshed.get("refreshToken") or effective_refresh,
                            expires_at=refreshed.get("expiresAt"),
                        )
                    except Exception as exc:
                        logger.warning("Failed persisting refreshed server env Stockbit token: %s", exc)
                    source = "env"
                    refreshed_tokens = None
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
                if not server_mode and env_seed_key and refresh_err in {
                    CIRCUIT_TOKEN_EXPIRED,
                    CIRCUIT_PAYMENT_REQUIRED,
                }:
                    try:
                        from alpha.stockbit_cron_session import record_cron_stockbit_error

                        record_cron_stockbit_error(env_seed_key, refresh_err)
                    except Exception:
                        pass
                with self._state_lock:
                    circuit_state, retry_after = self._circuit_snapshot_locked(effective_refresh)
                    circuit_message = (
                        self._circuit_message_locked(effective_refresh)
                        if circuit_state == CIRCUIT_PAYMENT_REQUIRED
                        else None
                    )
                if not circuit_message and refresh_err:
                    if refresh_err == CIRCUIT_TOKEN_EXPIRED:
                        circuit_message = (
                            "Refresh Token ditolak Stockbit (sesi terputus/terotasi di browser lain). "
                            "Login ulang Stockbit di tab Incognito lalu salin pasangan Access & Refresh Token baru."
                        )
                    elif refresh_err == CIRCUIT_CLOUDFLARE_CHALLENGE:
                        circuit_message = "Stockbit membatasi akses IP server sementara (Cloudflare). Coba lagi 30 menit."
                    else:
                        circuit_message = f"Gagal auto-refresh sesi Stockbit ({refresh_err})."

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
        env_seed_key: Optional[str] = None,
    ) -> tuple[Optional[dict[str, Any]], bool]:
        """If upstream returned 401 (TOKEN_EXPIRED) and we haven't refreshed yet, refresh once."""
        if err == CIRCUIT_TOKEN_EXPIRED and can_refresh and norm_refresh and not did_refresh:
            refreshed, refresh_err = self.refresh_access_token(norm_refresh)
            if refreshed is not None:
                return refreshed, True
            if env_seed_key and refresh_err in (CIRCUIT_TOKEN_EXPIRED, CIRCUIT_PAYMENT_REQUIRED):
                try:
                    from alpha.stockbit_cron_session import record_cron_stockbit_error

                    record_cron_stockbit_error(env_seed_key, refresh_err)
                except Exception as exc:
                    logger.warning("Failed recording reactive Stockbit revocation health: %s", exc)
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
        env_seed_key: Optional[str] = None,
    ) -> tuple[Optional[dict[str, Any]], Optional[str]]:
        """Persist rotated tokens to device/env session; only expose refreshedTokens if ephemeral + explicit."""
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
        if not server_mode and env_seed_key:
            saved = False
            try:
                from alpha.stockbit_cron_session import save_cron_stockbit_tokens

                saved = bool(
                    save_cron_stockbit_tokens(
                        env_seed_key,
                        access_token=active_token,
                        refresh_token=new_refreshed.get("refreshToken") or effective_refresh,
                        expires_at=new_refreshed.get("expiresAt"),
                    )
                )
            except Exception as exc:
                logger.warning("Failed persisting reactively refreshed server env Stockbit token: %s", exc)
            return (None, None) if saved else (None, active_token)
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
        effective_refresh, caller_explicit_refresh, env_seed_key = self._resolve_refresh_token(
            refresh_token,
            device_id=dev_id,
            server_session_mode=server_mode,
            header_token=effective_header,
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
                err, effective_refresh, did_refresh, can_refresh=can_refresh, env_seed_key=env_seed_key
            )
            if new_refreshed is not None:
                refreshed_tokens, active_token = self._apply_reactive_refresh(
                    new_refreshed,
                    effective_refresh=effective_refresh,
                    caller_explicit_refresh=caller_explicit_refresh,
                    server_mode=server_mode,
                    dev_id=dev_id,
                    env_seed_key=env_seed_key,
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
        effective_refresh, caller_explicit_refresh, env_seed_key = self._resolve_refresh_token(
            refresh_token,
            device_id=dev_id,
            server_session_mode=server_mode,
            header_token=effective_header,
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
                err, effective_refresh, did_refresh, can_refresh=can_refresh, env_seed_key=env_seed_key
            )
            if new_refreshed is not None:
                refreshed_tokens, active_token = self._apply_reactive_refresh(
                    new_refreshed,
                    effective_refresh=effective_refresh,
                    caller_explicit_refresh=caller_explicit_refresh,
                    server_mode=server_mode,
                    dev_id=dev_id,
                    env_seed_key=env_seed_key,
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
        include_keystats: bool = True,
    ) -> dict[str, Any]:
        symbol = normalize_stockbit_symbol(ticker)
        server_mode = is_server_session_mode()
        dev_id = normalize_device_id(device_id)
        can_refresh = (not server_mode) or bool(dev_id)
        effective_header = access_token if access_token is not None else header_token
        effective_refresh, caller_explicit_refresh, env_seed_key = self._resolve_refresh_token(
            refresh_token,
            device_id=dev_id,
            server_session_mode=server_mode,
            header_token=effective_header,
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
                err_bandar, effective_refresh, did_refresh, can_refresh=can_refresh, env_seed_key=env_seed_key
            )
            if new_refreshed is not None:
                refreshed_tokens, active_token = self._apply_reactive_refresh(
                    new_refreshed,
                    effective_refresh=effective_refresh,
                    caller_explicit_refresh=caller_explicit_refresh,
                    server_mode=server_mode,
                    dev_id=dev_id,
                    env_seed_key=env_seed_key,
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
                    err_ob, effective_refresh, did_refresh, can_refresh=can_refresh, env_seed_key=env_seed_key
                )
                if new_refreshed is not None:
                    refreshed_tokens, active_token = self._apply_reactive_refresh(
                        new_refreshed,
                        effective_refresh=effective_refresh,
                        caller_explicit_refresh=caller_explicit_refresh,
                        server_mode=server_mode,
                        dev_id=dev_id,
                        env_seed_key=env_seed_key,
                    )
                    orderbook, err_ob = self.fetch_orderbook(symbol, header_token=active_token, device_id=dev_id)

        if include_keystats:
            post_ob_status = self.get_status(header_token=active_token, device_id=dev_id, allow_refresh=False)
            if post_ob_status["circuitState"] == CIRCUIT_CLOSED:
                keystats, err_ks = self.fetch_keystats(symbol, header_token=active_token, device_id=dev_id)
                if keystats is None:
                    new_refreshed, did_refresh = self._try_reactive_refresh(
                        err_ks, effective_refresh, did_refresh, can_refresh=can_refresh, env_seed_key=env_seed_key
                    )
                    if new_refreshed is not None:
                        refreshed_tokens, active_token = self._apply_reactive_refresh(
                            new_refreshed,
                            effective_refresh=effective_refresh,
                            caller_explicit_refresh=caller_explicit_refresh,
                            server_mode=server_mode,
                            dev_id=dev_id,
                            env_seed_key=env_seed_key,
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
