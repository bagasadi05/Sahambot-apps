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

from datetime import datetime, timedelta, timezone
import hashlib
import json
import logging
import os
from pathlib import Path
import sqlite3
from typing import Any, Optional

from alpha.db import DEFAULT_DB_PATH
from stockbit_parsers import decode_jwt_exp, normalize_stockbit_token
from stockbit_session import _DeviceSessionStore

log = logging.getLogger("alpha.stockbit_cron")
WIB_TZ = timezone(timedelta(hours=7))

_DEFAULT_FILENAME = "stockbit_cron_session.db"
_REVOCATION_REASONS = frozenset({"TOKEN_EXPIRED", "PAYMENT_REQUIRED", "401", "402"})

_HEALTH_SCHEMA_SQL = """
CREATE TABLE IF NOT EXISTS cron_session_health (
    seed_key TEXT PRIMARY KEY,
    revoked INTEGER NOT NULL DEFAULT 0,
    last_error TEXT,
    last_error_at TEXT,
    last_success_at TEXT,
    updated_at TEXT NOT NULL
);
"""


def resolve_cron_session_db_path(db_path: Optional[Path | str] = None) -> Path:
    """Resolve the dedicated chmod-0600 SQLite path for cron Stockbit tokens."""
    override = os.getenv("STOCKBIT_CRON_SESSION_SQLITE_PATH", "").strip()
    if override:
        return Path(override)
    base_alpha = Path(db_path) if db_path is not None else Path(os.getenv("ALPHA_DB_PATH", str(DEFAULT_DB_PATH)))
    return base_alpha.parent / _DEFAULT_FILENAME


def _tighten_perms(session_path: Path) -> None:
    for suffix in ("", "-wal", "-shm"):
        p = Path(f"{session_path}{suffix}")
        if p.exists():
            try:
                os.chmod(p, 0o600)
            except OSError:
                pass


def _open_health_conn(session_path: Path) -> sqlite3.Connection:
    session_path.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(str(session_path), timeout=5.0)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode=WAL;")
    conn.execute("PRAGMA busy_timeout=5000;")
    conn.executescript(_HEALTH_SCHEMA_SQL)
    conn.commit()
    _tighten_perms(session_path)
    return conn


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


def record_cron_stockbit_error(
    seed_key: Optional[str],
    reason: str,
    *,
    revoked: Optional[bool] = None,
    db_path: Optional[Path | str] = None,
) -> bool:
    """Persist a non-secret failure/revocation marker for the active cron seed_key."""
    if not seed_key:
        return False
    clean_reason = str(reason or "UNKNOWN").strip()[:120]
    is_revoked = (
        bool(revoked)
        if revoked is not None
        else any(tok in clean_reason.upper() for tok in _REVOCATION_REASONS)
    )
    now_iso = datetime.now(WIB_TZ).isoformat(timespec="seconds")
    session_path = resolve_cron_session_db_path(db_path)
    conn: Optional[sqlite3.Connection] = None
    try:
        conn = _open_health_conn(session_path)
        conn.execute(
            """
            INSERT INTO cron_session_health (seed_key, revoked, last_error, last_error_at, updated_at)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(seed_key) DO UPDATE SET
                revoked = excluded.revoked,
                last_error = excluded.last_error,
                last_error_at = excluded.last_error_at,
                updated_at = excluded.updated_at
            """,
            (seed_key, 1 if is_revoked else 0, clean_reason, now_iso, now_iso),
        )
        conn.commit()
        _tighten_perms(session_path)
        return True
    except Exception as exc:
        log.warning("Failed recording cron Stockbit error state: %s", exc)
        return False
    finally:
        if conn is not None:
            conn.close()


