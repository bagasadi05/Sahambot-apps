"""Daily Macro/Commodity & Indonesian Financial News Sentiment Collectors (Fase 0).

Pure Python stdlib (xml.etree.ElementTree + regex) + httpx — zero heavy NLP/ML
dependencies so Fly.io production RAM stays well below 1 GB.

Data archived daily into `alpha.db`:
1. `daily_macro`: Key global/domestic macro & commodity drivers for IDX sectors
   (USD/IDR, EIDO MSCI Indonesia ETF, S&P 500, VIX, US 10Y yield, Gold, Brent Oil, Copper).
2. `daily_news_sentiment`: Indonesian finance headlines from public RSS feeds
   (CNBC Indonesia & Kontan) matched strictly to IDX tickers and scored with a
   deterministic financial lexicon + corporate event tagger.
"""

from __future__ import annotations

import json
import logging
import math
import re
import time
import xml.etree.ElementTree as ET
from datetime import datetime, timedelta, timezone
from email.utils import parsedate_to_datetime
from pathlib import Path
from typing import Any, Iterable, Optional
from urllib.parse import quote

import httpx

from alpha.db import get_conn, tx

log = logging.getLogger("alpha.macro_news")
WIB_TZ = timezone(timedelta(hours=7))

YAHOO_CHART_URL = "https://query1.finance.yahoo.com/v8/finance/chart/{symbol}"
DEFAULT_UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
)

# Canonical macro & commodity symbols (all free on Yahoo Finance v8 chart API)
MACRO_SYMBOLS: dict[str, str] = {
    "USDIDR": "IDR=X",
    "EIDO": "EIDO",
    "SP500": "^GSPC",
    "VIX": "^VIX",
    "US10Y": "^TNX",
    "GOLD": "GC=F",
    "BRENT": "BZ=F",
    "COPPER": "HG=F",
}

# Public Indonesian financial RSS feeds (verified HTTP 200 without Cloudflare/API key)
ID_NEWS_RSS_FEEDS: tuple[tuple[str, str], ...] = (
    ("cnbcindonesia/market", "https://www.cnbcindonesia.com/market/rss"),
    ("cnbcindonesia/research", "https://www.cnbcindonesia.com/research/rss"),
    ("gnews/id_saham", "https://news.google.com/rss/search?q=saham+IHSG+BEI+when:2d&hl=id&gl=ID&ceid=ID:id"),
    ("antara/bursa", "https://www.antaranews.com/rss/ekonomi-bursa.xml"),
    ("antara/ekonomi", "https://www.antaranews.com/rss/ekonomi.xml"),
    ("sindonews/ekbis", "https://ekbis.sindonews.com/rss"),
    ("tempo/bisnis", "https://rss.tempo.co/bisnis"),
)

GNEWS_TICKER_RSS_URL = "https://news.google.com/rss/search?q={query}&hl=id&gl=ID&ceid=ID:id"

# Ambiguous 4-letter tickers that are also common Indonesian/English words;
# require explicit ticker context like "(AUTO)", "saham AUTO", "$AUTO", or "AUTO.JK".
AMBIGUOUS_TICKERS: frozenset[str] = frozenset(
    {
        "AUTO", "BANK", "BUMI", "BUKU", "CAMP", "CASH", "CITY", "COAL",
        "DATA", "EAST", "FAST", "FILM", "FIRE", "GOLD", "GOOD", "HERO",
        "HOME", "IDEA", "INDO", "JAYA", "KOTA", "LIFE", "LINK", "MAIN",
        "MASA", "MEGA", "META", "MIND", "NUSA", "PACK", "PLAN", "REAL",
        "ROCK", "SAFE", "SATU", "SHIP", "STAR", "TECH", "TIME", "TRUE",
        "UNIT", "WIFI", "WOOD", "ZONE",
    }
)

# Deterministic Indonesian financial sentiment lexicon (base signal for Fase 0-1)
_POS_TERMS: tuple[tuple[str, float], ...] = (
    ("laba bersih naik", 1.5),
    ("laba melonjak", 1.6),
    ("laba tumbuh", 1.3),
    ("cetak laba", 1.1),
    ("pendapatan naik", 1.1),
    ("pendapatan tumbuh", 1.1),
    ("dividen", 0.8),
    ("buyback", 1.2),
    ("ekspansi", 0.8),
    ("kontrak baru", 1.1),
    ("akuisisi", 0.7),
    ("rekomendasi beli", 1.0),
    ("target harga naik", 1.2),
    ("asing borong", 1.3),
    ("net buy", 1.1),
    ("menguat", 0.6),
    ("melonjak", 0.9),
    ("rebound", 0.7),
    ("rekor tertinggi", 1.0),
    ("surplus", 0.7),
    ("outperform", 1.0),
)

