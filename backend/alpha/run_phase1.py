"""CLI runner for Alpha Engine v2.0 Phase 1 (5-ticker smoke test -> 60-ticker backfill + reports)."""

from __future__ import annotations

import json

from alpha.backfiller import backfill_outcomes, replay_history
from alpha.db import init_db
from alpha.engine_adapter import SahamBotEngine
from alpha.market_data import refresh_universe
from alpha.reports import (
    get_score_validity_report,
    get_veto_postmortem_report,
    get_weight_calibration_report,
)
from providers import IDX_UNIVERSE, IDXMarketDataService


def main() -> None:
    init_db()
    svc = IDXMarketDataService()
    engine = SahamBotEngine(svc)
    syariah_60 = [t for t, m in IDX_UNIVERSE.items() if m.get("isSyariah")][:60]

    smoke_5 = syariah_60[:5]
    r_smoke = refresh_universe(smoke_5, sleep_s=0.1, period="3y")
    bf_smoke = replay_history(smoke_5, engine, months=12, step_bars=5, min_bars=250)
    out_smoke = backfill_outcomes()
    print("=== SMOKE 5 TICKERS ===")
    print(json.dumps({"refresh": r_smoke, "backfill": bf_smoke, "outcomes": out_smoke}, ensure_ascii=False))

    rest_55 = syariah_60[5:]
    r_rest = refresh_universe(rest_55, sleep_s=0.1, period="3y")
    bf_rest = replay_history(rest_55, engine, months=12, step_bars=5, min_bars=250)
    out_all = backfill_outcomes()
    print("=== SCALE 60 TICKERS ===")
    print(
        json.dumps(
            {
                "refresh_rest": {"ok": r_rest["ok"], "fail": r_rest["fail"]},
                "backfill_rest": bf_rest,
                "outcomes": out_all,
            },
            ensure_ascii=False,
        )
    )

    print("=== REPORT: SCORE VALIDITY ===")
    print(json.dumps(get_score_validity_report(), ensure_ascii=False, indent=2))
    print("=== REPORT: CALIBRATE WEIGHTS ===")
    print(json.dumps(get_weight_calibration_report(log_proposal=True), ensure_ascii=False, indent=2))
    print("=== REPORT: VETO POSTMORTEM ===")
    print(json.dumps(get_veto_postmortem_report(n_bootstrap=500), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
