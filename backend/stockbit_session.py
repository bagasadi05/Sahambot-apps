"""Thread-safe per-device Stockbit session store (RAM or optional SQLite)."""

from __future__ import annotations

import os
import sqlite3
import threading
import time
from collections import OrderedDict
from typing import Any, Optional

from stockbit_parsers import normalize_device_id, normalize_stockbit_token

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


