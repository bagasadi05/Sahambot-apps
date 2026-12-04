"""Experiment 2: Bandarmologi Proxy v2 (position-aware, climax-penalized, persistence-weighted).

Formula documentation (all constants explicitly justified):
- Base neutral score = 50.0 (same anchor as v1 so pillar scales remain comparable).
- Feature 1 (Position-Aware Multiplier on CMF20 accumulation):
    dist_ma20 = (close / SMA20) - 1.0
    - |dist_ma20| <= 3%: multiplier = 1.0 (healthy accumulation near base)
    - 3% < |dist_ma20| <= 10%: multiplier = 0.5 (moderately extended)
    - dist_ma20 > +10%: multiplier = -0.35 (extended run-up; high CMF often marks late distribution)
    - dist_ma20 < -10%: multiplier = 0.0 (deep drawdown; avoid catching falling knives)
- Feature 2 (Volume Climax Penalty):
    If volume_today > 2.5 * MA20(volume) AND close_pos = (close - low) / max(high - low, 1e-6) < 0.50:
    climax_penalty = 22.0 (upper-wick heavy distribution bar on extreme volume).
- Feature 3 (Persistence Decay):
    persistence = count(daily_money_flow_volume > 0 over last 10 bars) / 10.0  (0.0 .. 1.0)
    persistence_signal = (persistence - 0.5) * 40.0  (-20 .. +20)
    cmf_signal = clamp(cmf20 * 120.0, -25.0, +25.0)
- Final score:
    bandar_v2 = clamp(50.0 + pos_mult * (cmf_signal + persistence_signal) - climax_penalty, 0.0, 100.0)
"""

from __future__ import annotations

import json
import statistics
from pathlib import Path
from typing import Any, Optional

from alpha.backfiller import backfill_outcomes, replay_history
from alpha.db import get_conn, init_db
from alpha.engine_adapter import (
    SahamBotEngine,
    SignalContext,
    SignalResult,
    compute_confidence,
)
from alpha.reports import (
    _spearman,
    get_score_validity_report,
    get_weight_calibration_report,
)


def compute_bandarmologi_v2(bars: list[dict[str, Any]]) -> tuple[float, dict[str, float]]:
    """Compute position-aware, climax-penalized, persistence-weighted bandarmologi score (0..100)."""
    if len(bars) < 21:
        return 50.0, {"dist_ma20": 0.0, "cmf20": 0.0, "persistence": 0.5, "climax_penalty": 0.0}

    win20 = bars[-20:]
    closes20 = [float(b["close"]) for b in win20]
    vols20 = [float(b.get("volume") or 0.0) for b in win20]
    last_bar = bars[-1]
    last_c = float(last_bar["close"])
    last_h = float(last_bar["high"])
    last_l = float(last_bar["low"])
    last_v = float(last_bar.get("volume") or 0.0)

    sma20 = sum(closes20) / 20.0
    dist_ma20 = ((last_c / sma20) - 1.0) if sma20 > 0 else 0.0

    # Feature 1: Position-aware multiplier
    if abs(dist_ma20) <= 0.03:
        pos_mult = 1.0
    elif abs(dist_ma20) <= 0.10:
        pos_mult = 0.5
    elif dist_ma20 > 0.10:
        pos_mult = -0.35
    else:
        pos_mult = 0.0

    # Daily money flow volumes for CMF20 & 10-day persistence
    mfvs: list[float] = []
    for b in win20:
        h, l, c, v = float(b["high"]), float(b["low"]), float(b["close"]), float(b.get("volume") or 0.0)
        rng = h - l
        mfm = (((c - l) - (h - c)) / rng) if rng > 1e-9 else 0.0
        mfvs.append(mfm * v)
    v_sum = sum(vols20)
    cmf20 = (sum(mfvs) / v_sum) if v_sum > 0 else 0.0

    # Feature 3: 10-day accumulation persistence
    last10_mfvs = mfvs[-10:]
    persistence = sum(1 for m in last10_mfvs if m > 0) / max(len(last10_mfvs), 1)

    # Feature 2: Volume climax distribution bar penalty
    avg_vol20 = sum(vols20) / 20.0
    day_range = max(last_h - last_l, 1e-9)
    close_pos = (last_c - last_l) / day_range
    is_climax = (avg_vol20 > 0) and (last_v > 2.5 * avg_vol20) and (close_pos < 0.50)
    climax_penalty = 22.0 if is_climax else 0.0

    cmf_signal = max(-25.0, min(25.0, cmf20 * 120.0))
    persistence_signal = (persistence - 0.5) * 40.0
    score = 50.0 + pos_mult * (cmf_signal + persistence_signal) - climax_penalty
    score = round(max(0.0, min(100.0, score)), 1)

    return score, {
        "dist_ma20": round(dist_ma20, 4),
        "pos_mult": pos_mult,
        "cmf20": round(cmf20, 4),
        "persistence": round(persistence, 2),
        "climax_penalty": climax_penalty,
    }


