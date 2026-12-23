"""Standards-compliant Web Push (RFC 8291 aes128gcm + RFC 8292 VAPID) client.

Uses only `cryptography` and `httpx` (already installed via backend/requirements.txt),
so PWA clients on Android Chrome, Desktop, and iOS 16.4+ Home Screen receive real
background push notifications without requiring Firebase credentials.
"""

from __future__ import annotations

import base64
import ipaddress
import json
import logging
import os
import socket
import struct
import threading
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional
from urllib.parse import urlparse

import httpx

logger = logging.getLogger("sahambot.webpush")

WIB_TZ = timezone(timedelta(hours=7))
DEFAULT_VAPID_SUBJECT = os.getenv("VAPID_SUBJECT", "mailto:alerts@sahambot.app").strip() or "mailto:alerts@sahambot.app"
# RFC 8291 single-record aes128gcm (rs=4096): 4096 - 86 byte header - 16 byte AES-GCM tag - 1 byte delimiter
MAX_WEBPUSH_PLAINTEXT_BYTES = 3993

_BLOCKED_ENDPOINT_HOSTS = frozenset({
    "localhost",
    "localhost.localdomain",
    "metadata.google.internal",
    "metadata",
})
_BLOCKED_ENDPOINT_SUFFIXES = (".localhost", ".local", ".internal", ".home.arpa")


def validate_push_endpoint(endpoint: str, *, check_dns: bool = False) -> str:
    """Validate Web Push endpoint URL to prevent SSRF to loopback/private/internal targets."""
    ep = (endpoint or "").strip()
    parsed = urlparse(ep)
    if parsed.scheme != "https" or not parsed.netloc:
        raise ValueError("Endpoint Web Push harus HTTPS yang valid")
    if parsed.username or parsed.password:
        raise ValueError("Endpoint Web Push tidak boleh mengandung kredensial URL")
    host = (parsed.hostname or "").strip().lower().rstrip(".")
    if not host:
        raise ValueError("Hostname endpoint Web Push tidak valid")
    if host in _BLOCKED_ENDPOINT_HOSTS or any(host.endswith(sfx) for sfx in _BLOCKED_ENDPOINT_SUFFIXES):
        raise ValueError("Endpoint Web Push mengarah ke host internal yang dilarang")
    try:
        ip = ipaddress.ip_address(host)
    except ValueError:
        ip = None
    if ip is not None and not ip.is_global:
        raise ValueError("Endpoint Web Push tidak boleh mengarah ke alamat IP privat atau loopback")
    if check_dns and ip is None:
        try:
            infos = socket.getaddrinfo(host, parsed.port or 443, type=socket.SOCK_STREAM)
        except OSError:
            infos = []
        for info in infos:
            addr = info[4][0]
            try:
                resolved_ip = ipaddress.ip_address(addr)
            except ValueError:
                continue
            if not resolved_ip.is_global:
                raise ValueError("Hostname endpoint Web Push me-resolve ke alamat IP non-publik")
    return ep


def _now_wib_iso() -> str:
    return datetime.now(WIB_TZ).isoformat(timespec="seconds")


