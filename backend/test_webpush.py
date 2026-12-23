"""Unit tests for standards-compliant RFC 8291/8292 Web Push (VAPID + aes128gcm)."""

from __future__ import annotations

import base64
import json
import os
import struct
import tempfile
import unittest
from unittest.mock import patch

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import encode_dss_signature
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF
from fastapi.testclient import TestClient

from main import create_app
from webpush import (
    VapidKeyManager,
    WebPushClient,
    WebPushSubscriptionStore,
    _b64url_decode,
    _b64url_encode,
    build_vapid_auth_header,
    encrypt_webpush_payload,
)


def _make_ua_subscription():
    ua_priv = ec.generate_private_key(ec.SECP256R1())
    ua_pub_bytes = ua_priv.public_key().public_bytes(
        encoding=serialization.Encoding.X962,
        format=serialization.PublicFormat.UncompressedPoint,
    )
    auth_secret = os.urandom(16)
    return ua_priv, ua_pub_bytes, auth_secret, _b64url_encode(ua_pub_bytes), _b64url_encode(auth_secret)


class TestWebPushRfc8291And8292(unittest.TestCase):
    def test_aes128gcm_roundtrip_decryption_matches_rfc8291(self) -> None:
        ua_priv, ua_pub_bytes, auth_secret, p256dh_b64, auth_b64 = _make_ua_subscription()
        plaintext = json.dumps({"title": "Alarm BRIS", "body": "BRIS >= 2850"}).encode("utf-8")

        encrypted = encrypt_webpush_payload(plaintext, p256dh_b64, auth_b64)

        # Parse RFC 8188 / RFC 8291 aes128gcm header
        salt = encrypted[:16]
        rs = struct.unpack("!I", encrypted[16:20])[0]
        idlen = encrypted[20]
        self.assertEqual(rs, 4096)
        self.assertEqual(idlen, 65)
        as_pub_bytes = encrypted[21 : 21 + idlen]
        ciphertext = encrypted[21 + idlen :]

        as_pub_key = ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), as_pub_bytes)
        ecdh_secret = ua_priv.exchange(ec.ECDH(), as_pub_key)
        ikm = HKDF(
            algorithm=hashes.SHA256(),
            length=32,
            salt=auth_secret,
            info=b"WebPush: info\x00" + ua_pub_bytes + as_pub_bytes,
        ).derive(ecdh_secret)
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

        decrypted = AESGCM(cek).decrypt(nonce, ciphertext, None)
        self.assertTrue(decrypted.endswith(b"\x02"))
        self.assertEqual(decrypted[:-1], plaintext)

    def test_vapid_jwt_signature_verifies_with_public_key(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            km = VapidKeyManager(key_file=os.path.join(tmp, "vapid.json"))
            self.assertTrue(km.is_configured())
            header = build_vapid_auth_header(
                endpoint="https://fcm.googleapis.com/fcm/send/abc123",
                private_key=km.private_key,
                public_key_b64=km.public_key_b64,
            )
            self.assertTrue(header.startswith("vapid t="))
            jwt_part, key_part = header[len("vapid ") :].split(", ")
            token = jwt_part[2:]
            pub_b64 = key_part[2:]
            self.assertEqual(pub_b64, km.public_key_b64)

            h_b64, p_b64, sig_b64 = token.split(".")
            claims = json.loads(_b64url_decode(p_b64).decode("utf-8"))
            self.assertEqual(claims["aud"], "https://fcm.googleapis.com")
            raw_sig = _b64url_decode(sig_b64)
            self.assertEqual(len(raw_sig), 64)
            r = int.from_bytes(raw_sig[:32], "big")
            s = int.from_bytes(raw_sig[32:], "big")
            der_sig = encode_dss_signature(r, s)

            pub_key = ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), _b64url_decode(pub_b64))
            pub_key.verify(der_sig, f"{h_b64}.{p_b64}".encode("ascii"), ec.ECDSA(hashes.SHA256()))

    def test_subscription_store_and_410_auto_prune_and_api_routes(self) -> None:
        _, _, _, p256dh_b64, auth_b64 = _make_ua_subscription()
        with tempfile.TemporaryDirectory() as tmp:
            km = VapidKeyManager(key_file=os.path.join(tmp, "vapid.json"))
            st = WebPushSubscriptionStore(store_path=os.path.join(tmp, "subs.json"))
            wp = WebPushClient(key_manager=km, store=st)

            app = create_app(api_key="", webpush_client=wp)
            client = TestClient(app)

            r_key = client.get("/api/push/vapid-public-key")
            self.assertEqual(r_key.status_code, 200)
            self.assertTrue(r_key.json()["configured"])
            self.assertEqual(r_key.json()["publicKey"], km.public_key_b64)

            endpoint = "https://updates.push.services.mozilla.com/wpush/v2/test-endpoint"
            r_sub = client.post(
                "/api/push/subscribe",
                json={"endpoint": endpoint, "keys": {"p256dh": p256dh_b64, "auth": auth_b64}, "userAgent": "TestPWA"},
            )
            self.assertEqual(r_sub.status_code, 200)
            self.assertEqual(r_sub.json()["subscribedBrowsers"], 1)

            # Simulate outbound push gateway without intercepting Starlette TestClient
            class _FakeClient:
                def __init__(self, code: int):
                    self._code = code

                def __enter__(self):
                    return self

                def __exit__(self, *args):
                    return False

                def post(self, *args, **kwargs):
                    return type("Resp", (), {"status_code": self._code})()

            with patch("webpush.httpx.Client", return_value=_FakeClient(201)):
                r_test = client.post("/api/push/test")
                self.assertEqual(r_test.status_code, 200)
                self.assertEqual(r_test.json()["sent"], 1)

            # Simulate 410 Gone -> subscription auto-pruned
            with patch("webpush.httpx.Client", return_value=_FakeClient(410)):
                r_test2 = client.post("/api/push/test")
                self.assertEqual(r_test2.status_code, 200)
                self.assertEqual(r_test2.json()["removedInvalid"], 1)
                self.assertEqual(st.count(), 0)


    def test_ssrf_malformed_keys_permissions_and_payload_limit(self):
        import os
        import stat
        from webpush import (
            MAX_WEBPUSH_PLAINTEXT_BYTES,
            WebPushSubscriptionStore,
            encrypt_webpush_payload,
            validate_push_endpoint,
        )

        # 1) SSRF endpoints must be rejected
        for bad_ep in [
            "http://fcm.googleapis.com/fcm/send/1",
            "https://localhost/push",
            "https://127.0.0.1/push",
            "https://169.254.169.254/latest/meta-data",
            "https://10.0.0.5/push",
            "https://192.168.1.10/push",
            "https://sahambot-db.internal/push",
            "https://[::1]/push",
            "https://user:pass@fcm.googleapis.com/push",
        ]:
            with self.assertRaises(ValueError, msg=f"Expected SSRF rejection for {bad_ep}"):
                validate_push_endpoint(bad_ep)

        self.assertEqual(
            validate_push_endpoint("https://fcm.googleapis.com/fcm/send/abc123"),
            "https://fcm.googleapis.com/fcm/send/abc123",
        )

        # 2) Malformed base64 or wrong EC prefix (0x02 instead of 0x04) raises ValueError (-> HTTP 422)
        with tempfile.TemporaryDirectory() as tmp:
            st = WebPushSubscriptionStore(store_path=f"{tmp}/subs.json")
            with self.assertRaises(ValueError):
                st.register("https://fcm.googleapis.com/fcm/send/1", "!!!not-base64!!!", "!!!bad!!!")

            bad_prefix_key = base64.urlsafe_b64encode(b"\x02" + b"\x11" * 64).rstrip(b"=").decode("ascii")
            good_auth = base64.urlsafe_b64encode(os.urandom(16)).rstrip(b"=").decode("ascii")
            with self.assertRaises(ValueError):
                st.register("https://fcm.googleapis.com/fcm/send/1", bad_prefix_key, good_auth)

            # 3) Valid subscription writes store with 0o600 permissions
            ua_priv = ec.generate_private_key(ec.SECP256R1())
            ua_pub = ua_priv.public_key().public_bytes(
                encoding=serialization.Encoding.X962,
                format=serialization.PublicFormat.UncompressedPoint,
            )
            good_p256dh = base64.urlsafe_b64encode(ua_pub).rstrip(b"=").decode("ascii")
            st.register("https://fcm.googleapis.com/fcm/send/ok", good_p256dh, good_auth)
            mode = stat.S_IMODE(os.stat(st.store_path).st_mode)
            self.assertEqual(mode, 0o600)

            # 4) Oversized payload (> MAX_WEBPUSH_PLAINTEXT_BYTES) rejected cleanly
            with self.assertRaises(ValueError):
                encrypt_webpush_payload(b"A" * (MAX_WEBPUSH_PLAINTEXT_BYTES + 1), good_p256dh, good_auth)


if __name__ == "__main__":
    unittest.main()
