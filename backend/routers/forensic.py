"""Additive Forensic Fundamental & Sector Median router (v23.1).

Zero-touch wrapper around existing YahooFinanceProvider session/crumb helper
and cached IDX_UNIVERSE fundamentals. Never modifies backend/providers.py.
"""

from __future__ import annotations

from datetime import datetime, timedelta, timezone
import logging
import math
import re
import statistics
from typing import Any, Callable, Optional

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field

from idx_universe import IDX_UNIVERSE
from providers import IDXMarketDataService, now_wib_iso, safe_float, to_yahoo_symbol

logger = logging.getLogger("sahambot.forensic")

FORENSIC_CACHE_TTL_SECONDS = 86400.0  # 24 hours
FORENSIC_YAHOO_MODULES = (
    "financialData,cashflowStatementHistory,incomeStatementHistory,summaryDetail,assetProfile"
)
CALENDAR_CACHE_TTL_SECONDS = 43200.0  # 12 hours
CALENDAR_YAHOO_MODULES = "calendarEvents,defaultKeyStatistics,summaryDetail"
WIB_TZ = timezone(timedelta(hours=7))
_STRICT_IDX_TICKER_RE = re.compile(r"^[A-Z0-9]{4,5}$")
_ISO_DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
_SPLIT_RATIO_RE = re.compile(r"^\s*(\d+(?:\.\d+)?)\s*[:/]\s*(\d+(?:\.\d+)?)\s*$")

_CORP_ACTION_PATTERNS: tuple[tuple[re.Pattern[str], str, str, str], ...] = (
    (
        re.compile(r"(?i)\b(?:pmhmetd|hmetd|rights?\s*issue|hak\s+memesan\s+efek\s+terlebih\s+dahulu)\b"),
        "RIGHTS_ISSUE_HMETD",
        "HMETD / Rights Issue",
        "HIGH",
    ),
    (
        re.compile(r"(?i)\b(?:reverse\s*split|penggabungan\s+saham)\b"),
        "REVERSE_SPLIT",
        "Reverse Split",
        "HIGH",
    ),
    (
        re.compile(r"(?i)\b(?:tender\s*offer|penawaran\s+tender)\b"),
        "TENDER_OFFER",
        "Tender Offer",
        "HIGH",
    ),
    (
        re.compile(r"(?i)\b(?:stock\s*split|pemecahan\s+saham)\b"),
        "STOCK_SPLIT",
        "Stock Split",
        "CAUTION",
    ),
    (
        re.compile(r"(?i)\b(?:warrants?|waran)\b"),
        "WARRANT",
        "Warrant",
        "CAUTION",
    ),
)

_FINANCIAL_SECTOR_KEYWORDS = (
    "financial",
    "keuangan",
    "bank",
    "insurance",
    "asuransi",
    "financing",
    "multifinance",
    "multi finance",
    "sekuritas",
    "investment service",
    "holding finance",
)


class ForensicFundamentalResponse(BaseModel):
    schemaVersion: str = "1.0"
    ticker: str
    sector: Optional[str] = None
    isFinancialSector: bool = False
    dataStatus: str = "UNAVAILABLE"
    availableMetricsCount: int = 0
    totalMetricsCount: int = 5
    operatingCashflowIdr: Optional[float] = None
    netIncomeTtmIdr: Optional[float] = None
    ocfToNetIncomeRatio: Optional[float] = None
    freeCashflowIdr: Optional[float] = None
    payoutRatioPct: Optional[float] = None
    dividendToFcfPct: Optional[float] = None
    ebitIdr: Optional[float] = None
    ebitdaIdr: Optional[float] = None
    interestExpenseIdr: Optional[float] = None
    interestCoverageRatio: Optional[float] = None
    totalDebtIdr: Optional[float] = None
    netDebtToEbitda: Optional[float] = None
    roePct: Optional[float] = None
    npmPct: Optional[float] = None
    per: Optional[float] = None
    pbv: Optional[float] = None
    sectorMedianPer: Optional[float] = None
    sectorMedianPbv: Optional[float] = None
    sectorMedianRoe: Optional[float] = None
    relativePerDiscountPct: Optional[float] = None
    relativePbvDiscountPct: Optional[float] = None
    fetchedAt: Optional[str] = None