def _b64url_encode(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def _b64url_decode(raw: str) -> bytes:
    s = (raw or "").strip()
    pad = "=" * ((4 - len(s) % 4) % 4)
    return base64.urlsafe_b64decode(s + pad)


def _crypto_available() -> bool:
    try:
        from cryptography.hazmat.primitives.asymmetric import ec  # noqa: F401
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM  # noqa: F401
        return True
    except Exception:
        return False


def _default_data_dir() -> Path:
    cache_path = os.getenv("CACHE_SQLITE_PATH", "").strip()
    if cache_path:
        return Path(cache_path).expanduser().resolve().parent
    return Path(__file__).resolve().parent / ".cache"


# ---------------------------------------------------------------------------
# VAPID P-256 Key Management
# ---------------------------------------------------------------------------

class VapidKeyManager:
    """Loads or auto-generates an EC P-256 VAPID keypair persisted on disk."""

    def __init__(self, key_file: Optional[str] = None) -> None:
        env_path = os.getenv("VAPID_KEY_FILE", "").strip()
        self.key_file = Path(key_file or env_path or (_default_data_dir() / "vapid_keys.json"))
        self._lock = threading.Lock()
        self._private_key: Any = None
        self._public_b64: Optional[str] = None
        self._load_or_init()

    def is_configured(self) -> bool:
        return self._private_key is not None and bool(self._public_b64)

    @property
    def public_key_b64(self) -> str:
        return self._public_b64 or ""

    @property
    def private_key(self) -> Any:
        return self._private_key

    def _public_b64_from_private(self, priv_key: Any) -> str:
        from cryptography.hazmat.primitives import serialization

        pub_bytes = priv_key.public_key().public_bytes(
            encoding=serialization.Encoding.X962,
            format=serialization.PublicFormat.UncompressedPoint,
        )
        return _b64url_encode(pub_bytes)

    def _load_or_init(self) -> None:
        if not _crypto_available():
            logger.warning("cryptography tidak tersedia; Web Push VAPID dinonaktifkan")
            return
        from cryptography.hazmat.primitives import serialization
        from cryptography.hazmat.primitives.asymmetric import ec

        with self._lock:
            # 1) Optional env override (PEM or raw 32-byte base64url scalar)
            env_priv = os.getenv("VAPID_PRIVATE_KEY", "").strip()
            if env_priv:
                try:
                    if "BEGIN" in env_priv:
                        priv = serialization.load_pem_private_key(env_priv.encode("utf-8"), password=None)
                    else:
                        raw = _b64url_decode(env_priv)
                        priv = ec.derive_private_key(int.from_bytes(raw, "big"), ec.SECP256R1())
                    self._private_key = priv
                    self._public_b64 = self._public_b64_from_private(priv)
                    return
                except Exception as exc:
                    logger.warning("VAPID_PRIVATE_KEY env tidak valid, fallback ke file lokal: %s", exc)

            # 2) Existing persisted key file on volume
            if self.key_file.exists():
                try:
                    data = json.loads(self.key_file.read_text(encoding="utf-8"))
                    pem = str(data.get("privateKeyPem") or "")
                    if pem:
                        priv = serialization.load_pem_private_key(pem.encode("utf-8"), password=None)
                        self._private_key = priv
                        self._public_b64 = self._public_b64_from_private(priv)
                        return
                except Exception as exc:
                    logger.warning("Gagal membaca %s, membuat ulang kunci VAPID: %s", self.key_file, exc)

            # 3) Auto-generate P-256 keypair and persist cleanly
            try:
                priv = ec.generate_private_key(ec.SECP256R1())
                pem_str = priv.private_bytes(
                    encoding=serialization.Encoding.PEM,
                    format=serialization.PrivateFormat.PKCS8,
                    encryption_algorithm=serialization.NoEncryption(),
                ).decode("utf-8")
                pub_b64 = self._public_b64_from_private(priv)
                self.key_file.parent.mkdir(parents=True, exist_ok=True)
                tmp = self.key_file.with_suffix(".tmp")
                tmp.write_text(
                    json.dumps(
                        {
                            "publicKey": pub_b64,
                            "privateKeyPem": pem_str,
                            "createdAt": _now_wib_iso(),
                        },
                        indent=2,
                    ),
                    encoding="utf-8",
                )
                try:
                    os.chmod(tmp, 0o600)
                except OSError:
                    pass
                tmp.replace(self.key_file)
                self._private_key = priv
                self._public_b64 = pub_b64
            except Exception as exc:
                logger.warning("Gagal membuat kunci VAPID: %s", exc)


# ---------------------------------------------------------------------------
# RFC 8292 VAPID Auth Header & RFC 8291 aes128gcm Encryption
# ---------------------------------------------------------------------------

def build_vapid_auth_header(
    endpoint: str,
    private_key: Any,
    public_key_b64: str,
    subject: str = DEFAULT_VAPID_SUBJECT,
    ttl_seconds: int = 12 * 3600,
) -> str:
    """Create RFC 8292 `vapid t=<ES256 JWT>, k=<pubB64Url>` Authorization header."""
    from cryptography.hazmat.primitives import hashes
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature

    parsed = urlparse(endpoint)
    if not parsed.scheme or not parsed.netloc:
        raise ValueError("Endpoint Web Push tidak valid")
    aud = f"{parsed.scheme}://{parsed.netloc}"
    exp = int(time.time()) + max(60, min(24 * 3600, ttl_seconds))

    header_b64 = _b64url_encode(json.dumps({"typ": "JWT", "alg": "ES256"}, separators=(",", ":")).encode("utf-8"))
    claims_b64 = _b64url_encode(
        json.dumps({"aud": aud, "exp": exp, "sub": subject}, separators=(",", ":")).encode("utf-8")
    )
    signing_input = f"{header_b64}.{claims_b64}".encode("ascii")

    der_sig = private_key.sign(signing_input, ec.ECDSA(hashes.SHA256()))
    r, s = decode_dss_signature(der_sig)
    raw_sig = r.to_bytes(32, "big") + s.to_bytes(32, "big")
    jwt_token = f"{header_b64}.{claims_b64}.{_b64url_encode(raw_sig)}"
    return f"vapid t={jwt_token}, k={public_key_b64}"


def encrypt_webpush_payload(payload: bytes, p256dh_b64: str, auth_b64: str) -> bytes:
    """Encrypt Web Push payload using RFC 8291 (`aes128gcm` content coding)."""
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    from cryptography.hazmat.primitives.kdf.hkdf import HKDF

    ua_public_bytes = _b64url_decode(p256dh_b64)
    auth_secret = _b64url_decode(auth_b64)
    if len(ua_public_bytes) != 65 or ua_public_bytes[0] != 0x04:
        raise ValueError("Kunci p256dh subscription tidak valid")
    if len(auth_secret) < 16:
        raise ValueError("Auth secret subscription tidak valid")

    ua_public_key = ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), ua_public_bytes)
    as_private_key = ec.generate_private_key(ec.SECP256R1())
    as_public_bytes = as_private_key.public_key().public_bytes(
        encoding=serialization.Encoding.X962,
        format=serialization.PublicFormat.UncompressedPoint,
    )

    ecdh_secret = as_private_key.exchange(ec.ECDH(), ua_public_key)

    # RFC 8291 §3.3: IKM = HKDF(salt=auth_secret, ikm=ecdh_secret, info="WebPush: info\x00" || ua_pub || as_pub, L=32)
    key_info = b"WebPush: info\x00" + ua_public_bytes + as_public_bytes
    ikm = HKDF(
        algorithm=hashes.SHA256(),
        length=32,
        salt=auth_secret,
        info=key_info,
    ).derive(ecdh_secret)

    # RFC 8188 / RFC 8291 §3.4: Content encryption key & nonce from random 16-byte salt
    salt = os.urandom(16)
    cek = HKDF(
        algorithm=hashes.SHA256(),
        length=16,
        salt=salt,
        info=b"Content-Encoding: aes128gcm\x00",
    ).derive(ikm)
    nonce = HKDF(
        algorithm=hashes.SHA256(),
        length=12,
        salt=salt,
        info=b"Content-Encoding: nonce\x00",
    ).derive(ikm)

    if len(payload) > MAX_WEBPUSH_PLAINTEXT_BYTES:
        raise ValueError(f"Payload Web Push melebihi batas {MAX_WEBPUSH_PLAINTEXT_BYTES} byte")

    # Single final record delimiter byte 0x02
    ciphertext = AESGCM(cek).encrypt(nonce, payload + b"\x02", None)
    rs = 4096
    header = salt + struct.pack("!I", rs) + bytes([len(as_public_bytes)]) + as_public_bytes
    return header + ciphertext


