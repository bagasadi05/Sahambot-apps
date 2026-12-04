"""Validation, veto post-mortem (bootstrap CI95), and Ridge weight calibration reports."""

from __future__ import annotations

import json
import math
import random
import statistics
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

from alpha.db import get_conn, init_db, tx

WIB_TZ = timezone(timedelta(hours=7))

ALL_PILLARS = ["tren", "momentum", "bandarmologi", "fundamental", "net_rr"]
CUR_WEIGHTS = {
    "tren": 0.25,
    "momentum": 0.20,
    "bandarmologi": 0.20,
    "fundamental": 0.15,
    "net_rr": 0.20,
}
MIN_CALIBRATION_SAMPLES = 150
MIN_VETO_SAMPLES = 20


def _resolve_engine_version(db_path: Optional[Path | str], engine_version: Optional[str]) -> str:
    if engine_version and engine_version.strip():
        return engine_version.strip()
    init_db(db_path)
    conn = get_conn(db_path)
    v1_row = conn.execute(
        "SELECT 1 FROM signal_log WHERE engine_version='v1' LIMIT 1"
    ).fetchone()
    if v1_row:
        return "v1"
    row = conn.execute(
        "SELECT engine_version FROM signal_log ORDER BY id DESC LIMIT 1"
    ).fetchone()
    return str(row["engine_version"]) if row else "v1"


def _load_mature_signals(
    db_path: Optional[Path | str] = None,
    engine_version: Optional[str] = None,
    source: Optional[str] = None,
) -> tuple[str, list[dict[str, Any]]]:
    init_db(db_path)
    ver = _resolve_engine_version(db_path, engine_version)
    if source and source.strip():
        rows = get_conn(db_path).execute(
            """
            SELECT * FROM signal_log
            WHERE outcome_20d IS NOT NULL AND excess_20d IS NOT NULL
              AND engine_version=? AND source=?
            ORDER BY signal_date ASC
            """,
            (ver, source.strip().upper()),
        ).fetchall()
    else:
        rows = get_conn(db_path).execute(
            """
            SELECT * FROM signal_log
            WHERE outcome_20d IS NOT NULL AND excess_20d IS NOT NULL AND engine_version=?
            ORDER BY signal_date ASC
            """,
            (ver,),
        ).fetchall()
    return ver, [dict(r) for r in rows]


def _median(vals: list[float]) -> Optional[float]:
    return round(statistics.median(vals), 2) if vals else None


def get_score_validity_report(
    db_path: Optional[Path | str] = None,
    engine_version: Optional[str] = None,
    source: Optional[str] = None,
) -> dict[str, Any]:
    ver, rows = _load_mature_signals(db_path, engine_version, source=source)
    if not rows:
        return {
            "status": "INSUFFICIENT_DATA",
            "total_signals": 0,
            "buckets": [],
            "sl_first_rate_%": None,
            "interpretasi": "Belum ada sinyal dengan outcome 20 hari dan excess_20d.",
        }

    buckets: list[dict[str, Any]] = []
    for lo, hi, label in [
        (75, 101, "75+ (BUY)"),
        (60, 75, "60-74 (ACCUM)"),
        (45, 60, "45-59 (WAIT)"),
        (0, 45, "<45 (AVOID)"),
    ]:
        sub = [r for r in rows if lo <= float(r["score_final"] or 0) < hi]
        if sub:
            o20 = [float(r["outcome_20d"]) for r in sub]
            ex20 = [float(r["excess_20d"]) for r in sub]
            mfe = [float(r["mfe_20d"]) for r in sub if r["mfe_20d"] is not None]
            mae = [float(r["mae_20d"]) for r in sub if r["mae_20d"] is not None]
            buckets.append(
                {
                    "bucket": label,
                    "n": len(sub),
                    "median_20d_%": _median(o20),
                    "median_excess_20d_%": _median(ex20),
                    "winrate_20d_%": round(100.0 * sum(1 for x in o20 if x > 0) / len(sub), 1),
                    "median_mfe_%": _median(mfe),
                    "median_mae_%": _median(mae),
                }
            )

    resolved = [r for r in rows if r["sl_hit"] == 1 or r["tp1_hit"] == 1]
    sl_first_cnt = sum(1 for r in resolved if r["sl_first"] == 1)
    sl_first_rate = round(100.0 * sl_first_cnt / max(len(resolved), 1), 1)

    return {
        "status": "OK",
        "engine_version": ver,
        "total_signals": len(rows),
        "buckets": buckets,
        "sl_first_rate_%": sl_first_rate,
        "interpretasi": (
            "Jika median_excess_20d_% bucket 75+ > 60-74 > <45 secara konsisten, "
            "skor memiliki daya prediksi alpha. Jika tidak, tinjau bobot dan veto."
        ),
    }