class StockCorporateActionDto(BaseModel):
    type: str
    title: str
    date: Optional[str] = None
    severity: str = "CAUTION"


class StockCalendarEventsResponse(BaseModel):
    schemaVersion: str = "1.0"
    ticker: str
    dataStatus: str = "UNAVAILABLE"
    exDividendDate: Optional[str] = None
    dividendDate: Optional[str] = None
    earningsDateStart: Optional[str] = None
    earningsDateEnd: Optional[str] = None
    lastSplitFactor: Optional[str] = None
    lastSplitDate: Optional[str] = None
    corporateActions: list[StockCorporateActionDto] = Field(default_factory=list)
    fetchedAt: Optional[str] = None


def validate_strict_idx_ticker(ticker: str) -> str:
    """Validate strict IDX ticker format ^[A-Z0-9]{4,5}$ (allowing optional .JK suffix)."""
    cleaned = (ticker or "").strip().upper()
    if cleaned.endswith(".JK"):
        cleaned = cleaned[:-3]
    if not _STRICT_IDX_TICKER_RE.match(cleaned):
        raise HTTPException(
            status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
            detail=f"Ticker IDX tidak valid (harus 4-5 karakter alfanumerik): {ticker}",
        )
    return cleaned


def _raw_yahoo_num(container: Any, key: str, ndigits: Optional[int] = None) -> Optional[float]:
    if not isinstance(container, dict):
        return None
    val = container.get(key)
    if isinstance(val, dict):
        val = val.get("raw")
    num = safe_float(val, ndigits) if ndigits is not None else safe_float(val)
    if num is None or not math.isfinite(num):
        return None
    return num


def detect_financial_sector(
    ticker: str,
    sector: Optional[str] = None,
    industry: Optional[str] = None,
    company_name: Optional[str] = None,
) -> bool:
    """Explicit financial-sector detection (Bank/Asuransi/Multifinance/Sekuritas)."""
    meta = IDX_UNIVERSE.get(ticker, {})
    haystacks = [
        sector or "",
        industry or "",
        company_name or "",
        str(meta.get("sector") or ""),
        str(meta.get("name") or ""),
    ]
    joined = " ".join(h.lower() for h in haystacks if h)
    return any(kw in joined for kw in _FINANCIAL_SECTOR_KEYWORDS)


def compute_sector_medians(
    svc: IDXMarketDataService,
    sector: Optional[str],
) -> tuple[Optional[float], Optional[float], Optional[float]]:
    """Compute Sector Median PER, PBV, and ROE from cached IDX_UNIVERSE fundamentals (zero live HTTP)."""
    if not sector:
        return None, None, None
    target_sector = sector.strip().lower()
    pers: list[float] = []
    pbvs: list[float] = []
    roes: list[float] = []

    for peer_ticker, meta in IDX_UNIVERSE.items():
        peer_sec = str(meta.get("sector") or "").strip().lower()
        if peer_sec != target_sector:
            continue
        cached = svc.get_cached_fundamentals(peer_ticker)
        if not isinstance(cached, dict):
            continue
        per = safe_float(cached.get("per"))
        if per is not None and math.isfinite(per) and 0.0 < per < 500.0:
            pers.append(per)
        pbv = safe_float(cached.get("pbv"))
        if pbv is not None and math.isfinite(pbv) and 0.0 < pbv < 100.0:
            pbvs.append(pbv)
        roe = safe_float(cached.get("roePct"))
        if roe is not None and math.isfinite(roe) and -200.0 < roe < 500.0:
            roes.append(roe)

    med_per = round(statistics.median(pers), 2) if pers else None
    med_pbv = round(statistics.median(pbvs), 2) if pbvs else None
    med_roe = round(statistics.median(roes), 2) if roes else None
    return med_per, med_pbv, med_roe


