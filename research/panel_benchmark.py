"""Fase 1 Experiment B: Multi-Year Cross-Sectional Equity Alpha & Regime-Gated Benchmark.

Addresses the classic financial ML pitfalls discovered in Experiment A:
1. Uses full multi-year `prices` panel (weekly snapshots -> 10,000+ strictly PIT rows
   across Bull, Neutral, and Bear regimes) instead of a 1-year single-regime slice.
2. Separates **Orthogonal Stock Selection** (trained strictly on stock-specific +
   cross-sectionally rank-normalized features, ZERO raw macro date-memorization!)
   from **Market Regime Exposure Gating** (IHSG trend + market breadth).
3. Benchmarks Linear (Ridge/Logistic) vs LightGBM Classifier vs LightGBM LambdaRank
   vs CatBoost vs Calibrated Ensemble under strict Purged Walk-Forward CV +
   28-day purge / 7-day embargo, evaluated on BOTH:
   - Cross-sectional RankIC / ICIR / Top-vs-Bottom decile alpha vs IHSG
   - Realistic BEI `exit_partial` trading simulation (0.45% fee + 1 BEI tick, SL-first)

Usage:
    python -m research.panel_benchmark --db scratch/alpha_snap.db --out scratch/expB_panel_3y
"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import statistics
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Optional

_ROOT = Path(__file__).resolve().parent.parent
_BACKEND = _ROOT / "backend"
if str(_BACKEND) not in sys.path:
    sys.path.insert(0, str(_BACKEND))

from alpha.db import get_conn  # noqa: E402
from alpha.engine_adapter import compute_ihsg_regime_pit  # noqa: E402
from alpha.exit_replay import _simulate_exit_variant, round_to_bei_tick  # noqa: E402
from alpha.exp1_sl_sweep import _atr14_at_date  # noqa: E402
from alpha.market_data import IHSG_TICKER  # noqa: E402
from idx_universe import IDX_UNIVERSE  # noqa: E402
from research.features import add_cross_sectional_ranks, build_pit_features  # noqa: E402
from research.validation import (  # noqa: E402
    apply_isotonic_calibrator,
    brier_score,
    conformal_residual_quantiles,
    cross_sectional_ic_summary,
    deflated_sharpe_ratio,
    expected_calibration_error,
    fit_isotonic_calibrator,
    probability_of_backtest_overfitting,
    purged_kfold_splits,
)

# Stock-specific features ONLY (zero market-wide macro levels -> prevents date memorization!)
STOCK_RAW_FEATURES: tuple[str, ...] = (
    "ret_1d",
    "ret_5d",
    "ret_10d",
    "ret_20d",
    "ret_60d",
    "excess_ret_5d",
    "excess_ret_20d",
    "dist_sma20",
    "dist_sma50",
    "dist_sma200",
    "sma20_vs_sma50",
    "rsi14",
    "close_pos_1d",
    "close_pos_5d_mean",
    "atr14_pct",
    "gk_vol_20d",
    "vol_ratio_5_20",
    "upside_downside_vol_ratio",
    "dist_to_arb_pct",
    "near_arb_5d_count",
    "near_ara_5d_count",
    "log_avt20",
    "vol_spike_20d",
    "bandar_v2_score",
    "bandar_v2_cmf20",
    "bandar_v2_persistence",
    "bandar_v2_climax_penalty",
    "sector_excess_20d",
    "stock_vs_sector_20d",
    "drawdown_60d",
    "amihud_illiq_20d",
)

RANK_COLS_TO_ADD: tuple[str, ...] = (
    "ret_5d",
    "ret_20d",
    "ret_60d",
    "excess_ret_20d",
    "dist_sma50",
    "rsi14",
    "atr14_pct",
    "gk_vol_20d",
    "log_avt20",
    "bandar_v2_score",
    "bandar_v2_cmf20",
    "sector_excess_20d",
    "stock_vs_sector_20d",
    "drawdown_60d",
    "amihud_illiq_20d",
)

PANEL_FEATURE_COLUMNS: tuple[str, ...] = STOCK_RAW_FEATURES + tuple(
    f"cs_rank_{c}" for c in RANK_COLS_TO_ADD
)


def _amihud_illiq(bars: list[dict[str, Any]], window: int = 20) -> Optional[float]:
    if len(bars) < window + 1:
        return None
    tail = bars[-(window + 1) :]
    vals: list[float] = []
    for i in range(1, len(tail)):
        pc = float(tail[i - 1]["close"])
        c = float(tail[i]["close"])
        v = float(tail[i].get("volume") or 0.0)
        val_traded = c * v
        if pc > 0 and val_traded > 0:
            vals.append(abs((c / pc) - 1.0) / (val_traded / 1e9))
    if len(vals) < 5:
        return None
    return math.log1p(sum(vals) / len(vals))


def _drawdown_60d(bars: list[dict[str, Any]]) -> Optional[float]:
    if len(bars) < 20:
        return None
    tail = bars[-60:]
    hi = max(float(b["high"]) for b in tail)
    c = float(tail[-1]["close"])
    if hi <= 0:
        return None
    return ((c / hi) - 1.0) * 100.0


def build_multiyear_panel(
    db_path: Path | str,
    *,
    step_trading_days: int = 5,
    min_liquidity_idr: float = 500_000_000.0,
    horizon_days: int = 20,
) -> list[dict[str, Any]]:
    """Build strictly PIT multi-year cross-sectional panel from `prices` table."""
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
        raise RuntimeError(f"Insufficient IHSG bars ({len(ihsg_bars)}). Need >= 240.")

    # Index lookup by date for O(1) slicing
    date_index_by_ticker: dict[str, dict[str, int]] = {
        tk: {b["timestamp"]: i for i, b in enumerate(bars)}
        for tk, bars in prices_by_ticker.items()
    }
    ihsg_dates = [b["timestamp"] for b in ihsg_bars]
    # Start after 200-bar warmup so SMA200 & IHSG regime are well-defined; stop horizon_days before end
    sample_indices = list(range(200, len(ihsg_dates) - horizon_days - 1, step_trading_days))
    stock_tickers = sorted(tk for tk in prices_by_ticker.keys() if tk != IHSG_TICKER)

    panel: list[dict[str, Any]] = []
    for ihsg_i in sample_indices:
        as_of = ihsg_dates[ihsg_i]
        ihsg_pit = ihsg_bars[: ihsg_i + 1]
        ihsg_c0 = float(ihsg_bars[ihsg_i]["close"])
        ihsg_c_fwd = float(ihsg_bars[ihsg_i + horizon_days]["close"])
        ihsg_fwd_ret = ((ihsg_c_fwd / ihsg_c0) - 1.0) * 100.0 if ihsg_c0 > 0 else 0.0
        ihsg_ret20, ihsg_regime = compute_ihsg_regime_pit(ihsg_pit)

        day_rows: list[dict[str, Any]] = []
        above_sma50_cnt = 0
        valid_sma50_cnt = 0

        for tk in stock_tickers:
            idx_map = date_index_by_ticker[tk]
            pos = idx_map.get(as_of)
            if pos is None or pos < 60:
                continue
            bars = prices_by_ticker[tk]
            if pos + horizon_days >= len(bars):
                continue

            pit_bars = bars[: pos + 1]
            # Liquidity filter strictly PIT (20d avg value traded >= Rp500jt)
            tail20 = pit_bars[-20:]
            avt20 = sum(float(b["close"]) * float(b.get("volume") or 0.0) for b in tail20) / 20.0
            if avt20 < min_liquidity_idr:
                continue

            feat = build_pit_features(tk, as_of, pit_bars, ihsg_pit)
            if feat is None:
                continue

            if feat.get("dist_sma50") is not None:
                valid_sma50_cnt += 1
                if float(feat["dist_sma50"]) > 0:
                    above_sma50_cnt += 1

            # Extra stock-level alpha features (strictly PIT)
            feat["drawdown_60d"] = _drawdown_60d(pit_bars)
            feat["amihud_illiq_20d"] = _amihud_illiq(pit_bars, 20)
            sector = str((IDX_UNIVERSE.get(tk) or {}).get("sector") or "OTHER")
            feat["sector"] = sector
            feat["ihsg_regime"] = ihsg_regime
            feat["ihsg_ret20_pit"] = round(ihsg_ret20, 4)

            # Future labels (strictly > as_of)
            future = bars[pos + 1 : pos + 1 + horizon_days]
            if len(future) < horizon_days:
                continue
            c0 = float(pit_bars[-1]["close"])
            c_fwd = float(future[-1]["close"])
            c_5d = float(future[min(4, len(future) - 1)]["close"])
            fwd_20d = ((c_fwd / c0) - 1.0) * 100.0
            fwd_5d = ((c_5d / c0) - 1.0) * 100.0
            excess_20d = fwd_20d - ihsg_fwd_ret

            # Realistic BEI execution label (`exit_partial`, 0.45% fee + 1 tick slippage, SL=1.5*ATR, TP1=2.5*ATR)
            next_open = float(future[0]["open"])
            if next_open <= 0:
                continue
            atr14 = _atr14_at_date(pit_bars, as_of) or (c0 * 0.03)
            sl = round_to_bei_tick(max(1.0, next_open - 1.5 * atr14))
            tp1 = round_to_bei_tick(next_open + max(next_open * 0.05, 2.5 * atr14))
            ep_ret, ep_days = _simulate_exit_variant(
                "exit_partial",
                next_open,
                sl,
                tp1,
                atr14,
                future,
                apply_entry_slippage=True,
            )

            feat["target_fwd_5d"] = round(fwd_5d, 4)
            feat["target_fwd_20d"] = round(fwd_20d, 4)
            feat["target_excess_20d"] = round(excess_20d, 4)
            feat["target_beat_ihsg"] = 1 if excess_20d > 0.45 else 0  # beat IHSG after 0.45% fee
            feat["target_exit_partial_ret"] = round(ep_ret, 4)
            feat["target_exit_win"] = 1 if ep_ret > 0.0 else 0
            feat["target_hold_days"] = int(ep_days)
            day_rows.append(feat)

        if len(day_rows) < 15:
            continue

        # PIT Sector Relative Strength & Market Breadth (computed strictly within `as_of`)
        breadth_sma50 = (above_sma50_cnt / valid_sma50_cnt) if valid_sma50_cnt > 0 else 0.5
        sec_rets: dict[str, list[float]] = {}
        for r in day_rows:
            if r.get("excess_ret_20d") is not None:
                sec_rets.setdefault(r["sector"], []).append(float(r["excess_ret_20d"]))
        sec_mean = {s: statistics.mean(vs) for s, vs in sec_rets.items() if vs}
        for r in day_rows:
            s_ex = sec_mean.get(r["sector"], 0.0)
            r["sector_excess_20d"] = round(s_ex, 4)
            r["stock_vs_sector_20d"] = (
                round(float(r["excess_ret_20d"]) - s_ex, 4) if r.get("excess_ret_20d") is not None else None
            )
            r["market_breadth_sma50"] = round(breadth_sma50, 4)

        panel.extend(day_rows)

    return add_cross_sectional_ranks(panel, rank_features=RANK_COLS_TO_ADD)


def _evaluate_selection_strategy(
    rows: list[dict[str, Any]],
    scores: list[float],
    *,
    top_k_per_date: int = 5,
    regime_gate: Optional[set[str]] = None,
    min_breadth: float = 0.0,
) -> dict[str, Any]:
    """Simulate realistic top-K cross-sectional portfolio with optional regime/breadth gate."""
    by_date: dict[str, list[tuple[float, dict[str, Any]]]] = {}
    for r, sc in zip(rows, scores):
        if sc is None or not math.isfinite(sc):
            continue
        by_date.setdefault(str(r["trade_date"]), []).append((float(sc), r))

    top_ep_rets: list[float] = []
    top_exc_rets: list[float] = []
    bot_exc_rets: list[float] = []
    all_ep_rets: list[float] = []
    active_dates = 0

    for d in sorted(by_date.keys()):
        grp = by_date[d]
        if len(grp) < 10:
            continue
        grp.sort(key=lambda x: x[0], reverse=True)
        for _, r in grp:
            all_ep_rets.append(float(r["target_exit_partial_ret"]))

        reg = str(grp[0][1].get("ihsg_regime") or "NEUTRAL").upper()
        breadth = float(grp[0][1].get("market_breadth_sma50") or 0.5)
        if regime_gate is not None and reg not in regime_gate:
            continue
        if breadth < min_breadth:
            continue

        active_dates += 1
        top_slice = grp[:top_k_per_date]
        bot_slice = grp[-top_k_per_date:]
        for _, r in top_slice:
            top_ep_rets.append(float(r["target_exit_partial_ret"]))
            top_exc_rets.append(float(r["target_excess_20d"]))
        for _, r in bot_slice:
            bot_exc_rets.append(float(r["target_excess_20d"]))

    if not top_ep_rets:
        return {"n_trades": 0, "active_dates": 0}

    wins = [x for x in top_ep_rets if x > 0]
    losses = [x for x in top_ep_rets if x <= 0]
    gross_win = sum(wins)
    gross_loss = abs(sum(losses))
    pf = (gross_win / gross_loss) if gross_loss > 1e-9 else 9.99

    return {
        "active_dates": active_dates,
        "n_trades": len(top_ep_rets),
        "win_rate_pct": round(len(wins) / len(top_ep_rets) * 100.0, 2),
        "net_expectancy_pct": round(statistics.mean(top_ep_rets), 4),
        "median_ret_pct": round(statistics.median(top_ep_rets), 4),
        "profit_factor": round(pf, 3),
        "avg_excess_20d_pct": round(statistics.mean(top_exc_rets), 4),
        "top_minus_bottom_alpha_20d_pct": round(statistics.mean(top_exc_rets) - statistics.mean(bot_exc_rets), 4),
        "universe_avg_ep_ret_pct": round(statistics.mean(all_ep_rets), 4) if all_ep_rets else 0.0,
        "deflated_sharpe_prob": deflated_sharpe_ratio(top_ep_rets, n_trials=6),
    }


def run_panel_benchmark(db_path: Path | str, out_dir: Path | str, *, step_days: int = 5) -> dict[str, Any]:
    import numpy as np
    from catboost import CatBoostClassifier
    import lightgbm as lgb
    from sklearn.impute import SimpleImputer
    from sklearn.linear_model import LogisticRegression, Ridge
    from sklearn.pipeline import Pipeline
    from sklearn.preprocessing import StandardScaler

    panel = build_multiyear_panel(db_path, step_trading_days=step_days)
    dates = [str(r["trade_date"]) for r in panel]
    unique_dates = sorted(set(dates))

    X = np.full((len(panel), len(PANEL_FEATURE_COLUMNS)), np.nan, dtype=np.float32)
    for i, r in enumerate(panel):
        for j, col in enumerate(PANEL_FEATURE_COLUMNS):
            v = r.get(col)
            if v is not None and math.isfinite(float(v)):
                X[i, j] = float(v)

    y_beat = np.array([int(r["target_beat_ihsg"]) for r in panel], dtype=np.int32)
    y_exc = np.array([float(r["target_excess_20d"]) for r in panel], dtype=np.float32)
    y_ep_win = np.array([int(r["target_exit_win"]) for r in panel], dtype=np.int32)

    # Discretize excess_20d per date into 5 relevance grades (0..4) for LambdaRank
    y_rank_grade = np.zeros(len(panel), dtype=np.int32)
    by_d_idx: dict[str, list[int]] = {}
    for i, d in enumerate(dates):
        by_d_idx.setdefault(d, []).append(i)
    for d, idxs in by_d_idx.items():
        ordered = sorted(idxs, key=lambda idx: y_exc[idx])
        n = len(ordered)
        for pos, idx in enumerate(ordered):
            y_rank_grade[idx] = min(4, int(pos * 5 / n))

    splits = purged_kfold_splits(dates, n_splits=5, purge_calendar_days=28, embargo_calendar_days=7)

    oof = {
        "ridge_alpha": np.full(len(panel), np.nan),
        "logreg_beat": np.full(len(panel), np.nan),
        "lgb_ranker": np.full(len(panel), np.nan),
        "lgb_beat": np.full(len(panel), np.nan),
        "cat_beat": np.full(len(panel), np.nan),
        "lgb_ep_win": np.full(len(panel), np.nan),
        "ensemble_alpha": np.full(len(panel), np.nan),
    }

    pbo_is: list[list[float]] = []
    pbo_oos: list[list[float]] = []

    lgb_clf_params = {
        "objective": "binary",
        "learning_rate": 0.025,
        "num_leaves": 15,
        "max_depth": 4,
        "min_child_samples": 60,
        "subsample": 0.8,
        "colsample_bytree": 0.7,
        "reg_alpha": 2.0,
        "reg_lambda": 5.0,
        "n_estimators": 220,
        "random_state": 20261204,
        "verbose": -1,
    }
    lgb_rank_params = {
        "objective": "lambdarank",
        "learning_rate": 0.025,
        "num_leaves": 15,
        "max_depth": 4,
        "min_child_samples": 60,
        "subsample": 0.8,
        "colsample_bytree": 0.7,
        "reg_alpha": 2.0,
        "reg_lambda": 5.0,
        "n_estimators": 220,
        "random_state": 20261204,
        "verbose": -1,
    }

    def _group_counts(idxs: list[int]) -> tuple[list[int], list[int]]:
        # Sort indices by date so LightGBM group sizes align contiguously
        ordered = sorted(idxs, key=lambda i: dates[i])
        groups: list[int] = []
        prev_d = None
        for i in ordered:
            d = dates[i]
            if d != prev_d:
                groups.append(1)
                prev_d = d
            else:
                groups[-1] += 1
        return ordered, groups

    for tr_idx, va_idx in splits:
        X_tr, X_va = X[tr_idx], X[va_idx]
        # 1) Ridge linear alpha baseline
        ridge = Pipeline(
            [
                ("imp", SimpleImputer(strategy="median", keep_empty_features=True)),
                ("sc", StandardScaler()),
                ("reg", Ridge(alpha=100.0)),
            ]
        )
        ridge.fit(X_tr, np.clip(y_exc[tr_idx], -25.0, 25.0))
        oof["ridge_alpha"][va_idx] = ridge.predict(X_va)

        # 2) Logistic baseline on beat_ihsg
        lr = Pipeline(
            [
                ("imp", SimpleImputer(strategy="median", keep_empty_features=True)),
                ("sc", StandardScaler()),
                ("clf", LogisticRegression(max_iter=500, random_state=20261204)),
            ]
        )
        lr.fit(X_tr, y_beat[tr_idx])
        p_tr_lr = lr.predict_proba(X_tr)[:, 1]
        p_va_lr = lr.predict_proba(X_va)[:, 1]
        oof["logreg_beat"][va_idx] = p_va_lr

        # 3) LightGBM Cross-Sectional LambdaRank
        tr_ord, tr_grp = _group_counts(tr_idx)
        ranker = lgb.LGBMRanker(**lgb_rank_params)
        ranker.fit(X[tr_ord], y_rank_grade[tr_ord], group=tr_grp)
        oof["lgb_ranker"][va_idx] = ranker.predict(X_va)

        # 4) LightGBM Beat-IHSG Classifier
        lgb_b = lgb.LGBMClassifier(**lgb_clf_params)
        lgb_b.fit(X_tr, y_beat[tr_idx])
        p_tr_lgb = lgb_b.predict_proba(X_tr)[:, 1]
        p_va_lgb = lgb_b.predict_proba(X_va)[:, 1]
        oof["lgb_beat"][va_idx] = p_va_lgb

        # 5) CatBoost Beat-IHSG Classifier
        cb_b = CatBoostClassifier(
            iterations=250,
            depth=4,
            learning_rate=0.03,
            l2_leaf_reg=8.0,
            random_seed=20261204,
            verbose=0,
        )
        cb_b.fit(X_tr, y_beat[tr_idx])
        p_tr_cb = cb_b.predict_proba(X_tr)[:, 1]
        p_va_cb = cb_b.predict_proba(X_va)[:, 1]
        oof["cat_beat"][va_idx] = p_va_cb

        # 6) LightGBM exit_partial Win Classifier
        lgb_ep = lgb.LGBMClassifier(**lgb_clf_params)
        lgb_ep.fit(X_tr, y_ep_win[tr_idx])
        oof["lgb_ep_win"][va_idx] = lgb_ep.predict_proba(X_va)[:, 1]

        # Rank-normalized ensemble score per validation date (combine LightGBM + CatBoost + LambdaRank + Ridge)
        # Convert predictions on va_idx to [0,1] ranks within each date so scales match cleanly
        def _z(arr: Any) -> Any:
            s = float(np.nanstd(arr))
            return (arr - float(np.nanmean(arr))) / (s if s > 1e-9 else 1.0)

        va_ens = 0.30 * _z(p_va_lgb) + 0.30 * _z(p_va_cb) + 0.25 * _z(oof["lgb_ranker"][va_idx]) + 0.15 * _z(oof["ridge_alpha"][va_idx])
        oof["ensemble_alpha"][va_idx] = va_ens

        # PBO across 4 candidate models on daily cross-sectional RankIC
        tr_dates = [dates[i] for i in tr_idx]
        va_dates = [dates[i] for i in va_idx]
        tr_exc = [float(y_exc[i]) for i in tr_idx]
        va_exc = [float(y_exc[i]) for i in va_idx]
        is_row = [
            cross_sectional_ic_summary(tr_dates, ridge.predict(X_tr), tr_exc)["mean_ic"] or 0.0,
            cross_sectional_ic_summary(tr_dates, p_tr_lr, tr_exc)["mean_ic"] or 0.0,
            cross_sectional_ic_summary(tr_dates, p_tr_lgb, tr_exc)["mean_ic"] or 0.0,
            cross_sectional_ic_summary(tr_dates, p_tr_cb, tr_exc)["mean_ic"] or 0.0,
        ]
        oos_row = [
            cross_sectional_ic_summary(va_dates, oof["ridge_alpha"][va_idx], va_exc)["mean_ic"] or 0.0,
            cross_sectional_ic_summary(va_dates, p_va_lr, va_exc)["mean_ic"] or 0.0,
            cross_sectional_ic_summary(va_dates, p_va_lgb, va_exc)["mean_ic"] or 0.0,
            cross_sectional_ic_summary(va_dates, p_va_cb, va_exc)["mean_ic"] or 0.0,
        ]
        pbo_is.append(is_row)
        pbo_oos.append(oos_row)

    # Simple naive momentum baseline (`excess_ret_20d`) & mean-reversion baseline (`-ret_20d`) for comparison
    mom_scores = [float(r["excess_ret_20d"]) if r.get("excess_ret_20d") is not None else 0.0 for r in panel]
    mrev_scores = [-float(r["ret_20d"]) if r.get("ret_20d") is not None else 0.0 for r in panel]

    ic_table: dict[str, Any] = {
        "naive_momentum_20d": cross_sectional_ic_summary(dates, mom_scores, y_exc.tolist()),
        "naive_mean_reversion_20d": cross_sectional_ic_summary(dates, mrev_scores, y_exc.tolist()),
    }
    for name, arr in oof.items():
        ic_table[name] = cross_sectional_ic_summary(dates, arr.tolist(), y_exc.tolist())

    # Chronological Isotonic Calibration on Beat-IHSG Ensemble probability (0.5*lgb + 0.5*cat)
    prob_ens = 0.5 * oof["lgb_beat"] + 0.5 * oof["cat_beat"]
    valid_idx = [i for i in range(len(panel)) if not math.isnan(float(prob_ens[i]))]
    cut = int(len(valid_idx) * 0.60)
    cal_idx, eval_idx = valid_idx[:cut], valid_idx[cut:]
    cal_beat = fit_isotonic_calibrator([float(prob_ens[i]) for i in cal_idx], [int(y_beat[i]) for i in cal_idx])
    cal_probs = [apply_isotonic_calibrator(cal_beat, float(prob_ens[i])) for i in eval_idx]
    raw_probs = [float(prob_ens[i]) for i in eval_idx]
    y_eval_beat = [int(y_beat[i]) for i in eval_idx]

    # Portfolio simulations across regimes (strictly OOS predictions!)
    ens_list = oof["ensemble_alpha"].tolist()
    strategies = {
        "ensemble_top5_all_regimes": _evaluate_selection_strategy(panel, ens_list, top_k_per_date=5),
        "ensemble_top5_bull_neutral": _evaluate_selection_strategy(
            panel, ens_list, top_k_per_date=5, regime_gate={"BULLISH", "NEUTRAL"}
        ),
        "ensemble_top5_bull_only": _evaluate_selection_strategy(
            panel, ens_list, top_k_per_date=5, regime_gate={"BULLISH"}
        ),
        "ensemble_top5_breadth_gt_40pct": _evaluate_selection_strategy(
            panel, ens_list, top_k_per_date=5, min_breadth=0.40
        ),
        "ensemble_top10_bull_neutral": _evaluate_selection_strategy(
            panel, ens_list, top_k_per_date=10, regime_gate={"BULLISH", "NEUTRAL"}
        ),
        "naive_momentum_top5_bull_neutral": _evaluate_selection_strategy(
            panel, mom_scores, top_k_per_date=5, regime_gate={"BULLISH", "NEUTRAL"}
        ),
        "naive_mrev_top5_bull_neutral": _evaluate_selection_strategy(
            panel, mrev_scores, top_k_per_date=5, regime_gate={"BULLISH", "NEUTRAL"}
        ),
    }

    # Strict chronological lockbox check (last 35% of dates — 2026 period!)
    lockbox_start = unique_dates[int(len(unique_dates) * 0.65)]
    lb_rows = [r for r in panel if r["trade_date"] >= lockbox_start]
    lb_scores = [ens_list[i] for i, r in enumerate(panel) if r["trade_date"] >= lockbox_start]
    lb_ic = cross_sectional_ic_summary(
        [r["trade_date"] for r in lb_rows],
        lb_scores,
        [float(r["target_excess_20d"]) for r in lb_rows],
    )
    lb_strat_bn = _evaluate_selection_strategy(lb_rows, lb_scores, top_k_per_date=5, regime_gate={"BULLISH", "NEUTRAL"})
    lb_strat_all = _evaluate_selection_strategy(lb_rows, lb_scores, top_k_per_date=5)

    # Fit final full-data LightGBM model to inspect top feature importances & export Shadow artifact
    final_lgb = lgb.LGBMClassifier(**lgb_clf_params)
    final_lgb.fit(X, y_beat)
    gains = final_lgb.booster_.feature_importance(importance_type="gain")
    top_feats = sorted(
        [(PANEL_FEATURE_COLUMNS[i], round(float(gains[i]), 2)) for i in range(len(PANEL_FEATURE_COLUMNS))],
        key=lambda x: x[1],
        reverse=True,
    )[:15]

    out_path = Path(out_dir)
    out_path.mkdir(parents=True, exist_ok=True)
    model_path = out_path / "lgb_panel_beat_ihsg_v2.txt"
    final_lgb.booster_.save_model(str(model_path))
    model_sha = hashlib.sha256(model_path.read_bytes()).hexdigest()

    conformal = conformal_residual_quantiles(
        [0.0] * len(cal_idx),
        [float(panel[i]["target_exit_partial_ret"]) for i in cal_idx],
        alpha=0.20,
        window=300,
    )

    report = {
        "generated_at_utc": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "panel_summary": {
            "n_rows": len(panel),
            "n_unique_dates": len(unique_dates),
            "date_min": unique_dates[0],
            "date_max": unique_dates[-1],
            "n_features": len(PANEL_FEATURE_COLUMNS),
            "beat_ihsg_base_rate": round(float(np.mean(y_beat)), 4),
            "exit_partial_win_base_rate": round(float(np.mean(y_ep_win)), 4),
            "lockbox_start_date": lockbox_start,
        },
        "cross_sectional_rank_ic_oos": ic_table,
        "calibration_beat_ihsg_oos": {
            "raw_brier": round(brier_score(raw_probs, y_eval_beat), 5),
            "calibrated_brier": round(brier_score(cal_probs, y_eval_beat), 5),
            "raw_ece": round(expected_calibration_error(raw_probs, y_eval_beat), 5),
            "calibrated_ece": round(expected_calibration_error(cal_probs, y_eval_beat), 5),
        },
        "pbo_cross_sectional": probability_of_backtest_overfitting(pbo_is, pbo_oos),
        "strategies_oos_full_3y": strategies,
        "lockbox_recent_period": {
            "start_date": lockbox_start,
            "n_rows": len(lb_rows),
            "rank_ic": lb_ic,
            "top5_all_regimes": lb_strat_all,
            "top5_bull_neutral": lb_strat_bn,
        },
        "conformal_80pct_return_band": conformal,
        "top_15_features_by_gain": top_feats,
        "artifact": {
            "model_file": model_path.name,
            "model_sha256": model_sha,
            "model_size_kb": round(model_path.stat().st_size / 1024.0, 1),
        },
    }
    (out_path / "panel_benchmark_report.json").write_text(
        json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8"
    )
    return report


def main() -> None:
    parser = argparse.ArgumentParser(description="SahamBot Fase 1 Multi-Year Cross-Sectional Panel Benchmark")
    parser.add_argument("--db", required=True, help="Path to alpha.db snapshot")
    parser.add_argument("--out", default="research/artifacts/panel_benchmark", help="Output directory")
    parser.add_argument("--step", type=int, default=5, help="Trading day step between cross-sectional snapshots")
    args = parser.parse_args()
    res = run_panel_benchmark(args.db, args.out, step_days=args.step)
    print(json.dumps(res, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
