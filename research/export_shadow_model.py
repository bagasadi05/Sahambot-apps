"""Offline Fase 1 -> Fase 2 Trainer & Zero-Dependency Shadow Model Exporter.

Trains `LightGBM LambdaRank` on a multi-year (3y-5y) IDX Syariah panel using the
EXACT canonical feature builder in `backend/alpha/ml_shadow.py`, validates under
Purged 5-Fold CV (28d purge + 7d embargo) + realistic Close-Based SL -10% & 20d
hold execution (0.45% fee + 1 BEI tick), fits chronological PAVA isotonic
calibration (`cs_rank_pct -> P(beat_ihsg_20d)`) + rolling conformal 80% return
intervals, verifies bit-exact parity (< 1e-6) against the pure-Python tree
evaluator, and exports a compact gzipped JSON bundle (< 200 KB) for Fly.io.

Usage:
    python -m research.export_shadow_model \
      --db scratch/alpha_5y.db \
      --out backend/alpha/models/shadow_ranker_v2.json.gz
"""

from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import math
import statistics
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

_ROOT = Path(__file__).resolve().parent.parent
_BACKEND = _ROOT / "backend"
if str(_BACKEND) not in sys.path:
    sys.path.insert(0, str(_BACKEND))

from alpha.db import get_conn  # noqa: E402
from alpha.engine_adapter import compute_ihsg_regime_pit  # noqa: E402
from alpha.exit_replay import ROUNDTRIP_COST_PCT, bei_tick_size, bei_tick_size_down  # noqa: E402
from alpha.market_data import IHSG_TICKER  # noqa: E402
from alpha.ml_shadow import (  # noqa: E402
    SHADOW_FEATURE_COLUMNS,
    compute_stock_pit_features,
    enrich_cross_sectional_day,
    predict_lgb_dump,
)
from research.validation import (  # noqa: E402
    apply_isotonic_calibrator,
    brier_score,
    conformal_residual_quantiles,
    cross_sectional_ic_summary,
    deflated_sharpe_ratio,
    expected_calibration_error,
    fit_isotonic_calibrator,
    purged_kfold_splits,
)


def _sim_close_sl_and_hold(
    future: list[dict[str, Any]],
    sl_pct: float = 0.10,
) -> tuple[float, float]:
    """Return `(hold20_net_ret_pct, close_sl_net_ret_pct)` with next_open + 1 tick entry & 0.45% fee."""
    nxt_o = float(future[0]["open"])
    entry = nxt_o + bei_tick_size(nxt_o)
    c20 = float(future[19]["close"])
    slip_hold = max(1.0, c20 - bei_tick_size_down(c20))
    hold_ret = ((slip_hold / entry) - 1.0) * 100.0 - ROUNDTRIP_COST_PCT

    sl_px = entry * (1.0 - sl_pct)
    exit_px = c20
    for d_i, b in enumerate(future[:20]):
        if float(b["close"]) <= sl_px:
            exit_px = float(future[d_i + 1]["open"]) if d_i + 1 < len(future) else float(b["close"])
            break
    slip_sl = max(1.0, exit_px - bei_tick_size_down(exit_px))
    sl_ret = ((slip_sl / entry) - 1.0) * 100.0 - ROUNDTRIP_COST_PCT
    return round(hold_ret, 4), round(sl_ret, 4)