def _fetch_yahoo_quote_summary(
    svc: IDXMarketDataService,
    ticker: str,
    modules: str,
) -> Optional[dict[str, Any]]:
    """Fetch Yahoo quoteSummary modules reusing existing YahooFinanceProvider crumb & client."""
    yahoo = getattr(svc, "yahoo", None)
    if yahoo is None:
        return None
    symbol = to_yahoo_symbol(ticker)
    url = f"https://query1.finance.yahoo.com/v10/finance/quoteSummary/{symbol}"
    params: dict[str, str] = {"modules": modules}

    ensure_crumb = getattr(yahoo, "_ensure_crumb", None)
    client = getattr(yahoo, "_client", None)
    if client is None:
        return None

    crumb = ensure_crumb(force=False) if callable(ensure_crumb) else None
    if crumb:
        params["crumb"] = crumb

    resp = client.get(url, params=params)
    if resp.status_code == 401 and callable(ensure_crumb):
        logger.info("Yahoo quoteSummary 401 for %s; refreshing crumb and retrying once", symbol)
        crumb = ensure_crumb(force=True)
        if crumb:
            params["crumb"] = crumb
        else:
            params.pop("crumb", None)
        resp = client.get(url, params=params)
    resp.raise_for_status()
    payload = resp.json()
    res_list = (payload.get("quoteSummary") or {}).get("result") or []
    if not res_list or not isinstance(res_list[0], dict):
        return None
    return res_list[0]


def _fetch_yahoo_forensic_modules(svc: IDXMarketDataService, ticker: str) -> Optional[dict[str, Any]]:
    """Fetch Yahoo quoteSummary forensic modules reusing existing YahooFinanceProvider crumb & client."""
    return _fetch_yahoo_quote_summary(svc, ticker, FORENSIC_YAHOO_MODULES)


def _fetch_yahoo_calendar_modules(svc: IDXMarketDataService, ticker: str) -> Optional[dict[str, Any]]:
    """Fetch Yahoo quoteSummary calendarEvents/defaultKeyStatistics/summaryDetail modules."""
    return _fetch_yahoo_quote_summary(svc, ticker, CALENDAR_YAHOO_MODULES)


def _parse_yahoo_date_wib(val: Any) -> Optional[str]:
    """Parse Yahoo date field ({raw: epoch_sec, fmt: 'YYYY-MM-DD'}, epoch, or ISO str) into YYYY-MM-DD WIB."""
    if val is None:
        return None
    if isinstance(val, dict):
        raw = val.get("raw")
        if raw is not None:
            parsed = _parse_yahoo_date_wib(raw)
            if parsed:
                return parsed
        fmt = val.get("fmt")
        if isinstance(fmt, str):
            return _parse_yahoo_date_wib(fmt)
        return None
    if isinstance(val, (int, float)) and not isinstance(val, bool):
        if not math.isfinite(val) or val <= 0:
            return None
        ts = float(val) / 1000.0 if val > 1e12 else float(val)
        try:
            return datetime.fromtimestamp(ts, tz=WIB_TZ).strftime("%Y-%m-%d")
        except (OverflowError, OSError, ValueError):
            return None
    if isinstance(val, str):
        s = val.strip()
        if not s:
            return None
        if _ISO_DATE_RE.match(s):
            return s
        if len(s) >= 10 and _ISO_DATE_RE.match(s[:10]):
            try:
                dt = datetime.fromisoformat(s.replace("Z", "+00:00"))
                if dt.tzinfo is not None:
                    return dt.astimezone(WIB_TZ).strftime("%Y-%m-%d")
                return dt.strftime("%Y-%m-%d")
            except ValueError:
                return s[:10]
    return None


def _extract_yahoo_str(container: Any, key: str) -> Optional[str]:
    if not isinstance(container, dict):
        return None
    val = container.get(key)
    if isinstance(val, dict):
        val = val.get("fmt") or val.get("raw")
    if isinstance(val, str):
        cleaned = val.strip()
        return cleaned or None
    return None


def _classify_split_action(factor: Optional[str], date_str: Optional[str]) -> Optional[StockCorporateActionDto]:
    if not factor:
        return None
    m = _SPLIT_RATIO_RE.match(factor)
    is_reverse = False
    if m:
        try:
            num = float(m.group(1))
            den = float(m.group(2))
            if den > 0 and num < den:
                is_reverse = True
        except ValueError:
            pass
    if is_reverse:
        return StockCorporateActionDto(
            type="REVERSE_SPLIT",
            title=f"Reverse Split {factor}",
            date=date_str,
            severity="HIGH",
        )
    return StockCorporateActionDto(
        type="STOCK_SPLIT",
        title=f"Stock Split {factor}",
        date=date_str,
        severity="CAUTION",
    )