# ---------------------------------------------------------------------------
# Thread-safe Subscription Store
# ---------------------------------------------------------------------------

class WebPushSubscriptionStore:
    """Thread-safe JSON persistence for browser PushSubscription records."""

    MAX_SUBSCRIPTIONS = 200

    def __init__(self, store_path: Optional[str] = None) -> None:
        env_path = os.getenv("WEBPUSH_STORE_PATH", "").strip()
        self.store_path = Path(store_path or env_path or (_default_data_dir() / "webpush_subscriptions.json"))
        self._lock = threading.Lock()
        self._subs: dict[str, dict[str, Any]] = {}
        self._load()

    def _load(self) -> None:
        if not self.store_path.exists():
            return
        try:
            raw = json.loads(self.store_path.read_text(encoding="utf-8"))
            if isinstance(raw, dict):
                for ep, rec in raw.items():
                    if isinstance(ep, str) and isinstance(rec, dict) and rec.get("p256dh") and rec.get("auth"):
                        self._subs[ep] = rec
        except Exception as exc:
            logger.warning("Gagal memuat %s: %s", self.store_path, exc)

    def _save_unlocked(self) -> None:
        try:
            self.store_path.parent.mkdir(parents=True, exist_ok=True)
            tmp = self.store_path.with_suffix(".tmp")
            tmp.write_text(json.dumps(self._subs, indent=2), encoding="utf-8")
            try:
                os.chmod(tmp, 0o600)
            except OSError:
                pass
            tmp.replace(self.store_path)
        except Exception as exc:
            logger.warning("Gagal menyimpan %s: %s", self.store_path, exc)

    def register(self, endpoint: str, p256dh: str, auth: str, user_agent: str = "") -> int:
        ep = validate_push_endpoint(endpoint)
        # Validate keys upfront (catch malformed base64 as ValueError -> HTTP 422)
        try:
            p256dh_bytes = _b64url_decode(p256dh)
            auth_bytes = _b64url_decode(auth)
        except Exception as exc:
            raise ValueError("Format base64url kunci subscription tidak valid") from exc
        if len(p256dh_bytes) != 65 or p256dh_bytes[0] != 0x04 or len(auth_bytes) < 16:
            raise ValueError("Kunci enkripsi subscription tidak valid")

        with self._lock:
            now_iso = _now_wib_iso()
            existing = self._subs.get(ep)
            self._subs[ep] = {
                "endpoint": ep,
                "p256dh": p256dh.strip(),
                "auth": auth.strip(),
                "userAgent": (user_agent or "")[:180],
                "registeredAt": existing.get("registeredAt", now_iso) if existing else now_iso,
                "updatedAt": now_iso,
            }
            if len(self._subs) > self.MAX_SUBSCRIPTIONS:
                # Drop oldest entries beyond cap
                ordered = sorted(self._subs.items(), key=lambda kv: kv[1].get("updatedAt", ""))
                for old_ep, _ in ordered[: len(self._subs) - self.MAX_SUBSCRIPTIONS]:
                    self._subs.pop(old_ep, None)
            self._save_unlocked()
            return len(self._subs)

    def unregister(self, endpoint: str) -> bool:
        ep = (endpoint or "").strip()
        with self._lock:
            removed = self._subs.pop(ep, None) is not None
            if removed:
                self._save_unlocked()
            return removed

    def list_all(self) -> list[dict[str, Any]]:
        with self._lock:
            return [dict(v) for v in self._subs.values()]

    def count(self) -> int:
        with self._lock:
            return len(self._subs)