_NEG_TERMS: tuple[tuple[str, float], ...] = (
    ("laba turun", -1.4),
    ("laba anjlok", -1.6),
    ("laba merosot", -1.5),
    ("rugi bersih", -1.6),
    ("cetak rugi", -1.5),
    ("pendapatan turun", -1.1),
    ("pendapatan merosot", -1.2),
    ("suspensi", -1.8),
    ("gembok", -1.4),
    ("pemantauan khusus", -1.5),
    ("full call auction", -1.4),
    ("uma", -0.9),
    ("unusual market activity", -1.0),
    ("hmetd", -0.8),
    ("rights issue", -0.8),
    ("dilusi", -1.0),
    ("pkpu", -2.0),
    ("pailit", -2.0),
    ("gagal bayar", -2.0),
    ("sanksi ojk", -1.7),
    ("denda ojk", -1.5),
    ("asing kabur", -1.3),
    ("net sell", -1.1),
    ("anjlok", -1.0),
    ("ambrol", -1.1),
    ("arb", -1.2),
    ("melemah", -0.6),
    ("merosot", -0.9),
    ("downgrade", -1.1),
)

_EVENT_PATTERNS: tuple[tuple[re.Pattern[str], str], ...] = (
    (re.compile(r"(?i)\b(?:dividen|cum\s*date|ex\s*date)\b"), "DIVIDEND"),
    (re.compile(r"(?i)\b(?:buyback|pembelian\s+kembali\s+saham)\b"), "BUYBACK"),
    (re.compile(r"(?i)\b(?:hmetd|pmhmetd|rights?\s*issue|private\s+placement)\b"), "DILUTION_CAPITAL"),
    (re.compile(r"(?i)\b(?:laba\s+bersih|rugi\s+bersih|kinerja\s+keuangan|kuartal|q[1-4])\b"), "EARNINGS"),
    (re.compile(r"(?i)\b(?:suspensi|uma|unusual\s+market|pemantauan\s+khusus|fca)\b"), "REGULATORY_RISK"),
    (re.compile(r"(?i)\b(?:pkpu|pailit|gagal\s+bayar|sanksi\s+ojk|denda\s+ojk)\b"), "DISTRESS_LEGAL"),
    (re.compile(r"(?i)\b(?:akuisisi|merger|tender\s+offer|divestasi|kontrak\s+baru)\b"), "MNA_CONTRACT"),
)

_EXPLICIT_TICKER_RE = re.compile(
    r"(?:\(([A-Z]{4})\)|\$([A-Z]{4})\b|\b([A-Z]{4})\.JK\b|\bsaham\s+([A-Z]{4})\b)"
)
_PLAIN_TICKER_RE = re.compile(r"\b([A-Z]{4})\b")


def _safe_ret(curr: float, prev: float) -> Optional[float]:
    if prev is None or prev <= 0 or curr is None or curr <= 0:
        return None
    val = ((curr / prev) - 1.0) * 100.0
    return round(val, 4) if math.isfinite(val) else None


def fetch_macro_series(
    yahoo_symbol: str,
    *,
    period: str = "3mo",
    timeout: float = 10.0,
    client: Optional[httpx.Client] = None,
) -> list[dict[str, Any]]:
    """Fetch daily closes for a macro/commodity symbol from Yahoo Finance v8 chart API."""
    url = YAHOO_CHART_URL.format(symbol=quote(yahoo_symbol, safe=""))
    headers = {"User-Agent": DEFAULT_UA, "Accept": "application/json"}
    params = {"range": period, "interval": "1d"}
    own_client = client is None
    http = client or httpx.Client(timeout=timeout, follow_redirects=True)
    try:
        resp = http.get(url, params=params, headers=headers)
        if resp.status_code != 200:
            return []
        payload = resp.json()
        results = (payload.get("chart") or {}).get("result") or []
        if not results:
            return []
        res = results[0]
        timestamps = res.get("timestamp") or []
        closes = (((res.get("indicators") or {}).get("quote") or [{}])[0]).get("close") or []
        by_date: dict[str, float] = {}
        for idx, ts in enumerate(timestamps):
            if idx >= len(closes) or closes[idx] is None:
                continue
            try:
                c = float(closes[idx])
            except (TypeError, ValueError):
                continue
            if not math.isfinite(c) or c <= 0:
                continue
            d_str = datetime.fromtimestamp(ts, tz=WIB_TZ).strftime("%Y-%m-%d")
            by_date[d_str] = c
        dates = sorted(by_date.keys())
        out: list[dict[str, Any]] = []
        for i, d in enumerate(dates):
            c = by_date[d]
            out.append(
                {
                    "trade_date": d,
                    "close": round(c, 6),
                    "ret_1d": _safe_ret(c, by_date[dates[i - 1]]) if i >= 1 else None,
                    "ret_5d": _safe_ret(c, by_date[dates[i - 5]]) if i >= 5 else None,
                    "ret_20d": _safe_ret(c, by_date[dates[i - 20]]) if i >= 20 else None,
                }
            )
        return out
    except Exception as exc:
        log.warning("Macro fetch failed for %s: %s", yahoo_symbol, exc)
        return []
    finally:
        if own_client:
            http.close()


