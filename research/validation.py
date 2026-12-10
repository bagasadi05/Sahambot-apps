"""Anti-Overfitting Financial ML Validation, Calibration & Conformal Layer (AFML).

Implements Lopez de Prado's leakage-proof validation and modern 2025-2026
calibrated probabilistic forecasting utilities in pure Python stdlib math:
- Purged Walk-Forward & Combinatorial Purged Cross-Validation (CPCV) with embargo
- Cross-sectional Spearman RankIC & ICIR
- Brier Score & Expected Calibration Error (ECE)
- Monotone Isotonic Calibration (Pool Adjacent Violators Algorithm / PAVA)
- Rolling Temporal Conformal Prediction intervals ([P10, P90])
- Deflated Sharpe Ratio (DSR) & Probability of Backtest Overfitting (PBO)
- Shadow-to-Live Promotion Gate aligned with LIVE_EVAL_V1.1
"""

from __future__ import annotations

import itertools
import math
import statistics
from datetime import datetime
from typing import Any, Sequence


def _parse_iso_date(d: str) -> datetime:
    return datetime.strptime(str(d)[:10], "%Y-%m-%d")


def purged_kfold_splits(
    dates: Sequence[str],
    *,
    n_splits: int = 5,
    purge_calendar_days: int = 28,
    embargo_calendar_days: int = 7,
) -> list[tuple[list[int], list[int]]]:
    """Generate Purged K-Fold `(train_indices, val_indices)` over chronological dates.

    Any training sample whose date falls within:
    - `[val_min_date - purge_calendar_days, val_max_date]` (label horizon overlap), OR
    - `(val_max_date, val_max_date + embargo_calendar_days]` (post-validation embargo)
    is strictly removed from the training fold.
    """
    unique_dates = sorted({str(d)[:10] for d in dates})
    if len(unique_dates) < n_splits or n_splits < 2:
        raise ValueError(f"Need at least {n_splits} unique dates for {n_splits}-fold Purged CV.")

    parsed_dates = [_parse_iso_date(d) for d in dates]
    blocks: list[list[str]] = []
    q, rem = divmod(len(unique_dates), n_splits)
    cursor = 0
    for fold in range(n_splits):
        size = q + (1 if fold < rem else 0)
        blocks.append(unique_dates[cursor : cursor + size])
        cursor += size

    splits: list[tuple[list[int], list[int]]] = []
    for block in blocks:
        val_min = _parse_iso_date(block[0])
        val_max = _parse_iso_date(block[-1])
        val_set = set(block)
        train_idx: list[int] = []
        val_idx: list[int] = []
        for idx, (raw_d, dt) in enumerate(zip(dates, parsed_dates)):
            d_key = str(raw_d)[:10]
            if d_key in val_set:
                val_idx.append(idx)
                continue
            # Purge before validation start (label window overlap)
            if dt < val_min and (val_min - dt).days <= purge_calendar_days:
                continue
            # Embargo after validation end (serial correlation guard)
            if dt > val_max and (dt - val_max).days <= embargo_calendar_days:
                continue
            train_idx.append(idx)
        splits.append((train_idx, val_idx))
    return splits


def combinatorial_purged_cv_splits(
    dates: Sequence[str],
    *,
    n_groups: int = 6,
    n_test_groups: int = 2,
    purge_calendar_days: int = 28,
    embargo_calendar_days: int = 7,
) -> list[tuple[list[int], list[int]]]:
    """Generate Combinatorial Purged CV (CPCV) splits (`C(n_groups, n_test_groups)` paths)."""
    unique_dates = sorted({str(d)[:10] for d in dates})
    if n_groups < 3 or n_test_groups < 1 or n_test_groups >= n_groups:
        raise ValueError("Invalid n_groups / n_test_groups for CPCV.")
    if len(unique_dates) < n_groups:
        raise ValueError(f"Need at least {n_groups} unique dates for CPCV.")

    parsed_dates = [_parse_iso_date(d) for d in dates]
    blocks: list[list[str]] = []
    q, rem = divmod(len(unique_dates), n_groups)
    cursor = 0
    for g in range(n_groups):
        size = q + (1 if g < rem else 0)
        blocks.append(unique_dates[cursor : cursor + size])
        cursor += size

    block_bounds = [(_parse_iso_date(b[0]), _parse_iso_date(b[-1]), set(b)) for b in blocks]
    splits: list[tuple[list[int], list[int]]] = []
    for test_combo in itertools.combinations(range(n_groups), n_test_groups):
        val_sets = [block_bounds[g][2] for g in test_combo]
        val_union = set().union(*val_sets)
        bounds = [(block_bounds[g][0], block_bounds[g][1]) for g in test_combo]
        train_idx: list[int] = []
        val_idx: list[int] = []
        for idx, (raw_d, dt) in enumerate(zip(dates, parsed_dates)):
            d_key = str(raw_d)[:10]
            if d_key in val_union:
                val_idx.append(idx)
                continue
            contaminated = False
            for v_min, v_max in bounds:
                if dt < v_min and (v_min - dt).days <= purge_calendar_days:
                    contaminated = True
                    break
                if dt > v_max and (dt - v_max).days <= embargo_calendar_days:
                    contaminated = True
                    break
            if not contaminated:
                train_idx.append(idx)
        splits.append((train_idx, val_idx))
    return splits


