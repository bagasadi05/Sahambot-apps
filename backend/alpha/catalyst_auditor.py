"""Fase 4: Gemini Bull-vs-Bear Catalyst Auditor for Top-N ML Shadow Candidates.

Strictly additive & zero-touch on frozen `backend/providers.py` and `v1` signal verdicts.
Reads point-in-time local evidence from `alpha.db` (ML Shadow v2.1 prediction & drivers,
Indonesian RSS news sentiment, Stockbit/IPOT broker & foreign flow, ARA/ARB flags,
corporate catalysts, and macro drivers), runs a structured Bull-vs-Bear Gemini JSON
debate, and falls back deterministically if Gemini is unconfigured or unavailable.
"""

from __future__ import annotations

import json
import logging
import math
import os
import re
import threading
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

from alpha.db import get_conn, init_db, tx
from alpha.market_data import normalize_symbol
from alpha.ml_shadow import init_ml_shadow_tables
from alpha.warehouse import init_warehouse_tables
from idx_universe import IDX_UNIVERSE

log = logging.getLogger("alpha.catalyst_auditor")
WIB_TZ = timezone(timedelta(hours=7))

AUDITOR_VERSION = "catalyst_bull_bear_v1"
VALID_VERDICTS = frozenset({"SUPPORTIVE", "MIXED", "CAUTION", "AVOID_CATALYST"})
VALID_BIASES = frozenset({"BULLISH", "NEUTRAL", "BEARISH"})

CATALYST_AUDIT_SCHEMA_SQL = """
CREATE TABLE IF NOT EXISTS ml_catalyst_audits (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    audit_date TEXT NOT NULL,
    ticker TEXT NOT NULL,
    model_version TEXT NOT NULL,
    verdict TEXT NOT NULL,
    confidence_pct REAL NOT NULL,
    sentiment_bias TEXT NOT NULL,
    bull_points_json TEXT NOT NULL,
    bear_points_json TEXT NOT NULL,
    risk_flags_json TEXT NOT NULL,
    catalyst_summary TEXT NOT NULL,
    audit_source TEXT NOT NULL DEFAULT 'gemini',
    gemini_model TEXT,
    context_json TEXT,
    created_at TEXT DEFAULT (datetime('now')),
    UNIQUE(audit_date, ticker)
);
CREATE INDEX IF NOT EXISTS idx_ml_cat_date_ticker ON ml_catalyst_audits(audit_date, ticker);
CREATE INDEX IF NOT EXISTS idx_ml_cat_ticker_date ON ml_catalyst_audits(ticker, audit_date DESC);
"""

_cat_init_lock = threading.Lock()
_initialized_cat_dbs: set[tuple[str, int]] = set()

_SYSTEM_PROMPT = """Kamu adalah Senior IDX (Bursa Efek Indonesia) Quantitative & Catalyst Risk Auditor.
Tugasmu: melakukan debat terstruktur BULL vs BEAR atas 1 kandidat emiten BEI berdasarkan HANYA bukti faktual yang diberikan (skor ML Shadow v2.1, berita Indonesia terbaru, arus dana asing/bandar, aturan ARB 7%/ARA, makro, dan kalender korporasi).

Aturan ketat:
1. JANGAN mengarang angka, berita, atau aksi korporasi yang tidak ada di data input.
2. Jika tidak ada berita baru untuk emiten tersebut, sebutkan jujur di riskFlags ("NO_RECENT_NEWS") dan fokus pada bukti kuantitatif, arus broker/asing, serta rezim IHSG.
3. Bear Analyst wajib kritis: cek risiko rezim IHSG BEARISH, distribusi bandar, arus asing keluar, news negatif (PKPU/suspensi/penurunan laba), atau volatilitas tinggi.
4. Keluarkan HANYA objek JSON valid (tanpa markdown fence) dengan struktur persis:
{
  "verdict": "SUPPORTIVE" | "MIXED" | "CAUTION" | "AVOID_CATALYST",
  "sentimentBias": "BULLISH" | "NEUTRAL" | "BEARISH",
  "confidencePct": number (15 sampai 90),
  "bullPoints": ["maks 3 poin singkat Bahasa Indonesia (<= 140 karakter)"],
  "bearPoints": ["maks 3 poin singkat Bahasa Indonesia (<= 140 karakter)"],
  "riskFlags": ["kode risiko huruf kapital pendek, mis. BEARISH_REGIME, BANDAR_DIST, FOREIGN_OUTFLOW, NO_RECENT_NEWS, DISTRESS_LEGAL, ARB_HIT"],
  "catalystSummary": "1-2 kalimat ringkas Bahasa Indonesia merangkum keseimbangan Bull vs Bear dan implikasi risikonya."
}"""


