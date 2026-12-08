"""Firebase Cloud Messaging (FCM) HTTP v1 push client and device token store."""

from __future__ import annotations

import base64
import json
import logging
import os
import re
import sqlite3
import threading
import time
from typing import Any, Callable, Optional

import httpx

try:
    from google.auth.transport.requests import Request as GoogleAuthRequest
    from google.oauth2 import service_account as google_service_account
except ImportError:  # pragma: no cover - optional in offline test environments
    GoogleAuthRequest = None
    google_service_account = None

logger = logging.getLogger("sahambot.fcm")

FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging"
FCM_ENDPOINT_TEMPLATE = "https://fcm.googleapis.com/v1/projects/{project_id}/messages:send"
UNCONFIGURED_MESSAGE = "FIREBASE_SERVICE_ACCOUNT_JSON belum diisi di environment server"

_FCM_URL_QUERY_RE = re.compile(r"(https?://[^\s'\"\)\]]+?)\?[^\s'\"\)\]]+")
_FCM_PEM_RE = re.compile(r"-----BEGIN [A-Z0-9 ]+-----.*?-----END [A-Z0-9 ]+-----", re.DOTALL)
_FCM_JWT_RE = re.compile(r"eyJ[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}")
_FCM_BEARER_RE = re.compile(r"(?i)(Bearer\s+)([A-Za-z0-9._\-+/=]{6,})")
_FCM_SECRET_KV_RE = re.compile(
    r"(?i)(\b(?:api_token|api_key|apikey|access_token|refresh_token|client_secret|private_key|private_key_id|assertion|token|secret|password|authorization)\s*[:=]\s*)([^\s&;,\"\'\)\]]+)"
)
_FCM_GOOGLE_KEY_RE = re.compile(r"\bAIza[0-9A-Za-z\-_]{10,}\b")
_FCM_UNIX_PATH_RE = re.compile(r"(?<![A-Za-z0-9:/])(?:/[A-Za-z0-9._-]+){2,}")
_FCM_WIN_PATH_RE = re.compile(r"\b[A-Za-z]:\\[^\s'\"\)\]]+")


def _sanitize_oauth_error(exc: BaseException | str, max_len: int = 160) -> str:
    """Redact internal paths, secrets, tokens, and URL query strings from OAuth2 errors."""
    raw = str(exc or "").strip()
    if not raw:
        return "OAuth2 authentication error"
    text = _FCM_PEM_RE.sub("[REDACTED]", raw)
    first_line = next((ln.strip() for ln in text.splitlines() if ln.strip()), "")
    if first_line.lower().startswith("traceback (most recent call last)"):
        return "internal OAuth2 error"
    text = _FCM_URL_QUERY_RE.sub(r"\1", first_line)
    text = _FCM_JWT_RE.sub("[REDACTED]", text)
    text = _FCM_BEARER_RE.sub(r"\1[REDACTED]", text)
    text = _FCM_SECRET_KV_RE.sub(r"\1[REDACTED]", text)
    text = _FCM_GOOGLE_KEY_RE.sub("[REDACTED]", text)
    text = _FCM_UNIX_PATH_RE.sub("[REDACTED_PATH]", text)
    text = _FCM_WIN_PATH_RE.sub("[REDACTED_PATH]", text)
    text = re.sub(r"\s+", " ", text).strip()
    if len(text) > max_len:
        text = text[: max_len - 3].rstrip() + "..."
    return text or "OAuth2 authentication error"


