"""BEI / IDX Microstructure Rules (Auto Rejection ARA/ARB, FCA, Tick Tolerance).

Date-aware & environment-overridable so future BEI regulatory adjustments
(e.g., evaluation of the 7% ARB rule after 2026-12-31) require zero code edits.

References:
- SK Direksi BEI No. Kep-00157/BEI/10-2026 (effective 2026-10-19): ARB 7% (>Rp10)
- SK Direksi BEI No. Kep-00158/BEI/10-2026 (effective 2026-10-20 .. 2026-12-31):
  ARB 7% for price > Rp14, Rp1 floor for Rp1..Rp14; ARA unchanged (35%/25%/20%).
- Peraturan Nomor I-X (Papan Pemantauan Khusus / Full Call Auction - FCA):
  10% auto rejection (or Rp1 for price <= Rp10).
"""

from __future__ import annotations

from datetime import date, datetime, timedelta, timezone
import os
from typing import Any, Iterable, Optional

WIB_TZ = timezone(timedelta(hours=7))

ARB_7_START_DATE = "2026-10-19"
ARB_7_RP14_FIX_DATE = "2026-10-20"
ARB_7_END_DATE = "2026-12-31"

# Special notation codes indicating elevated microstructure / distress risk on IDX
HIGH_RISK_SPECIAL_NOTATIONS: frozenset[str] = frozenset(
    {"X", "E", "L", "M", "B", "D", "F", "K", "S", "Y"}
)


def _env_float_override(name: str) -> Optional[float]:
    raw = os.getenv(name, "").strip()
    if not raw:
        return None
    try:
        val = float(raw)
        if 0.5 <= val <= 50.0:
            return val
    except ValueError:
        return None
    return None


def normalize_board(board: Optional[str]) -> str:
    b = (board or "MAIN").strip().upper()
    if b in {"FCA", "SPECIAL_MONITORING", "PEMANTAUAN_KHUSUS", "WATCHLIST", "X"}:
        return "FCA"
    if b in {"ACCEL", "ACCELERATION", "AKSELERASI"}:
        return "ACCELERATION"
    return "MAIN"


def ara_limit_pct(prev_close: float, board: str = "MAIN") -> float:
    """Return BEI Auto Rejection Atas (ARA) percentage threshold for `prev_close`."""
    if prev_close <= 0:
        return 20.0
    b = normalize_board(board)
    if b == "FCA":
        if prev_close <= 10.0:
            return round((1.0 / prev_close) * 100.0, 2)
        return 10.0
    if b == "ACCELERATION":
        if prev_close <= 10.0:
            return round((1.0 / prev_close) * 100.0, 2)
        return 10.0
    if prev_close <= 10.0:
        return round((1.0 / prev_close) * 100.0, 2)
    if prev_close <= 200.0:
        return 35.0
    if prev_close <= 5000.0:
        return 25.0
    return 20.0


def arb_limit_pct(
    prev_close: float,
    trade_date: Optional[str] = None,
    board: str = "MAIN",
) -> float:
    """Return BEI Auto Rejection Bawah (ARB) percentage threshold (positive number, e.g. 7.0 or 15.0).

    Applies env override `BEI_ARB_PCT_OVERRIDE` if set; otherwise uses the
    official date-aware BEI schedule:
    - 2026-10-19 .. 2026-12-31: 7.0% (with Rp1 floor for <= Rp10 on Oct 19,
      and <= Rp14 from Oct 20 onward per Kep-00158/BEI/10-2026).
    - Other dates: 15.0% for Main/Development/New Economy boards.
    - FCA / Acceleration boards: 10.0% (or Rp1 floor for <= Rp10).
    """
    if prev_close <= 0:
        return 15.0

    b = normalize_board(board)
    if b in {"FCA", "ACCELERATION"}:
        if prev_close <= 10.0:
            return round((1.0 / prev_close) * 100.0, 2)
        return 10.0

    override = _env_float_override("BEI_ARB_PCT_OVERRIDE")
    if override is not None:
        if prev_close <= 10.0:
            return round((1.0 / prev_close) * 100.0, 2)
        return override

    td = (trade_date or "").strip()[:10] or datetime.now(WIB_TZ).strftime("%Y-%m-%d")
    if td and ARB_7_START_DATE <= td <= ARB_7_END_DATE:
        rp1_ceiling = 14.0 if td >= ARB_7_RP14_FIX_DATE else 10.0
        if prev_close <= rp1_ceiling:
            return round((1.0 / prev_close) * 100.0, 2)
        return 7.0

    if prev_close <= 10.0:
        return round((1.0 / prev_close) * 100.0, 2)
    return 15.0


