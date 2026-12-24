"""Hourly WIB cron dispatcher for Fly.io Scheduled Machine (--schedule hourly).

Wakes up once per hour on a 256 MB shared-cpu-1x Machine, checks current WIB (UTC+7)
weekday and hour, and calls the corresponding SahamBot backend cron endpoint via HTTPS
(which auto-starts the main app VM when idle). On non-market hours or weekends, exits
immediately in < 0.05s with exit code 0.
"""

from __future__ import annotations

import argparse
import json
import logging
import os
import sys
from datetime import datetime, timedelta, timezone
from typing import Optional

import httpx

logging.basicConfig(level=logging.INFO, format="%(asctime)s [%(levelname)s] %(message)s")
logger = logging.getLogger("sahambot.cron")

WIB_TZ = timezone(timedelta(hours=7))

# Mon-Fri WIB hour -> (endpoint_path, timeout_seconds, job_label)
WIB_CRON_SLOTS: dict[int, tuple[str, float, str]] = {
    8: ("/api/cron/morning-brief", 120.0, "Morning Brief & Token Health"),
    9: ("/api/cron/paper-fills", 120.0, "Paper Portfolio Fills"),
    16: ("/api/cron/closing-brief", 120.0, "Closing Brief & Token Health"),
    17: ("/api/cron/live-scan", 240.0, "Daily Live Scan & Warehouse"),
}


def resolve_cron_job(now_wib: datetime) -> Optional[tuple[str, float, str]]:
    """Return (path, timeout_sec, label) if now_wib matches a weekday IDX cron slot."""
    if now_wib.weekday() >= 5:
        return None
    return WIB_CRON_SLOTS.get(now_wib.hour)


def build_auth_headers() -> dict[str, str]:
    """Read server API/Admin key from Fly.io secrets without ever logging values."""
    api_key = os.getenv("SAHAMBOT_API_KEY", "").strip()
    admin_key = os.getenv("SAHAMBOT_ADMIN_API_KEY", "").strip() or api_key
    headers: dict[str, str] = {"Accept": "application/json"}
    if api_key:
        headers["X-API-Key"] = api_key
    if admin_key:
        headers["X-Admin-Key"] = admin_key
    return headers


def run_cron_tick(
    *,
    now_wib: Optional[datetime] = None,
    target_url: Optional[str] = None,
    dry_run: bool = False,
) -> int:
    current = now_wib or datetime.now(WIB_TZ)
    slot = resolve_cron_job(current)
    if slot is None:
        logger.info("Skip cron tick: %s WIB (outside Mon-Fri 08/09/16/17 slots)", current.strftime("%a %Y-%m-%d %H:%M"))
        return 0

    path, timeout_sec, label = slot
    base = (target_url or os.getenv("CRON_TARGET_URL", "https://sahambot-apps.fly.dev")).strip().rstrip("/")
    url = f"{base}{path}"

    if dry_run:
        logger.info("[DRY-RUN] Would POST %s (%s)", url, label)
        return 0

    headers = build_auth_headers()
    logger.info("Triggering %s -> POST %s", label, url)
    try:
        with httpx.Client(timeout=timeout_sec, follow_redirects=False) as client:
            resp = client.post(url, headers=headers)
        summary = ""
        try:
            data = resp.json()
            if isinstance(data, dict):
                summary = json.dumps(
                    {
                        k: data.get(k)
                        for k in ("status", "briefType", "sent", "webPushSent", "webPushSubscribers", "message")
                        if k in data
                    },
                    ensure_ascii=False,
                )
        except Exception:
            summary = resp.text[:160]
        if 200 <= resp.status_code < 300:
            logger.info("Cron %s succeeded (HTTP %d): %s", label, resp.status_code, summary)
            return 0
        logger.error("Cron %s failed (HTTP %d): %s", label, resp.status_code, summary)
        return 1
    except Exception as exc:
        logger.error("Cron %s request error: %s", label, exc)
        return 1


def main(argv: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="SahamBot Fly.io hourly WIB cron dispatcher")
    parser.add_argument("--dry-run", action="store_true", help="Log scheduled action without calling HTTP endpoint")
    parser.add_argument("--force-hour", type=int, default=None, help="Override WIB hour (8, 9, 16, 17) for manual test")
    args = parser.parse_args(argv)

    now_wib = datetime.now(WIB_TZ)
    if args.force_hour is not None:
        # Force a weekday with the requested WIB hour
        now_wib = datetime(2026, 12, 24, args.force_hour, 0, tzinfo=WIB_TZ)

    return run_cron_tick(now_wib=now_wib, dry_run=args.dry_run)


if __name__ == "__main__":
    sys.exit(main())
