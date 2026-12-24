"""Unit tests for backend/cron_runner.py (Fly.io Scheduled Machine WIB dispatcher)."""

from __future__ import annotations

import os
import unittest
from datetime import datetime
from unittest.mock import patch

import cron_runner


class TestCronRunner(unittest.TestCase):
    def test_weekday_wib_slots_resolve_exact_endpoints(self) -> None:
        # 2026-12-24 is Thursday
        self.assertEqual(
            cron_runner.resolve_cron_job(datetime(2026, 12, 24, 8, 15, tzinfo=cron_runner.WIB_TZ))[0],
            "/api/cron/morning-brief",
        )
        self.assertEqual(
            cron_runner.resolve_cron_job(datetime(2026, 12, 24, 9, 5, tzinfo=cron_runner.WIB_TZ))[0],
            "/api/cron/paper-fills",
        )
        self.assertEqual(
            cron_runner.resolve_cron_job(datetime(2026, 12, 24, 16, 10, tzinfo=cron_runner.WIB_TZ))[0],
            "/api/cron/closing-brief",
        )
        self.assertEqual(
            cron_runner.resolve_cron_job(datetime(2026, 12, 24, 17, 20, tzinfo=cron_runner.WIB_TZ))[0],
            "/api/cron/live-scan",
        )
        # Non-slot weekday hour returns None
        self.assertIsNone(cron_runner.resolve_cron_job(datetime(2026, 12, 24, 12, 0, tzinfo=cron_runner.WIB_TZ)))

    def test_weekend_wib_always_skips(self) -> None:
        # 2026-12-26 is Saturday, 2026-12-27 is Sunday
        self.assertIsNone(cron_runner.resolve_cron_job(datetime(2026, 12, 26, 8, 0, tzinfo=cron_runner.WIB_TZ)))
        self.assertIsNone(cron_runner.resolve_cron_job(datetime(2026, 12, 27, 16, 0, tzinfo=cron_runner.WIB_TZ)))

    def test_run_cron_tick_dispatches_with_auth_headers(self) -> None:
        captured = {}

        class _FakeClient:
            def __init__(self, *args, **kwargs):
                pass

            def __enter__(self):
                return self

            def __exit__(self, *args):
                return False

            def post(self, url, headers=None):
                captured["url"] = url
                captured["headers"] = headers or {}
                return type(
                    "Resp",
                    (),
                    {
                        "status_code": 200,
                        "text": '{"status":"ok"}',
                        "json": lambda self: {"status": "ok", "briefType": "morning_brief", "webPushSent": 1},
                    },
                )()

        with patch.dict(os.environ, {"SAHAMBOT_API_KEY": "secret-api-key"}, clear=False), patch(
            "cron_runner.httpx.Client", return_value=_FakeClient()
        ):
            rc = cron_runner.run_cron_tick(
                now_wib=datetime(2026, 12, 24, 8, 5, tzinfo=cron_runner.WIB_TZ),
                target_url="https://sahambot-apps.fly.dev",
            )
        self.assertEqual(rc, 0)
        self.assertEqual(captured["url"], "https://sahambot-apps.fly.dev/api/cron/morning-brief")
        self.assertEqual(captured["headers"]["X-API-Key"], "secret-api-key")
        self.assertEqual(captured["headers"]["X-Admin-Key"], "secret-api-key")


if __name__ == "__main__":
    unittest.main()
