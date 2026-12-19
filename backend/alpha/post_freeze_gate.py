"""Post-Freeze Promotion Gate & Veto-to-Position-Sizing Blueprint (Zero-Touch on Frozen v1).

Prepared ahead of the ~Feb 2027 post-freeze transition (after LIVE_EVAL_V1.1 matures ~2027-01-21):
1. Converts soft/non-liquidity vetoes into multiplicative position sizing haircuts instead of
   discarding alpha (preserving hard safety blocks only for ILLIQUID, ARB_DISTRESS_5D, BOARD_FCA).
2. Evaluates live promotion readiness comparing frozen `v1` vs `rule_v1_2`, `ml_shadow_v2_1`,
   and `hybrid_70ml_30v1_2`, plus ML v3 warehouse data maturity.
"""

from __future__ import annotations

from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Iterable, Optional

WIB_TZ = timezone(timedelta(hours=7))

HARD_BLOCK_FLAGS: frozenset[str] = frozenset({"ILLIQUID", "ARB_DISTRESS_5D", "BOARD_FCA", "SUSPENDED"})

# Multiplicative haircuts applied to soft risk/veto flags (instead of discarding signals)
SOFT_RISK_HAIRCUTS: dict[str, float] = {
    "OVERBOUGHT_RSI": 0.80,
    "EXTENDED_FROM_SMA20": 0.80,
    "CLIMAX_VOLUME": 0.75,
    "NEAR_ARA_5D": 0.75,
    "HIGH_ATR_VOLATILITY": 0.75,
    "MISSING_FUNDAMENTALS": 0.85,
    "WEAK_FUNDAMENTALS": 0.80,
    "BEARISH_REGIME": 0.50,
    "NEUTRAL_REGIME": 0.85,
    "CATALYST_CAUTION": 0.75,
    "CATALYST_AVOID": 0.50,
}

REGIME_EXPOSURE_CAP: dict[str, float] = {
    "BULLISH": 1.00,
    "NEUTRAL": 0.85,
    "BEARISH": 0.50,
}


def compute_veto_position_sizing(
    base_allocation_idr: float,
    *,
    regime_ihsg: str = "NEUTRAL",
    hard_vetoes: Optional[Iterable[str]] = None,
    soft_risk_flags: Optional[Iterable[str]] = None,
    atr_pct: Optional[float] = None,
    min_multiplier: float = 0.25,
) -> dict[str, Any]:
    """Convert hard/soft vetoes and IHSG regime into an explicit position-sizing plan.

    Hard liquidity/microstructure vetoes zero out allocation (`0.0x`), while soft flags
    scale allocation down multiplicatively (floored at `min_multiplier`) so positive-IC
    signals keep earning risk-adjusted alpha instead of being hard-discarded.
    """
    base = max(0.0, float(base_allocation_idr))
    reg = (regime_ihsg or "NEUTRAL").strip().upper()
    hard_list = sorted({str(x).strip().upper() for x in (hard_vetoes or []) if str(x).strip()})
    soft_list = sorted({str(x).strip().upper() for x in (soft_risk_flags or []) if str(x).strip()})

    blocking = [f for f in hard_list if f in HARD_BLOCK_FLAGS]
    if blocking:
        return {
            "blocked": True,
            "blockingVetoes": blocking,
            "appliedHaircuts": [],
            "exposureMultiplier": 0.0,
            "recommendedAllocationIdr": 0.0,
            "policy": "HARD_SAFETY_BLOCK",
        }

    mult = REGIME_EXPOSURE_CAP.get(reg, 0.85)
    applied: list[dict[str, Any]] = []
    if mult < 1.0:
        applied.append({"factor": f"REGIME_{reg}", "multiplier": mult})

    for flag in soft_list:
        factor = SOFT_RISK_HAIRCUTS.get(flag, 0.85)
        mult *= factor
        applied.append({"factor": flag, "multiplier": factor})

    if atr_pct is not None and atr_pct > 4.5:
        vol_scale = max(0.55, round(4.5 / float(atr_pct), 3))
        mult *= vol_scale
        applied.append({"factor": "ATR_VOL_SCALING", "multiplier": vol_scale})

    eff_mult = round(max(float(min_multiplier), min(1.0, mult)), 3)
    return {
        "blocked": False,
        "blockingVetoes": [],
        "appliedHaircuts": applied,
        "exposureMultiplier": eff_mult,
        "recommendedAllocationIdr": round(base * eff_mult, 2),
        "policy": "SOFT_VETO_POSITION_SIZING",
    }