class BandarV2Engine:
    """Identical to SahamBotEngine EXCEPT bandarmologi pillar is replaced by compute_bandarmologi_v2."""

    def __init__(self, market_service: Any):
        self.base_engine = SahamBotEngine(market_service)

    def evaluate(self, ctx: SignalContext) -> SignalResult:
        base = self.base_engine.evaluate(ctx)
        b_v2, _ = compute_bandarmologi_v2(ctx.bars)

        pillars = dict(base.pillar_scores)
        pillars["bandarmologi"] = b_v2
        active_pillars = [k for k, v in pillars.items() if v is not None]
        active_vals = [float(pillars[k]) for k in active_pillars]

        # Exact same weights, veto caps, and decision thresholds as v1
        weights = {"tren": 0.25, "momentum": 0.20, "bandarmologi": 0.20, "net_rr": 0.20}
        if pillars.get("fundamental") is not None:
            weights["fundamental"] = 0.15
        w_sum = sum(weights.values())
        score_raw = round(sum(float(pillars[k]) * (w / w_sum) for k, w in weights.items()), 1)

        veto_capped = bool(base.vetos_active)
        score_final = float(min(int(round(score_raw)), 59) if veto_capped else int(round(score_raw)))

        if score_final >= 75:
            decision = "BUY"
        elif score_final >= 60:
            decision = "ACCUMULATE"
        elif score_final >= 45:
            decision = "WAIT"
        else:
            decision = "AVOID"
        if veto_capped and decision in {"BUY", "ACCUMULATE"}:
            decision = "WAIT"

        return SignalResult(
            score_raw=score_raw,
            score_final=score_final,
            confidence=compute_confidence(active_vals, len(base.vetos_active)),
            decision=decision,
            regime_stock=base.regime_stock,
            regime_ihsg=base.regime_ihsg,
            vetos_active=list(base.vetos_active),
            veto_primary=base.veto_primary,
            pillar_scores=pillars,
            active_pillars=active_pillars,
            entry_ref=base.entry_ref,
            stop_loss=base.stop_loss,
            tp1=base.tp1,
            tp2=base.tp2,
            net_rr=base.net_rr,
        )


def run_bandar_v2_experiment(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    from providers import IDX_UNIVERSE, IDXMarketDataService

    init_db(db_path)
    svc = IDXMarketDataService()
    engine_v2 = BandarV2Engine(svc)
    syariah_60 = [t for t, m in IDX_UNIVERSE.items() if m.get("isSyariah")][:60]

    bf_stats = replay_history(
        syariah_60,
        engine_v2,
        months=12,
        step_bars=5,
        min_bars=250,
        engine_version="bandar_v2",
        db_path=db_path,
    )
    out_stats = backfill_outcomes(db_path=db_path)

    conn = get_conn(db_path)

    def _window_spearman(ver: str) -> dict[str, Any]:
        rows = conn.execute(
            """
            SELECT signal_date, pillar_scores, score_final, excess_20d
            FROM signal_log
            WHERE source='BACKFILL' AND engine_version=? AND outcome_20d IS NOT NULL AND excess_20d IS NOT NULL
            ORDER BY signal_date ASC
            """,
            (ver,),
        ).fetchall()
        mid = len(rows) // 2

        def _calc(sub: list[Any]) -> dict[str, Any]:
            b_vals = [float(json.loads(r["pillar_scores"] or "{}").get("bandarmologi") or 0.0) for r in sub]
            ex_vals = [float(r["excess_20d"]) for r in sub]
            b60 = [float(r["excess_20d"]) for r in sub if float(r["score_final"] or 0.0) >= 60.0]
            return {
                "n": len(sub),
                "spearman_bandar_vs_excess_20d": _spearman(b_vals, ex_vals),
                "n_bucket_60plus": len(b60),
                "median_excess_60plus_%": round(statistics.median(b60), 2) if b60 else None,
            }

        return {
            "full_12m": _calc(rows),
            "first_6m": _calc(rows[:mid]),
            "second_6m": _calc(rows[mid:]),
        }

    v1_cmp = _window_spearman("v1")
    v2_cmp = _window_spearman("bandar_v2")
    cal_v1 = get_weight_calibration_report(db_path=db_path, engine_version="v1", log_proposal=False)
    cal_v2 = get_weight_calibration_report(db_path=db_path, engine_version="bandar_v2", log_proposal=False)
    sv_v2 = get_score_validity_report(db_path=db_path, engine_version="bandar_v2")

    passed_strict = (
        v2_cmp["first_6m"]["n"] >= 800
        and v2_cmp["second_6m"]["n"] >= 800
        and v2_cmp["first_6m"]["spearman_bandar_vs_excess_20d"] > 0
        and v2_cmp["second_6m"]["spearman_bandar_vs_excess_20d"] > 0
    )

    return {
        "backfill": bf_stats,
        "outcomes_updated": out_stats.get("updated", 0),
        "strict_validation_passed": passed_strict,
        "spearman_comparison": {"v1": v1_cmp, "bandar_v2": v2_cmp},
        "cv_r2_comparison": {"v1": cal_v1.get("cv_r2"), "bandar_v2": cal_v2.get("cv_r2")},
        "ridge_bandar_coef": {
            "v1": (cal_v1.get("ridge_coefs_standardized") or {}).get("bandarmologi"),
            "bandar_v2": (cal_v2.get("ridge_coefs_standardized") or {}).get("bandarmologi"),
        },
        "score_validity_bandar_v2": sv_v2,
    }


if __name__ == "__main__":
    print(json.dumps(run_bandar_v2_experiment(), ensure_ascii=False, indent=2))