def _average_ranks(values: Sequence[float]) -> list[float]:
    n = len(values)
    order = sorted(range(n), key=lambda i: values[i])
    ranks = [0.0] * n
    i = 0
    while i < n:
        j = i
        while j + 1 < n and values[order[j + 1]] == values[order[i]]:
            j += 1
        avg_r = 0.5 * (i + j) + 1.0
        for k in range(i, j + 1):
            ranks[order[k]] = avg_r
        i = j + 1
    return ranks


def spearman_rank_ic(preds: Sequence[float], targets: Sequence[float]) -> float | None:
    """Compute Spearman rank correlation (RankIC) between predictions and realized outcomes."""
    pairs = [
        (float(p), float(t))
        for p, t in zip(preds, targets)
        if p is not None and t is not None and math.isfinite(float(p)) and math.isfinite(float(t))
    ]
    if len(pairs) < 3:
        return None
    xs = _average_ranks([p for p, _ in pairs])
    ys = _average_ranks([t for _, t in pairs])
    mx = sum(xs) / len(xs)
    my = sum(ys) / len(ys)
    num = sum((x - mx) * (y - my) for x, y in zip(xs, ys))
    dx = math.sqrt(sum((x - mx) ** 2 for x in xs))
    dy = math.sqrt(sum((y - my) ** 2 for y in ys))
    if dx < 1e-12 or dy < 1e-12:
        return 0.0
    return num / (dx * dy)


def cross_sectional_ic_summary(
    dates: Sequence[str],
    preds: Sequence[float],
    targets: Sequence[float],
    min_names_per_date: int = 5,
) -> dict[str, Any]:
    """Compute daily cross-sectional RankIC mean, std, ICIR, and positive-day rate."""
    by_date: dict[str, tuple[list[float], list[float]]] = {}
    for d, p, t in zip(dates, preds, targets):
        if p is None or t is None:
            continue
        dp = by_date.setdefault(str(d)[:10], ([], []))
        dp[0].append(float(p))
        dp[1].append(float(t))

    daily_ics: list[float] = []
    for d in sorted(by_date.keys()):
        ps, ts = by_date[d]
        if len(ps) < min_names_per_date:
            continue
        ic = spearman_rank_ic(ps, ts)
        if ic is not None:
            daily_ics.append(ic)

    if not daily_ics:
        return {"n_dates": 0, "mean_ic": None, "std_ic": None, "icir": None, "pos_rate": None}
    mean_ic = statistics.mean(daily_ics)
    std_ic = statistics.stdev(daily_ics) if len(daily_ics) >= 2 else 0.0
    icir = (mean_ic / std_ic) if std_ic > 1e-12 else None
    pos_rate = sum(1 for x in daily_ics if x > 0) / len(daily_ics)
    return {
        "n_dates": len(daily_ics),
        "mean_ic": round(mean_ic, 6),
        "std_ic": round(std_ic, 6),
        "icir": round(icir, 4) if icir is not None else None,
        "pos_rate": round(pos_rate, 4),
    }


def brier_score(probs: Sequence[float], y_true: Sequence[int]) -> float:
    """Binary Brier score `mean((p - y)^2)`. Lower is better (0.25 = uninformative 50%)."""
    if len(probs) == 0:
        return 1.0
    sq = [(max(0.0, min(1.0, float(p))) - float(y)) ** 2 for p, y in zip(probs, y_true)]
    return sum(sq) / len(sq)


