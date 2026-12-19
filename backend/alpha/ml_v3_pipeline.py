"""ML v3 Warehouse Feature Pipeline & 60-Day Training Readiness Gate.

Zero extra runtime dependencies for feature assembly and readiness inspection (pure Python + SQLite).
When >= 60 trading days of perishable IDX warehouse data accumulate (`daily_broker_flow`,
`daily_fundamental_snapshots`, `daily_market_extremes`, `daily_macro`, `daily_news_sentiment`,
`ml_catalyst_audits`), this module assembles strictly point-in-time non-OHLCV feature rows aligned
to `(signal_date, ticker)` and optionally trains an upgraded LightGBM LambdaRank/Regressor model
in the offline research venv (`/home/antigravity/.venv-research/bin/python`).

Usage:
  python -m alpha.ml_v3_pipeline --status
  python -m alpha.ml_v3_pipeline --export-csv /tmp/ml_v3_features.csv
"""

from __future__ import annotations

import argparse
import csv
import json
import math
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

from alpha.db import get_conn, init_db
from alpha.market_data import normalize_symbol
from alpha.warehouse import init_warehouse_tables

WIB_TZ = timezone(timedelta(hours=7))

ML_V3_MIN_TRADING_DAYS = 60
ML_V3_MIN_FUNDAMENTAL_DAYS = 40
ML_V3_MIN_MATURE_SAMPLES = 1500

_CATALYST_VERDICT_SCORE: dict[str, float] = {
    "SUPPORTIVE": 1.0,
    "MIXED": 0.0,
    "CAUTION": -0.5,
    "AVOID_CATALYST": -1.0,
}

ML_V3_WAREHOUSE_FEATURE_NAMES: tuple[str, ...] = (
    "wh_top3_conc_1d",
    "wh_top3_conc_5d_mean",
    "wh_foreign_net_ratio_1d",
    "wh_foreign_net_ratio_5d_mean",
    "wh_foreign_vs_retail_div",
    "wh_per_inv",
    "wh_pbv_inv",
    "wh_roe_pct",
    "wh_der_ratio",
    "wh_div_yield_pct",
    "wh_fcf_yield_pct",
    "wh_is_fca",
    "wh_market_ara_breadth",
    "wh_market_arb_breadth",
    "wh_news_sentiment_5d",
    "wh_catalyst_verdict_num",
    "wh_usdidr_chg_5d",
)


def _safe_float(val: Any) -> Optional[float]:
    if val is None or isinstance(val, bool):
        return None
    try:
        f = float(val)
    except (TypeError, ValueError):
        return None
    return f if math.isfinite(f) else None


def _table_exists(conn: Any, table_name: str) -> bool:
    row = conn.execute(
        "SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
        (table_name,),
    ).fetchone()
    return row is not None


def _distinct_days(conn: Any, table_name: str, date_col: str) -> int:
    if not _table_exists(conn, table_name):
        return 0
    row = conn.execute(f"SELECT COUNT(DISTINCT {date_col}) FROM {table_name}").fetchone()
    return int(row[0] or 0) if row else 0


