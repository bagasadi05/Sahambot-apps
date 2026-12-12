"""Persistent, chmod-0600 SQLite session store for background cron Stockbit tokens.

Keeps Fly.io cron auto-refreshed Stockbit tokens across machine auto-stops/restarts
WITHOUT enabling STOCKBIT_SERVER_SESSION_MODE (so Android clients using per-request
X-Stockbit-Token / X-Stockbit-Refresh-Token headers remain 100% unaffected).

Design guarantees:
- Stored in a dedicated chmod-0600 SQLite WAL file (never inside alpha.db so ML
  research snapshots never accidentally contain credentials).
- Keyed by a SHA-256 fingerprint of the current env (STOCKBIT_ACCESS_TOKEN,
  STOCKBIT_REFRESH_TOKEN) pair:
    * Same Fly secrets across restarts -> loads the latest rotated tokens from SQLite.
    * Updated Fly secrets -> fingerprint changes, so fresh env tokens take effect immediately.
- Never logs or returns raw token values in status payloads.
"""

from __future__ import annotations

import hashlib
import logging
import os
from pathlib import Path
from typing import Any, Optional

from alpha.db import DEFAULT_DB_PATH
from stockbit_parsers import decode_jwt_exp, normalize_stockbit_token
from stockbit_session import _DeviceSessionStore

log = logging.getLogger("alpha.stockbit_cron")

_DEFAULT_FILENAME = "stockbit_cron_session.db"


def resolve_cron_session_db_path(db_path: Optional[Path | str] = None) -> Path:
    """Resolve the dedicated chmod-0600 SQLite path for cron Stockbit tokens."""
    override = os.getenv("STOCKBIT_CRON_SESSION_SQLITE_PATH", "").strip()
    if override:
        return Path(override)
    base_alpha = Path(db_path) if db_path is not None else Path(os.getenv("ALPHA_DB_PATH", str(DEFAULT_DB_PATH)))
    return base_alpha.parent / _DEFAULT_FILENAME


def _env_seed_tokens() -> tuple[str, str]:
    acc = normalize_stockbit_token(os.getenv("STOCKBIT_ACCESS_TOKEN", ""))
    ref = normalize_stockbit_token(os.getenv("STOCKBIT_REFRESH_TOKEN", ""))
    return acc, ref


def _seed_key_for_env(env_access: str, env_refresh: str) -> Optional[str]:
    if not env_access and not env_refresh:
        return None
    digest = hashlib.sha256(f"{env_access}\n{env_refresh}".encode("utf-8")).hexdigest()[:24]
    return f"cron-{digest}"


def load_cron_stockbit_tokens(
    db_path: Optional[Path | str] = None,
) -> tuple[Optional[str], Optional[str], Optional[str]]:
    """Return (access_token, refresh_token, seed_key) for background cron runs.

    Prefers the latest rotated tokens persisted in SQLite for the current env seed
    fingerprint; falls back to raw env vars on first run or after Fly secrets change.
    """
    env_access, env_refresh = _env_seed_tokens()
    seed_key = _seed_key_for_env(env_access, env_refresh)
    if seed_key is None:
        return None, None, None

    session_path = resolve_cron_session_db_path(db_path)
    persisted: Optional[dict[str, Any]] = None
    if session_path.exists():
        store: Optional[_DeviceSessionStore] = None
        try:
            store = _DeviceSessionStore(sqlite_path=str(session_path), max_sessions=8)
            persisted = store.get(seed_key)
        except Exception as exc:
            log.warning("Failed reading cron Stockbit session store: %s", exc)
        finally:
            if store is not None:
                store.close()

    if persisted:
        acc = normalize_stockbit_token(persisted.get("accessToken")) or env_access
        ref = normalize_stockbit_token(persisted.get("refreshToken")) or env_refresh
        return (acc or None), (ref or None), seed_key

    return (env_access or None), (env_refresh or None), seed_key


