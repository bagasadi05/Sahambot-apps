"""Zero-key IPOT (Indo Premier) Broker Summary & Foreign Flow Collector.

Uses Indo Premier's public HTML broker-summary endpoint (plain nginx, no Cloudflare,
no login/API key required) to capture daily perishable broker concentration and
foreign net flow as a free backup/complement to Stockbit.

Reference endpoint format (MIT ecosystem, verified Oct-Dec 2026):
  https://www.indopremier.com/module/saham/include/data-brokersummary.php
  ?code=BBCA&start=MM/DD/YYYY&end=MM/DD/YYYY&fd=all&board=all

Design notes:
- Pure Python stdlib + httpx (zero heavy HTML parser dependencies for Fly.io 1 GB RAM).
- Retries spurious nginx 404 responses (known server quirk on valid tickers) with short backoff.
- Single-day requests avoid the multi-day F.NVal double-counting quirk on the latest session.
"""

from __future__ import annotations

import logging
import re
import time
from datetime import datetime
from typing import Any, Optional

import httpx

log = logging.getLogger("alpha.ipot")

IPOT_BROKER_SUMMARY_URL = (
    "https://www.indopremier.com/module/saham/include/data-brokersummary.php"
)
DEFAULT_USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
)

# Commonly recognized institutional/foreign vs retail-heavy BEI broker codes
FOREIGN_INSTITUTIONAL_BROKERS: frozenset[str] = frozenset(
    {"RX", "KZ", "BK", "AK", "ZP", "YU", "CS", "DB", "ML", "CG", "DX", "DP", "BB", "GW", "AG"}
)
RETAIL_HEAVY_BROKERS: frozenset[str] = frozenset(
    {"YP", "PD", "XL", "XC", "CC", "NI", "KK", "GR", "SQ", "AZ", "CP"}
)

_TAG_RE = re.compile(r"<[^>]+>")
_TD_RE = re.compile(r"<td\b([^>]*)>(.*?)</td>", re.IGNORECASE | re.DOTALL)
_CLASS_RE = re.compile(r'class=["\']([^"\']+)["\']', re.IGNORECASE)
_INPUT_DATE_RE_TMPL = r'<input\b[^>]*id=["\']{id}["\'][^>]*>'
_VALUE_RE = re.compile(r'value=["\']([^"\']+)["\']', re.IGNORECASE)


def parse_abbreviated_number(text: str) -> Optional[float]:
    """Parse IPOT formatted numbers like '1.6 M', '-841.2 B', '2.2 T', '687,067' -> float."""
    cleaned = (text or "").replace("\xa0", " ").replace(",", "").strip()
    if not cleaned or cleaned in {"-", "--", "N/A"}:
        return None
    suffix = cleaned[-1].upper()
    mult = 1.0
    num_part = cleaned
    if suffix == "K":
        mult = 1e3
        num_part = cleaned[:-1]
    elif suffix == "M":
        mult = 1e6
        num_part = cleaned[:-1]
    elif suffix == "B":
        mult = 1e9
        num_part = cleaned[:-1]
    elif suffix == "T":
        mult = 1e12
        num_part = cleaned[:-1]
    try:
        val = float(num_part.strip())
    except ValueError:
        return None
    return round(val * mult, 2)


def _strip_tags(fragment: str) -> str:
    txt = _TAG_RE.sub("", fragment or "")
    return txt.replace("&nbsp;", " ").replace("&amp;", "&").strip()


def _broker_kind_from_class(css_class: Optional[str]) -> str:
    cls = (css_class or "").lower()
    if "text-foreign" in cls:
        return "foreign"
    if "text-bumn" in cls:
        return "bumn"
    if "text-local" in cls:
        return "local"
    return "unknown"


def _extract_input_date(html: str, elem_id: str) -> Optional[str]:
    m = re.search(_INPUT_DATE_RE_TMPL.format(id=re.escape(elem_id)), html, re.IGNORECASE)
    if not m:
        return None
    vm = _VALUE_RE.search(m.group(0))
    if not vm:
        return None
    raw = vm.group(1).strip()
    try:
        return datetime.strptime(raw, "%m/%d/%Y").strftime("%Y-%m-%d")
    except ValueError:
        return None


def _extract_footer_value(html: str, label: str) -> Optional[float]:
    idx = html.find(label)
    if idx < 0:
        return None
    rest = html[idx + len(label) :]
    end_idx = rest.find("<")
    if end_idx >= 0:
        rest = rest[:end_idx]
    return parse_abbreviated_number(rest)