def record_cron_stockbit_success(
    seed_key: Optional[str],
    *,
    db_path: Optional[Path | str] = None,
) -> bool:
    """Clear revocation/error flags after a successful cron Stockbit fetch or rotation."""
    if not seed_key:
        return False
    now_iso = datetime.now(WIB_TZ).isoformat(timespec="seconds")
    session_path = resolve_cron_session_db_path(db_path)
    conn: Optional[sqlite3.Connection] = None
    try:
        conn = _open_health_conn(session_path)
        conn.execute(
            """
            INSERT INTO cron_session_health (seed_key, revoked, last_error, last_error_at, last_success_at, updated_at)
            VALUES (?, 0, NULL, NULL, ?, ?)
            ON CONFLICT(seed_key) DO UPDATE SET
                revoked = 0,
                last_error = NULL,
                last_error_at = NULL,
                last_success_at = excluded.last_success_at,
                updated_at = excluded.updated_at
            """,
            (seed_key, now_iso, now_iso),
        )
        conn.commit()
        _tighten_perms(session_path)
        return True
    except Exception as exc:
        log.warning("Failed recording cron Stockbit success state: %s", exc)
        return False
    finally:
        if conn is not None:
            conn.close()


def _read_cron_health(session_path: Path, seed_key: str) -> Optional[dict[str, Any]]:
    if not session_path.exists():
        return None
    conn: Optional[sqlite3.Connection] = None
    try:
        conn = sqlite3.connect(str(session_path), timeout=5.0)
        conn.row_factory = sqlite3.Row
        tbl = conn.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='cron_session_health'"
        ).fetchone()
        if not tbl:
            return None
        row = conn.execute(
            "SELECT revoked, last_error, last_error_at, last_success_at FROM cron_session_health WHERE seed_key=?",
            (seed_key,),
        ).fetchone()
        return dict(row) if row else None
    except Exception:
        return None
    finally:
        if conn is not None:
            conn.close()


def _infer_recent_live_scan_revocation(
    db_path: Optional[Path | str],
) -> tuple[bool, Optional[str], Optional[str]]:
    """Fallback check against recent LIVE_SCAN run_log when cron_session_health has no entry yet."""
    alpha_path = Path(db_path) if db_path is not None else Path(os.getenv("ALPHA_DB_PATH", str(DEFAULT_DB_PATH)))
    if not alpha_path.exists():
        return False, None, None
    conn: Optional[sqlite3.Connection] = None
    try:
        conn = sqlite3.connect(str(alpha_path), timeout=5.0)
        conn.row_factory = sqlite3.Row
        row = conn.execute(
            "SELECT finished_at, stats FROM run_log WHERE run_type='LIVE_SCAN' ORDER BY id DESC LIMIT 1"
        ).fetchone()
        if not row or not row["stats"]:
            return False, None, None
        stats = json.loads(row["stats"])
        stop_reason = str(stats.get("stockbit_stop_reason") or "").strip()
        if stop_reason and any(tok in stop_reason.upper() for tok in _REVOCATION_REASONS):
            return True, stop_reason, str(row["finished_at"] or "")
    except Exception:
        return False, None, None
    finally:
        if conn is not None:
            conn.close()
    return False, None, None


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
        record_cron_stockbit_success(seed_key, db_path=db_path)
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
            "revoked": False,
            "lastError": None,
            "lastErrorAt": None,
            "lastSuccessAt": None,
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

    health = _read_cron_health(session_path, seed_key)
    revoked = bool(health and health.get("revoked"))
    last_error = health.get("last_error") if health else None
    last_error_at = health.get("last_error_at") if health else None
    last_success_at = health.get("last_success_at") if health else None

    # If no explicit health row exists yet and env access token is already expired,
    # inspect the most recent LIVE_SCAN stop_reason so already-revoked tokens surface immediately.
    if health is None and not persisted and not access_valid:
        inf_rev, inf_err, inf_at = _infer_recent_live_scan_revocation(db_path)
        if inf_rev:
            revoked = True
            last_error = inf_err
            last_error_at = inf_at

    needs_renewal = bool(
        revoked
        or (active_refresh and (not refresh_valid or (refresh_remaining_hours is not None and refresh_remaining_hours <= renewal_warn_hours)))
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
        "revoked": revoked,
        "lastError": last_error,
        "lastErrorAt": last_error_at,
        "lastSuccessAt": last_success_at,
        "needsRenewalSoon": needs_renewal,
    }