def save_cron_stockbit_tokens(
    seed_key: Optional[str],
    *,
    access_token: Optional[str] = None,
    refresh_token: Optional[str] = None,
    expires_at: Optional[str] = None,
    db_path: Optional[Path | str] = None,
) -> bool:
    """Persist rotated cron Stockbit tokens into the dedicated chmod-0600 SQLite store."""
    if not seed_key:
        return False
    norm_acc = normalize_stockbit_token(access_token)
    norm_ref = normalize_stockbit_token(refresh_token)
    if not norm_acc and not norm_ref:
        return False

    session_path = resolve_cron_session_db_path(db_path)
    store: Optional[_DeviceSessionStore] = None
    try:
        store = _DeviceSessionStore(sqlite_path=str(session_path), max_sessions=8)
        store.save(
            seed_key,
            access_token=norm_acc or None,
            refresh_token=norm_ref or None,
            expires_at=expires_at,
        )
        return True
    except Exception as exc:
        log.warning("Failed saving cron Stockbit session store: %s", exc)
        return False
    finally:
        if store is not None:
            store.close()


def get_cron_stockbit_session_status(
    db_path: Optional[Path | str] = None,
    *,
    renewal_warn_hours: float = 36.0,
) -> dict[str, Any]:
    """Return safe, non-secret status metadata for the cron Stockbit session."""
    env_access, env_refresh = _env_seed_tokens()
    seed_key = _seed_key_for_env(env_access, env_refresh)
    if seed_key is None:
        return {
            "configured": False,
            "hasRefreshToken": False,
            "persisted": False,
            "accessExpiresAt": None,
            "accessValid": False,
            "refreshExpiresAt": None,
            "refreshValid": False,
            "refreshRemainingHours": None,
            "needsRenewalSoon": False,
        }

    session_path = resolve_cron_session_db_path(db_path)
    persisted: Optional[dict[str, Any]] = None
    if session_path.exists():
        store: Optional[_DeviceSessionStore] = None
        try:
            store = _DeviceSessionStore(sqlite_path=str(session_path), max_sessions=8)
            persisted = store.get(seed_key)
        except Exception:
            persisted = None
        finally:
            if store is not None:
                store.close()

    active_access = (
        normalize_stockbit_token(persisted.get("accessToken")) if persisted else ""
    ) or env_access
    active_refresh = (
        normalize_stockbit_token(persisted.get("refreshToken")) if persisted else ""
    ) or env_refresh

    acc_jwt = decode_jwt_exp(active_access) if active_access else {"parseable": False, "expired": True, "expiresAt": None}
    ref_jwt = decode_jwt_exp(active_refresh) if active_refresh else {"parseable": False, "expired": True, "expiresAt": None, "expiresInSeconds": None}

    access_expires_at = acc_jwt.get("expiresAt") or (persisted.get("expiresAt") if persisted else None)
    access_valid = bool(active_access and acc_jwt.get("parseable") and not acc_jwt.get("expired"))
    refresh_valid = bool(active_refresh and ref_jwt.get("parseable") and not ref_jwt.get("expired"))
    ref_rem_sec = ref_jwt.get("expiresInSeconds")
    refresh_remaining_hours = (
        round(max(0.0, float(ref_rem_sec)) / 3600.0, 1)
        if isinstance(ref_rem_sec, (int, float))
        else None
    )
    needs_renewal = bool(
        (active_refresh and (not refresh_valid or (refresh_remaining_hours is not None and refresh_remaining_hours <= renewal_warn_hours)))
        or (active_access and not active_refresh and not access_valid)
    )
    return {
        "configured": bool(active_access or active_refresh),
        "hasRefreshToken": bool(active_refresh),
        "persisted": bool(persisted),
        "accessExpiresAt": access_expires_at,
        "accessValid": access_valid,
        "refreshExpiresAt": ref_jwt.get("expiresAt"),
        "refreshValid": refresh_valid,
        "refreshRemainingHours": refresh_remaining_hours,
        "needsRenewalSoon": needs_renewal,
    }