def capture_daily_macro(
    db_path: Optional[Path | str] = None,
    *,
    period: str = "3mo",
    symbols: Optional[dict[str, str]] = None,
    client: Optional[httpx.Client] = None,
) -> dict[str, Any]:
    """Fetch and upsert macro & commodity daily series into `daily_macro`."""
    from alpha.warehouse import init_warehouse_tables

    init_warehouse_tables(db_path)
    target_symbols = symbols or MACRO_SYMBOLS
    saved_rows = 0
    ok_symbols: list[str] = []
    failed_symbols: list[str] = []

    own_client = client is None
    http = client or httpx.Client(timeout=10.0, follow_redirects=True)
    try:
        for canonical, y_sym in target_symbols.items():
            series = fetch_macro_series(y_sym, period=period, client=http)
            if not series:
                failed_symbols.append(canonical)
                continue
            ok_symbols.append(canonical)
            rows = [
                (
                    item["trade_date"],
                    canonical,
                    item["close"],
                    item["ret_1d"],
                    item["ret_5d"],
                    item["ret_20d"],
                    "yahoo",
                )
                for item in series
            ]
            with tx(db_path) as cx:
                cx.executemany(
                    """
                    INSERT OR REPLACE INTO daily_macro
                    (trade_date, symbol, close, ret_1d, ret_5d, ret_20d, source)
                    VALUES (?,?,?,?,?,?,?)
                    """,
                    rows,
                )
                saved_rows += len(rows)
    finally:
        if own_client:
            http.close()

    return {
        "symbols_ok": ok_symbols,
        "symbols_failed": failed_symbols,
        "rows_upserted": saved_rows,
    }


_POS_TERM_PATTERNS: tuple[tuple[re.Pattern[str], float], ...] = tuple(
    (re.compile(rf"(?<!\w){re.escape(term)}(?!\w)"), weight) for term, weight in _POS_TERMS
)
_NEG_TERM_PATTERNS: tuple[tuple[re.Pattern[str], float], ...] = tuple(
    (re.compile(rf"(?<!\w){re.escape(term)}(?!\w)"), weight) for term, weight in _NEG_TERMS
)
_MAX_RSS_XML_CHARS = 2_000_000


def score_indonesian_headline(title: str, description: str = "") -> tuple[float, list[str]]:
    """Return `(sentiment_score in [-1, 1], event_tags)` for an Indonesian finance headline."""
    text = f"{title or ''} {description or ''}".lower()
    raw = 0.0
    hits = 0
    for pat, weight in _POS_TERM_PATTERNS:
        if pat.search(text):
            raw += weight
            hits += 1
    for pat, weight in _NEG_TERM_PATTERNS:
        if pat.search(text):
            raw += weight
            hits += 1
    score = round(math.tanh(raw / 2.0), 4) if hits > 0 else 0.0

    tags: list[str] = []
    for pat, tag in _EVENT_PATTERNS:
        if pat.search(text) and tag not in tags:
            tags.append(tag)
    return score, tags


def match_tickers_in_headline(title: str, universe_tickers: set[str]) -> list[str]:
    """Extract IDX tickers mentioned in `title` while avoiding common-word false positives."""
    if not title or not universe_tickers:
        return []
    matched: set[str] = set()
    # 1) Explicit ticker markers accept all tickers (including ambiguous words like "(AUTO)" or "saham BUMI")
    for m in _EXPLICIT_TICKER_RE.finditer(title):
        for grp in m.groups():
            if grp and grp in universe_tickers:
                matched.add(grp)
    # 2) Bare uppercase 4-letter tokens accept non-ambiguous tickers (e.g., "BBCA", "BMRI", "TLKM", "ADRO")
    for m in _PLAIN_TICKER_RE.finditer(title):
        tok = m.group(1)
        if tok in universe_tickers and tok not in AMBIGUOUS_TICKERS:
            matched.add(tok)
    return sorted(matched)