def get_ml_v3_readiness(*, db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Inspect warehouse data maturity against ML v3 training readiness gates (>= 60 trading days)."""
    init_db(db_path)
    init_warehouse_tables(db_path)
    conn = get_conn(db_path)

    broker_days = _distinct_days(conn, "daily_broker_flow", "trade_date")
    foreign_days = _distinct_days(conn, "daily_foreign_flow", "trade_date")
    extremes_days = _distinct_days(conn, "daily_market_extremes", "trade_date")
    fundamental_days = _distinct_days(conn, "daily_fundamental_snapshots", "trade_date")
    macro_days = _distinct_days(conn, "daily_macro", "trade_date")
    news_days = _distinct_days(conn, "daily_news_sentiment", "trade_date")
    catalyst_days = _distinct_days(conn, "ml_catalyst_audits", "audit_date")

    mature_ml_rows = 0
    if _table_exists(conn, "ml_shadow_predictions"):
        r_mat = conn.execute(
            "SELECT COUNT(*) FROM ml_shadow_predictions WHERE outcome_status='DONE'"
        ).fetchone()
        mature_ml_rows = int(r_mat[0] or 0) if r_mat else 0

    flow_days = max(broker_days, foreign_days)
    flow_ready = flow_days >= ML_V3_MIN_TRADING_DAYS
    fund_ready = fundamental_days >= ML_V3_MIN_FUNDAMENTAL_DAYS
    extremes_ready = extremes_days >= ML_V3_MIN_TRADING_DAYS
    samples_ready = mature_ml_rows >= ML_V3_MIN_MATURE_SAMPLES

    ready_to_train = bool(flow_ready and fund_ready and extremes_ready and samples_ready)
    days_remaining_est = max(
        0,
        ML_V3_MIN_TRADING_DAYS - min(flow_days, extremes_days),
        ML_V3_MIN_FUNDAMENTAL_DAYS - fundamental_days,
    )

    return {
        "status": "READY" if ready_to_train else "COLLECTING",
        "readyToTrain": ready_to_train,
        "minTradingDaysRequired": ML_V3_MIN_TRADING_DAYS,
        "minFundamentalDaysRequired": ML_V3_MIN_FUNDAMENTAL_DAYS,
        "minMatureSamplesRequired": ML_V3_MIN_MATURE_SAMPLES,
        "estimatedTradingDaysRemaining": days_remaining_est,
        "coverageDays": {
            "brokerFlow": broker_days,
            "foreignFlow": foreign_days,
            "marketExtremes": extremes_days,
            "fundamentals": fundamental_days,
            "macro": macro_days,
            "newsSentiment": news_days,
            "catalystAudits": catalyst_days,
        },
        "matureMlShadowRows": mature_ml_rows,
        "featureCount": len(ML_V3_WAREHOUSE_FEATURE_NAMES),
        "featureNames": list(ML_V3_WAREHOUSE_FEATURE_NAMES),
        "checkedAtWib": datetime.now(WIB_TZ).isoformat(timespec="seconds"),
    }


def extract_pit_warehouse_features(
    ticker: str,
    as_of_date: str,
    *,
    db_path: Optional[Path | str] = None,
) -> dict[str, Optional[float]]:
    """Extract strictly point-in-time (`trade_date <= as_of_date`) ML v3 warehouse features."""
    init_db(db_path)
    init_warehouse_tables(db_path)
    conn = get_conn(db_path)
    tk = normalize_symbol(ticker)
    as_of = str(as_of_date)[:10]

    out: dict[str, Optional[float]] = {k: None for k in ML_V3_WAREHOUSE_FEATURE_NAMES}

    # 1) Broker & Foreign flow (last 5 available sessions <= as_of)
    bf_rows = conn.execute(
        """
        SELECT top3_concentration, foreign_net_ratio, foreign_broker_net, retail_broker_net, total_value
        FROM daily_broker_flow
        WHERE ticker=? AND trade_date <= ?
        ORDER BY trade_date DESC
        LIMIT 5
        """,
        (tk, as_of),
    ).fetchall()
    if bf_rows:
        t3_vals = [_safe_float(r["top3_concentration"]) for r in bf_rows]
        t3_clean = [v for v in t3_vals if v is not None]
        if t3_clean:
            out["wh_top3_conc_1d"] = round(t3_clean[0], 6)
            out["wh_top3_conc_5d_mean"] = round(sum(t3_clean) / len(t3_clean), 6)

        fn_vals = [_safe_float(r["foreign_net_ratio"]) for r in bf_rows]
        fn_clean = [v for v in fn_vals if v is not None]
        if fn_clean:
            out["wh_foreign_net_ratio_1d"] = round(fn_clean[0], 6)
            out["wh_foreign_net_ratio_5d_mean"] = round(sum(fn_clean) / len(fn_clean), 6)

        f_net = _safe_float(bf_rows[0]["foreign_broker_net"])
        r_net = _safe_float(bf_rows[0]["retail_broker_net"])
        tot_v = _safe_float(bf_rows[0]["total_value"])
        if f_net is not None and r_net is not None and tot_v and tot_v > 0:
            out["wh_foreign_vs_retail_div"] = round((f_net - r_net) / tot_v, 6)

    # 2) Point-in-time fundamentals (latest snapshot <= as_of)
    f_row = conn.execute(
        """
        SELECT per, pbv, roe_pct, der_ratio, dividend_yield_pct, fcf_yield_pct
        FROM daily_fundamental_snapshots
        WHERE ticker=? AND trade_date <= ?
        ORDER BY trade_date DESC
        LIMIT 1
        """,
        (tk, as_of),
    ).fetchone()
    if f_row:
        per = _safe_float(f_row["per"])
        pbv = _safe_float(f_row["pbv"])
        if per is not None and per > 0:
            out["wh_per_inv"] = round(min(1.0, 1.0 / per), 6)
        if pbv is not None and pbv > 0:
            out["wh_pbv_inv"] = round(min(5.0, 1.0 / pbv), 6)
        out["wh_roe_pct"] = _safe_float(f_row["roe_pct"])
        out["wh_der_ratio"] = _safe_float(f_row["der_ratio"])
        out["wh_div_yield_pct"] = _safe_float(f_row["dividend_yield_pct"])
        out["wh_fcf_yield_pct"] = _safe_float(f_row["fcf_yield_pct"])

    # 3) Microstructure FCA & Market ARA/ARB breadth
    ms_row = conn.execute(
        """
        SELECT is_fca FROM daily_microstructure_flags
        WHERE ticker=? AND trade_date <= ?
        ORDER BY trade_date DESC LIMIT 1
        """,
        (tk, as_of),
    ).fetchone()
    if ms_row is not None:
        out["wh_is_fca"] = 1.0 if int(ms_row["is_fca"] or 0) else 0.0

    ext_row = conn.execute(
        """
        SELECT universe_checked, ara_count, arb_count
        FROM daily_market_extremes
        WHERE trade_date <= ?
        ORDER BY trade_date DESC LIMIT 1
        """,
        (as_of,),
    ).fetchone()
    if ext_row and int(ext_row["universe_checked"] or 0) > 0:
        n_chk = float(ext_row["universe_checked"])
        out["wh_market_ara_breadth"] = round(float(ext_row["ara_count"] or 0) / n_chk, 5)
        out["wh_market_arb_breadth"] = round(float(ext_row["arb_count"] or 0) / n_chk, 5)

    # 4) News sentiment (trailing 5 rows <= as_of) & Catalyst audit verdict
    news_rows = conn.execute(
        """
        SELECT sentiment_score FROM daily_news_sentiment
        WHERE ticker=? AND trade_date <= ?
        ORDER BY trade_date DESC LIMIT 5
        """,
        (tk, as_of),
    ).fetchall()
    if news_rows:
        s_vals = [_safe_float(r["sentiment_score"]) for r in news_rows]
        s_clean = [v for v in s_vals if v is not None]
        if s_clean:
            out["wh_news_sentiment_5d"] = round(sum(s_clean) / len(s_clean), 4)

    if _table_exists(conn, "ml_catalyst_audits"):
        cat_row = conn.execute(
            """
            SELECT verdict FROM ml_catalyst_audits
            WHERE ticker=? AND audit_date <= ?
            ORDER BY audit_date DESC LIMIT 1
            """,
            (tk, as_of),
        ).fetchone()
        if cat_row and cat_row["verdict"]:
            out["wh_catalyst_verdict_num"] = _CATALYST_VERDICT_SCORE.get(
                str(cat_row["verdict"]).strip().upper(), 0.0
            )

    # 5) Macro USD/IDR 5-session change (<= as_of)
    mac_rows = conn.execute(
        """
        SELECT close FROM daily_macro
        WHERE symbol IN ('USDIDR', 'USDIDR=X') AND trade_date <= ?
        ORDER BY trade_date DESC LIMIT 6
        """,
        (as_of,),
    ).fetchall()
    if len(mac_rows) >= 2:
        c_now = _safe_float(mac_rows[0]["close"])
        c_prev = _safe_float(mac_rows[-1]["close"])
        if c_now and c_prev and c_prev > 0:
            out["wh_usdidr_chg_5d"] = round(((c_now / c_prev) - 1.0) * 100.0, 4)

    return out


def build_ml_v3_dataset(
    *,
    db_path: Optional[Path | str] = None,
    only_mature: bool = True,
) -> list[dict[str, Any]]:
    """Join `ml_shadow_predictions` rows with point-in-time warehouse features for ML v3 training."""
    init_db(db_path)
    init_warehouse_tables(db_path)
    conn = get_conn(db_path)
    if not _table_exists(conn, "ml_shadow_predictions"):
        return []

    where = "WHERE outcome_status='DONE'" if only_mature else ""
    rows = conn.execute(
        f"""
        SELECT signal_date, ticker, raw_rank_score, cs_rank_pct, outcome_20d, excess_20d
        FROM ml_shadow_predictions
        {where}
        ORDER BY signal_date ASC, ticker ASC
        """
    ).fetchall()

    dataset: list[dict[str, Any]] = []
    for r in rows:
        tk = str(r["ticker"])
        sd = str(r["signal_date"])[:10]
        feats = extract_pit_warehouse_features(tk, sd, db_path=db_path)
        dataset.append(
            {
                "signal_date": sd,
                "ticker": tk,
                "ohlcv_v2_rank_score": _safe_float(r["raw_rank_score"]),
                "ohlcv_v2_cs_rank_pct": _safe_float(r["cs_rank_pct"]),
                "outcome_20d": _safe_float(r["outcome_20d"]),
                "excess_20d": _safe_float(r["excess_20d"]),
                **feats,
            }
        )
    return dataset


def export_ml_v3_dataset_csv(
    output_path: Path | str,
    *,
    db_path: Optional[Path | str] = None,
    only_mature: bool = True,
) -> dict[str, Any]:
    """Export assembled ML v3 training dataset to CSV for offline LightGBM research."""
    rows = build_ml_v3_dataset(db_path=db_path, only_mature=only_mature)
    out_p = Path(output_path)
    out_p.parent.mkdir(parents=True, exist_ok=True)
    fieldnames = [
        "signal_date",
        "ticker",
        "ohlcv_v2_rank_score",
        "ohlcv_v2_cs_rank_pct",
        "outcome_20d",
        "excess_20d",
        *ML_V3_WAREHOUSE_FEATURE_NAMES,
    ]
    with out_p.open("w", newline="", encoding="utf-8") as fh:
        writer = csv.DictWriter(fh, fieldnames=fieldnames)
        writer.writeheader()
        for row in rows:
            writer.writerow(row)
    return {"status": "OK", "rows": len(rows), "outputPath": str(out_p)}


def main() -> None:
    parser = argparse.ArgumentParser(description="SahamBot ML v3 Warehouse Feature Pipeline")
    parser.add_argument("--status", action="store_true", help="Print ML v3 training readiness JSON")
    parser.add_argument("--export-csv", default="", help="Export assembled PIT feature dataset to CSV")
    parser.add_argument("--include-pending", action="store_true", help="Include non-matured shadow rows in export")
    args = parser.parse_args()

    if args.export_csv:
        res = export_ml_v3_dataset_csv(args.export_csv, only_mature=not args.include_pending)
        print(json.dumps(res, ensure_ascii=False, indent=2))
        return

    print(json.dumps(get_ml_v3_readiness(), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