def get_veto_postmortem_report(
    db_path: Optional[Path | str] = None,
    n_bootstrap: int = 500,
    seed: int = 42,
    engine_version: Optional[str] = None,
    source: Optional[str] = None,
) -> dict[str, Any]:
    ver, rows = _load_mature_signals(db_path, engine_version, source=source)
    if not rows:
        return {"status": "INSUFFICIENT_DATA", "total_signals": 0, "vetos": {}}

    parsed: list[tuple[set[str], float]] = []
    all_vetos: set[str] = set()
    for r in rows:
        vset = set(json.loads(r["vetos_active"] or "[]"))
        all_vetos.update(vset)
        parsed.append((vset, float(r["excess_20d"])))

    rng = random.Random(seed)
    report: dict[str, Any] = {}
    for v in sorted(all_vetos):
        hit = [ex for vs, ex in parsed if v in vs]
        miss = [ex for vs, ex in parsed if v not in vs]
        n = len(hit)
        if n == 0 or not miss:
            continue
        med_hit = statistics.median(hit)
        med_miss = statistics.median(miss)

        if n < MIN_VETO_SAMPLES or len(miss) < MIN_VETO_SAMPLES:
            report[v] = {
                "n": n,
                "median_excess_diveto_%": round(med_hit, 2),
                "median_excess_bebas_%": round(med_miss, 2),
                "CI95_diff": None,
                "verdict": f"SAMPEL KURANG (n={n} < {MIN_VETO_SAMPLES})",
            }
            continue

        diffs: list[float] = []
        for _ in range(n_bootstrap):
            sh = [rng.choice(hit) for _ in range(n)]
            sm = [rng.choice(miss) for _ in range(len(miss))]
            diffs.append(statistics.median(sh) - statistics.median(sm))
        diffs.sort()
        ci_lo = diffs[int(0.025 * len(diffs))]
        ci_hi = diffs[int(0.975 * len(diffs))]

        verdict = "BELUM SIGNIFIKAN (CI95 memuat 0)"
        if ci_hi < -0.5 and n >= MIN_VETO_SAMPLES:
            verdict = "VALID - sinyal yang diveto underperform signifikan"
        elif ci_lo > 0.5 and n >= MIN_VETO_SAMPLES:
            verdict = "TERLALU KETAT - sinyal yang diveto justru outperform"

        report[v] = {
            "n": n,
            "median_excess_diveto_%": round(med_hit, 2),
            "median_excess_bebas_%": round(med_miss, 2),
            "CI95_diff": [round(ci_lo, 2), round(ci_hi, 2)],
            "verdict": verdict,
        }

    return {"status": "OK", "engine_version": ver, "total_signals": len(rows), "vetos": report}


def _rank_list(xs: list[float]) -> list[float]:
    pairs = sorted(enumerate(xs), key=lambda p: p[1])
    ranks = [0.0] * len(xs)
    i = 0
    while i < len(pairs):
        j = i
        while j + 1 < len(pairs) and pairs[j + 1][1] == pairs[i][1]:
            j += 1
        avg = (i + j) / 2.0 + 1.0
        for k in range(i, j + 1):
            ranks[pairs[k][0]] = avg
        i = j + 1
    return ranks


