"""Thread-safe TTL cache implementations (in-memory and SQLite)."""

from __future__ import annotations

import copy
import json
import math
import os
import sqlite3
import threading
import time
from abc import ABC, abstractmethod
from collections import OrderedDict
from typing import Any, Optional


def _sanitize_json_value(obj: Any) -> Any:
    """Recursively convert non-finite floats (NaN/Inf) to None for strict JSON safety."""
    if isinstance(obj, float):
        return obj if math.isfinite(obj) else None
    if isinstance(obj, dict):
        return {k: _sanitize_json_value(v) for k, v in obj.items()}
    if isinstance(obj, (list, tuple)):
        return [_sanitize_json_value(v) for v in obj]
    return obj


class BaseTTLCache(ABC):
    """Abstract interface for TTL key-value caches."""

    @abstractmethod
    def get(self, key: str) -> Optional[Any]:
        """Return cached value if present and not expired, else None."""

    @abstractmethod
    def set(self, key: str, value: Any, ttl: Optional[float] = None) -> None:
        """Store a JSON-serializable value with TTL in seconds."""

    @abstractmethod
    def delete(self, key: str) -> None:
        """Delete a key if present."""

    @abstractmethod
    def clear(self) -> None:
        """Remove all entries from cache."""

    @abstractmethod
    def purge_expired(self) -> int:
        """Delete expired entries and return count removed."""

    @abstractmethod
    def stats(self) -> dict[str, Any]:
        """Return diagnostic cache statistics."""


class TTLCache(BaseTTLCache):
    """Thread-safe in-memory LRU + TTL cache."""

    def __init__(self, default_ttl: float = 300.0, max_entries: int = 1024) -> None:
        self.default_ttl = float(default_ttl)
        self.max_entries = max(1, int(max_entries))
        self._lock = threading.RLock()
        self._store: OrderedDict[str, tuple[float, Any]] = OrderedDict()
        self._hits = 0
        self._misses = 0

    def get(self, key: str) -> Optional[Any]:
        now = time.monotonic()
        with self._lock:
            entry = self._store.get(key)
            if entry is None:
                self._misses += 1
                return None
            expires_at, value = entry
            if expires_at <= now:
                del self._store[key]
                self._misses += 1
                return None
            self._store.move_to_end(key)
            self._hits += 1
            return copy.deepcopy(value)

    def set(self, key: str, value: Any, ttl: Optional[float] = None) -> None:
        effective_ttl = self.default_ttl if ttl is None else float(ttl)
        if not math.isfinite(effective_ttl) or effective_ttl <= 0:
            self.delete(key)
            return
        expires_at = time.monotonic() + effective_ttl
        stored = copy.deepcopy(value)
        with self._lock:
            self._store[key] = (expires_at, stored)
            self._store.move_to_end(key)
            while len(self._store) > self.max_entries:
                self._store.popitem(last=False)

    def delete(self, key: str) -> None:
        with self._lock:
            self._store.pop(key, None)

    def clear(self) -> None:
        with self._lock:
            self._store.clear()
            self._hits = 0
            self._misses = 0

    def purge_expired(self) -> int:
        now = time.monotonic()
        removed = 0
        with self._lock:
            expired_keys = [k for k, (exp, _) in self._store.items() if exp <= now]
            for k in expired_keys:
                del self._store[k]
                removed += 1
        return removed

    def stats(self) -> dict[str, Any]:
        with self._lock:
            return {
                "backend": "memory",
                "entries": len(self._store),
                "maxEntries": self.max_entries,
                "hits": self._hits,
                "misses": self._misses,
            }


