"""Firebase ID Token & Firebase App Check JWT Verifier (Zero Extra Dependencies).

Uses only packages already present in frozen `backend/requirements.txt`:
- `google.oauth2.id_token.verify_firebase_token` for Firebase Auth ID tokens (`Authorization: Bearer <jwt>`).
- `google.auth.jwt.decode` + `cryptography` (bundled with `google-auth`) for Firebase App Check
  RS256 tokens (`X-Firebase-AppCheck: <jwt>`) verified against Google's official JWKS endpoint.

Environment configuration (all opt-in, safe defaults for backwards compatibility):
- `FIREBASE_PROJECT_ID`: Firebase project ID (e.g., `sahambot-prod`).
- `FIREBASE_PROJECT_NUMBER`: Firebase numeric project number (optional, used for App Check `iss`/`aud`).
- `FIREBASE_AUTH_MODE`: `off` (default) | `either` | `required`.
- `FIREBASE_APP_CHECK_REQUIRED`: `true` | `false` (default `false`).
"""

from __future__ import annotations

import base64
import logging
import os
import threading
import time
from typing import Any, Callable, Dict, Optional

import httpx

logger = logging.getLogger("sahambot.firebase_auth")

APP_CHECK_JWKS_URL = "https://firebaseappcheck.googleapis.com/v1/jwks"
APP_CHECK_ISSUER_PREFIX = "https://firebaseappcheck.googleapis.com/"
_JWKS_TTL_SECONDS = 6 * 3600.0
_JWKS_MIN_REFRESH_INTERVAL_SEC = 60.0


class FirebaseAuthError(ValueError):
    """Raised when a Firebase ID token or App Check token fails cryptographic verification."""


def _b64url_to_int(val: str) -> int:
    padded = val + "=" * (-len(val) % 4)
    return int.from_bytes(base64.urlsafe_b64decode(padded.encode("ascii")), "big")


def jwk_rsa_to_pem(jwk: Dict[str, Any]) -> bytes:
    """Convert an RSA JWK dict (`kty='RSA'`, `n`, `e`) to PEM-encoded SubjectPublicKeyInfo."""
    from cryptography.hazmat.primitives import serialization
    from cryptography.hazmat.primitives.asymmetric.rsa import RSAPublicNumbers

    if str(jwk.get("kty") or "").upper() != "RSA":
        raise FirebaseAuthError("Unsupported JWK key type (expected RSA)")
    n_b64 = str(jwk.get("n") or "").strip()
    e_b64 = str(jwk.get("e") or "").strip()
    if not n_b64 or not e_b64:
        raise FirebaseAuthError("Incomplete RSA JWK parameters")
    pub_numbers = RSAPublicNumbers(e=_b64url_to_int(e_b64), n=_b64url_to_int(n_b64))
    pub_key = pub_numbers.public_key()
    return pub_key.public_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    )