def _detect_corporate_actions_from_text(
    text: str,
    date_str: Optional[str] = None,
) -> list[StockCorporateActionDto]:
    if not text or not isinstance(text, str):
        return []
    cleaned = text.strip()
    if not cleaned:
        return []
    found: list[StockCorporateActionDto] = []
    seen_types: set[str] = set()
    for pattern, action_type, default_label, severity in _CORP_ACTION_PATTERNS:
        if action_type in seen_types:
            continue
        if pattern.search(cleaned):
            # Avoid double-classifying "Reverse Split" as "Stock Split"
            if action_type == "STOCK_SPLIT" and "REVERSE_SPLIT" in seen_types:
                continue
            seen_types.add(action_type)
            found.append(
                StockCorporateActionDto(
                    type=action_type,
                    title=cleaned if len(cleaned) <= 120 else f"{default_label}: {cleaned[:100]}...",
                    date=date_str,
                    severity=severity,
                )
            )
    return found


def _collect_corporate_actions(
    ticker: str,
    svc: IDXMarketDataService,
    yahoo_result: dict[str, Any],
    last_split_factor: Optional[str],
    last_split_date: Optional[str],
) -> list[StockCorporateActionDto]:
    actions: list[StockCorporateActionDto] = []
    seen: set[tuple[str, Optional[str], str]] = set()

    def _add(item: Optional[StockCorporateActionDto]) -> None:
        if item is None:
            return
        key = (item.type, item.date, item.title.lower())
        if key not in seen:
            seen.add(key)
            actions.append(item)

    if last_split_factor:
        _add(_classify_split_action(last_split_factor, last_split_date))

    # Inspect optional Yahoo corporateActions/events entries if present
    for field_name in ("corporateActions", "events"):
        raw_items = yahoo_result.get(field_name)
        if isinstance(raw_items, list):
            for entry in raw_items:
                if isinstance(entry, dict):
                    raw_text = " ".join(
                        str(entry.get(k) or "")
                        for k in ("type", "title", "description", "headline", "label")
                    ).strip()
                    dt = _parse_yahoo_date_wib(
                        entry.get("date") or entry.get("exDate") or entry.get("timestamp")
                    )
                    for detected in _detect_corporate_actions_from_text(raw_text, dt):
                        _add(detected)
                elif isinstance(entry, str):
                    for detected in _detect_corporate_actions_from_text(entry, None):
                        _add(detected)

    # Zero-HTTP inspection of cached Yahoo corporate actions (yf:corp:{ticker}) if already populated
    cache = getattr(svc, "cache", None)
    cached_corp = cache.get(f"yf:corp:{ticker}") if cache is not None else None
    if isinstance(cached_corp, dict):
        for sp in cached_corp.get("splits") or []:
            if not isinstance(sp, dict):
                continue
            ratio = str(sp.get("ratio") or "").strip() or None
            ex_dt = _parse_yahoo_date_wib(sp.get("exDate"))
            if ratio and not (ratio == last_split_factor and ex_dt == last_split_date):
                _add(_classify_split_action(ratio, ex_dt))
        for ri in cached_corp.get("rightsIssues") or []:
            if isinstance(ri, dict):
                title = str(ri.get("title") or ri.get("description") or "HMETD / Rights Issue").strip()
                dt = _parse_yahoo_date_wib(ri.get("date") or ri.get("exDate"))
                detected_list = _detect_corporate_actions_from_text(title, dt)
                if detected_list:
                    for d in detected_list:
                        _add(d)
                else:
                    _add(
                        StockCorporateActionDto(
                            type="RIGHTS_ISSUE_HMETD",
                            title=title,
                            date=dt,
                            severity="HIGH",
                        )
                    )
            elif isinstance(ri, str):
                for d in _detect_corporate_actions_from_text(ri, None):
                    _add(d)

    return actions