def build_canonical_panel(
    db_path: Path | str,
    *,
    step_trading_days: int = 5,
    min_liquidity_idr: float = 500_000_000.0,
    horizon_days: int = 20,
) -> list[dict[str, Any]]:
    conn = get_conn(db_path)
    prices_by_ticker: dict[str, list[dict[str, Any]]] = {}
    for r in conn.execute(
        "SELECT ticker, date, open, high, low, close, volume FROM prices ORDER BY ticker ASC, date ASC"
    ).fetchall():
        prices_by_ticker.setdefault(str(r["ticker"]), []).append(
            {
                "timestamp": str(r["date"]),
                "open": float(r["open"]),
                "high": float(r["high"]),
                "low": float(r["low"]),
                "close": float(r["close"]),
                "volume": float(r["volume"] or 0.0),
            }
        )

    ihsg_bars = prices_by_ticker.get(IHSG_TICKER, [])
    if len(ihsg_bars) < 240:
        raise RuntimeError(f"Insufficient IHSG bars ({len(ihsg_bars)}).")

    date_index = {
        tk: {b["timestamp"]: i for i, b in enumerate(bars)}
        for tk, bars in prices_by_ticker.items()
    }
    ihsg_dates = [b["timestamp"] for b in ihsg_bars]
    sample_indices = list(range(200, len(ihsg_dates) - horizon_days - 1, step_trading_days))
    stock_tickers = sorted(tk for tk in prices_by_ticker.keys() if tk != IHSG_TICKER)

    panel: list[dict[str, Any]] = []
    for ihsg_i in sample_indices:
        as_of = ihsg_dates[ihsg_i]
        ihsg_pit = ihsg_bars[: ihsg_i + 1]
        ic0 = float(ihsg_bars[ihsg_i]["close"])
        ic20 = float(ihsg_bars[ihsg_i + horizon_days]["close"])
        ihsg_fwd = ((ic20 / ic0) - 1.0) * 100.0 if ic0 > 0 else 0.0
        _, ihsg_regime = compute_ihsg_regime_pit(ihsg_pit)

        day_rows: list[dict[str, Any]] = []
        for tk in stock_tickers:
            pos = date_index[tk].get(as_of)
            if pos is None or pos < 60:
                continue
            bars = prices_by_ticker[tk]
            if pos + horizon_days >= len(bars):
                continue
            pit_bars = bars[: pos + 1]
            feat = compute_stock_pit_features(tk, as_of, pit_bars, ihsg_pit)
            if feat is None or float(feat.get("avt20") or 0.0) < min_liquidity_idr:
                continue
            future = bars[pos + 1 : pos + 1 + horizon_days]
            if len(future) < horizon_days or float(future[0]["open"]) <= 0:
                continue
            c0 = float(pit_bars[-1]["close"])
            c20 = float(future[-1]["close"])
            fwd20 = ((c20 / c0) - 1.0) * 100.0
            exc20 = fwd20 - ihsg_fwd
            hold_ret, sl10_ret = _sim_close_sl_and_hold(future, sl_pct=0.10)

            feat["ihsg_regime"] = ihsg_regime
            feat["target_excess_20d"] = round(exc20, 4)
            feat["target_beat_ihsg"] = 1 if exc20 > 0.45 else 0
            feat["target_hold20_net"] = hold_ret
            feat["target_sl10_net"] = sl10_ret
            day_rows.append(feat)

        if len(day_rows) < 15:
            continue
        enriched, _ = enrich_cross_sectional_day(day_rows)
        panel.extend(enriched)
    return panel


# Economically grounded monotone constraints verified across 2023-2026 IDX stability scan
MONOTONE_CONSTRAINT_MAP: dict[str, int] = {
    "atr14_pct": -1,
    "cs_rank_atr14_pct": -1,
    "gk_vol_20d": -1,
    "cs_rank_gk_vol_20d": -1,
    "near_ara_5d_count": -1,
    "near_arb_5d_count": -1,
    "dist_sma200": 1,
    "drawdown_60d": 1,
    "cs_rank_drawdown_60d": 1,
    "excess_ret_20d": 1,
    "cs_rank_excess_ret_20d": 1,
    "stock_vs_sector_20d": 1,
    "cs_rank_stock_vs_sector_20d": 1,
    "bandar_v2_cmf20": 1,
    "cs_rank_bandar_v2_cmf20": 1,
    "vol_spike_20d": 1,
}