class DeviceTokenStore:
    """Thread-safe store for Android/iOS FCM device registration tokens.

    Uses SQLite (`fcm_devices` table in `TRACKER_SQLITE_PATH`) when
    `CACHE_BACKEND=sqlite`, or an in-memory dict/set when `CACHE_BACKEND=memory`.
    """

    DEFAULT_MAX_DEVICES = 500

    def __init__(
        self,
        backend: Optional[str] = None,
        sqlite_path: Optional[str] = None,
        max_devices: Optional[int] = None,
    ) -> None:
        self.backend = (backend or os.getenv("CACHE_BACKEND", "memory")).strip().lower()
        if max_devices is None:
            raw_max = os.getenv("FCM_MAX_DEVICES", str(self.DEFAULT_MAX_DEVICES)).strip()
            try:
                parsed_max = int(raw_max)
            except ValueError:
                parsed_max = self.DEFAULT_MAX_DEVICES
            self.max_devices = max(1, parsed_max)
        else:
            self.max_devices = max(1, int(max_devices))
        self._lock = threading.RLock()
        self._memory_tokens: dict[str, dict[str, Any]] = {}
        self._conn: Optional[sqlite3.Connection] = None
        self.sqlite_path: Optional[str] = None

        if self.backend == "sqlite":
            db_path = sqlite_path or os.getenv("TRACKER_SQLITE_PATH", "./data/tracker.db")
            self.sqlite_path = db_path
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
                    CREATE TABLE IF NOT EXISTS fcm_devices (
                        token TEXT PRIMARY KEY,
                        platform TEXT NOT NULL DEFAULT 'android',
                        app_version TEXT,
                        created_at REAL NOT NULL,
                        updated_at REAL NOT NULL
                    )
                    """
                )
                self._conn.commit()

        self._seed_default_tokens()

    def _seed_default_tokens(self) -> None:
        raw = os.getenv("DEFAULT_FCM_TOKENS", "")
        if not raw.strip():
            return
        for part in raw.replace(";", ",").replace("\n", ",").split(","):
            tok = part.strip()
            if tok:
                self.register(token=tok, platform="android", app_version="env")

    def register(
        self,
        token: str,
        platform: str = "android",
        app_version: Optional[str] = None,
    ) -> bool:
        cleaned = (token or "").strip()
        if not cleaned:
            return False
        plat = (platform or "android").strip().lower() or "android"
        ver = app_version.strip() if isinstance(app_version, str) and app_version.strip() else None
        now = time.time()

        with self._lock:
            if self._conn is not None:
                self._conn.execute(
                    """
                    INSERT INTO fcm_devices (token, platform, app_version, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT(token) DO UPDATE SET
                        platform = excluded.platform,
                        app_version = excluded.app_version,
                        updated_at = excluded.updated_at
                    """,
                    (cleaned, plat, ver, now, now),
                )
                self._conn.execute(
                    """
                    DELETE FROM fcm_devices
                    WHERE token IN (
                        SELECT token FROM fcm_devices
                        ORDER BY updated_at DESC, created_at DESC, rowid DESC
                        LIMIT -1 OFFSET ?
                    )
                    """,
                    (self.max_devices,),
                )
                self._conn.commit()
            else:
                existing = self._memory_tokens.get(cleaned)
                created_at = existing["created_at"] if existing else now
                self._memory_tokens[cleaned] = {
                    "platform": plat,
                    "app_version": ver,
                    "created_at": created_at,
                    "updated_at": now,
                }
                if len(self._memory_tokens) > self.max_devices:
                    overflow = len(self._memory_tokens) - self.max_devices
                    oldest = sorted(
                        self._memory_tokens.items(),
                        key=lambda kv: (kv[1]["updated_at"], kv[1]["created_at"]),
                    )[:overflow]
                    for old_tok, _ in oldest:
                        self._memory_tokens.pop(old_tok, None)
        return True

    def unregister(self, token: str) -> bool:
        cleaned = (token or "").strip()
        if not cleaned:
            return False
        with self._lock:
            if self._conn is not None:
                cur = self._conn.execute("DELETE FROM fcm_devices WHERE token = ?", (cleaned,))
                self._conn.commit()
                return (cur.rowcount or 0) > 0
            return self._memory_tokens.pop(cleaned, None) is not None

    def list_tokens(self) -> list[str]:
        with self._lock:
            if self._conn is not None:
                rows = self._conn.execute(
                    "SELECT token FROM fcm_devices ORDER BY updated_at DESC"
                ).fetchall()
                return [str(r[0]) for r in rows]
            ordered = sorted(
                self._memory_tokens.items(),
                key=lambda kv: kv[1]["updated_at"],
                reverse=True,
            )
            return [tok for tok, _ in ordered]

    def count(self) -> int:
        with self._lock:
            if self._conn is not None:
                row = self._conn.execute("SELECT COUNT(*) FROM fcm_devices").fetchone()
                return int(row[0]) if row else 0
            return len(self._memory_tokens)

    def close(self) -> None:
        with self._lock:
            if self._conn is not None:
                self._conn.close()
                self._conn = None


def _parse_service_account_json(raw: str) -> Optional[dict[str, Any]]:
    """Parse raw JSON string or base64-encoded JSON string into a dict."""
    text = (raw or "").strip()
    if not text:
        return None

    # 1. Try direct JSON
    try:
        parsed = json.loads(text)
        if isinstance(parsed, dict):
            return parsed
    except Exception:
        pass

    # 2. Try base64-encoded JSON
    try:
        decoded = base64.b64decode(text, validate=False).decode("utf-8")
        parsed = json.loads(decoded)
        if isinstance(parsed, dict):
            return parsed
    except Exception:
        pass

    logger.warning("FIREBASE_SERVICE_ACCOUNT_JSON tidak valid (bukan JSON atau base64 JSON)")
    return None


def _is_unregistered_response(status_code: int, body_text: str) -> bool:
    """Detect FCM HTTP v1 unregistered / invalid registration token errors.

    On HTTP 404, only returns True when the body explicitly indicates UNREGISTERED,
    preventing generic 404s (e.g. wrong project_id or disabled FCM API) from
    purging all registered device tokens.
    """
    try:
        parsed = json.loads(body_text or "")
        if isinstance(parsed, dict):
            err = parsed.get("error", {})
            if isinstance(err, dict):
                for detail in err.get("details", []) or []:
                    if (
                        isinstance(detail, dict)
                        and str(detail.get("errorCode", "")).upper() == "UNREGISTERED"
                    ):
                        return True
                if (
                    status_code == 404
                    and str(err.get("status", "")).upper() == "NOT_FOUND"
                    and "requested entity was not found" in str(err.get("message", "")).lower()
                ):
                    return True
    except Exception:
        pass
    upper = (body_text or "").upper()
    if "UNREGISTERED" in upper:
        return True
    return False


class FcmPushClient:
    """Firebase Cloud Messaging HTTP v1 push client."""

    def __init__(
        self,
        token_store: Optional[DeviceTokenStore] = None,
        service_account_json: Optional[str] = None,
        service_account_path: Optional[str] = None,
        http_client: Optional[httpx.Client] = None,
        access_token_provider: Optional[Callable[[dict[str, Any]], str]] = None,
        timeout: float = 15.0,
    ) -> None:
        self.token_store = token_store or DeviceTokenStore()
        self._explicit_json = service_account_json
        self._explicit_path = service_account_path
        self._http_client = http_client
        self._access_token_provider = access_token_provider
        self._timeout = float(timeout)
        self._lock = threading.RLock()
        self._cached_source_key: Optional[str] = None
        self._cached_creds: Any = None
        self._sa_info_cached: bool = False
        self._sa_info_cache_key: Optional[tuple[str, Optional[tuple[str, int, int]]]] = None
        self._cached_sa_info: Optional[dict[str, Any]] = None

    def _load_service_account_info(self) -> Optional[dict[str, Any]]:
        raw_json = (
            self._explicit_json
            if self._explicit_json is not None
            else os.getenv("FIREBASE_SERVICE_ACCOUNT_JSON", "")
        ).strip()
        sa_path = (
            self._explicit_path
            if self._explicit_path is not None
            else os.getenv("FIREBASE_SERVICE_ACCOUNT_PATH", "")
        ).strip()
        path_sig: Optional[tuple[str, int, int]] = None
        if sa_path:
            try:
                st = os.stat(sa_path)
                if os.path.isfile(sa_path):
                    path_sig = (sa_path, st.st_mtime_ns, st.st_size)
            except OSError:
                path_sig = None
        cache_key = (raw_json, path_sig)

        with self._lock:
            if self._sa_info_cached and self._sa_info_cache_key == cache_key:
                return self._cached_sa_info

            resolved: Optional[dict[str, Any]] = None
            if raw_json:
                info = _parse_service_account_json(raw_json)
                if info and info.get("project_id"):
                    resolved = info
                else:
                    logger.warning(
                        "FIREBASE_SERVICE_ACCOUNT_JSON tidak valid atau tanpa project_id; "
                        "mencoba fallback ke FIREBASE_SERVICE_ACCOUNT_PATH"
                    )

            if resolved is None and path_sig is not None:
                try:
                    with open(sa_path, "r", encoding="utf-8") as fh:
                        info = json.load(fh)
                    if isinstance(info, dict) and info.get("project_id"):
                        resolved = info
                except Exception as exc:
                    logger.warning("Gagal membaca FIREBASE_SERVICE_ACCOUNT_PATH (%s): %s", sa_path, exc)

            self._cached_sa_info = resolved
            self._sa_info_cache_key = cache_key
            self._sa_info_cached = True
            return resolved

    def is_configured(self) -> bool:
        return self._load_service_account_info() is not None

    def _get_access_token(self, info: dict[str, Any]) -> str:
        if self._access_token_provider is not None:
            return self._access_token_provider(info)

        if google_service_account is None or GoogleAuthRequest is None:
            raise RuntimeError(
                "Library google-auth belum terpasang; jalankan `pip install google-auth`"
            )

        source_key = f"{info.get('project_id')}:{info.get('private_key_id')}:{info.get('client_email')}"
        with self._lock:
            if self._cached_creds is None or self._cached_source_key != source_key:
                self._cached_creds = google_service_account.Credentials.from_service_account_info(
                    info,
                    scopes=[FCM_SCOPE],
                )
                self._cached_source_key = source_key

            if not self._cached_creds.valid or not self._cached_creds.token:
                self._cached_creds.refresh(GoogleAuthRequest())

            token = self._cached_creds.token
            if not token:
                raise RuntimeError("Gagal memperoleh Bearer access token dari Google OAuth2")
            return str(token)

    def send_to_all(
        self,
        title: str,
        body: str,
        data: Optional[dict[str, Any]] = None,
    ) -> dict[str, Any]:
        """Send a push notification to all registered devices via FCM HTTP v1 API.

        Never raises unhandled exceptions to callers when unconfigured or on
        transient delivery failures.
        """
        info = self._load_service_account_info()
        if info is None:
            return {
                "fcmConfigured": False,
                "sent": 0,
                "failed": 0,
                "removedInvalid": 0,
                "registeredDevices": self.token_store.count(),
                "message": UNCONFIGURED_MESSAGE,
            }

        tokens = self.token_store.list_tokens()
        if not tokens:
            return {
                "fcmConfigured": True,
                "sent": 0,
                "failed": 0,
                "removedInvalid": 0,
                "registeredDevices": 0,
                "message": "Belum ada perangkat terdaftar untuk menerima push FCM",
            }

        try:
            access_token = self._get_access_token(info)
        except Exception as exc:
            logger.error("Gagal memperoleh akses token FCM: %s", exc)
            return {
                "fcmConfigured": True,
                "sent": 0,
                "failed": len(tokens),
                "removedInvalid": 0,
                "registeredDevices": len(tokens),
                "message": f"Gagal autentikasi FCM OAuth2: {_sanitize_oauth_error(exc)}",
            }

        project_id = str(info["project_id"]).strip()
        url = FCM_ENDPOINT_TEMPLATE.format(project_id=project_id)
        headers = {
            "Authorization": f"Bearer {access_token}",
            "Content-Type": "application/json; charset=UTF-8",
        }
        str_data = {
            str(k): str(v)
            for k, v in (data or {}).items()
            if v is not None
        }
        channel_id = (
            "sahambot_scheduled_reports"
            if str_data.get("type") in {"morning_brief", "closing_brief", "report"}
            else "sahambot_price_alerts"
        )

        sent = 0
        failed = 0
        removed_invalid = 0

        owns_client = self._http_client is None
        client = self._http_client or httpx.Client(timeout=self._timeout, trust_env=False)
        try:
            for token in tokens:
                payload = {
                    "message": {
                        "token": token,
                        "notification": {
                            "title": title,
                            "body": body,
                        },
                        "data": str_data,
                        "android": {
                            "priority": "HIGH",
                            "notification": {
                                "channel_id": channel_id,
                            },
                        },
                    }
                }
                try:
                    resp = client.post(url, headers=headers, json=payload)
                    if 200 <= resp.status_code < 300:
                        sent += 1
                    else:
                        failed += 1
                        if _is_unregistered_response(resp.status_code, resp.text):
                            if self.token_store.unregister(token):
                                removed_invalid += 1
                            logger.info("Menghapus token FCM tidak valid/unregistered (status=%d)", resp.status_code)
                        else:
                            logger.warning(
                                "FCM HTTP v1 gagal (status=%d): %s",
                                resp.status_code,
                                resp.text[:300],
                            )
                except Exception as exc:
                    failed += 1
                    logger.warning("Gagal mengirim push FCM ke satu perangkat: %s", exc)
        finally:
            if owns_client:
                client.close()

        return {
            "fcmConfigured": True,
            "sent": sent,
            "failed": failed,
            "removedInvalid": removed_invalid,
            "registeredDevices": self.token_store.count(),
            "message": (
                f"Push terkirim ke {sent} perangkat "
                f"({failed} gagal, {removed_invalid} token tidak valid dihapus)."
            ),
        }

    def close(self) -> None:
        self.token_store.close()

