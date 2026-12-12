"""IDX FCA (Papan Pemantauan Khusus) & Special Monitoring Notation Detector.

Detects BEI Papan Pemantauan Khusus (Full Call Auction / FCA) and special-risk
notations cleanly WITHOUT scraping Cloudflare-protected endpoints, combining:
1. Exchange-level ARA/ARB band signature from Stockbit orderbook snapshots
   (FCA uses symmetric +-10% auto-rejection vs Main/Dev 20%/25%/35% ARA).
2. Indonesian financial news headlines & event tags (pemantauan khusus, FCA,
   notasi khusus, PKPU, suspensi).
3. Optional explicit operator override via `IDX_FCA_TICKERS_OVERRIDE` env var.
"""

from __future__ import annotations

import json
import logging
import os
import re
from pathlib import Path
from typing import Any, Mapping, Optional, Sequence

from alpha.bei_rules import ara_limit_pct, arb_limit_pct
from alpha.db import get_conn, tx
from alpha.market_data import normalize_symbol

log = logging.getLogger("alpha.fca")

_FCA_NEWS_PATTERNS: tuple[tuple[re.Pattern[str], str], ...] = (
    (re.compile(r"\b(pemantauan khusus|full call auction|papan fca|masuk fca)\b", re.IGNORECASE), "FCA_NEWS"),
    (re.compile(r"\bnotasi khusus\b", re.IGNORECASE), "SPECIAL_NOTATION"),
    (re.compile(r"\b(pkpu|pailit|gagal bayar|default)\b", re.IGNORECASE), "NOTATION_M_L"),
    (re.compile(r"\b(suspensi|suspend|penghentian sementara)\b", re.IGNORECASE), "SUSPENSION_RISK"),
)


def detect_fca_from_orderbook(
    prev_close: Optional[float],
    ara: Optional[float],
    arb: Optional[float],
) -> tuple[bool, list[str]]:
    """Infer BEI FCA board (+-10% symmetric ARA/ARB) from real Stockbit orderbook limits.

    Main/Dev board ARA is always >= 20% (35% / 25% / 20%), whereas Papan Pemantauan
    Khusus (FCA) caps ARA at exactly +10% for prices > Rp10 (or Rp1 for <= Rp10).
    """
    if prev_close is None or prev_close <= 0:
        return False, []
    if ara is None or ara <= prev_close:
        return False, []

    ara_pct = ((float(ara) / float(prev_close)) - 1.0) * 100.0
    if prev_close > 50.0:
        # On Main/Dev board, ARA is 20%/25%/35%. Seeing ARA <= 11.5% is a direct FCA +-10% signature.
        if 7.5 <= ara_pct <= 11.5:
            flags = ["BOARD_FCA_ORDERBOOK_10PCT"]
            if arb is not None and 0 < float(arb) < prev_close:
                arb_pct = (1.0 - (float(arb) / float(prev_close))) * 100.0
                if 7.5 <= arb_pct <= 11.5:
                    flags.append("FCA_SYMMETRIC_10PCT")
            return True, flags
    elif prev_close <= 10.0 and float(ara) <= prev_close + 1.01:
        return True, ["BOARD_FCA_SUB_RP10"]
    return False, []


def detect_fca_from_news_row(
    headlines: Sequence[Any],
    event_tags: Sequence[Any],
) -> tuple[bool, list[str]]:
    """Detect FCA / special notation signals from recent Indonesian financial news."""
    flags: list[str] = []
    texts: list[str] = []
    for h in headlines or []:
        if isinstance(h, dict):
            texts.append(str(h.get("title") or ""))
        elif isinstance(h, str):
            texts.append(h)
    joined = " ".join(texts)
    for pat, tag in _FCA_NEWS_PATTERNS:
        if pat.search(joined) and tag not in flags:
            flags.append(tag)
    for raw_tag in event_tags or []:
        up = str(raw_tag or "").strip().upper()
        if up in {"DISTRESS_LEGAL", "REGULATORY_RISK"} and up not in flags:
            flags.append(up)
    is_fca = any(f in {"FCA_NEWS", "SPECIAL_NOTATION"} for f in flags)
    return is_fca, flags


def _env_fca_override_tickers() -> set[str]:
    raw = os.getenv("IDX_FCA_TICKERS_OVERRIDE", "").strip()
    if not raw:
        return set()
    return {normalize_symbol(tok) for tok in raw.split(",") if tok.strip()}