def init_catalyst_audit_tables(db_path: Optional[Path | str] = None) -> None:
    path = init_db(db_path)
    init_warehouse_tables(path)
    init_ml_shadow_tables(path)
    resolved = str(path.resolve())
    try:
        ino = path.stat().st_ino
    except OSError:
        ino = 0
    cache_key = (resolved, ino)
    if ino and cache_key in _initialized_cat_dbs:
        return
    with _cat_init_lock:
        if ino and cache_key in _initialized_cat_dbs:
            return
        conn = get_conn(path)
        conn.executescript(CATALYST_AUDIT_SCHEMA_SQL)
        conn.commit()
        try:
            ino = path.stat().st_ino
        except OSError:
            ino = 0
        if ino:
            _initialized_cat_dbs.add((resolved, ino))


def _safe_json_loads(raw: Any, default: Any) -> Any:
    if not raw:
        return default
    try:
        return json.loads(raw)
    except Exception:
        return default


def _format_idr_short(val: Optional[float]) -> str:
    if val is None:
        return "N/A"
    av = abs(float(val))
    sign = "+" if val > 0 else ("-" if val < 0 else "")
    if av >= 1e12:
        return f"{sign}Rp{av / 1e12:.2f}T"
    if av >= 1e9:
        return f"{sign}Rp{av / 1e9:.2f}M"
    if av >= 1e6:
        return f"{sign}Rp{av / 1e6:.1f}Jt"
    return f"{sign}Rp{av:,.0f}"