def _spearman(x: list[float], y: list[float]) -> float:
    if len(x) < 3:
        return 0.0
    rx, ry = _rank_list(x), _rank_list(y)
    mx, my = sum(rx) / len(rx), sum(ry) / len(ry)
    num = sum((a - mx) * (b - my) for a, b in zip(rx, ry))
    den = math.sqrt(sum((a - mx) ** 2 for a in rx) * sum((b - my) ** 2 for b in ry))
    return round(num / den, 4) if den > 0 else 0.0


def _solve_ridge(X: list[list[float]], y: list[float], alpha: float) -> tuple[list[float], float]:
    """Pure-Python standardized Ridge regression via Gaussian elimination."""
    n = len(X)
    k = len(X[0])
    means = [sum(row[j] for row in X) / n for j in range(k)]
    stds = [
        math.sqrt(sum((row[j] - means[j]) ** 2 for row in X) / n) or 1.0
        for j in range(k)
    ]
    my = sum(y) / n

    A = [[0.0] * k for _ in range(k)]
    b = [0.0] * k
    for i in range(n):
        z = [(X[i][j] - means[j]) / stds[j] for j in range(k)]
        yi = y[i] - my
        for r in range(k):
            b[r] += z[r] * yi
            for c in range(k):
                A[r][c] += z[r] * z[c]
    for r in range(k):
        A[r][r] += alpha

    aug = [A[r][:] + [b[r]] for r in range(k)]
    for i in range(k):
        piv = aug[i][i]
        if abs(piv) < 1e-12:
            piv = 1e-12
        for j in range(i, k + 1):
            aug[i][j] /= piv
        for r in range(k):
            if r != i:
                fac = aug[r][i]
                for j in range(i, k + 1):
                    aug[r][j] -= fac * aug[i][j]

    z_coefs = [aug[i][k] for i in range(k)]
    raw_coefs = [z_coefs[j] / stds[j] for j in range(k)]
    intercept = my - sum(raw_coefs[j] * means[j] for j in range(k))
    return z_coefs, intercept


def _ridge_predict_z(X_train: list[list[float]], y_train: list[float], X_test: list[list[float]], alpha: float) -> list[float]:
    n = len(X_train)
    k = len(X_train[0])
    means = [sum(row[j] for row in X_train) / n for j in range(k)]
    stds = [math.sqrt(sum((row[j] - means[j]) ** 2 for row in X_train) / n) or 1.0 for j in range(k)]
    my = sum(y_train) / n
    z_coefs, _ = _solve_ridge(X_train, y_train, alpha)
    preds = []
    for row in X_test:
        z = [(row[j] - means[j]) / stds[j] for j in range(k)]
        preds.append(my + sum(z_coefs[j] * z[j] for j in range(k)))
    return preds


def _cv_r2_ridge(X: list[list[float]], y: list[float], alpha: float, folds: int = 5) -> float:
    n = len(X)
    if n < folds * 2:
        return 0.0
    fold_size = n // folds
    r2s = []
    for f in range(folds):
        start = f * fold_size
        end = n if f == folds - 1 else (f + 1) * fold_size
        X_val, y_val = X[start:end], y[start:end]
        X_tr = X[:start] + X[end:]
        y_tr = y[:start] + y[end:]
        preds = _ridge_predict_z(X_tr, y_tr, X_val, alpha)
        mean_y = sum(y_val) / len(y_val)
        ss_tot = sum((yi - mean_y) ** 2 for yi in y_val)
        ss_res = sum((yi - pi) ** 2 for yi, pi in zip(y_val, preds))
        r2s.append(1.0 - (ss_res / ss_tot) if ss_tot > 1e-12 else 0.0)
    return round(sum(r2s) / len(r2s), 4)