def parse_ipot_broker_summary_html(html: str, ticker: str = "", trade_date: str = "") -> Optional[dict[str, Any]]:
    """Parse IPOT `data-brokersummary.php` HTML fragment into structured broker + bandar metrics."""
    if not html:
        return None
    lower = html.lower()
    if "invalid stock code" in lower:
        return None

    tbody_start = lower.find("<tbody>")
    tbody_end = lower.find("</tbody>")
    if tbody_start < 0 or tbody_end < 0 or tbody_end <= tbody_start:
        return None

    body = html[tbody_start:tbody_end]
    buyers: list[dict[str, Any]] = []
    sellers: list[dict[str, Any]] = []

    for row_idx, row_html in enumerate(re.split(r"</tr>", body, flags=re.IGNORECASE), start=1):
        td_matches = _TD_RE.findall(row_html)
        if len(td_matches) < 9:
            continue
        cells: list[tuple[Optional[str], str]] = []
        for td_attrs, inner in td_matches[:9]:
            cm = _CLASS_RE.search(inner) or _CLASS_RE.search(td_attrs)
            cells.append((cm.group(1) if cm else None, _strip_tags(inner)))

        try:
            rank = int(cells[4][1])
        except ValueError:
            rank = row_idx

        b_code = cells[0][1].upper()
        if b_code:
            buyers.append(
                {
                    "rank": rank,
                    "code": b_code,
                    "kind": _broker_kind_from_class(cells[0][0]),
                    "lots": parse_abbreviated_number(cells[1][1]),
                    "value": parse_abbreviated_number(cells[2][1]),
                    "avg_price": parse_abbreviated_number(cells[3][1]),
                }
            )

        s_code = cells[5][1].upper()
        if s_code:
            sellers.append(
                {
                    "rank": rank,
                    "code": s_code,
                    "kind": _broker_kind_from_class(cells[5][0]),
                    "lots": parse_abbreviated_number(cells[6][1]),
                    "value": parse_abbreviated_number(cells[7][1]),
                    "avg_price": parse_abbreviated_number(cells[8][1]),
                }
            )

    total_value = _extract_footer_value(html, "T. Val :")
    foreign_net_value = _extract_footer_value(html, "F. NVal :")
    total_lots = _extract_footer_value(html, "T.Lot :")
    avg_price = _extract_footer_value(html, "Avg :")
    if total_lots is not None and total_lots <= 0:
        avg_price = None

    # No trades on weekend/holiday or unpublished data
    if not buyers and not sellers and (total_value is None or total_value <= 0):
        return {
            "ticker": ticker.upper(),
            "trade_date": _extract_input_date(html, "startDateBrokerSummary") or trade_date,
            "traded": False,
            "buyers": [],
            "sellers": [],
            "total_value": 0.0,
            "total_lots": 0.0,
            "foreign_net_value": 0.0,
            "average_price": None,
            "metrics": compute_broker_flow_metrics([], [], 0.0, 0.0),
            "source": "ipot",
        }

    eff_date = _extract_input_date(html, "startDateBrokerSummary") or trade_date
    metrics = compute_broker_flow_metrics(buyers, sellers, total_value, foreign_net_value)
    return {
        "ticker": ticker.upper(),
        "trade_date": eff_date,
        "traded": True,
        "buyers": buyers,
        "sellers": sellers,
        "total_value": total_value,
        "total_lots": total_lots,
        "foreign_net_value": foreign_net_value,
        "average_price": avg_price,
        "metrics": metrics,
        "source": "ipot",
    }