def parse_rss_items(xml_text: str, source_id: str) -> list[dict[str, Any]]:
    """Parse standard RSS 2.0 XML into normalized headline items."""
    if not xml_text or len(xml_text) > _MAX_RSS_XML_CHARS:
        return []
    lower_xml = xml_text.lower()
    if "<!entity" in lower_xml:
        return []
    if "<rss" not in lower_xml and "<item" not in lower_xml:
        return []
    try:
        root = ET.fromstring(xml_text.strip())
    except ET.ParseError:
        return []

    items: list[dict[str, Any]] = []
    for elem in root.findall(".//item"):
        title = (elem.findtext("title") or "").strip()
        if not title:
            continue
        raw_desc = (elem.findtext("description") or "").strip()
        desc = re.sub(r"<[^>]+>", " ", raw_desc).strip()
        link = (elem.findtext("link") or "").strip()
        pub_raw = (elem.findtext("pubDate") or "").strip()
        trade_date = datetime.now(WIB_TZ).strftime("%Y-%m-%d")
        if pub_raw:
            try:
                dt = parsedate_to_datetime(pub_raw)
                if dt.tzinfo is None:
                    dt = dt.replace(tzinfo=WIB_TZ)
                trade_date = dt.astimezone(WIB_TZ).strftime("%Y-%m-%d")
            except (TypeError, ValueError):
                pass
        items.append(
            {
                "source": source_id,
                "trade_date": trade_date,
                "title": title,
                "description": desc[:300],
                "link": link,
            }
        )
    return items