def build_calendar_response(
    ticker: str,
    svc: IDXMarketDataService,
    yahoo_result: Optional[dict[str, Any]] = None,
) -> StockCalendarEventsResponse:
    """Assemble backward-compatible StockCalendarEventsResponse from Yahoo calendarEvents/defaultKeyStatistics/summaryDetail."""
    res = yahoo_result if isinstance(yahoo_result, dict) else {}
    cal = res.get("calendarEvents") or {}
    ks = res.get("defaultKeyStatistics") or {}
    sd = res.get("summaryDetail") or {}

    ex_div_date = _parse_yahoo_date_wib(cal.get("exDividendDate"))
    if ex_div_date is None:
        ex_div_date = _parse_yahoo_date_wib(sd.get("exDividendDate"))

    div_date = _parse_yahoo_date_wib(cal.get("dividendDate"))

    earnings_start: Optional[str] = None
    earnings_end: Optional[str] = None
    earnings_obj = cal.get("earnings") if isinstance(cal, dict) else None
    raw_earnings_dates = earnings_obj.get("earningsDate") if isinstance(earnings_obj, dict) else None
    if isinstance(raw_earnings_dates, list):
        parsed_dates = [d for d in (_parse_yahoo_date_wib(x) for x in raw_earnings_dates) if d]
        if len(parsed_dates) >= 2:
            parsed_dates.sort()
            earnings_start = parsed_dates[0]
            earnings_end = parsed_dates[-1]
        elif len(parsed_dates) == 1:
            earnings_start = parsed_dates[0]
            earnings_end = None
    elif raw_earnings_dates is not None:
        earnings_start = _parse_yahoo_date_wib(raw_earnings_dates)

    last_split_factor = _extract_yahoo_str(ks, "lastSplitFactor")
    last_split_date = _parse_yahoo_date_wib(ks.get("lastSplitDate"))

    corp_actions = _collect_corporate_actions(
        ticker=ticker,
        svc=svc,
        yahoo_result=res,
        last_split_factor=last_split_factor,
        last_split_date=last_split_date,
    )

    has_primary_calendar = any(
        v is not None for v in (ex_div_date, div_date, earnings_start, earnings_end)
    )
    has_secondary = any(
        v is not None for v in (last_split_factor, last_split_date)
    ) or bool(corp_actions)

    if has_primary_calendar:
        data_status = "COMPLETE"
    elif has_secondary:
        data_status = "PARTIAL"
    else:
        data_status = "UNAVAILABLE"

    return StockCalendarEventsResponse(
        schemaVersion="1.0",
        ticker=ticker,
        dataStatus=data_status,
        exDividendDate=ex_div_date,
        dividendDate=div_date,
        earningsDateStart=earnings_start,
        earningsDateEnd=earnings_end,
        lastSplitFactor=last_split_factor,
        lastSplitDate=last_split_date,
        corporateActions=corp_actions,
        fetchedAt=now_wib_iso(),
    )