def expected_calibration_error(probs: Sequence[float], y_true: Sequence[int], n_bins: int = 10) -> float:
    """Compute Expected Calibration Error (ECE) across `n_bins` probability buckets."""
    n = len(probs)
    if n == 0:
        return 1.0
    ece = 0.0
    for b in range(n_bins):
        lo = b / n_bins
        hi = (b + 1) / n_bins
        bucket = [
            (float(p), float(y))
            for p, y in zip(probs, y_true)
            if (lo <= float(p) < hi) or (b == n_bins - 1 and float(p) == 1.0)
        ]
        if not bucket:
            continue
        avg_p = sum(p for p, _ in bucket) / len(bucket)
        avg_y = sum(y for _, y in bucket) / len(bucket)
        ece += (len(bucket) / n) * abs(avg_p - avg_y)
    return ece


def fit_isotonic_calibrator(raw_scores: Sequence[float], y_true: Sequence[int]) -> dict[str, list[float]]:
    """Fit monotone non-decreasing isotonic regression via Pool Adjacent Violators (PAVA).

    Returns a compact JSON-serializable piecewise calibration table (`x_knots`, `y_probs`)
    suitable for zero-dependency Fly.io production inference.
    """
    pairs = sorted((float(s), int(y)) for s, y in zip(raw_scores, y_true))
    if not pairs:
        return {"x_knots": [0.0, 1.0], "y_probs": [0.5, 0.5]}

    # Blocks: [x_min, x_max, sum_y, count]
    blocks: list[list[float]] = []
    for x, y in pairs:
        blocks.append([x, x, float(y), 1.0])
        while len(blocks) >= 2:
            prev_mean = blocks[-2][2] / blocks[-2][3]
            curr_mean = blocks[-1][2] / blocks[-1][3]
            if prev_mean > curr_mean:
                merged = [
                    blocks[-2][0],
                    blocks[-1][1],
                    blocks[-2][2] + blocks[-1][2],
                    blocks[-2][3] + blocks[-1][3],
                ]
                blocks.pop()
                blocks.pop()
                blocks.append(merged)
            else:
                break

    x_knots: list[float] = []
    y_probs: list[float] = []
    for b_min, b_max, sy, cnt in blocks:
        mid_x = 0.5 * (b_min + b_max)
        prob = max(0.01, min(0.99, sy / cnt))
        x_knots.append(round(mid_x, 6))
        y_probs.append(round(prob, 6))
    return {"x_knots": x_knots, "y_probs": y_probs}


def apply_isotonic_calibrator(calibrator: dict[str, list[float]], raw_score: float) -> float:
    """Evaluate fitted piecewise-linear isotonic calibrator for a single raw score."""
    xs = calibrator.get("x_knots") or []
    ys = calibrator.get("y_probs") or []
    if not xs or not ys:
        return max(0.01, min(0.99, float(raw_score)))
    if raw_score <= xs[0]:
        return float(ys[0])
    if raw_score >= xs[-1]:
        return float(ys[-1])
    for i in range(len(xs) - 1):
        if xs[i] <= raw_score <= xs[i + 1]:
            span = xs[i + 1] - xs[i]
            if span <= 1e-12:
                return float(ys[i + 1])
            frac = (raw_score - xs[i]) / span
            return float(ys[i] + frac * (ys[i + 1] - ys[i]))
    return float(ys[-1])


def conformal_residual_quantiles(
    preds: Sequence[float],
    actuals: Sequence[float],
    *,
    alpha: float = 0.20,
    window: int = 200,
) -> dict[str, float]:
    """Compute distribution-free asymmetric split/temporal conformal quantiles for `(1 - alpha)` coverage.

    For `alpha = 0.20` (80% target coverage), returns `(q_low, q_high)` offsets so
    `[pred + q_low, pred + q_high]` yields calibrated `[P10, P90]` return intervals.
    """
    residuals = [float(a) - float(p) for p, a in zip(preds, actuals) if p is not None and a is not None]
    if window > 0 and len(residuals) > window:
        residuals = residuals[-window:]
    n = len(residuals)
    if n < 5:
        return {"q_low": -6.0, "q_high": 8.0, "n_cal": float(n), "target_coverage": 1.0 - alpha}
    residuals.sort()
    # Finite-sample conformal quantile correction: ceil((n+1)*q)/n
    low_rank = max(0, min(n - 1, int(math.floor((n + 1) * (alpha / 2.0))) - 1))
    high_rank = max(0, min(n - 1, int(math.ceil((n + 1) * (1.0 - alpha / 2.0))) - 1))
    return {
        "q_low": round(residuals[low_rank], 4),
        "q_high": round(residuals[high_rank], 4),
        "n_cal": float(n),
        "target_coverage": round(1.0 - alpha, 4),
    }