class SQLiteTTLCache(BaseTTLCache):
    """Thread-safe SQLite-backed persistent TTL cache."""

    def __init__(
        self,
        db_path: str = "cache.db",
        default_ttl: float = 300.0,
        max_entries: int = 2048,
        prune_interval: int = 50,
    ) -> None:
        self.db_path = db_path
        self.default_ttl = float(default_ttl)
        self.max_entries = max(1, int(max_entries))
        self._prune_interval = max(1, int(prune_interval))
        self._writes_since_prune = 0
        self._lock = threading.RLock()
        self._hits = 0
        self._misses = 0

        if db_path != ":memory:":
            parent = os.path.dirname(os.path.abspath(db_path))
            if parent:
                os.makedirs(parent, exist_ok=True)

        self._conn = sqlite3.connect(db_path, check_same_thread=False)
        with self._lock:
            self._conn.execute("PRAGMA journal_mode=WAL;")
            self._conn.execute("PRAGMA busy_timeout = 5000;")
            self._conn.execute(
                """
                CREATE TABLE IF NOT EXISTS ttl_cache (
                    cache_key TEXT PRIMARY KEY,
                    payload TEXT NOT NULL,
                    expires_at REAL NOT NULL
                )
                """
            )
            self._conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_ttl_cache_expires ON ttl_cache(expires_at)"
            )
            self._conn.commit()
            row = self._conn.execute("SELECT COUNT(*) FROM ttl_cache").fetchone()
            self._approx_entries = int(row[0]) if row else 0

    def get(self, key: str) -> Optional[Any]:
        now = time.time()
        with self._lock:
            row = self._conn.execute(
                "SELECT payload, expires_at FROM ttl_cache WHERE cache_key = ?",
                (key,),
            ).fetchone()
            if row is None:
                self._misses += 1
                return None
            payload, expires_at = row
            if expires_at <= now:
                self._conn.execute("DELETE FROM ttl_cache WHERE cache_key = ?", (key,))
                self._conn.commit()
                self._approx_entries = max(0, self._approx_entries - 1)
                self._misses += 1
                return None
            self._hits += 1
            return json.loads(payload)

    def set(self, key: str, value: Any, ttl: Optional[float] = None) -> None:
        effective_ttl = self.default_ttl if ttl is None else float(ttl)
        if not math.isfinite(effective_ttl) or effective_ttl <= 0:
            self.delete(key)
            return
        now = time.time()
        expires_at = now + effective_ttl
        try:
            payload = json.dumps(value, ensure_ascii=False, allow_nan=False)
        except ValueError:
            payload = json.dumps(_sanitize_json_value(value), ensure_ascii=False, allow_nan=False)
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO ttl_cache (cache_key, payload, expires_at)
                VALUES (?, ?, ?)
                ON CONFLICT(cache_key) DO UPDATE SET
                    payload = excluded.payload,
                    expires_at = excluded.expires_at
                """,
                (key, payload, expires_at),
            )
            self._writes_since_prune += 1
            self._approx_entries += 1
            # Throttle expired-row cleanup/eviction instead of scanning on every single write
            should_prune = (
                self._writes_since_prune >= self._prune_interval
                or (
                    self.max_entries < self._prune_interval
                    and self._approx_entries > self.max_entries
                )
            )
            if should_prune:
                self._writes_since_prune = 0
                self._conn.execute("DELETE FROM ttl_cache WHERE expires_at <= ?", (now,))
                row = self._conn.execute("SELECT COUNT(*) FROM ttl_cache").fetchone()
                count = int(row[0]) if row else 0
                if count > self.max_entries:
                    overflow = count - self.max_entries
                    self._conn.execute(
                        """
                        DELETE FROM ttl_cache
                        WHERE cache_key IN (
                            SELECT cache_key FROM ttl_cache
                            ORDER BY expires_at ASC
                            LIMIT ?
                        )
                        """,
                        (overflow,),
                    )
                    count = self.max_entries
                self._approx_entries = count
            self._conn.commit()

    def delete(self, key: str) -> None:
        with self._lock:
            cur = self._conn.execute("DELETE FROM ttl_cache WHERE cache_key = ?", (key,))
            self._conn.commit()
            if cur.rowcount:
                self._approx_entries = max(0, self._approx_entries - cur.rowcount)

    def clear(self) -> None:
        with self._lock:
            self._conn.execute("DELETE FROM ttl_cache")
            self._conn.commit()
            self._hits = 0
            self._misses = 0
            self._writes_since_prune = 0
            self._approx_entries = 0

    def purge_expired(self) -> int:
        now = time.time()
        with self._lock:
            cur = self._conn.execute(
                "DELETE FROM ttl_cache WHERE expires_at <= ?", (now,)
            )
            self._conn.commit()
            removed = cur.rowcount or 0
            self._approx_entries = max(0, self._approx_entries - removed)
            return removed

    def stats(self) -> dict[str, Any]:
        with self._lock:
            row = self._conn.execute("SELECT COUNT(*) FROM ttl_cache").fetchone()
            count = int(row[0]) if row else 0
            return {
                "backend": "sqlite",
                "dbPath": self.db_path,
                "entries": count,
                "maxEntries": self.max_entries,
                "hits": self._hits,
                "misses": self._misses,
            }

    def close(self) -> None:
        with self._lock:
            self._conn.close()


def create_cache(
    backend: Optional[str] = None,
    sqlite_path: Optional[str] = None,
    default_ttl: float = 300.0,
    max_entries: Optional[int] = None,
) -> BaseTTLCache:
    """Create either an in-memory or SQLite TTL cache based on configuration."""
    selected = (backend or os.getenv("CACHE_BACKEND", "memory")).strip().lower()
    if selected == "sqlite":
        path = sqlite_path or os.getenv("CACHE_SQLITE_PATH", "./data/cache.db")
        sqlite_max = 2048 if max_entries is None else max_entries
        return SQLiteTTLCache(db_path=path, default_ttl=default_ttl, max_entries=sqlite_max)
    mem_max = 1024 if max_entries is None else max_entries
    return TTLCache(default_ttl=default_ttl, max_entries=mem_max)
