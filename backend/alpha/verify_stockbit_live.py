"""Verify Stockbit server token, live enrichment on SMRA, and broker_snapshot persistence."""

from __future__ import annotations

import json

from alpha.daily_live_scan import get_live_scan_status
from alpha.db import get_conn, init_db, tx
from stockbit_provider import StockbitProvider


def main() -> None:
    init_db()
    sb = StockbitProvider()
    st = sb.get_status(allow_refresh=True)
    # Strip any raw token fields if ever present
    safe_status = {k: v for k, v in st.items() if "token" not in k.lower()}
    print("=== STOCKBIT SERVER STATUS ===")
    print(json.dumps(safe_status, ensure_ascii=False, indent=2))

    enr = sb.get_enrichment("SMRA")
    bandar = enr.get("bandar") or {}
    ob = enr.get("orderbook") or {}
    print("=== LIVE SMRA ENRICHMENT CHECK ===")
    print(
        json.dumps(
            {
                "available": enr.get("available"),
                "circuitState": (enr.get("status") or {}).get("circuitState"),
                "brokerAccDist": bandar.get("brokerAccDist"),
                "top1AccDist": bandar.get("top1AccDist"),
                "lastPrice": ob.get("lastPrice"),
                "netForeign": ob.get("netForeign"),
            },
            ensure_ascii=False,
            indent=2,
        )
    )

    if enr.get("available"):
        conn = get_conn()
        row = conn.execute(
            "SELECT id, signal_date FROM signal_log WHERE source='LIVE' AND ticker='SMRA' ORDER BY id DESC LIMIT 1"
        ).fetchone()
        if row:
            with tx() as cx:
                cx.execute(
                    "INSERT OR REPLACE INTO broker_snapshot (signal_id, ticker, signal_date, snapshot_json) VALUES (?,?,?,?)",
                    (int(row["id"]), "SMRA", str(row["signal_date"]), json.dumps(enr, ensure_ascii=False)),
                )
            print("Saved live SMRA broker_snapshot for", row["signal_date"])

    print("=== UPDATED LIVE SCAN STATUS ===")
    print(json.dumps(get_live_scan_status(), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