def _bei_tick_down(price: float) -> float:
    if price <= 200.0:
        return 1.0
    if price <= 500.0:
        return 2.0
    if price <= 2000.0:
        return 5.0
    if price <= 5000.0:
        return 10.0
    return 25.0


def is_ara_hit(
    prev_close: float,
    close: float,
    board: str = "MAIN",
    tolerance_pct: float = 0.8,
) -> bool:
    """Return True if `close` reached or sat within 1 BEI tick / tolerance of ARA."""
    if prev_close <= 0 or close <= 0:
        return False
    ara_pct = ara_limit_pct(prev_close, board=board)
    chg_pct = ((close / prev_close) - 1.0) * 100.0
    # Account for tick rounding (e.g., 1 tick below exact ARA percentage)
    tick_pct = (_bei_tick_down(close) / prev_close) * 100.0
    eff_tol = max(tolerance_pct, tick_pct + 0.05)
    return chg_pct >= (ara_pct - eff_tol)


def is_arb_hit(
    prev_close: float,
    close: float,
    trade_date: Optional[str] = None,
    board: str = "MAIN",
    tolerance_pct: float = 0.5,
) -> bool:
    """Return True if `close` hit or sat within 1 BEI tick / tolerance of ARB."""
    if prev_close <= 0 or close <= 0:
        return False
    arb_pct = arb_limit_pct(prev_close, trade_date=trade_date, board=board)
    chg_pct = ((close / prev_close) - 1.0) * 100.0
    tick_pct = (_bei_tick_down(close) / prev_close) * 100.0
    eff_tol = max(tolerance_pct, tick_pct + 0.05)
    return chg_pct <= -(arb_pct - eff_tol)


def is_fca_or_special_risk(
    board: Optional[str] = None,
    notations: Optional[Iterable[str]] = None,
) -> tuple[bool, list[str]]:
    """Return `(is_high_risk, matched_flags)` for FCA board or IDX special notations."""
    flags: list[str] = []
    if normalize_board(board) == "FCA":
        flags.append("BOARD_FCA")
    if notations:
        for raw in notations:
            code = str(raw).strip().upper()
            if code in HIGH_RISK_SPECIAL_NOTATIONS and f"NOTATION_{code}" not in flags:
                flags.append(f"NOTATION_{code}")
    return bool(flags), flags


def describe_active_arb_rule(trade_date: Optional[str] = None) -> dict[str, Any]:
    """Return human-readable metadata for active BEI ARB schedule (used in status endpoints)."""
    td = (trade_date or "").strip()[:10] or datetime.now(WIB_TZ).strftime("%Y-%m-%d")
    override = _env_float_override("BEI_ARB_PCT_OVERRIDE")
    if override is not None:
        return {
            "arb_pct": override,
            "rule": "ENV_OVERRIDE",
            "trade_date": td,
        }
    if td and ARB_7_START_DATE <= td <= ARB_7_END_DATE:
        days_remaining: Optional[int] = None
        try:
            days_remaining = (date.fromisoformat(ARB_7_END_DATE) - date.fromisoformat(td)).days
        except ValueError:
            days_remaining = None
        return {
            "arb_pct": 7.0,
            "rule": "SK_BEI_Kep-00158_10-2026",
            "effective_window": f"{ARB_7_START_DATE}..{ARB_7_END_DATE}",
            "rp1_floor_max_price": 14 if td >= ARB_7_RP14_FIX_DATE else 10,
            "days_remaining": days_remaining,
            "trade_date": td,
        }
    return {
        "arb_pct": 15.0,
        "rule": "BEI_DEFAULT_15PCT",
        "trade_date": td or None,
    }