def build_forensic_response(
    ticker: str,
    svc: IDXMarketDataService,
    yahoo_result: Optional[dict[str, Any]] = None,
) -> ForensicFundamentalResponse:
    """Assemble backward-compatible ForensicFundamentalResponse from Yahoo modules + cached fundamentals."""
    meta = IDX_UNIVERSE.get(ticker, {})
    cached_fund = svc.get_cached_fundamentals(ticker) or {}

    res = yahoo_result if isinstance(yahoo_result, dict) else {}
    fd = res.get("financialData") or {}
    sd = res.get("summaryDetail") or {}
    ap = res.get("assetProfile") or {}
    cf_list = (res.get("cashflowStatementHistory") or {}).get("cashflowStatements") or []
    inc_list = (res.get("incomeStatementHistory") or {}).get("incomeStatementHistory") or []
    cf0 = cf_list[0] if cf_list and isinstance(cf_list[0], dict) else {}
    inc0 = inc_list[0] if inc_list and isinstance(inc_list[0], dict) else {}

    sector = meta.get("sector") or (ap.get("sector") if isinstance(ap.get("sector"), str) else None)
    industry = ap.get("industry") if isinstance(ap.get("industry"), str) else None
    is_financial = detect_financial_sector(
        ticker=ticker,
        sector=sector,
        industry=industry,
        company_name=meta.get("name"),
    )

    # Cashflow & Income metrics
    ocf = _raw_yahoo_num(fd, "operatingCashflow")
    if ocf is None:
        ocf = _raw_yahoo_num(cf0, "totalCashFromOperatingActivities")

    net_income = _raw_yahoo_num(inc0, "netIncome")
    if net_income is None:
        net_income = _raw_yahoo_num(inc0, "netIncomeApplicableToCommonShares")

    ocf_to_ni: Optional[float] = None
    if ocf is not None and net_income is not None and net_income != 0.0:
        ratio = ocf / net_income
        if math.isfinite(ratio):
            ocf_to_ni = round(ratio, 3)

    fcf = _raw_yahoo_num(fd, "freeCashflow")
    if fcf is None and ocf is not None:
        capex = _raw_yahoo_num(cf0, "capitalExpenditures")
        if capex is not None:
            # Yahoo typically reports capex as negative; handle both signs safely.
            fcf = ocf + capex if capex <= 0 else ocf - capex

    raw_payout = _raw_yahoo_num(sd, "payoutRatio")
    payout_ratio_pct: Optional[float] = None
    if raw_payout is not None:
        payout_ratio_pct = round(raw_payout * 100.0 if abs(raw_payout) <= 5.0 else raw_payout, 2)

    dividends_paid = _raw_yahoo_num(cf0, "dividendsPaid")
    dividend_to_fcf_pct: Optional[float] = None
    if dividends_paid is not None and fcf is not None and fcf > 0.0:
        div_abs = abs(dividends_paid)
        pct = (div_abs / fcf) * 100.0
        if math.isfinite(pct):
            dividend_to_fcf_pct = round(pct, 2)

    ebit = _raw_yahoo_num(inc0, "ebit")
    if ebit is None:
        ebit = _raw_yahoo_num(inc0, "operatingIncome")

    ebitda = _raw_yahoo_num(fd, "ebitda")

    raw_interest = _raw_yahoo_num(inc0, "interestExpense")
    interest_expense = abs(raw_interest) if raw_interest is not None else None

    interest_coverage: Optional[float] = None
    if ebit is not None and interest_expense is not None and interest_expense > 0.0:
        ic = ebit / interest_expense
        if math.isfinite(ic):
            interest_coverage = round(ic, 2)

    total_debt = _raw_yahoo_num(fd, "totalDebt")
    total_cash = _raw_yahoo_num(fd, "totalCash")
    net_debt_to_ebitda: Optional[float] = None
    if total_debt is not None and ebitda is not None and ebitda > 0.0:
        net_debt = total_debt - (total_cash or 0.0)
        nde = net_debt / ebitda
        if math.isfinite(nde):
            net_debt_to_ebitda = round(nde, 2)

    # Profitability & Valuation (Yahoo primary, fallback to cached fundamentals)
    raw_roe = _raw_yahoo_num(fd, "returnOnEquity")
    roe_pct = round(raw_roe * 100.0, 2) if raw_roe is not None else safe_float(cached_fund.get("roePct"), 2)

    raw_npm = _raw_yahoo_num(fd, "profitMargins")
    npm_pct = round(raw_npm * 100.0, 2) if raw_npm is not None else safe_float(cached_fund.get("npmPct"), 2)

    per = _raw_yahoo_num(sd, "trailingPE", 2)
    if per is None:
        per = safe_float(cached_fund.get("per"), 2)

    pbv = _raw_yahoo_num(sd, "priceToBook", 2)
    if pbv is None:
        pbv = safe_float(cached_fund.get("pbv"), 2)

    # Sector Medians from cached IDX_UNIVERSE fundamentals
    med_per, med_pbv, med_roe = compute_sector_medians(svc, sector)

    rel_per_disc: Optional[float] = None
    if per is not None and per > 0.0 and med_per is not None and med_per > 0.0:
        rel_per_disc = round(((med_per - per) / med_per) * 100.0, 2)

    rel_pbv_disc: Optional[float] = None
    if pbv is not None and pbv > 0.0 and med_pbv is not None and med_pbv > 0.0:
        rel_pbv_disc = round(((med_pbv - pbv) / med_pbv) * 100.0, 2)

    # Count available pillars (out of 5) per Section 3.1 & 4.2
    if is_financial:
        pillar_flags = [
            roe_pct is not None,
            pbv is not None,
            npm_pct is not None,
            per is not None,
            (rel_pbv_disc is not None or rel_per_disc is not None),
        ]
    else:
        pillar_flags = [
            ocf_to_ni is not None,
            fcf is not None,
            (payout_ratio_pct is not None or dividend_to_fcf_pct is not None),
            (interest_coverage is not None or net_debt_to_ebitda is not None),
            (rel_per_disc is not None or rel_pbv_disc is not None or per is not None or pbv is not None),
        ]

    available_count = sum(1 for ok in pillar_flags if ok)
    if available_count >= 3:
        data_status = "COMPLETE"
    elif available_count >= 1:
        data_status = "PARTIAL"
    else:
        data_status = "UNAVAILABLE"

    return ForensicFundamentalResponse(
        schemaVersion="1.0",
        ticker=ticker,
        sector=sector,
        isFinancialSector=is_financial,
        dataStatus=data_status,
        availableMetricsCount=available_count,
        totalMetricsCount=5,
        operatingCashflowIdr=ocf,
        netIncomeTtmIdr=net_income,
        ocfToNetIncomeRatio=ocf_to_ni,
        freeCashflowIdr=fcf,
        payoutRatioPct=payout_ratio_pct,
        dividendToFcfPct=dividend_to_fcf_pct,
        ebitIdr=ebit,
        ebitdaIdr=ebitda,
        interestExpenseIdr=interest_expense,
        interestCoverageRatio=interest_coverage,
        totalDebtIdr=total_debt,
        netDebtToEbitda=net_debt_to_ebitda,
        roePct=roe_pct,
        npmPct=npm_pct,
        per=per,
        pbv=pbv,
        sectorMedianPer=med_per,
        sectorMedianPbv=med_pbv,
        sectorMedianRoe=med_roe,
        relativePerDiscountPct=rel_per_disc,
        relativePbvDiscountPct=rel_pbv_disc,
        fetchedAt=now_wib_iso(),
    )