def get_weight_calibration_report(
    db_path: Optional[Path | str] = None,
    log_proposal: bool = True,
    engine_version: Optional[str] = None,
    source: Optional[str] = None,
) -> dict[str, Any]:
    if source and source.strip():
        effective_source = source.strip().upper()
        ver, rows = _load_mature_signals(db_path, engine_version, source=effective_source)
    else:
        # Separate LIVE vs BACKFILL so LIVE fundamentals aren't mixed with fund-less BACKFILL rows
        ver, live_rows = _load_mature_signals(db_path, engine_version, source="LIVE")
        if len(live_rows) >= MIN_CALIBRATION_SAMPLES:
            effective_source = "LIVE"
            rows = live_rows
        else:
            ver, backfill_rows = _load_mature_signals(db_path, engine_version, source="BACKFILL")
            if len(backfill_rows) >= MIN_CALIBRATION_SAMPLES or len(backfill_rows) >= len(live_rows):
                effective_source = "BACKFILL"
                rows = backfill_rows
            else:
                effective_source = "LIVE"
                rows = live_rows

    n = len(rows)
    if n < MIN_CALIBRATION_SAMPLES:
        return {
            "status": "INSUFFICIENT_DATA",
            "engine_version": ver,
            "source": effective_source,
            "n": n,
            "butuh": MIN_CALIBRATION_SAMPLES,
            "note": "Sampel belum cukup; kalibrasi ditolak dan tidak boleh diterapkan.",
        }

    # Detect which pillars are actually active (never penalize inactive fundamental in backfill!)
    parsed_pillars = [json.loads(r["pillar_scores"] or "{}") for r in rows]
    y = [float(r["excess_20d"]) for r in rows]

    active_pillars: list[str] = []
    inactive_pillars: list[str] = []
    pillar_medians: dict[str, float] = {}
    for p in ALL_PILLARS:
        present = [float(pm[p]) for pm in parsed_pillars if pm.get(p) is not None]
        if len(present) >= int(0.8 * n):
            active_pillars.append(p)
            pillar_medians[p] = statistics.median(present) if present else 0.0
        else:
            inactive_pillars.append(p)

    # Impute missing values in active pillars with each pillar's median instead of 0.0
    X = [
        [float(pm[p]) if pm.get(p) is not None else pillar_medians[p] for p in active_pillars]
        for pm in parsed_pillars
    ]
    alpha = max(1.0, n * 0.01)
    cv_r2 = _cv_r2_ridge(X, y, alpha=alpha, folds=5) if active_pillars else 0.0
    z_coefs, _ = _solve_ridge(X, y, alpha=alpha) if active_pillars else ([], 0.0)

    # Clip negative coefficients to 0.0 so negatively predictive pillars never receive positive Ridge weight
    pos_coefs = [max(0.0, c) for c in z_coefs]
    pos_sum = sum(pos_coefs)
    if pos_sum > 0.0:
        ridge_share = {p: c / pos_sum for p, c in zip(active_pillars, pos_coefs)}
    else:
        ridge_share = {p: 0.0 for p in active_pillars}

    # Preserve inactive pillar weights fixed; normalize ONLY active pillars to fill remaining budget (sum = 1.0)
    preserved_budget = round(sum(CUR_WEIGHTS[p] for p in inactive_pillars), 6)
    active_budget = max(0.0, round(1.0 - preserved_budget, 6))
    cur_active_sum = sum(CUR_WEIGHTS[p] for p in active_pillars) or 1.0

    blended: dict[str, float] = {}
    for p in inactive_pillars:
        blended[p] = round(CUR_WEIGHTS[p], 3)

    if active_pillars:
        raw_active: dict[str, float] = {}
        for p in active_pillars:
            cur_norm = CUR_WEIGHTS[p] / cur_active_sum
            if pos_sum > 0.0:
                raw_active[p] = 0.5 * cur_norm + 0.5 * ridge_share[p]
            else:
                raw_active[p] = cur_norm
        raw_sum = sum(raw_active.values()) or 1.0
        scaled_active = {p: round((raw_active[p] / raw_sum) * active_budget, 3) for p in active_pillars}
        drift = round(active_budget - sum(scaled_active.values()), 3)
        if drift != 0.0:
            top_p = max(active_pillars, key=lambda p: scaled_active[p])
            scaled_active[top_p] = round(scaled_active[top_p] + drift, 3)
        for p in active_pillars:
            blended[p] = scaled_active[p]

    # Order keys cleanly matching ALL_PILLARS
    blended = {p: blended[p] for p in ALL_PILLARS}

    spearman_map = {
        p: _spearman(
            [float(pm[p]) if pm.get(p) is not None else pillar_medians[p] for pm in parsed_pillars],
            y,
        )
        for p in active_pillars
    }

    warnings = []
    if inactive_pillars:
        warnings.append(
            f"Pilar nonaktif di sampel ({', '.join(inactive_pillars)}) dipertahankan pada bobot awal "
            "agar tidak dihukum oleh backfill tanpa fundamental."
        )
    if active_pillars and pos_sum <= 0.0:
        warnings.append(
            "Tidak ada pilar aktif dengan koefisien Ridge positif; bobot aktif dipertahankan pada proporsi awal."
        )
    warnings.append("Usulan bobot TIDAK diterapkan otomatis; simpan snapshot bobot lama sebelum update kuartalan.")

    result = {
        "status": "OK",
        "engine_version": ver,
        "source": effective_source,
        "n": n,
        "active_pillars": active_pillars,
        "inactive_pillars": inactive_pillars,
        "cv_r2": cv_r2,
        "interpretasi_r2": (
            "Pilar memiliki daya prediksi positif terhadap excess return."
            if cv_r2 > 0.02
            else "Daya prediksi excess return masih rendah; evaluasi tambahan fitur live (Stockbit/fundamental)."
        ),
        "bobot_sekarang": CUR_WEIGHTS,
        "bobot_usulan_blend": blended,
        "ridge_share": {p: round(ridge_share[p], 4) for p in active_pillars},
        "ridge_coefs_standardized": {p: round(c, 4) for p, c in zip(active_pillars, z_coefs)},
        "spearman_pillar_vs_excess": spearman_map,
        "peringatan": warnings,
    }

    if log_proposal:
        now_iso = datetime.now(WIB_TZ).isoformat(timespec="seconds")
        with tx(db_path) as conn:
            conn.execute(
                "INSERT INTO run_log (run_type, started_at, finished_at, stats) VALUES (?,?,?,?)",
                ("CALIBRATE", now_iso, now_iso, json.dumps(result, ensure_ascii=False)),
            )
    return result