def _norm_cdf(z: float) -> float:
    return 0.5 * (1.0 + math.erf(z / math.sqrt(2.0)))


def deflated_sharpe_ratio(
    returns: Sequence[float],
    *,
    n_trials: int = 1,
    sr_benchmark: float = 0.0,
) -> float:
    """Compute Bailey & Lopez de Prado's Deflated Sharpe Ratio (probability true SR > sr_star).

    Corrects observed Sharpe Ratio for finite sample length, skewness, excess kurtosis,
    and multiple-testing trial count `n_trials`.
    """
    xs = [float(r) for r in returns if r is not None and math.isfinite(float(r))]
    n = len(xs)
    if n < 5:
        return 0.0
    mu = statistics.mean(xs)
    sd = statistics.stdev(xs)
    if sd <= 1e-12:
        return 1.0 if mu > sr_benchmark else 0.0
    sr = mu / sd

    # Sample skewness & kurtosis
    m3 = sum(((x - mu) / sd) ** 3 for x in xs) / n
    m4 = sum(((x - mu) / sd) ** 4 for x in xs) / n

    # Expected maximum SR across `n_trials` under null (Euler-Mascheroni approximation)
    if n_trials > 1:
        euler_gamma = 0.5772156649
        z1 = math.sqrt(2.0 * math.log(n_trials))
        sr_star = max(sr_benchmark, ((1.0 - euler_gamma) * z1 + euler_gamma * math.sqrt(2.0 * math.log(n_trials * math.e))) / math.sqrt(max(n - 1, 1)))
    else:
        sr_star = sr_benchmark

    denom_sq = 1.0 - m3 * sr + ((m4 - 1.0) / 4.0) * (sr ** 2)
    if denom_sq <= 1e-12:
        return 0.0
    z = (sr - sr_star) * math.sqrt(n - 1) / math.sqrt(denom_sq)
    return round(_norm_cdf(z), 6)


def probability_of_backtest_overfitting(
    is_scores: Sequence[Sequence[float]],
    oos_scores: Sequence[Sequence[float]],
) -> float:
    """Estimate Probability of Backtest Overfitting (PBO) across CSCV/CPCV splits.

    For each split `s`, finds the model/config `k*` that maximized in-sample score
    `is_scores[s]`, then computes the relative OOS rank of `k*` in `oos_scores[s]`.
    PBO = fraction of splits where `k*` lands below the OOS median.
    """
    if not is_scores or len(is_scores) != len(oos_scores):
        return 1.0
    overfit_count = 0
    valid_splits = 0
    for is_row, oos_row in zip(is_scores, oos_scores):
        if len(is_row) < 2 or len(is_row) != len(oos_row):
            continue
        best_k = max(range(len(is_row)), key=lambda k: is_row[k])
        oos_ranks = _average_ranks(oos_row)
        rel_rank = oos_ranks[best_k] / (len(oos_row) + 1.0)
        if rel_rank < 0.5:
            overfit_count += 1
        valid_splits += 1
    if valid_splits == 0:
        return 1.0
    return round(overfit_count / valid_splits, 4)


def evaluate_promotion_gate(
    *,
    oos_mean_ic: float | None,
    ml_brier: float,
    baseline_brier: float,
    ml_expectancy_pct: float,
    baseline_expectancy_pct: float,
    n_oos_trades: int,
    pbo: float,
    min_trades: int = 30,
) -> dict[str, Any]:
    """Enforce Shadow-to-Live promotion criteria from the SahamBot Master Plan."""
    checks = {
        "min_sample_size": n_oos_trades >= min_trades,
        "positive_rank_ic": (oos_mean_ic is not None and oos_mean_ic >= 0.05),
        "calibration_better_than_baseline": ml_brier < baseline_brier and ml_brier < 0.23,
        "expectancy_beats_baseline": ml_expectancy_pct > baseline_expectancy_pct and ml_expectancy_pct > 0.0,
        "pbo_under_25pct": pbo < 0.25,
    }
    return {
        "passed": all(checks.values()),
        "checks": checks,
        "summary": {
            "n_oos_trades": n_oos_trades,
            "oos_mean_ic": oos_mean_ic,
            "ml_brier": round(ml_brier, 5),
            "baseline_brier": round(baseline_brier, 5),
            "ml_expectancy_pct": round(ml_expectancy_pct, 4),
            "baseline_expectancy_pct": round(baseline_expectancy_pct, 4),
            "pbo": pbo,
        },
    }