def gather_ticker_evidence(
    ticker: str,
    *,
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    """Collect point-in-time local multi-modal evidence from alpha.db (zero external network calls)."""
    init_catalyst_audit_tables(db_path)
    tk = normalize_symbol(ticker)
    conn = get_conn(db_path)
    meta = IDX_UNIVERSE.get(tk) or {}

    pred_row = conn.execute(
        "SELECT * FROM ml_shadow_predictions WHERE ticker=? ORDER BY signal_date DESC LIMIT 1",
        (tk,),
    ).fetchone()
    ml_pred: Optional[dict[str, Any]] = None
    audit_date = datetime.now(WIB_TZ).strftime("%Y-%m-%d")
    if pred_row:
        audit_date = str(pred_row["signal_date"])[:10]
        ml_pred = {
            "signalDate": audit_date,
            "modelVersion": pred_row["model_version"],
            "csRankPct": round(float(pred_row["cs_rank_pct"]) * 100.0, 1),
            "beatIhsgProbPct": round(float(pred_row["calibrated_beat_prob"]) * 100.0, 1),
            "conformalBandPct": [pred_row["conformal_p10_pct"], pred_row["conformal_p90_pct"]],
            "shadowTier": pred_row["shadow_tier"],
            "exposureMultiplier": pred_row["exposure_multiplier"],
            "regimeIhsg": pred_row["regime_ihsg"],
            "entryRef": pred_row["entry_ref"],
            "closeSl10Ref": pred_row["close_sl10_ref"],
            "v1Decision": pred_row["v1_decision"],
            "v1ScoreFinal": pred_row["v1_score_final"],
            "topDrivers": _safe_json_loads(pred_row["top_drivers_json"], []),
        }

    # Recent news sentiment (last 5 rows for ticker + MARKET macro news)
    news_rows = conn.execute(
        """
        SELECT trade_date, news_count, sentiment_score, pos_count, neg_count, event_tags_json, headlines_json
        FROM daily_news_sentiment
        WHERE ticker=?
        ORDER BY trade_date DESC
        LIMIT 5
        """,
        (tk,),
    ).fetchall()
    ticker_news: list[dict[str, Any]] = []
    for r in news_rows:
        ticker_news.append(
            {
                "date": r["trade_date"],
                "count": int(r["news_count"] or 0),
                "sentiment": round(float(r["sentiment_score"] or 0.0), 3),
                "pos": int(r["pos_count"] or 0),
                "neg": int(r["neg_count"] or 0),
                "tags": _safe_json_loads(r["event_tags_json"], []),
                "headlines": _safe_json_loads(r["headlines_json"], [])[:3],
            }
        )

    mkt_news_row = conn.execute(
        """
        SELECT trade_date, news_count, sentiment_score, event_tags_json, headlines_json
        FROM daily_news_sentiment
        WHERE ticker IN ('^JKSE', 'MARKET')
        ORDER BY trade_date DESC
        LIMIT 1
        """
    ).fetchone()
    market_news = (
        {
            "date": mkt_news_row["trade_date"],
            "count": int(mkt_news_row["news_count"] or 0),
            "sentiment": round(float(mkt_news_row["sentiment_score"] or 0.0), 3),
            "tags": _safe_json_loads(mkt_news_row["event_tags_json"], []),
            "headlines": _safe_json_loads(mkt_news_row["headlines_json"], [])[:3],
        }
        if mkt_news_row
        else None
    )

    # Recent broker & foreign flow (last 5 sessions)
    bf_rows = conn.execute(
        """
        SELECT trade_date, total_value, foreign_net, foreign_net_ratio,
               top3_concentration, foreign_broker_net, retail_broker_net,
               top_buyer_avg_price, source, raw_json
        FROM daily_broker_flow
        WHERE ticker=?
        ORDER BY trade_date DESC
        LIMIT 5
        """,
        (tk,),
    ).fetchall()
    broker_flow: list[dict[str, Any]] = []
    for r in bf_rows:
        raw_meta = _safe_json_loads(r["raw_json"], {})
        broker_flow.append(
            {
                "date": r["trade_date"],
                "foreignNet": r["foreign_net"],
                "foreignNetRatio": r["foreign_net_ratio"],
                "top3Conc": r["top3_concentration"],
                "foreignBrokerNet": r["foreign_broker_net"],
                "retailBrokerNet": r["retail_broker_net"],
                "topBuyerAvgPrice": r["top_buyer_avg_price"],
                "accDist": raw_meta.get("brokerAccDist") if isinstance(raw_meta, dict) else None,
                "source": r["source"],
            }
        )

    # Microstructure flags (ARA/ARB/FCA in last 5 sessions)
    ms_rows = conn.execute(
        """
        SELECT trade_date, board, is_fca, notations_json, is_ara_hit, is_arb_hit, arb_limit_pct
        FROM daily_microstructure_flags
        WHERE ticker=?
        ORDER BY trade_date DESC
        LIMIT 5
        """,
        (tk,),
    ).fetchall()
    microstructure = [
        {
            "date": r["trade_date"],
            "board": r["board"],
            "isFca": bool(r["is_fca"]),
            "notations": _safe_json_loads(r["notations_json"], []),
            "isAra": bool(r["is_ara_hit"]),
            "isArb": bool(r["is_arb_hit"]),
            "arbLimitPct": r["arb_limit_pct"],
        }
        for r in ms_rows
    ]

    # Recent corporate catalysts (dividends/splits)
    cat_rows = conn.execute(
        """
        SELECT event_type, event_date, detail_json
        FROM corporate_catalyst_archive
        WHERE ticker=?
        ORDER BY event_date DESC
        LIMIT 4
        """,
        (tk,),
    ).fetchall()
    corporate_events = [
        {
            "type": r["event_type"],
            "date": r["event_date"],
            "detail": _safe_json_loads(r["detail_json"], {}),
        }
        for r in cat_rows
    ]

    # Latest macro snapshot (1 row per symbol)
    macro_rows = conn.execute(
        """
        SELECT m.symbol, m.trade_date, m.close, m.ret_5d, m.ret_20d
        FROM daily_macro m
        INNER JOIN (
            SELECT symbol, MAX(trade_date) AS max_d FROM daily_macro GROUP BY symbol
        ) latest ON m.symbol = latest.symbol AND m.trade_date = latest.max_d
        ORDER BY m.symbol ASC
        """
    ).fetchall()
    macro_snapshot = [
        {
            "symbol": r["symbol"],
            "date": r["trade_date"],
            "close": r["close"],
            "ret5d": r["ret_5d"],
            "ret20d": r["ret_20d"],
        }
        for r in macro_rows
    ]

    return {
        "ticker": tk,
        "name": str(meta.get("name") or tk),
        "sector": str(meta.get("sector") or "OTHER"),
        "isSyariah": bool(meta.get("isSyariah", True)),
        "auditDate": audit_date,
        "mlPrediction": ml_pred,
        "tickerNews": ticker_news,
        "marketNews": market_news,
        "brokerFlow": broker_flow,
        "microstructure": microstructure,
        "corporateEvents": corporate_events,
        "macro": macro_snapshot,
    }


def _extract_json_object(raw_text: str) -> Optional[dict[str, Any]]:
    text = (raw_text or "").strip()
    if not text:
        return None
    # Strip optional markdown code fences
    text = re.sub(r"^```(?:json)?\s*", "", text, flags=re.IGNORECASE)
    text = re.sub(r"\s*```$", "", text)
    try:
        parsed = json.loads(text)
        return parsed if isinstance(parsed, dict) else None
    except ValueError:
        pass
    start = text.find("{")
    end = text.rfind("}")
    if start >= 0 and end > start:
        try:
            parsed = json.loads(text[start : end + 1])
            return parsed if isinstance(parsed, dict) else None
        except ValueError:
            return None
    return None


def _clean_string_list(raw: Any, *, max_items: int = 3, max_len: int = 160) -> list[str]:
    if not isinstance(raw, list):
        return []
    out: list[str] = []
    for item in raw:
        s = str(item or "").strip()
        if not s:
            continue
        if len(s) > max_len:
            s = s[: max_len - 1].rstrip() + "…"
        if s not in out:
            out.append(s)
        if len(out) >= max_items:
            break
    return out


def _clean_risk_flags(raw: Any, *, max_items: int = 6) -> list[str]:
    if not isinstance(raw, list):
        return []
    out: list[str] = []
    for item in raw:
        s = re.sub(r"[^A-Z0-9_]", "_", str(item or "").strip().upper()).strip("_")
        if not s:
            continue
        s = s[:36]
        if s not in out:
            out.append(s)
        if len(out) >= max_items:
            break
    return out


def _build_heuristic_audit(evidence: dict[str, Any]) -> dict[str, Any]:
    """Deterministic zero-dependency Bull-vs-Bear fallback grounded strictly in local SQLite evidence."""
    tk = evidence["ticker"]
    ml = evidence.get("mlPrediction") or {}
    t_news = evidence.get("tickerNews") or []
    bf = evidence.get("brokerFlow") or []
    ms = evidence.get("microstructure") or []

    bull_points: list[str] = []
    bear_points: list[str] = []
    risk_flags: list[str] = []
    score = 0.0

    rank_pct = ml.get("csRankPct")
    beat_prob = ml.get("beatIhsgProbPct")
    regime = str(ml.get("regimeIhsg") or "NEUTRAL").upper()
    band = ml.get("conformalBandPct") or []

    if rank_pct is not None:
        if float(rank_pct) >= 85.0:
            bull_points.append(
                f"Peringkat ML Shadow v2.1 sangat kuat di persentil {rank_pct:.1f}% (P(TopHalf) {beat_prob or 50.0:.1f}%)."
            )
            score += 1.5
        elif float(rank_pct) >= 65.0:
            bull_points.append(
                f"Peringkat ML Shadow v2.1 di atas median (persentil {rank_pct:.1f}%, tier {ml.get('shadowTier') or 'WATCH'})."
            )
            score += 0.7
        else:
            bear_points.append(f"Peringkat ML Shadow v2.1 masih di persentil {rank_pct:.1f}% (belum masuk zona alpha utama).")
            score -= 0.7

    for drv in (ml.get("topDrivers") or [])[:3]:
        if not isinstance(drv, dict):
            continue
        lbl = str(drv.get("label") or drv.get("feature") or "").strip()
        direction = str(drv.get("direction") or "").lower()
        if not lbl:
            continue
        if direction == "positive" and len(bull_points) < 3:
            bull_points.append(f"Faktor pendukung kuat: {lbl}.")
        elif direction == "negative" and len(bear_points) < 3:
            bear_points.append(f"Faktor penekan kuantitatif: {lbl}.")

    if regime == "BEARISH":
        risk_flags.append("BEARISH_REGIME")
        bear_points.append("Rezim IHSG sedang BEARISH sehingga eksposur posisi perlu defensif (mult 0.25x).")
        score -= 1.0
    elif regime == "BULLISH":
        bull_points.append("Rezim IHSG mendukung (BULLISH) untuk swing mengikuti kekuatan relatif.")
        score += 0.6

    # Broker / foreign flow check
    if bf:
        latest_bf = bf[0]
        f_net = latest_bf.get("foreignNet")
        acc_dist = str(latest_bf.get("accDist") or "").strip()
        if f_net is not None:
            if float(f_net) > 0:
                bull_points.append(f"Arus asing terakhir net buy {_format_idr_short(float(f_net))} ({latest_bf['date']}).")
                score += 0.6
            elif float(f_net) < 0:
                risk_flags.append("FOREIGN_OUTFLOW")
                bear_points.append(f"Arus asing terakhir net sell {_format_idr_short(float(f_net))} ({latest_bf['date']}).")
                score -= 0.6
        if acc_dist:
            low = acc_dist.lower()
            if "dist" in low:
                risk_flags.append("BANDAR_DIST")
                bear_points.append(f"Broker summary terbaru menunjukkan distribusi ({acc_dist}).")
                score -= 0.9
            elif "acc" in low:
                bull_points.append(f"Broker summary terbaru menunjukkan akumulasi ({acc_dist}).")
                score += 0.6

    # News sentiment check
    if t_news:
        avg_sent = sum(float(n.get("sentiment") or 0.0) for n in t_news) / len(t_news)
        all_tags = {str(tag).upper() for n in t_news for tag in (n.get("tags") or [])}
        if "DISTRESS_LEGAL" in all_tags or "REGULATORY_RISK" in all_tags:
            risk_flags.append("DISTRESS_LEGAL")
            bear_points.append("Berita terbaru menandai risiko legal/suspensi/PKPU — wajib hindari sampai jelas.")
            score -= 2.5
        elif avg_sent >= 0.2:
            bull_points.append(f"Sentimen berita 5 hari terakhir positif (skor {avg_sent:+.2f}).")
            score += 0.6
        elif avg_sent <= -0.2:
            risk_flags.append("NEWS_NEGATIVE")
            bear_points.append(f"Sentimen berita 5 hari terakhir cenderung negatif (skor {avg_sent:+.2f}).")
            score -= 0.8
    else:
        risk_flags.append("NO_RECENT_NEWS")
        bear_points.append("Belum ada katalis berita khusus emiten di arsip RSS 5 hari terakhir.")

    # Microstructure flags
    if any(m.get("isFca") for m in ms):
        risk_flags.append("FCA_BOARD")
        bear_points.append("Terdeteksi papan FCA / pemantauan khusus dengan risiko likuiditas tinggi.")
        score -= 2.0
    if any(m.get("isArb") for m in ms):
        risk_flags.append("ARB_HIT")
        bear_points.append("Sempat menyentuh ARB baru-baru ini; waspadai tekanan jual lanjutan.")
        score -= 1.0

    if len(band) == 2 and band[0] is not None and band[1] is not None and len(bear_points) < 3:
        bear_points.append(f"Rentang ketidakpastian 20 hari masih lebar ({band[0]:+.1f}% s/d {band[1]:+.1f}%).")

    if not bull_points:
        bull_points.append(f"Emiten {tk} masuk daftar pantauan likuid dengan pemantauan risiko sistematis.")
    if not bear_points:
        bear_points.append("Tetap disiplin batas stop-loss berbasis penutupan (-10%) dan ukuran posisi terukur.")

    if "DISTRESS_LEGAL" in risk_flags or "FCA_BOARD" in risk_flags or score <= -2.0:
        verdict = "AVOID_CATALYST"
        bias = "BEARISH"
    elif score >= 1.2 and "BANDAR_DIST" not in risk_flags:
        verdict = "SUPPORTIVE"
        bias = "BULLISH"
    elif score <= -0.3:
        verdict = "CAUTION"
        bias = "BEARISH"
    else:
        verdict = "MIXED"
        bias = "NEUTRAL"

    conf = round(max(35.0, min(78.0, 52.0 + abs(score) * 9.0)), 1)
    summary_map = {
        "SUPPORTIVE": f"Bukti kuantitatif dan katalis {tk} selaras positif, namun tetap perhatikan disiplin stop-loss dan kondisi rezim {regime}.",
        "MIXED": f"Sinyal {tk} berimbang antara keunggulan faktor kuantitatif dan risiko jangka pendek; cocok dipantau selektif dengan sizing bertahap.",
        "CAUTION": f"Terdapat tekanan risiko pada {tk} ({', '.join(risk_flags[:2]) or 'volatilitas/rezim'}); utamakan pendekatan defensif.",
        "AVOID_CATALYST": f"Terdeteksi bendera risiko katalis tinggi pada {tk} ({', '.join(risk_flags[:2])}); sebaiknya tunda masuk sampai risiko mereda.",
    }

    return {
        "verdict": verdict,
        "sentimentBias": bias,
        "confidencePct": conf,
        "bullPoints": _clean_string_list(bull_points, max_items=3),
        "bearPoints": _clean_string_list(bear_points, max_items=3),
        "riskFlags": _clean_risk_flags(risk_flags, max_items=6),
        "catalystSummary": summary_map[verdict],
        "auditSource": "heuristic_fallback",
        "geminiModel": None,
    }


def _normalize_gemini_audit(parsed: dict[str, Any], fallback: dict[str, Any], used_model: str) -> dict[str, Any]:
    raw_verdict = str(parsed.get("verdict") or "").strip().upper()
    verdict = raw_verdict if raw_verdict in VALID_VERDICTS else fallback["verdict"]

    raw_bias = str(parsed.get("sentimentBias") or parsed.get("sentiment_bias") or "").strip().upper()
    bias = raw_bias if raw_bias in VALID_BIASES else fallback["sentimentBias"]

    raw_conf = parsed.get("confidencePct")
    if raw_conf is None:
        raw_conf = parsed.get("confidence_pct")
    try:
        conf = float(raw_conf if raw_conf is not None else fallback["confidencePct"])
        if not math.isfinite(conf):
            conf = float(fallback["confidencePct"])
    except (TypeError, ValueError):
        conf = float(fallback["confidencePct"])
    conf = round(max(15.0, min(90.0, conf)), 1)

    bull_points = _clean_string_list(parsed.get("bullPoints") or parsed.get("bull_points"), max_items=3)
    bear_points = _clean_string_list(parsed.get("bearPoints") or parsed.get("bear_points"), max_items=3)
    has_risk_flags_list = isinstance(parsed.get("riskFlags"), list) or isinstance(parsed.get("risk_flags"), list)
    raw_risk_flags = parsed.get("riskFlags") if isinstance(parsed.get("riskFlags"), list) else parsed.get("risk_flags")
    risk_flags = _clean_risk_flags(raw_risk_flags, max_items=6)
    summary = str(parsed.get("catalystSummary") or parsed.get("catalyst_summary") or "").strip()
    if len(summary) > 360:
        summary = summary[:359].rstrip() + "…"

    return {
        "verdict": verdict,
        "sentimentBias": bias,
        "confidencePct": conf,
        "bullPoints": bull_points or fallback["bullPoints"],
        "bearPoints": bear_points or fallback["bearPoints"],
        "riskFlags": risk_flags if has_risk_flags_list else fallback["riskFlags"],
        "catalystSummary": summary or fallback["catalystSummary"],
        "auditSource": "gemini",
        "geminiModel": used_model,
    }


def _row_to_audit_dict(row: Any) -> dict[str, Any]:
    return {
        "ticker": row["ticker"],
        "auditDate": row["audit_date"],
        "modelVersion": row["model_version"],
        "verdict": row["verdict"],
        "confidencePct": round(float(row["confidence_pct"]), 1),
        "sentimentBias": row["sentiment_bias"],
        "bullPoints": _safe_json_loads(row["bull_points_json"], []),
        "bearPoints": _safe_json_loads(row["bear_points_json"], []),
        "riskFlags": _safe_json_loads(row["risk_flags_json"], []),
        "catalystSummary": row["catalyst_summary"],
        "auditSource": row["audit_source"],
        "geminiModel": row["gemini_model"],
        "createdAt": row["created_at"],
    }


def get_cached_catalyst_audit(
    ticker: str,
    *,
    audit_date: Optional[str] = None,
    db_path: Optional[Path | str] = None,
) -> Optional[dict[str, Any]]:
    """Read latest cached Bull-vs-Bear catalyst audit from alpha.db (zero external calls)."""
    init_catalyst_audit_tables(db_path)
    tk = normalize_symbol(ticker)
    conn = get_conn(db_path)
    if audit_date:
        row = conn.execute(
            "SELECT * FROM ml_catalyst_audits WHERE ticker=? AND audit_date=? LIMIT 1",
            (tk, audit_date[:10]),
        ).fetchone()
    else:
        row = conn.execute(
            "SELECT * FROM ml_catalyst_audits WHERE ticker=? ORDER BY audit_date DESC, id DESC LIMIT 1",
            (tk,),
        ).fetchone()
    return _row_to_audit_dict(row) if row else None


def list_catalyst_audits(
    *,
    audit_date: Optional[str] = None,
    limit: int = 20,
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    init_catalyst_audit_tables(db_path)
    conn = get_conn(db_path)
    target_date = audit_date
    if not target_date or target_date.lower() == "latest":
        r_max = conn.execute("SELECT MAX(audit_date) AS d FROM ml_catalyst_audits").fetchone()
        target_date = r_max["d"] if (r_max and r_max["d"]) else None
    if not target_date:
        return {"status": "EMPTY", "auditDate": None, "count": 0, "audits": []}

    rows = conn.execute(
        """
        SELECT a.*
        FROM ml_catalyst_audits a
        LEFT JOIN ml_shadow_predictions p
          ON p.ticker = a.ticker AND p.signal_date = a.audit_date
        WHERE a.audit_date = ?
        ORDER BY COALESCE(p.cs_rank_pct, 0.0) DESC, a.confidence_pct DESC
        LIMIT ?
        """,
        (target_date[:10], max(1, min(100, int(limit)))),
    ).fetchall()
    items = [_row_to_audit_dict(r) for r in rows]
    return {
        "status": "OK",
        "auditDate": target_date[:10],
        "count": len(items),
        "audits": items,
    }


def audit_ticker_catalyst(
    ticker: str,
    *,
    gemini_client: Any = None,
    force: bool = False,
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    """Run (or return cached) Bull-vs-Bear Gemini Catalyst Audit for a single IDX ticker."""
    init_catalyst_audit_tables(db_path)
    evidence = gather_ticker_evidence(ticker, db_path=db_path)
    tk = evidence["ticker"]
    audit_date = evidence["auditDate"]

    if not force:
        existing = get_cached_catalyst_audit(tk, audit_date=audit_date, db_path=db_path)
        if existing is not None:
            # Upgrade heuristic fallback automatically if Gemini is now available
            can_upgrade = (
                existing.get("auditSource") != "gemini"
                and gemini_client is not None
                and hasattr(gemini_client, "is_configured")
                and gemini_client.is_configured()
            )
            if not can_upgrade:
                return existing

    fallback = _build_heuristic_audit(evidence)
    result_data = fallback

    if gemini_client is not None and hasattr(gemini_client, "is_configured") and gemini_client.is_configured():
        user_prompt = (
            "Lakukan audit Bull vs Bear untuk emiten BEI berikut berdasarkan bukti faktual JSON ini:\n"
            + json.dumps(evidence, ensure_ascii=False)
        )
        try:
            gen = gemini_client.generate(
                system_prompt=_SYSTEM_PROMPT,
                user_prompt=user_prompt,
                expect_json=True,
                temperature=0.2,
            )
            parsed = _extract_json_object(str(gen.get("text") or ""))
            if parsed is not None:
                result_data = _normalize_gemini_audit(parsed, fallback, str(gen.get("model") or "gemini"))
            else:
                log.warning("Gemini catalyst audit returned non-JSON for %s; using heuristic fallback", tk)
        except Exception as exc:
            log.warning("Gemini catalyst audit failed for %s (%s); using heuristic fallback", tk, exc)

    compact_ctx = {
        "hasMlPrediction": evidence["mlPrediction"] is not None,
        "newsRows": len(evidence["tickerNews"]),
        "brokerFlowRows": len(evidence["brokerFlow"]),
        "microstructureRows": len(evidence["microstructure"]),
        "corporateEvents": len(evidence["corporateEvents"]),
    }

    with tx(db_path) as cx:
        cx.execute(
            """
            INSERT INTO ml_catalyst_audits (
                audit_date, ticker, model_version, verdict, confidence_pct,
                sentiment_bias, bull_points_json, bear_points_json, risk_flags_json,
                catalyst_summary, audit_source, gemini_model, context_json
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT(audit_date, ticker) DO UPDATE SET
                model_version=excluded.model_version,
                verdict=excluded.verdict,
                confidence_pct=excluded.confidence_pct,
                sentiment_bias=excluded.sentiment_bias,
                bull_points_json=excluded.bull_points_json,
                bear_points_json=excluded.bear_points_json,
                risk_flags_json=excluded.risk_flags_json,
                catalyst_summary=excluded.catalyst_summary,
                audit_source=excluded.audit_source,
                gemini_model=excluded.gemini_model,
                context_json=excluded.context_json,
                created_at=datetime('now')
            """,
            (
                audit_date,
                tk,
                AUDITOR_VERSION,
                result_data["verdict"],
                result_data["confidencePct"],
                result_data["sentimentBias"],
                json.dumps(result_data["bullPoints"], ensure_ascii=False),
                json.dumps(result_data["bearPoints"], ensure_ascii=False),
                json.dumps(result_data["riskFlags"], ensure_ascii=False),
                result_data["catalystSummary"],
                result_data["auditSource"],
                result_data["geminiModel"],
                json.dumps(compact_ctx, ensure_ascii=False),
            ),
        )

    saved = get_cached_catalyst_audit(tk, audit_date=audit_date, db_path=db_path)
    return saved if saved is not None else {"ticker": tk, "auditDate": audit_date, **result_data}


def run_top_catalyst_audits(
    *,
    gemini_client: Any = None,
    limit: int = 10,
    force: bool = False,
    budget_sec: Optional[float] = None,
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    """Audit Top-N latest ML Shadow ranked candidates within a Fly.io-safe time budget."""
    init_catalyst_audit_tables(db_path)
    conn = get_conn(db_path)
    max_row = conn.execute("SELECT MAX(signal_date) AS d FROM ml_shadow_predictions").fetchone()
    latest_date = max_row["d"] if (max_row and max_row["d"]) else None
    if not latest_date:
        return {
            "status": "NO_ML_RANKINGS",
            "auditDate": None,
            "audited": 0,
            "geminiCount": 0,
            "fallbackCount": 0,
            "skippedCached": 0,
            "tickers": [],
        }

    cap = max(1, min(30, int(limit)))
    top_rows = conn.execute(
        """
        SELECT ticker FROM ml_shadow_predictions
        WHERE signal_date=?
        ORDER BY cs_rank_pct DESC, raw_rank_score DESC
        LIMIT ?
        """,
        (latest_date, cap),
    ).fetchall()
    tickers = [str(r["ticker"]) for r in top_rows]

    try:
        max_budget = (
            float(budget_sec)
            if budget_sec is not None
            else max(10.0, float(os.getenv("CATALYST_AUDIT_BUDGET_SEC", "90")))
        )
    except ValueError:
        max_budget = 90.0

    started = time.monotonic()
    gemini_cnt = 0
    fallback_cnt = 0
    skipped_cached = 0
    audited_tickers: list[dict[str, Any]] = []
    stop_reason: Optional[str] = None

    for tk in tickers:
        if (time.monotonic() - started) >= max_budget:
            stop_reason = "BUDGET_REACHED"
            break
        if not force:
            cached = get_cached_catalyst_audit(tk, audit_date=latest_date, db_path=db_path)
            if cached is not None and (
                cached.get("auditSource") == "gemini"
                or gemini_client is None
                or not (hasattr(gemini_client, "is_configured") and gemini_client.is_configured())
            ):
                skipped_cached += 1
                audited_tickers.append(
                    {
                        "ticker": tk,
                        "verdict": cached["verdict"],
                        "source": cached["auditSource"],
                        "cached": True,
                    }
                )
                continue

        res = audit_ticker_catalyst(
            tk,
            gemini_client=gemini_client,
            force=force,
            db_path=db_path,
        )
        if res.get("auditSource") == "gemini":
            gemini_cnt += 1
        else:
            fallback_cnt += 1
        audited_tickers.append(
            {
                "ticker": tk,
                "verdict": res["verdict"],
                "source": res["auditSource"],
                "cached": False,
            }
        )

    return {
        "status": "OK",
        "auditDate": latest_date,
        "audited": gemini_cnt + fallback_cnt,
        "geminiCount": gemini_cnt,
        "fallbackCount": fallback_cnt,
        "skippedCached": skipped_cached,
        "stopReason": stop_reason,
        "tickers": audited_tickers,
    }


def reaudit_fallback_catalyst_audits(
    *,
    gemini_client: Any = None,
    lookback_days: int = 3,
    limit: int = 15,
    budget_sec: Optional[float] = None,
    db_path: Optional[Path | str] = None,
) -> dict[str, Any]:
    """Upgrade recent heuristic fallback catalyst audits (`audit_source != 'gemini'`) via Gemini.

    Used automatically after transient Gemini 503/timeout outages or via `/api/cron/catalyst-reaudit`.
    """
    init_catalyst_audit_tables(db_path)
    if gemini_client is None or not (hasattr(gemini_client, "is_configured") and gemini_client.is_configured()):
        return {
            "status": "GEMINI_UNCONFIGURED",
            "candidates": 0,
            "upgraded": 0,
            "stillFallback": 0,
            "stopReason": None,
            "tickers": [],
        }

    conn = get_conn(db_path)
    lb = max(1, min(14, int(lookback_days)))
    cap = max(1, min(30, int(limit)))
    cutoff_date = (datetime.now(WIB_TZ).date() - timedelta(days=lb)).isoformat()
    rows = conn.execute(
        """
        SELECT a.ticker, a.audit_date
        FROM ml_catalyst_audits a
        LEFT JOIN ml_shadow_predictions p
          ON p.ticker = a.ticker AND p.signal_date = a.audit_date
        WHERE a.audit_source != 'gemini'
          AND a.audit_date >= ?
        ORDER BY a.audit_date DESC, COALESCE(p.cs_rank_pct, 0.0) DESC, a.ticker ASC
        LIMIT ?
        """,
        (cutoff_date, cap),
    ).fetchall()

    if not rows:
        return {
            "status": "NOTHING_TO_REAUDIT",
            "candidates": 0,
            "upgraded": 0,
            "stillFallback": 0,
            "stopReason": None,
            "tickers": [],
        }

    try:
        max_budget = (
            float(budget_sec)
            if budget_sec is not None
            else max(10.0, float(os.getenv("CATALYST_REAUDIT_BUDGET_SEC", "60")))
        )
    except ValueError:
        max_budget = 60.0

    started = time.monotonic()
    upgraded = 0
    still_fallback = 0
    consecutive_failures = 0
    stop_reason: Optional[str] = None
    seen_tickers: set[str] = set()
    results: list[dict[str, Any]] = []

    for r in rows:
        tk = str(r["ticker"])
        if tk in seen_tickers:
            continue
        seen_tickers.add(tk)
        if (time.monotonic() - started) >= max_budget:
            stop_reason = "BUDGET_REACHED"
            break
        if consecutive_failures >= 3:
            stop_reason = "GEMINI_UNHEALTHY"
            break
        res = audit_ticker_catalyst(
            tk,
            gemini_client=gemini_client,
            force=True,
            db_path=db_path,
        )
        if res.get("auditSource") == "gemini":
            upgraded += 1
            consecutive_failures = 0
        else:
            still_fallback += 1
            consecutive_failures += 1
        results.append(
            {
                "ticker": tk,
                "auditDate": res.get("auditDate"),
                "verdict": res.get("verdict"),
                "source": res.get("auditSource"),
            }
        )

    return {
        "status": "OK",
        "candidates": len(seen_tickers),
        "upgraded": upgraded,
        "stillFallback": still_fallback,
        "stopReason": stop_reason,
        "tickers": results,
    }