def dedupe_rows_min_spacing(rows: list[dict[str, Any]], min_calendar_days: int = 14) -> list[dict[str, Any]]:
    """De-duplicate signals per ticker requiring >= min_calendar_days (~10 trading days) spacing."""
    last_seen: dict[str, datetime] = {}
    out: list[dict[str, Any]] = []
    sorted_rows = sorted(rows, key=lambda r: (str(r["signal_date"])[:10], str(r["ticker"])))
    for r in sorted_rows:
        t = str(r["ticker"])
        try:
            dt = datetime.strptime(str(r["signal_date"])[:10], "%Y-%m-%d")
        except ValueError:
            continue
        prev = last_seen.get(t)
        if prev is None or (dt - prev).days >= min_calendar_days:
            last_seen[t] = dt
            out.append(r)
    return out


def cluster_bootstrap_spearman(
    rows: list[dict[str, Any]],
    pillar_key: str,
    n_bootstrap: int = 500,
    seed: int = 42,
) -> dict[str, Any]:
    """Cluster-aware Spearman sanity check resampling by ticker rather than by row."""
    by_ticker: dict[str, list[tuple[float, float]]] = {}
    for r in rows:
        pm = json.loads(r["pillar_scores"] or "{}")
        pv = pm.get(pillar_key)
        ex = r.get("excess_20d")
        if pv is None or ex is None:
            continue
        by_ticker.setdefault(str(r["ticker"]), []).append((float(pv), float(ex)))
    tickers = sorted(by_ticker.keys())
    all_pairs = [p for t in tickers for p in by_ticker[t]]
    if len(tickers) < 10:
        return {
            "n_tickers": len(tickers),
            "n_rows": len(all_pairs),
            "point_spearman": None,
            "cluster_ci95": None,
            "significant": False,
        }

    point = _spearman([p[0] for p in all_pairs], [p[1] for p in all_pairs])
    rng = random.Random(seed)
    boots: list[float] = []
    for _ in range(n_bootstrap):
        sampled = [rng.choice(tickers) for _ in range(len(tickers))]
        pairs = [p for t in sampled for p in by_ticker[t]]
        boots.append(_spearman([p[0] for p in pairs], [p[1] for p in pairs]))
    boots.sort()
    ci_lo = round(boots[int(0.025 * len(boots))], 4)
    ci_hi = round(boots[int(0.975 * len(boots))], 4)
    return {
        "n_tickers": len(tickers),
        "n_rows": len(all_pairs),
        "point_spearman": point,
        "cluster_ci95": [ci_lo, ci_hi],
        "significant": bool(ci_lo > 0 or ci_hi < 0),
    }