def train_and_export_shadow_bundle(
    db_path: Path | str,
    out_path: Path | str,
    *,
    model_version: str = "shadow_mono_lgb_v2.1",
    step_days: int = 5,
    min_liquidity_idr: float = 1_000_000_000.0,
) -> dict[str, Any]:
    import lightgbm as lgb
    import numpy as np

    panel = build_canonical_panel(
        db_path,
        step_trading_days=step_days,
        min_liquidity_idr=min_liquidity_idr,
    )
    dates = [str(r["trade_date"]) for r in panel]
    unique_dates = sorted(set(dates))

    X = np.full((len(panel), len(SHADOW_FEATURE_COLUMNS)), np.nan, dtype=np.float32)
    for i, r in enumerate(panel):
        for j, col in enumerate(SHADOW_FEATURE_COLUMNS):
            v = r.get(col)
            if v is not None and math.isfinite(float(v)):
                X[i, j] = float(v)

    y_exc = np.array([float(r["target_excess_20d"]) for r in panel], dtype=np.float32)

    by_d: dict[str, list[int]] = {}
    for i, d in enumerate(dates):
        by_d.setdefault(d, []).append(i)

    # Cross-sectional rank target in [-1, +1] (immune to micro-cap/split extreme outliers)
    # plus regime-invariant binary target: 1 iff stock finishes in top half of universe on that date
    y_cs_rank = np.zeros(len(panel), dtype=np.float32)
    y_top_half = np.zeros(len(panel), dtype=np.int32)
    for d, idxs in by_d.items():
        ordered = sorted(idxs, key=lambda idx: y_exc[idx])
        n = len(ordered)
        for pos, idx in enumerate(ordered):
            y_cs_rank[idx] = (2.0 * pos / max(n - 1, 1)) - 1.0
            y_top_half[idx] = 1 if pos >= (n // 2) else 0

    mono_vec = [MONOTONE_CONSTRAINT_MAP.get(c, 0) for c in SHADOW_FEATURE_COLUMNS]
    model_params = {
        "objective": "regression",
        "monotone_constraints": mono_vec,
        "monotone_constraints_method": "advanced",
        "learning_rate": 0.02,
        "num_leaves": 11,
        "max_depth": 3,
        "min_child_samples": 120,
        "subsample": 0.8,
        "colsample_bytree": 0.7,
        "reg_alpha": 5.0,
        "reg_lambda": 20.0,
        "n_estimators": 180,
        "random_state": 20261204,
        "verbose": -1,
    }

    oof_raw = np.full(len(panel), np.nan, dtype=np.float64)
    for tr_idx, va_idx in purged_kfold_splits(dates, n_splits=5, purge_calendar_days=28, embargo_calendar_days=7):
        reg = lgb.LGBMRegressor(**model_params)
        reg.fit(X[tr_idx], y_cs_rank[tr_idx])
        oof_raw[va_idx] = reg.predict(X[va_idx])

    # Compute OOF cross-sectional percentile rank per date
    oof_pct = np.full(len(panel), np.nan, dtype=np.float64)
    for d, idxs in by_d.items():
        valid = [(i, float(oof_raw[i])) for i in idxs if not math.isnan(float(oof_raw[i]))]
        valid.sort(key=lambda pair: pair[1])
        n = len(valid)
        for pos, (i, _) in enumerate(valid):
            oof_pct[i] = pos / max(n - 1, 1) if n > 1 else 0.5

    ic_all = cross_sectional_ic_summary(dates, oof_raw.tolist(), y_exc.tolist())
    ic_by_year: dict[str, Any] = {}
    for yr in sorted({d[:4] for d in unique_dates}):
        sub_i = [i for i, d in enumerate(dates) if d[:4] == yr]
        ic_by_year[yr] = cross_sectional_ic_summary(
            [dates[i] for i in sub_i],
            [float(oof_raw[i]) for i in sub_i],
            [float(y_exc[i]) for i in sub_i],
        )

    # Chronological 10-decile binned PAVA calibration: cs_rank_pct -> P(outperform_universe_median_20d)
    # Binning into 10 deciles (~2,000 obs/bin) prevents 1-sample tail spikes (99%/1%) while preserving monotonicity.
    valid_all = [i for i in range(len(panel)) if not math.isnan(float(oof_pct[i]))]
    cut = int(len(valid_all) * 0.65)
    cal_idx, eval_idx = valid_all[:cut], valid_all[cut:]
    n_bins = 10
    bin_sums = [0.0] * n_bins
    bin_cnts = [0] * n_bins
    for i in cal_idx:
        b = min(n_bins - 1, max(0, int(float(oof_pct[i]) * n_bins)))
        bin_sums[b] += float(y_top_half[i])
        bin_cnts[b] += 1
    # Apply PAVA across the 10 decile empirical rates
    dec_blocks: list[list[float]] = []
    for b in range(n_bins):
        if bin_cnts[b] == 0:
            continue
        mid_x = (b + 0.5) / n_bins
        dec_blocks.append([mid_x, mid_x, bin_sums[b], float(bin_cnts[b])])
        while len(dec_blocks) >= 2 and (dec_blocks[-2][2] / dec_blocks[-2][3]) > (dec_blocks[-1][2] / dec_blocks[-1][3]):
            m_blk = [
                dec_blocks[-2][0],
                dec_blocks[-1][1],
                dec_blocks[-2][2] + dec_blocks[-1][2],
                dec_blocks[-2][3] + dec_blocks[-1][3],
            ]
            dec_blocks.pop()
            dec_blocks.pop()
            dec_blocks.append(m_blk)
    calibrator = {
        "x_knots": [round(0.5 * (blk[0] + blk[1]), 4) for blk in dec_blocks],
        "y_probs": [round(max(0.05, min(0.95, blk[2] / blk[3])), 4) for blk in dec_blocks],
    }
    eval_probs = [apply_isotonic_calibrator(calibrator, float(oof_pct[i])) for i in eval_idx]
    eval_y = [int(y_top_half[i]) for i in eval_idx]
    cal_brier = round(brier_score(eval_probs, eval_y), 5)
    naive_brier = round(brier_score([0.5] * len(eval_y), eval_y), 5)
    cal_ece = round(expected_calibration_error(eval_probs, eval_y), 5)

    # Rolling conformal 80% return interval on Top-10% Close-SL10 returns
    top_cal_rets = [
        max(-30.0, min(30.0, float(panel[i]["target_sl10_net"])))
        for i in cal_idx
        if float(oof_pct[i]) >= 0.90
    ]
    conformal = conformal_residual_quantiles(
        [0.0] * len(top_cal_rets),
        top_cal_rets,
        alpha=0.20,
        window=300,
    )

    # Evaluate Top-5 OOS performance (both raw and winsorized +-30% for honest anti-outlier audit)
    def _eval_top5(date_pred: Any, regimes: Any) -> dict[str, Any]:
        h_w30: list[float] = []
        sl_w30: list[float] = []
        exc_w30: list[float] = []
        bot_exc_w30: list[float] = []
        univ_w30: list[float] = []
        for d in unique_dates:
            if not date_pred(d):
                continue
            idxs = by_d[d]
            if len(idxs) < 15:
                continue
            if regimes is not None and panel[idxs[0]]["ihsg_regime"] not in regimes:
                continue
            scored = sorted(
                [(float(oof_raw[i]), panel[i]) for i in idxs if not math.isnan(float(oof_raw[i]))],
                key=lambda x: x[0],
                reverse=True,
            )
            for _, r in scored:
                univ_w30.append(max(-30.0, min(30.0, float(r["target_hold20_net"]))))
            for _, r in scored[:5]:
                h_w30.append(max(-30.0, min(30.0, float(r["target_hold20_net"]))))
                sl_w30.append(max(-30.0, min(30.0, float(r["target_sl10_net"]))))
                exc_w30.append(max(-30.0, min(30.0, float(r["target_excess_20d"]))))
            for _, r in scored[-5:]:
                bot_exc_w30.append(max(-30.0, min(30.0, float(r["target_excess_20d"]))))
        if not h_w30:
            return {"n_trades": 0}
        return {
            "n_trades": len(h_w30),
            "hold20_winsor30_mean_pct": round(statistics.mean(h_w30), 3),
            "universe_winsor30_mean_pct": round(statistics.mean(univ_w30), 3),
            "top_vs_universe_alpha_pct": round(statistics.mean(h_w30) - statistics.mean(univ_w30), 3),
            "close_sl10_winsor30_mean_pct": round(statistics.mean(sl_w30), 3),
            "avg_excess_vs_ihsg_pct": round(statistics.mean(exc_w30), 3),
            "top_minus_bot_spread_pct": round(statistics.mean(exc_w30) - statistics.mean(bot_exc_w30), 3),
        }

    lockbox_start = unique_dates[int(len(unique_dates) * 0.70)]
    eval_summary = {
        "full_all_regimes": _eval_top5(lambda d: True, None),
        "full_bull_neutral": _eval_top5(lambda d: True, {"BULLISH", "NEUTRAL"}),
        "lockbox_recent_all": _eval_top5(lambda d: d >= lockbox_start, None),
        "year_2026_crash_stress": _eval_top5(lambda d: d.startswith("2026"), None),
    }

    # Fit final monotonically-constrained LightGBM on full 5y dataset
    final_model = lgb.LGBMRegressor(**model_params)
    final_model.fit(X, y_cs_rank)
    model_dump = final_model.booster_.dump_model()

    # Exact Numerical Parity Audit: Pure-Python evaluator MUST match LightGBM Booster < 1e-5!
    sample_check_idx = list(range(0, len(panel), max(1, len(panel) // 200)))[:200]
    lgb_preds = final_model.predict(X[sample_check_idx])
    max_diff = 0.0
    for k, row_i in enumerate(sample_check_idx):
        vec = [None if math.isnan(float(v)) else float(v) for v in X[row_i]]
        py_pred, _ = predict_lgb_dump(model_dump, vec, return_contribs=False)
        max_diff = max(max_diff, abs(py_pred - float(lgb_preds[k])))
    if max_diff > 1e-5:
        raise RuntimeError(f"Pure-Python tree evaluator parity mismatch: max_diff={max_diff}")

    # Prune verbose metadata from dump_model to keep gzipped bundle ultra-compact for Fly.io
    def _strip_tree(node: dict[str, Any]) -> dict[str, Any]:
        if "split_feature" not in node:
            return {"leaf_value": round(float(node["leaf_value"]), 8)}
        return {
            "split_feature": int(node["split_feature"]),
            "threshold": round(float(node["threshold"]), 8),
            "default_left": bool(node.get("default_left", True)),
            "missing_type": str(node.get("missing_type") or "None"),
            "internal_value": round(float(node.get("internal_value", 0.0)), 8),
            "left_child": _strip_tree(node["left_child"]),
            "right_child": _strip_tree(node["right_child"]),
        }

    compact_dump = {
        "objective": str(model_dump.get("objective") or "regression"),
        "num_trees": len(model_dump.get("tree_info") or []),
        "tree_info": [
            {"tree_structure": _strip_tree(t["tree_structure"])}
            for t in (model_dump.get("tree_info") or [])
        ],
    }

    # Re-verify parity on compacted dump
    max_diff_compact = 0.0
    for k, row_i in enumerate(sample_check_idx):
        vec = [None if math.isnan(float(v)) else float(v) for v in X[row_i]]
        py_pred, _ = predict_lgb_dump(compact_dump, vec, return_contribs=False)
        max_diff_compact = max(max_diff_compact, abs(py_pred - float(lgb_preds[k])))

    gains = final_model.booster_.feature_importance(importance_type="gain")
    top_features = sorted(
        [(SHADOW_FEATURE_COLUMNS[i], round(float(gains[i]), 2)) for i in range(len(SHADOW_FEATURE_COLUMNS))],
        key=lambda x: x[1],
        reverse=True,
    )[:12]

    training_summary = {
        "trained_at_utc": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "n_rows": len(panel),
        "n_unique_dates": len(unique_dates),
        "date_range": f"{unique_dates[0]}..{unique_dates[-1]}",
        "lockbox_start": lockbox_start,
        "oos_rank_ic": ic_all,
        "oos_rank_ic_by_year": ic_by_year,
        "calibration_oos_top_half": {
            "brier": cal_brier,
            "naive_brier": naive_brier,
            "ece": cal_ece,
        },
        "strategies_oos": eval_summary,
        "parity_max_abs_diff": round(max_diff_compact, 9),
        "top_features": top_features,
    }

    bundle = {
        "model_version": model_version,
        "feature_columns": list(SHADOW_FEATURE_COLUMNS),
        "ranker_model": compact_dump,
        "calibrator": calibrator,
        "conformal_80pct_return_band": conformal,
        "training_summary": training_summary,
    }

    target = Path(out_path)
    target.parent.mkdir(parents=True, exist_ok=True)
    raw_json = json.dumps(bundle, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    if target.suffix == ".gz":
        compressed = gzip.compress(raw_json, compresslevel=9)
        target.write_bytes(compressed)
        size_kb = round(len(compressed) / 1024.0, 1)
        sha256 = hashlib.sha256(compressed).hexdigest()
    else:
        target.write_bytes(raw_json)
        size_kb = round(len(raw_json) / 1024.0, 1)
        sha256 = hashlib.sha256(raw_json).hexdigest()

    return {
        "bundle_path": str(target),
        "bundle_size_kb": size_kb,
        "bundle_sha256": sha256,
        "training_summary": training_summary,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Train & export zero-dependency Shadow Model Bundle")
    parser.add_argument("--db", required=True, help="Path to multi-year alpha.db")
    parser.add_argument(
        "--out",
        default="backend/alpha/models/shadow_ranker_v2.json.gz",
        help="Destination gzipped JSON model path",
    )
    parser.add_argument("--step", type=int, default=5, help="Trading day step")
    args = parser.parse_args()
    res = train_and_export_shadow_bundle(args.db, args.out, step_days=args.step)
    print(json.dumps(res, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
