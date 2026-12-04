"""Apply LIVE_EVAL_V1.1 contract amendment and print live scan status + raw/effective progress."""

from __future__ import annotations

import json

from alpha.daily_live_scan import get_live_scan_status, register_live_contract_v1_1
from alpha.reports import get_live_progress_report


def main() -> None:
    amend = register_live_contract_v1_1()
    print("=== LIVE_EVAL_V1.1 AMENDMENT RECORDED ===")
    print(json.dumps(amend, ensure_ascii=False, indent=2))
    print("=== LIVE SCAN STATUS (WITH BROKER SNAPSHOT ALERT) ===")
    print(json.dumps(get_live_scan_status(), ensure_ascii=False, indent=2))
    print("=== LIVE PROGRESS (RAW vs EFFECTIVE N) ===")
    print(json.dumps(get_live_progress_report(engine_version="v1"), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