def compute_broker_flow_metrics(
    buyers: list[dict[str, Any]],
    sellers: list[dict[str, Any]],
    total_value: Optional[float],
    foreign_net_value: Optional[float],
) -> dict[str, Optional[float]]:
    """Compute ML-ready bandarmologi features from top buyers/sellers and market totals."""
    top3_buy = sum(float(b.get("value") or 0.0) for b in buyers[:3])
    top3_sell = sum(float(s.get("value") or 0.0) for s in sellers[:3])
    top5_buy = sum(float(b.get("value") or 0.0) for b in buyers[:5])
    top5_sell = sum(float(s.get("value") or 0.0) for s in sellers[:5])
    top3_net = top3_buy - top3_sell

    # Weighted average price of top-3 buyers (bandar cost basis proxy)
    top3_num = 0.0
    top3_den = 0.0
    for b in buyers[:3]:
        v = float(b.get("value") or 0.0)
        ap = float(b.get("avg_price") or 0.0)
        if v > 0 and ap > 0:
            top3_num += v * ap
            top3_den += v
    top_buyer_avg_price = round(top3_num / top3_den, 2) if top3_den > 0 else None

    # Institutional/foreign vs retail broker net flow from visible top-10 lists
    foreign_broker_net = 0.0
    retail_broker_net = 0.0
    for b in buyers:
        code = str(b.get("code") or "").upper()
        kind = str(b.get("kind") or "").lower()
        v = float(b.get("value") or 0.0)
        if kind == "foreign" or code in FOREIGN_INSTITUTIONAL_BROKERS:
            foreign_broker_net += v
        elif code in RETAIL_HEAVY_BROKERS:
            retail_broker_net += v
    for s in sellers:
        code = str(s.get("code") or "").upper()
        kind = str(s.get("kind") or "").lower()
        v = float(s.get("value") or 0.0)
        if kind == "foreign" or code in FOREIGN_INSTITUTIONAL_BROKERS:
            foreign_broker_net -= v
        elif code in RETAIL_HEAVY_BROKERS:
            retail_broker_net -= v

    tv = float(total_value or 0.0)
    top3_conc = round(top3_net / tv, 6) if tv > 0 else None
    top5_conc = round((top5_buy - top5_sell) / tv, 6) if tv > 0 else None
    foreign_net_ratio = (
        round(float(foreign_net_value) / tv, 6)
        if (tv > 0 and foreign_net_value is not None)
        else None
    )

    return {
        "top3_buy_val": round(top3_buy, 2),
        "top3_sell_val": round(top3_sell, 2),
        "top3_net_val": round(top3_net, 2),
        "top3_concentration": top3_conc,
        "top5_concentration": top5_conc,
        "foreign_net_ratio": foreign_net_ratio,
        "foreign_broker_net": round(foreign_broker_net, 2),
        "retail_broker_net": round(retail_broker_net, 2),
        "top_buyer_avg_price": top_buyer_avg_price,
    }


def fetch_ipot_broker_summary(
    ticker: str,
    trade_date: str,
    *,
    timeout: float = 4.0,
    max_attempts: int = 2,
    fast_fail_on_5xx: bool = False,
    client: Optional[httpx.Client] = None,
) -> Optional[dict[str, Any]]:
    """Fetch and parse single-day IPOT broker summary for `ticker` on `YYYY-MM-DD`."""
    clean_ticker = ticker.strip().upper().replace(".JK", "")
    try:
        dt = datetime.strptime(trade_date[:10], "%Y-%m-%d")
    except ValueError:
        return None
    ipot_date = dt.strftime("%m/%d/%Y")
    params = {
        "code": clean_ticker,
        "start": ipot_date,
        "end": ipot_date,
        "fd": "all",
        "board": "all",
    }
    headers = {
        "User-Agent": DEFAULT_USER_AGENT,
        "Accept": "text/html,application/xhtml+xml,*/*;q=0.8",
        "Referer": "https://www.indopremier.com/ipotnews/newsDetail.php",
    }

    own_client = client is None
    http = client or httpx.Client(timeout=timeout, follow_redirects=True)
    try:
        for attempt in range(max_attempts):
            try:
                resp = http.get(IPOT_BROKER_SUMMARY_URL, params=params, headers=headers)
                if fast_fail_on_5xx and resp.status_code in {502, 503, 504}:
                    log.debug("IPOT upstream HTTP %d for %s; fast-failing", resp.status_code, clean_ticker)
                    return None
                # IPOT nginx occasionally returns transient 404/502/503 on valid codes; retry briefly
                if resp.status_code in {404, 502, 503, 504} and attempt + 1 < max_attempts:
                    time.sleep(0.4 * (2**attempt))
                    continue
                if resp.status_code != 200:
                    return None
                return parse_ipot_broker_summary_html(resp.text, ticker=clean_ticker, trade_date=trade_date[:10])
            except Exception as exc:
                log.debug("IPOT fetch %s (%s) attempt %d failed: %s", clean_ticker, trade_date, attempt + 1, exc)
                if fast_fail_on_5xx:
                    return None
                if attempt + 1 < max_attempts:
                    time.sleep(0.4 * (2**attempt))
    finally:
        if own_client:
            http.close()
    return None