def create_forensic_router(
    *,
    get_service: Callable[[], IDXMarketDataService],
    verify_api_key: Callable[..., None],
    enforce_overlay_rate_limit: Callable[..., None],
) -> APIRouter:
    router = APIRouter()

    @router.get(
        "/api/stocks/{ticker}/forensic",
        response_model=ForensicFundamentalResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_overlay_rate_limit)],
        tags=["Forensic"],
    )
    def get_stock_forensic(
        ticker: str,
        svc: IDXMarketDataService = Depends(get_service),
    ) -> ForensicFundamentalResponse:
        norm = validate_strict_idx_ticker(ticker)
        cache_key = f"forensic:v1:{norm}"
        cached = svc.cache.get(cache_key)
        if isinstance(cached, dict):
            return ForensicFundamentalResponse(**cached)

        yahoo_result: Optional[dict[str, Any]] = None
        try:
            yahoo_result = _fetch_yahoo_forensic_modules(svc, norm)
        except Exception as exc:
            logger.warning("Forensic Yahoo quoteSummary fetch failed for %s: %s", norm, exc)

        result = build_forensic_response(norm, svc, yahoo_result=yahoo_result)
        payload = result.model_dump() if hasattr(result, "model_dump") else result.dict()
        # Cache COMPLETE/PARTIAL for 24h; avoid pinning transient UNAVAILABLE for 24h (short 5m TTL)
        ttl = FORENSIC_CACHE_TTL_SECONDS if result.dataStatus != "UNAVAILABLE" else 300.0
        svc.cache.set(cache_key, payload, ttl=ttl)
        return result

    @router.get(
        "/api/stocks/{ticker}/calendar",
        response_model=StockCalendarEventsResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_overlay_rate_limit)],
        tags=["Forensic"],
    )
    def get_stock_calendar(
        ticker: str,
        svc: IDXMarketDataService = Depends(get_service),
    ) -> StockCalendarEventsResponse:
        norm = validate_strict_idx_ticker(ticker)
        cache_key = f"calendar:v1:{norm}"
        cached = svc.cache.get(cache_key)
        if isinstance(cached, dict):
            return StockCalendarEventsResponse(**cached)

        yahoo_result: Optional[dict[str, Any]] = None
        try:
            yahoo_result = _fetch_yahoo_calendar_modules(svc, norm)
        except Exception as exc:
            logger.warning("Calendar Yahoo quoteSummary fetch failed for %s: %s", norm, exc)

        result = build_calendar_response(norm, svc, yahoo_result=yahoo_result)
        payload = result.model_dump() if hasattr(result, "model_dump") else result.dict()
        # Cache COMPLETE/PARTIAL for 12h; avoid pinning transient UNAVAILABLE for 12h (short 5m TTL)
        ttl = CALENDAR_CACHE_TTL_SECONDS if result.dataStatus != "UNAVAILABLE" else 300.0
        svc.cache.set(cache_key, payload, ttl=ttl)
        return result

    return router