def capture_daily_news_sentiment(
    universe_tickers: Iterable[str],
    db_path: Optional[Path | str] = None,
    *,
    feeds: Optional[tuple[tuple[str, str], ...]] = None,
    priority_tickers: Optional[Iterable[str]] = None,
    max_priority_tickers: int = 15,
    priority_budget_sec: float = 10.0,
    timeout: float = 5.0,
    client: Optional[httpx.Client] = None,
) -> dict[str, Any]:
    """Fetch public Indonesian financial RSS feeds + optional per-ticker Top-N Google News RSS."""
    from alpha.warehouse import init_warehouse_tables

    init_warehouse_tables(db_path)
    ticker_set = {t.strip().upper().replace(".JK", "") for t in universe_tickers if t}
    target_feeds = feeds or ID_NEWS_RSS_FEEDS

    all_items: list[dict[str, Any]] = []
    priority_items: list[tuple[str, dict[str, Any]]] = []
    feeds_ok: list[str] = []
    feeds_failed: list[str] = []
    priority_ok = 0

    own_client = client is None
    http = client or httpx.Client(timeout=timeout, follow_redirects=True)
    headers = {"User-Agent": DEFAULT_UA, "Accept": "application/rss+xml, application/xml, text/xml"}
    try:
        for feed_id, url in target_feeds:
            try:
                resp = http.get(url, headers=headers)
                if resp.status_code != 200:
                    feeds_failed.append(feed_id)
                    continue
                parsed = parse_rss_items(resp.text, feed_id)
                all_items.extend(parsed)
                feeds_ok.append(feed_id)
            except Exception as exc:
                log.debug("RSS feed %s failed: %s", feed_id, exc)
                feeds_failed.append(feed_id)

        # Targeted per-ticker Google News RSS for Top-N priority tickers (strict wall-clock budget)
        if priority_tickers and max_priority_tickers > 0:
            cleaned_priority: list[str] = []
            seen_p: set[str] = set()
            for raw_pt in priority_tickers:
                pt = str(raw_pt or "").strip().upper().replace(".JK", "")
                if pt and pt not in seen_p:
                    seen_p.add(pt)
                    cleaned_priority.append(pt)
                if len(cleaned_priority) >= max_priority_tickers:
                    break
            p_deadline = time.monotonic() + max(1.0, float(priority_budget_sec))
            for pt in cleaned_priority:
                if time.monotonic() >= p_deadline:
                    break
                q = quote(f'"{pt}" saham BEI when:14d')
                url = GNEWS_TICKER_RSS_URL.format(query=q)
                try:
                    resp = http.get(url, headers=headers)
                    if resp.status_code != 200:
                        continue
                    parsed = parse_rss_items(resp.text, f"gnews/ticker/{pt}")
                    tk_pat = re.compile(rf"(?<!\w){re.escape(pt)}(?!\w)", re.IGNORECASE)
                    kept = 0
                    for it in parsed[:6]:
                        blob = f"{it['title']} {it.get('description', '')}"
                        if tk_pat.search(blob):
                            priority_items.append((pt, it))
                            kept += 1
                    if kept > 0:
                        priority_ok += 1
                except Exception as exc:
                    log.debug("Priority Google News RSS failed for %s: %s", pt, exc)
    finally:
        if own_client:
            http.close()

    # Aggregate by (trade_date, ticker) + market-wide ("^JKSE") bucket
    buckets: dict[tuple[str, str], dict[str, Any]] = {}

    def _add_to_bucket(td: str, tk: str, score: float, tags: list[str], title: str, src: str) -> None:
        key = (td, tk)
        b = buckets.setdefault(
            key,
            {
                "scores": [],
                "pos": 0,
                "neg": 0,
                "tags": set(),
                "headlines": [],
                "seen_titles": set(),
            },
        )
        norm_title = title.strip().lower()
        if norm_title in b["seen_titles"]:
            return
        b["seen_titles"].add(norm_title)
        b["scores"].append(score)
        if score >= 0.15:
            b["pos"] += 1
        elif score <= -0.15:
            b["neg"] += 1
        b["tags"].update(tags)
        if len(b["headlines"]) < 8:
            b["headlines"].append({"title": title[:160], "score": score, "source": src})

    matched_items = 0
    for item in all_items:
        score, tags = score_indonesian_headline(item["title"], item.get("description", ""))
        td = item["trade_date"]
        src = item["source"]
        # Always include IHSG / market-level headline bucket
        if "ihsg" in item["title"].lower() or "bei" in item["title"].lower() or "bursa" in item["title"].lower():
            _add_to_bucket(td, "^JKSE", score, tags, item["title"], src)

        tickers_found = match_tickers_in_headline(item["title"], ticker_set)
        if tickers_found:
            matched_items += 1
            for tk in tickers_found:
                _add_to_bucket(td, tk, score, tags, item["title"], src)

    for pt, item in priority_items:
        score, tags = score_indonesian_headline(item["title"], item.get("description", ""))
        matched_items += 1
        _add_to_bucket(item["trade_date"], pt, score, tags, item["title"], item["source"])

    rows_saved = 0
    if buckets:
        with tx(db_path) as cx:
            for (td, tk), b in buckets.items():
                avg_score = round(sum(b["scores"]) / max(len(b["scores"]), 1), 4)
                cx.execute(
                    """
                    INSERT OR REPLACE INTO daily_news_sentiment
                    (trade_date, ticker, news_count, sentiment_score, pos_count, neg_count,
                     event_tags_json, headlines_json, source)
                    VALUES (?,?,?,?,?,?,?,?,?)
                    """,
                    (
                        td,
                        tk,
                        len(b["scores"]),
                        avg_score,
                        b["pos"],
                        b["neg"],
                        json.dumps(sorted(b["tags"]), ensure_ascii=False),
                        json.dumps(b["headlines"], ensure_ascii=False),
                        "rss_lexicon_v1",
                    ),
                )
                rows_saved += 1

    return {
        "feeds_ok": feeds_ok,
        "feeds_failed": feeds_failed,
        "items_fetched": len(all_items) + len(priority_items),
        "items_ticker_matched": matched_items,
        "priority_tickers_matched": priority_ok,
        "sentiment_rows_saved": rows_saved,
    }


def get_latest_macro_snapshot(db_path: Optional[Path | str] = None) -> dict[str, dict[str, Any]]:
    """Return latest recorded macro metrics per canonical symbol."""
    from alpha.warehouse import init_warehouse_tables

    init_warehouse_tables(db_path)
    conn = get_conn(db_path)
    rows = conn.execute(
        """
        SELECT m.symbol, m.trade_date, m.close, m.ret_1d, m.ret_5d, m.ret_20d
        FROM daily_macro m
        INNER JOIN (
            SELECT symbol, MAX(trade_date) AS max_d FROM daily_macro GROUP BY symbol
        ) latest ON m.symbol = latest.symbol AND m.trade_date = latest.max_d
        ORDER BY m.symbol ASC
        """
    ).fetchall()
    return {r["symbol"]: dict(r) for r in rows}