def capture_daily_fca_flags(
    tickers: Sequence[str],
    *,
    trade_dates: Mapping[str, str],
    prev_closes: Mapping[str, float],
    default_trade_date: str,
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    """Detect & upsert FCA / special-monitoring notations into `daily_microstructure_flags`."""
    from alpha.warehouse import init_warehouse_tables

    init_warehouse_tables(db_path)
    conn = get_conn(db_path)
    override_set = _env_fca_override_tickers()

    fca_tickers: list[str] = []
    flagged_rows = 0

    for raw_t in tickers:
        tk = normalize_symbol(raw_t)
        td = (trade_dates.get(tk) or default_trade_date)[:10]
        prev_c = prev_closes.get(tk)
        is_fca = False
        notations: list[str] = []

        # 1) Explicit operator override
        if tk in override_set:
            is_fca = True
            notations.append("FCA_OVERRIDE")

        # 2) Stockbit orderbook ARA/ARB limit band signature
        snap = conn.execute(
            "SELECT snapshot_json FROM broker_snapshot WHERE ticker=? AND signal_date=? ORDER BY id DESC LIMIT 1",
            (tk, td),
        ).fetchone()
        if snap and snap["snapshot_json"]:
            try:
                payload = json.loads(snap["snapshot_json"])
                ob = payload.get("orderbook") if isinstance(payload.get("orderbook"), dict) else {}
                ob_fca, ob_flags = detect_fca_from_orderbook(prev_c, ob.get("ara"), ob.get("arb"))
                if ob_fca:
                    is_fca = True
                for fl in ob_flags:
                    if fl not in notations:
                        notations.append(fl)
            except Exception:
                pass

        # 3) Recent 5-day news headlines / event tags
        news_rows = conn.execute(
            """
            SELECT headlines_json, event_tags_json FROM daily_news_sentiment
            WHERE ticker=? ORDER BY trade_date DESC LIMIT 3
            """,
            (tk,),
        ).fetchall()
        for nr in news_rows:
            try:
                hl = json.loads(nr["headlines_json"] or "[]")
            except Exception:
                hl = []
            try:
                tags = json.loads(nr["event_tags_json"] or "[]")
            except Exception:
                tags = []
            n_fca, n_flags = detect_fca_from_news_row(hl, tags)
            if n_fca:
                is_fca = True
            for fl in n_flags:
                if fl not in notations:
                    notations.append(fl)

        if not is_fca and not notations:
            continue

        board = "FCA" if is_fca else "MAIN"
        ara_lim = ara_limit_pct(prev_c, board=board) if (prev_c and prev_c > 0) else (10.0 if is_fca else 25.0)
        arb_lim = arb_limit_pct(prev_c, trade_date=td, board=board) if (prev_c and prev_c > 0) else (10.0 if is_fca else 7.0)

        with tx(db_path) as cx:
            cx.execute(
                """
                INSERT INTO daily_microstructure_flags
                (trade_date, ticker, board, is_fca, notations_json, ara_limit_pct, arb_limit_pct, is_ara_hit, is_arb_hit)
                VALUES (?,?,?,?,?,?,?,0,0)
                ON CONFLICT(trade_date, ticker) DO UPDATE SET
                    board = CASE WHEN excluded.is_fca = 1 THEN 'FCA' ELSE daily_microstructure_flags.board END,
                    is_fca = MAX(daily_microstructure_flags.is_fca, excluded.is_fca),
                    notations_json = excluded.notations_json,
                    ara_limit_pct = CASE WHEN excluded.is_fca = 1 THEN excluded.ara_limit_pct ELSE daily_microstructure_flags.ara_limit_pct END,
                    arb_limit_pct = CASE WHEN excluded.is_fca = 1 THEN excluded.arb_limit_pct ELSE daily_microstructure_flags.arb_limit_pct END
                """,
                (td, tk, board, 1 if is_fca else 0, json.dumps(notations, ensure_ascii=False), ara_lim, arb_lim),
            )
            flagged_rows += 1
        if is_fca:
            fca_tickers.append(tk)

    return {
        "fca_count": len(fca_tickers),
        "fca_tickers": fca_tickers,
        "flagged_rows": flagged_rows,
    }
