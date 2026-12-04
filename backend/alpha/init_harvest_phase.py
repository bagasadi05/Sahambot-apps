"""Initialize Harvest Phase: record freeze/prereg contracts, expand universe 60->120, and print live-progress."""

from __future__ import annotations

import json

from alpha.daily_live_scan import register_freeze_and_prereg_contract, run_daily_live_scan
from alpha.reports import get_live_progress_report
from providers import IDX_UNIVERSE, IDXMarketDataService
from stockbit_provider import StockbitProvider


def main() -> None:
    contracts = register_freeze_and_prereg_contract()
    print("=== FORMAL FREEZE & PREREGISTER CONTRACT ===")
    print(json.dumps(contracts, ensure_ascii=False, indent=2))

    svc = IDXMarketDataService()
    sb = StockbitProvider()
    syariah_120 = [t for t, m in IDX_UNIVERSE.items() if m.get("isSyariah")][:120]
    # Refresh & ingest tickers 61..120 (first 60 are already cached & inserted today via INSERT OR IGNORE)
    res = run_daily_live_scan(
        syariah_120,
        svc,
        engine_version="v1",
        refresh_first=True,
        stockbit_provider=sb,
    )
    print("=== EXPANSION 60->120 LIVE SCAN ===")
    print(json.dumps(res, ensure_ascii=False, indent=2))

    prog = get_live_progress_report(engine_version="v1")
    print("=== REPORT: LIVE PROGRESS ===")
    print(json.dumps(prog, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
