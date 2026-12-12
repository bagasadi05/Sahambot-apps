"""Offline Fase 1 Meta-Labeling & Cross-Sectional Ranking Trainer (Google Colab / Kaggle / Local PC).

Reads directly from SahamBot's `alpha.db`, computes strictly Point-in-Time (PIT)
features + Triple-Barrier `exit_partial` meta-labels (0.45% fee + 1 BEI tick),
evaluates models under Purged K-Fold / CPCV, calibrates probabilities via PAVA
isotonic regression + rolling conformal intervals, and exports a lightweight
SHA-256-verified Shadow Model Bundle for Fase 2 Fly.io deployment.

Usage:
    pip install -r research/requirements-research.txt
    python -m research.train_meta_model --db backend/data/alpha.db --out research/artifacts/shadow_v2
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
from alpha.exit_replay import _simulate_exit_variant  # noqa: E402
from alpha.exp1_sl_sweep import _atr14_at_date  # noqa: E402
from alpha.market_data import IHSG_TICKER  # noqa: E402
from research.features import (  # noqa: E402
    CORE_NUMERIC_FEATURES,
    FEATURE_SCHEMA_VERSION,
    add_cross_sectional_ranks,
    build_pit_features,
)
from research.validation import (  # noqa: E402
    apply_isotonic_calibrator,
    brier_score,
    combinatorial_purged_cv_splits,
    conformal_residual_quantiles,
    cross_sectional_ic_summary,
    deflated_sharpe_ratio,
    evaluate_promotion_gate,
    expected_calibration_error,
    fit_isotonic_calibrator,
    probability_of_backtest_overfitting,
    purged_kfold_splits,
)

MODEL_FEATURE_COLUMNS: tuple[str, ...] = CORE_NUMERIC_FEATURES + (
    "cs_rank_ret_20d",
    "cs_rank_excess_ret_20d",
    "cs_rank_atr14_pct",
    "cs_rank_log_avt20",
    "cs_rank_bandar_v2_score",
    "cs_rank_v1_score_raw",
)


def _table_exists(conn: Any, name: str) -> bool:
    row = conn.execute(
        "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", (name,)
    ).fetchone()
    return row is not None


def build_dataset_from_alpha_db(
    db_path: Path | str,
    *,
    engine_version: str = "v1",
    sources: tuple[str, ...] = ("BACKFILL", "LIVE"),
    min_profit_pct: float = 0.0,
) -> list[dict[str, Any]]:
    """Build strictly PIT dataset with Triple-Barrier `exit_partial` meta-labels from `alpha.db`."""
    conn = get_conn(db_path)

    # Load prices cache once into memory
    prices_by_ticker: dict[str, list[dict[str, Any]]] = {}
    for row in conn.execute(
        "SELECT ticker, date, open, high, low, close, volume FROM prices ORDER BY ticker ASC, date ASC"
    ).fetchall():
        prices_by_ticker.setdefault(str(row["ticker"]), []).append(
            {
                "timestamp": str(row["date"]),
                "open": float(row["open"]),
                "high": float(row["high"]),
                "low": float(row["low"]),
                "close": float(row["close"]),
                "volume": float(row["volume"] or 0.0),
            }
        )

    ihsg_bars = prices_by_ticker.get(IHSG_TICKER, [])
    if len(ihsg_bars) < 21:
        raise RuntimeError("Insufficient IHSG bars in alpha.db (need >= 21).")

    # Load optional Fase 0 multi-modal warehouse tables
    bf_by_ticker: dict[str, list[dict[str, Any]]] = {}
    if _table_exists(conn, "daily_broker_flow"):
        for r in conn.execute("SELECT * FROM daily_broker_flow ORDER BY trade_date ASC").fetchall():
            bf_by_ticker.setdefault(str(r["ticker"]), []).append(dict(r))

    macro_by_sym: dict[str, list[dict[str, Any]]] = {}
    if _table_exists(conn, "daily_macro"):
        for r in conn.execute("SELECT * FROM daily_macro ORDER BY trade_date ASC").fetchall():
            macro_by_sym.setdefault(str(r["symbol"]), []).append(dict(r))

    news_by_ticker: dict[str, list[dict[str, Any]]] = {}
    if _table_exists(conn, "daily_news_sentiment"):
        for r in conn.execute("SELECT * FROM daily_news_sentiment ORDER BY trade_date ASC").fetchall():
            news_by_ticker.setdefault(str(r["ticker"]), []).append(dict(r))

    placeholders = ",".join("?" for _ in sources)
    sig_rows = conn.execute(
        f"""
        SELECT * FROM signal_log
        WHERE engine_version=? AND source IN ({placeholders}) AND outcome_20d IS NOT NULL
        ORDER BY signal_date ASC, ticker ASC
        """,
        (engine_version, *sources),
    ).fetchall()

    dataset: list[dict[str, Any]] = []
    for raw_sig in sig_rows:
        sig = dict(raw_sig)
        ticker = str(sig["ticker"])
        as_of = str(sig["signal_date"])[:10]
        bars = prices_by_ticker.get(ticker)
        if not bars:
            continue
        future = [b for b in bars if str(b["timestamp"])[:10] > as_of]
        if len(future) < 20:
            continue

        entry = float(sig.get("entry_ref") or 0.0)
        if entry <= 0:
            continue
        sl = float(sig["stop_loss"]) if sig.get("stop_loss") is not None else entry * 0.95
        tp1 = float(sig["tp1"]) if sig.get("tp1") is not None else None
        atr14 = _atr14_at_date(bars, as_of) or (entry * 0.03)

        # Triple-Barrier / exit_partial label aligned 1-to-1 with LIVE_EVAL_V1.1
        net_ret_pct, hold_days = _simulate_exit_variant(
            "exit_partial",
            entry,
            sl,
            tp1,
            atr14,
            future,
            apply_entry_slippage=True,
        )
        feat = build_pit_features(
            ticker,
            as_of,
            bars,
            ihsg_bars,
            primary_signal=sig,
            broker_flow_history=bf_by_ticker.get(ticker),
            macro_history=macro_by_sym,
            news_history=news_by_ticker.get(ticker),
        )
        if feat is None:
            continue
        feat["decision_v1"] = str(sig.get("decision") or "")
        feat["target_meta_win"] = 1 if net_ret_pct > min_profit_pct else 0
        feat["target_exit_partial_ret"] = round(float(net_ret_pct), 4)
        feat["target_holding_days"] = int(hold_days)
        feat["target_excess_20d"] = (
            float(sig["excess_20d"]) if sig.get("excess_20d") is not None else float(sig["outcome_20d"])
        )
        dataset.append(feat)

    return add_cross_sectional_ranks(dataset)


def _extract_matrix(rows: list[dict[str, Any]], feature_cols: tuple[str, ...]) -> tuple[Any, list[int], list[float], list[str]]:
    import numpy as np

    mat = np.full((len(rows), len(feature_cols)), np.nan, dtype=np.float32)
    for i, r in enumerate(rows):
        for j, col in enumerate(feature_cols):
            val = r.get(col)
            if val is not None:
                fv = float(val)
                if math.isfinite(fv):
                    mat[i, j] = fv
    y_bin = [int(r["target_meta_win"]) for r in rows]
    y_ret = [float(r["target_exit_partial_ret"]) for r in rows]
    dates = [str(r["trade_date"]) for r in rows]
    return mat, y_bin, y_ret, dates


def train_and_evaluate(
    db_path: Path | str,
    out_dir: Path | str,
    *,
    n_splits: int = 5,
    purge_days: int = 28,
    embargo_days: int = 7,
    prob_threshold: float = 0.55,
) -> dict[str, Any]:
    """Run leakage-proof Purged CV & CPCV benchmark and export Shadow Model Bundle."""
    import numpy as np
    from sklearn.impute import SimpleImputer
    from sklearn.linear_model import LogisticRegression
    from sklearn.pipeline import Pipeline
    from sklearn.preprocessing import StandardScaler

    try:
        import lightgbm as lgb
    except ImportError as exc:
        raise RuntimeError(
            "lightgbm is required for offline training. Run: pip install -r research/requirements-research.txt"
        ) from exc

    has_catboost = False
    try:
        from catboost import CatBoostClassifier  # type: ignore

        has_catboost = True
    except ImportError:
        CatBoostClassifier = None  # type: ignore

    rows = build_dataset_from_alpha_db(db_path)
    if len(rows) < 100:
        raise RuntimeError(f"Dataset too small ({len(rows)} rows). Backfill >= 100 mature signals first.")

    X, y_bin, y_ret, dates = _extract_matrix(rows, MODEL_FEATURE_COLUMNS)
    y_bin_arr = np.array(y_bin, dtype=np.int32)
    y_exc = [float(r["target_excess_20d"]) for r in rows]
    v1_raw_scores = [float(r.get("v1_score_raw") or 50.0) / 100.0 for r in rows]

    splits = purged_kfold_splits(
        dates,
        n_splits=n_splits,
        purge_calendar_days=purge_days,
        embargo_calendar_days=embargo_days,
    )

    oof_logreg = np.full(len(rows), np.nan, dtype=np.float64)
    oof_lgb = np.full(len(rows), np.nan, dtype=np.float64)
    oof_cat = np.full(len(rows), np.nan, dtype=np.float64)
    oof_ens = np.full(len(rows), np.nan, dtype=np.float64)

    # Track IS vs OOS model performance for PBO
    pbo_is_matrix: list[list[float]] = []
    pbo_oos_matrix: list[list[float]] = []

    lgb_params = {
        "objective": "binary",
        "learning_rate": 0.03,
        "num_leaves": 15,
        "max_depth": 4,
        "min_child_samples": 30,
        "subsample": 0.8,
        "colsample_bytree": 0.75,
        "reg_alpha": 1.0,
        "reg_lambda": 3.0,
        "n_estimators": 250,
        "random_state": 20261204,
        "verbose": -1,
    }

    for tr_idx, va_idx in splits:
        if len(tr_idx) < 40 or len(va_idx) < 10:
            continue
        X_tr, y_tr = X[tr_idx], y_bin_arr[tr_idx]
        X_va, y_va = X[va_idx], y_bin_arr[va_idx]
        if len(set(y_tr.tolist())) < 2:
            continue

        # 1) Linear Baseline (imputed & scaled strictly inside train fold)
        lr_pipe = Pipeline(
            [
                ("imp", SimpleImputer(strategy="median", keep_empty_features=True)),
                ("sc", StandardScaler()),
                ("clf", LogisticRegression(max_iter=500, random_state=20261204)),
            ]
        )
        lr_pipe.fit(X_tr, y_tr)
        p_tr_lr = lr_pipe.predict_proba(X_tr)[:, 1]
        p_va_lr = lr_pipe.predict_proba(X_va)[:, 1]
        oof_logreg[va_idx] = p_va_lr

        # 2) LightGBM Meta-Labeler
        lgb_clf = lgb.LGBMClassifier(**lgb_params)
        lgb_clf.fit(X_tr, y_tr)
        p_tr_lgb = lgb_clf.predict_proba(X_tr)[:, 1]
        p_va_lgb = lgb_clf.predict_proba(X_va)[:, 1]
        oof_lgb[va_idx] = p_va_lgb

        # 3) Optional CatBoost Meta-Labeler
        if has_catboost and CatBoostClassifier is not None:
            cb_clf = CatBoostClassifier(
                iterations=250,
                depth=4,
                learning_rate=0.03,
                l2_leaf_reg=5.0,
                random_seed=20261204,
                verbose=0,
            )
            cb_clf.fit(X_tr, y_tr)
            p_tr_cb = cb_clf.predict_proba(X_tr)[:, 1]
            p_va_cb = cb_clf.predict_proba(X_va)[:, 1]
            oof_cat[va_idx] = p_va_cb
            p_tr_ens = 0.50 * p_tr_lgb + 0.50 * p_tr_cb
            p_va_ens = 0.50 * p_va_lgb + 0.50 * p_va_cb
        else:
            p_tr_ens = 0.75 * p_tr_lgb + 0.25 * p_tr_lr
            p_va_ens = 0.75 * p_va_lgb + 0.25 * p_va_lr

        oof_ens[va_idx] = p_va_ens

        # Record negative Brier (higher = better) for PBO across candidates
        pbo_is_matrix.append([-brier_score(p_tr_lr, y_tr), -brier_score(p_tr_lgb, y_tr), -brier_score(p_tr_ens, y_tr)])
        pbo_oos_matrix.append([-brier_score(p_va_lr, y_va), -brier_score(p_va_lgb, y_va), -brier_score(p_va_ens, y_va)])

    valid_mask = [i for i in range(len(rows)) if not math.isnan(float(oof_ens[i]))]
    if len(valid_mask) < 30:
        raise RuntimeError("Too few valid OOF predictions after Purged CV.")

    # Chronological calibration split (first 60% of OOF fits calibrator; last 40% evaluates calibrated OOS)
    cal_cut = min(len(valid_mask) - 1, max(15, int(len(valid_mask) * 0.60)))
    cal_idx = valid_mask[:cal_cut]
    oos_eval_idx = valid_mask[cal_cut:]
    has_sufficient_cal_holdout = len(oos_eval_idx) >= 15
    eval_idx = oos_eval_idx if oos_eval_idx else valid_mask

    calibrator = fit_isotonic_calibrator(
        [float(oof_ens[i]) for i in cal_idx],
        [y_bin[i] for i in cal_idx],
    )
    cal_probs_eval = [apply_isotonic_calibrator(calibrator, float(oof_ens[i])) for i in eval_idx]
    y_eval_bin = [y_bin[i] for i in eval_idx]
    y_eval_ret = [y_ret[i] for i in eval_idx]
    y_eval_exc = [y_exc[i] for i in eval_idx]
    eval_dates = [dates[i] for i in eval_idx]
    v1_eval_probs = [v1_raw_scores[i] for i in eval_idx]

    ml_brier = brier_score(cal_probs_eval, y_eval_bin)
    ml_ece = expected_calibration_error(cal_probs_eval, y_eval_bin)
    v1_brier = brier_score(v1_eval_probs, y_eval_bin)
    ic_summary = cross_sectional_ic_summary(eval_dates, cal_probs_eval, y_eval_exc)

    # Compare trading expectancy (ML-filtered vs v1 BUY/ACCUMULATE baseline)
    ml_selected_rets = [y_eval_ret[k] for k, p in enumerate(cal_probs_eval) if p >= prob_threshold]
    v1_selected_rets = [
        y_eval_ret[k]
        for k, idx in enumerate(eval_idx)
        if str(rows[idx].get("decision_v1") or "").upper() in {"BUY", "ACCUMULATE"}
    ]
    ml_exp = statistics.mean(ml_selected_rets) if ml_selected_rets else -99.0
    v1_exp = statistics.mean(v1_selected_rets) if v1_selected_rets else 0.0
    ml_dsr = deflated_sharpe_ratio(ml_selected_rets, n_trials=4)
    pbo_val = probability_of_backtest_overfitting(pbo_is_matrix, pbo_oos_matrix)

    # Conformal return interval around expected return proxy
    conformal_quantiles = conformal_residual_quantiles(
        [0.0] * len(cal_idx),
        [y_ret[i] for i in cal_idx],
        alpha=0.20,
        window=200,
    )

    gate = evaluate_promotion_gate(
        oos_mean_ic=ic_summary.get("mean_ic"),
        ml_brier=ml_brier,
        baseline_brier=v1_brier,
        ml_expectancy_pct=ml_exp,
        baseline_expectancy_pct=v1_exp,
        n_oos_trades=len(ml_selected_rets) if has_sufficient_cal_holdout else 0,
        pbo=pbo_val,
        min_trades=30,
    )
    if not has_sufficient_cal_holdout:
        gate.setdefault("reasons", []).append(
            f"OOS calibration holdout too small ({len(oos_eval_idx)} < 15); promotion blocked to prevent leakage."
        )

    # Fit final production-shadow LightGBM artifact on full historical data & export compact bundle
    out_path = Path(out_dir)
    out_path.mkdir(parents=True, exist_ok=True)
    final_lgb = lgb.LGBMClassifier(**lgb_params)
    final_lgb.fit(X, y_bin_arr)
    model_txt_path = out_path / "lgb_meta_v2.txt"
    final_lgb.booster_.save_model(str(model_txt_path))
    model_sha256 = hashlib.sha256(model_txt_path.read_bytes()).hexdigest()

    # Optional CPCV diagnostic summary if enough unique dates exist
    cpcv_paths = 0
    try:
        cpcv_paths = len(combinatorial_purged_cv_splits(dates, n_groups=6, n_test_groups=2))
    except ValueError:
        cpcv_paths = 0

    report = {
        "schema_version": FEATURE_SCHEMA_VERSION,
        "trained_at_utc": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "n_rows_total": len(rows),
        "n_eval_rows": len(eval_idx),
        "has_catboost": has_catboost,
        "cpcv_paths_available": cpcv_paths,
        "metrics_oos": {
            "ml_brier": round(ml_brier, 5),
            "ml_ece": round(ml_ece, 5),
            "v1_brier": round(v1_brier, 5),
            "rank_ic": ic_summary,
            "ml_selected_trades": len(ml_selected_rets),
            "ml_net_expectancy_pct": round(ml_exp, 4),
            "v1_selected_trades": len(v1_selected_rets),
            "v1_net_expectancy_pct": round(v1_exp, 4),
            "ml_deflated_sharpe_prob": ml_dsr,
            "pbo": pbo_val,
        },
        "promotion_gate": gate,
        "calibrator": calibrator,
        "conformal_80pct_return_band": conformal_quantiles,
        "artifact": {
            "model_file": model_txt_path.name,
            "model_sha256": model_sha256,
            "feature_columns": list(MODEL_FEATURE_COLUMNS),
            "prob_threshold": prob_threshold,
        },
    }
    (out_path / "manifest.json").write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
    return report


def main() -> None:
    parser = argparse.ArgumentParser(description="SahamBot Fase 1 Offline Meta-Labeling Trainer")
    parser.add_argument("--db", default="backend/data/alpha.db", help="Path to alpha.db SQLite file")
    parser.add_argument("--out", default="research/artifacts/shadow_v2", help="Output directory for shadow model bundle")
    parser.add_argument("--splits", type=int, default=5, help="Number of Purged K-Fold splits")
    parser.add_argument("--threshold", type=float, default=0.55, help="Calibrated win probability threshold")
    args = parser.parse_args()

    res = train_and_evaluate(
        db_path=args.db,
        out_dir=args.out,
        n_splits=args.splits,
        prob_threshold=args.threshold,
    )
    print(json.dumps(res["metrics_oos"], indent=2))
    print("Promotion Gate:", json.dumps(res["promotion_gate"], indent=2))


if __name__ == "__main__":
    main()