# ---------------------------------------------------------------------------
# Web Push Delivery Client
# ---------------------------------------------------------------------------

class WebPushClient:
    """Broadcasts encrypted Web Push notifications to all subscribed PWA browsers."""

    def __init__(
        self,
        key_manager: Optional[VapidKeyManager] = None,
        store: Optional[WebPushSubscriptionStore] = None,
        timeout: float = 10.0,
    ) -> None:
        self.key_manager = key_manager or VapidKeyManager()
        self.store = store or WebPushSubscriptionStore()
        self.timeout = timeout

    def is_configured(self) -> bool:
        return self.key_manager.is_configured()

    @property
    def public_key(self) -> str:
        return self.key_manager.public_key_b64

    def send_to_all(
        self,
        *,
        title: str,
        body: str,
        data: Optional[dict[str, Any]] = None,
        tag: str = "sahambot-alert",
        url: str = "/lite/",
        urgency: str = "normal",
    ) -> dict[str, Any]:
        subs = self.store.list_all()
        if not self.is_configured():
            return {
                "webPushConfigured": False,
                "sent": 0,
                "failed": 0,
                "removedInvalid": 0,
                "subscribedBrowsers": len(subs),
                "message": "Kunci VAPID Web Push belum aktif di server",
            }
        if not subs:
            return {
                "webPushConfigured": True,
                "sent": 0,
                "failed": 0,
                "removedInvalid": 0,
                "subscribedBrowsers": 0,
                "message": "Belum ada browser PWA yang subscribe Web Push",
            }

        def _encode_payload(body_text: str) -> bytes:
            return json.dumps(
                {
                    "title": title,
                    "body": body_text,
                    "tag": tag,
                    "url": url,
                    "data": data or {},
                    "sentAt": _now_wib_iso(),
                },
                ensure_ascii=False,
            ).encode("utf-8")

        payload_bytes = _encode_payload(body)
        if len(payload_bytes) > MAX_WEBPUSH_PLAINTEXT_BYTES:
            trimmed = body[:1000]
            while len(trimmed) > 32 and len(_encode_payload(trimmed + "…")) > MAX_WEBPUSH_PLAINTEXT_BYTES:
                trimmed = trimmed[: len(trimmed) // 2]
            payload_bytes = _encode_payload(trimmed + "…")

        sent = 0
        failed = 0
        removed_invalid = 0

        with httpx.Client(timeout=self.timeout, follow_redirects=False) as client:
            for sub in subs:
                endpoint = sub["endpoint"]
                try:
                    validate_push_endpoint(endpoint, check_dns=True)
                    encrypted = encrypt_webpush_payload(payload_bytes, sub["p256dh"], sub["auth"])
                    auth_header = build_vapid_auth_header(
                        endpoint=endpoint,
                        private_key=self.key_manager.private_key,
                        public_key_b64=self.key_manager.public_key_b64,
                    )
                    resp = client.post(
                        endpoint,
                        content=encrypted,
                        headers={
                            "Authorization": auth_header,
                            "Content-Encoding": "aes128gcm",
                            "Content-Type": "application/octet-stream",
                            "TTL": "86400",
                            "Urgency": urgency,
                        },
                    )
                    if 200 <= resp.status_code < 300:
                        sent += 1
                    elif resp.status_code in (404, 410):
                        self.store.unregister(endpoint)
                        removed_invalid += 1
                    else:
                        failed += 1
                        logger.warning("Web Push gagal (status=%d) untuk %s", resp.status_code, urlparse(endpoint).netloc)
                except Exception as exc:
                    failed += 1
                    logger.warning("Error kirim Web Push: %s", exc)

        return {
            "webPushConfigured": True,
            "sent": sent,
            "failed": failed,
            "removedInvalid": removed_invalid,
            "subscribedBrowsers": self.store.count(),
            "message": f"Web Push terkirim ke {sent} browser" if sent else "Tidak ada browser PWA yang menerima Web Push",
        }