def get_post_freeze_promotion_readiness(
    *,
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    """Build consolidated post-freeze readiness report (v1 eval + Shadow v2 + ML v3 warehouse)."""
    from alpha.ml_v3_pipeline import get_ml_v3_readiness
    from alpha.shadow_v2 import SHADOW_V2_MIN_MATURE_N, get_shadow_v2_report

    shadow_rep = get_shadow_v2_report(db_path=db_path)
    ml_v3_ready = get_ml_v3_readiness(db_path=db_path)
    h2h = shadow_rep.get("headToHeadLive") or {}

    v1_info = h2h.get("v1_frozen") or {}
    hybrid_info = h2h.get("hybrid_70ml_30v1_2") or {}
    rule_v12_info = h2h.get("rule_v1_2") or {}
    ml_info = h2h.get("ml_shadow_v2_1") or {}

    v1_mature_rows = int(v1_info.get("matureRows") or 0)
    hybrid_top_n = int(hybrid_info.get("matureActionableTrades") or 0)
    rule_top_n = int(rule_v12_info.get("matureActionableTrades") or 0)

    v1_ic = v1_info.get("meanRankIc")
    hybrid_ic = hybrid_info.get("meanRankIc")
    rule_ic = rule_v12_info.get("meanRankIc")

    checks = [
        {
            "id": "v1_freeze_mature",
            "label": "Evaluasi LIVE v1 matang (>= 300 sinyal matang)",
            "passed": v1_mature_rows >= 300,
            "current": v1_mature_rows,
            "target": 300,
        },
        {
            "id": "shadow_v2_sample_gate",
            "label": f"Shadow v2 Hybrid Top-Alpha matang >= {SHADOW_V2_MIN_MATURE_N}",
            "passed": hybrid_top_n >= SHADOW_V2_MIN_MATURE_N,
            "current": hybrid_top_n,
            "target": SHADOW_V2_MIN_MATURE_N,
        },
        {
            "id": "hybrid_beats_v1_rank_ic",
            "label": "Hybrid 70/30 RankIC live > 0 dan mengungguli v1 frozen",
            "passed": bool(
                hybrid_ic is not None
                and hybrid_ic > 0.0
                and (v1_ic is None or hybrid_ic > v1_ic)
            ),
            "current": hybrid_ic,
            "baseline": v1_ic,
        },
        {
            "id": "rule_v1_2_non_negative_ic",
            "label": "Rule v1.2 (momentum dinetralkan + veto sizing) RankIC >= 0",
            "passed": bool(rule_ic is not None and rule_ic >= 0.0 and rule_top_n >= SHADOW_V2_MIN_MATURE_N),
            "current": rule_ic,
            "target": 0.0,
        },
    ]

    ready_for_promotion = all(bool(c["passed"]) for c in checks)
    return {
        "status": "OK",
        "frozenV1Untouched": True,
        "readyForPostFreezePromotion": ready_for_promotion,
        "recommendedExitStandard": "hold_20d",
        "recommendedVetoPolicy": "SOFT_VETO_POSITION_SIZING",
        "recommendedPostFreezeActions": [
            "Netralkan pilar momentum v1 (IC historis -0.026) dan promosikan bobot RS + struktur kalender dari rule_v1_2.",
            "Ganti hard veto non-likuiditas menjadi exposure_multiplier (0.25x..1.0x) agar alpha tidak terbuang.",
            "Pertahankan standar exit Hold 20D (+ opsi Close SL -10%) pada paper portfolio dan eksekusi.",
            "Latih ML v3 berbasis fitur warehouse setelah data broker/fundamental/katalis mencapai >= 60 hari bursa.",
        ],
        "promotionChecks": checks,
        "headToHeadSnapshot": {
            "v1_frozen": v1_info,
            "ml_shadow_v2_1": ml_info,
            "rule_v1_2": rule_v12_info,
            "hybrid_70ml_30v1_2": hybrid_info,
        },
        "mlV3WarehouseReadiness": ml_v3_ready,
        "checkedAtWib": datetime.now(WIB_TZ).isoformat(timespec="seconds"),
    }