def get_live_progress_report(
    db_path: Optional[Path | str] = None,
    engine_version: str = "v1",
) -> dict[str, Any]:
    """Track countdown toward the two pre-registered LIVE_EVAL_V1.1 targets (raw_n vs effective_n post-dedupe)."""
    init_db(db_path)
    conn = get_conn(db_path)
    now_wib = datetime.now(WIB_TZ)

    all_live_rows = [
        dict(r)
        for r in conn.execute(
            "SELECT signal_date, ticker, decision, regime_ihsg, outcome_20d, excess_20d "
            "FROM signal_log WHERE source='LIVE' AND engine_version=? ORDER BY signal_date ASC",
            (engine_version,),
        ).fetchall()
    ]
    mature_all_rows = [r for r in all_live_rows if r["outcome_20d"] is not None and r["excess_20d"] is not None]
    buy_all_rows = [r for r in all_live_rows if str(r["decision"]).upper() in {"BUY", "ACCUMULATE"}]
    mature_buy_rows = [r for r in mature_all_rows if str(r["decision"]).upper() in {"BUY", "ACCUMULATE"}]

    # Post-dedupe effective counts (>= 10 trading days / 14 calendar days spacing per ticker)
    eff_all_collected = dedupe_rows_min_spacing(all_live_rows, min_calendar_days=14)
    eff_all_mature = dedupe_rows_min_spacing(mature_all_rows, min_calendar_days=14)
    eff_buy_collected = dedupe_rows_min_spacing(buy_all_rows, min_calendar_days=14)
    eff_buy_mature = dedupe_rows_min_spacing(mature_buy_rows, min_calendar_days=14)

    distinct_days = len({str(r["signal_date"])[:10] for r in all_live_rows})
    distinct_tickers = len({str(r["ticker"]) for r in all_live_rows})
    broker_snapshots = int(
        conn.execute(
            """
            SELECT COUNT(*)
            FROM broker_snapshot bs
            JOIN signal_log sl ON sl.id = bs.signal_id
            WHERE sl.engine_version = ?
            """,
            (engine_version,),
        ).fetchone()[0]
    )
    paper_pending_or_open = int(
        conn.execute(
            "SELECT COUNT(*) FROM paper_portfolio "
            "WHERE engine_version=? AND status IN ('PENDING_FILL','FILLED','FILLED_LATE')",
            (engine_version,),
        ).fetchone()[0]
    )

    # Regime breakdown of collected LIVE signals
    regime_counts: dict[str, int] = {}
    for r in all_live_rows:
        rg = str(r["regime_ihsg"] or "UNKNOWN")
        regime_counts[rg] = regime_counts.get(rg, 0) + 1

    # Honest effective accumulation ETA:
    # With 10-trading-day spacing per ticker, N tickers yield at most N effective samples per 10 trading days.
    eff_all_rate_per_day = (distinct_tickers / 10.0) if distinct_tickers > 0 else 0.0
    eff_buy_rate_per_day = (len(eff_buy_collected) / max(distinct_days, 1)) if len(eff_buy_collected) > 0 else 0.0

    def _eta_str(
        current_mature: int,
        current_collected: int,
        target: int,
        rate_per_day: float,
        collected_rows: Optional[list[dict[str, Any]]] = None,
    ) -> Optional[str]:
        if current_mature >= target:
            return now_wib.strftime("%Y-%m-%d")
        if current_collected >= target:
            # Target-th signal is already collected; estimate its 20-trading-day (~28 cal days) maturity date
            if collected_rows and len(collected_rows) >= target:
                try:
                    t_date_str = str(collected_rows[target - 1]["signal_date"])[:10]
                    t_dt = datetime.strptime(t_date_str, "%Y-%m-%d").replace(tzinfo=WIB_TZ)
                    mat_dt = t_dt + timedelta(days=28)
                    min_future = now_wib + timedelta(days=1)
                    return max(mat_dt, min_future).strftime("%Y-%m-%d")
                except ValueError:
                    pass
            return (now_wib + timedelta(days=1)).strftime("%Y-%m-%d")
        if rate_per_day <= 0:
            return None
        needed_new = target - current_collected
        trading_days_to_collect = math.ceil(needed_new / rate_per_day)
        cal_days = int(round((trading_days_to_collect + 20) * 1.4))
        return (now_wib + timedelta(days=cal_days)).strftime("%Y-%m-%d")

    t1_target = 300
    t2_target = 150
    t1_reached = len(eff_all_mature) >= t1_target
    t2_reached = len(eff_buy_mature) >= t2_target

    return {
        "status": "READY_FOR_EVALUATION" if (t1_reached or t2_reached) else "COLLECTING",
        "contract_version": "LIVE_EVAL_V1.1",
        "engine_version": engine_version,
        "distinct_live_days": distinct_days,
        "distinct_live_tickers": distinct_tickers,
        "regime_distribution_raw": regime_counts,
        "broker_snapshots_persisted": broker_snapshots,
        "paper_portfolio_active": paper_pending_or_open,
        "target_1_pillar_calibration": {
            "goal_effective_n": t1_target,
            "raw_collected": len(all_live_rows),
            "raw_mature": len(mature_all_rows),
            "effective_collected": len(eff_all_collected),
            "effective_mature": len(eff_all_mature),
            "pct_complete": round(min(100.0, 100.0 * len(eff_all_mature) / t1_target), 1),
            "est_ready_date_wib": _eta_str(
                len(eff_all_mature), len(eff_all_collected), t1_target, eff_all_rate_per_day, eff_all_collected
            ),
            "alert_ready": t1_reached,
        },
        "target_2_decision_edge": {
            "goal_effective_n": t2_target,
            "raw_collected": len(buy_all_rows),
            "raw_mature": len(mature_buy_rows),
            "effective_collected": len(eff_buy_collected),
            "effective_mature": len(eff_buy_mature),
            "pct_complete": round(min(100.0, 100.0 * len(eff_buy_mature) / t2_target), 1),
            "est_ready_date_wib": _eta_str(
                len(eff_buy_mature), len(eff_buy_collected), t2_target, eff_buy_rate_per_day, eff_buy_collected
            ),
            "alert_ready": t2_reached,
        },
        "checked_at_wib": now_wib.isoformat(timespec="seconds"),
    }