class FirebaseTokenVerifier:
    """Thread-safe verifier for Firebase ID tokens and Firebase App Check JWTs."""

    def __init__(
        self,
        *,
        project_id: Optional[str] = None,
        project_number: Optional[str] = None,
        jwks_url: str = APP_CHECK_JWKS_URL,
        http_client: Optional[httpx.Client] = None,
        clock: Callable[[], float] = time.monotonic,
    ) -> None:
        self._project_id = project_id
        self._project_number = project_number
        self._jwks_url = jwks_url
        self._http_client = http_client
        self._clock = clock
        self._jwks_lock = threading.Lock()
        self._jwks_certs: Dict[str, bytes] = {}
        self._jwks_fetched_mono: float = 0.0
        self._google_request: Any = None

    @property
    def project_id(self) -> str:
        if self._project_id is not None:
            return self._project_id.strip()
        return os.getenv("FIREBASE_PROJECT_ID", "").strip()

    @property
    def project_number(self) -> str:
        if self._project_number is not None:
            return self._project_number.strip()
        return os.getenv("FIREBASE_PROJECT_NUMBER", "").strip()

    def _get_google_request(self) -> Any:
        if self._google_request is None:
            from google.auth.transport import requests as ga_requests

            self._google_request = ga_requests.Request()
        return self._google_request

    def verify_id_token(self, token: str) -> Dict[str, Any]:
        """Verify a Firebase Auth ID token and return its verified claims dict."""
        clean = (token or "").strip()
        if clean.lower().startswith("bearer "):
            clean = clean[7:].strip()
        if not clean:
            raise FirebaseAuthError("Firebase ID token kosong")
        pid = self.project_id
        if not pid:
            raise FirebaseAuthError("FIREBASE_PROJECT_ID belum dikonfigurasi di server")
        try:
            from google.oauth2 import id_token as ga_id_token

            claims = ga_id_token.verify_firebase_token(
                clean,
                self._get_google_request(),
                audience=pid,
                clock_skew_in_seconds=60,
            )
            if not isinstance(claims, dict) or not claims.get("sub"):
                raise FirebaseAuthError("Claims Firebase ID token tidak lengkap")
            return claims
        except FirebaseAuthError:
            raise
        except Exception as exc:
            raise FirebaseAuthError(f"Firebase ID token tidak valid: {exc}") from exc

    def _fetch_app_check_certs(self, *, force: bool = False) -> Dict[str, bytes]:
        now_m = self._clock()
        with self._jwks_lock:
            fresh = bool(self._jwks_certs) and (now_m - self._jwks_fetched_mono) < _JWKS_TTL_SECONDS
            if fresh and not force:
                return dict(self._jwks_certs)
            if (
                force
                and self._jwks_certs
                and (now_m - self._jwks_fetched_mono) < _JWKS_MIN_REFRESH_INTERVAL_SEC
            ):
                return dict(self._jwks_certs)

            own_http = self._http_client is None
            http = self._http_client or httpx.Client(trust_env=False, timeout=8.0)
            try:
                resp = http.get(self._jwks_url)
                resp.raise_for_status()
                body = resp.json()
            except Exception as exc:
                if self._jwks_certs:
                    logger.warning("Failed refreshing Firebase App Check JWKS (%s); using cached keys", exc)
                    return dict(self._jwks_certs)
                raise FirebaseAuthError(f"Gagal mengunduh Firebase App Check JWKS: {exc}") from exc
            finally:
                if own_http:
                    http.close()

            keys = body.get("keys") if isinstance(body, dict) else None
            if not isinstance(keys, list) or not keys:
                raise FirebaseAuthError("Firebase App Check JWKS kosong")

            parsed: Dict[str, bytes] = {}
            for jwk in keys:
                if not isinstance(jwk, dict):
                    continue
                kid = str(jwk.get("kid") or "").strip()
                if not kid:
                    continue
                try:
                    parsed[kid] = jwk_rsa_to_pem(jwk)
                except Exception:
                    continue
            if not parsed:
                raise FirebaseAuthError("Tidak ada kunci RSA valid di Firebase App Check JWKS")

            self._jwks_certs = parsed
            self._jwks_fetched_mono = now_m
            return dict(parsed)

    def verify_app_check_token(self, token: str) -> Dict[str, Any]:
        """Verify a Firebase App Check RS256 JWT (`X-Firebase-AppCheck`)."""
        from google.auth import jwt as ga_jwt

        clean = (token or "").strip()
        if not clean:
            raise FirebaseAuthError("Token Firebase App Check kosong")

        pid = self.project_id
        pnum = self.project_number
        if not pid and not pnum:
            raise FirebaseAuthError("FIREBASE_PROJECT_ID / FIREBASE_PROJECT_NUMBER belum dikonfigurasi")

        try:
            header = ga_jwt.decode_header(clean)
        except Exception as exc:
            raise FirebaseAuthError(f"Header App Check JWT tidak valid: {exc}") from exc

        if str(header.get("alg") or "").upper() != "RS256":
            raise FirebaseAuthError("Algoritma App Check JWT tidak didukung (harus RS256)")

        kid = str(header.get("kid") or "").strip()
        certs = self._fetch_app_check_certs(force=False)
        if kid and kid not in certs:
            certs = self._fetch_app_check_certs(force=True)
        if kid and kid not in certs:
            raise FirebaseAuthError("Key ID (kid) App Check JWT tidak dikenali")

        try:
            claims = ga_jwt.decode(
                clean,
                certs=certs,
                verify=True,
                clock_skew_in_seconds=60,
            )
        except Exception as exc:
            raise FirebaseAuthError(f"Signature atau expiry App Check JWT tidak valid: {exc}") from exc

        if not isinstance(claims, dict):
            raise FirebaseAuthError("Payload App Check JWT tidak valid")

        iss = str(claims.get("iss") or "")
        if pnum:
            expected_iss = f"{APP_CHECK_ISSUER_PREFIX}{pnum}"
            if iss != expected_iss:
                raise FirebaseAuthError("Issuer App Check JWT tidak cocok dengan FIREBASE_PROJECT_NUMBER")
        elif not iss.startswith(APP_CHECK_ISSUER_PREFIX):
            raise FirebaseAuthError("Issuer App Check JWT tidak valid")

        raw_aud = claims.get("aud")
        aud_list = raw_aud if isinstance(raw_aud, list) else ([raw_aud] if raw_aud else [])
        aud_set = {str(a) for a in aud_list}
        allowed_auds = set()
        if pnum:
            allowed_auds.add(f"projects/{pnum}")
        if pid:
            allowed_auds.add(f"projects/{pid}")
        if allowed_auds and not (aud_set & allowed_auds):
            raise FirebaseAuthError("Audience App Check JWT tidak cocok dengan proyek Firebase")

        if not claims.get("sub"):
            raise FirebaseAuthError("Subject (app_id) App Check JWT kosong")
        return claims


def extract_bearer_token(authorization: Optional[str]) -> str:
    raw = (authorization or "").strip()
    if raw.lower().startswith("bearer "):
        return raw[7:].strip()
    return ""


def get_firebase_auth_mode() -> str:
    raw = os.getenv("FIREBASE_AUTH_MODE", "").strip().lower()
    if raw in {"off", "either", "required"}:
        return raw
    if os.getenv("FIREBASE_AUTH_REQUIRED", "").strip().lower() in {"1", "true", "yes"}:
        return "required"
    return "off"


def is_firebase_app_check_required() -> bool:
    return os.getenv("FIREBASE_APP_CHECK_REQUIRED", "").strip().lower() in {"1", "true", "yes"}
