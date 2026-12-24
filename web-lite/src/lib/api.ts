import { readCached, writeCached } from './cache';
import type {
  AiCompactBrief,
  AlphaLiveProgress,
  AlphaWarehouseStatus,
  ForensicFundamental,
  HealthResponse,
  MlShadowRankingsResponse,
  MlShadowTickerResponse,
  PostFreezeReadiness,
  RegimeResponse,
  ScreenerResponse,
  ShadowV2Report,
  StockbitEnrichment,
  StockCalendarEvents,
  StockDetailResponse
} from './types';

export const DEFAULT_BASE_URL =
  typeof window !== 'undefined' &&
  /^https?:\/\//i.test(window.location.origin) &&
  !/^(localhost|127\.0\.0\.1)$/i.test(window.location.hostname)
    ? window.location.origin
    : 'https://sahambot-apps.fly.dev';

export interface ApiConfig {
  baseUrl: string;
  apiKey?: string;
}

function normalizeBaseUrl(raw: string): string {
  const trimmed = (raw || DEFAULT_BASE_URL).trim().replace(/\/+$/, '');
  if (!trimmed) return DEFAULT_BASE_URL;
  return /^https?:\/\//i.test(trimmed) ? trimmed : `https://${trimmed}`;
}

async function fetchJson<T>(
  cfg: ApiConfig,
  path: string,
  init: RequestInit = {},
  timeoutMs = 20_000
): Promise<T> {
  const base = normalizeBaseUrl(cfg.baseUrl);
  const url = `${base}${path.startsWith('/') ? path : `/${path}`}`;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  const headers: Record<string, string> = {
    Accept: 'application/json',
    ...(init.body ? { 'Content-Type': 'application/json' } : {}),
    ...(init.headers as Record<string, string> | undefined)
  };
  const key = cfg.apiKey?.trim();
  if (key) headers['X-API-Key'] = key;

  try {
    const res = await fetch(url, { ...init, headers, signal: controller.signal });
    if (!res.ok) {
      const txt = await res.text().catch(() => '');
      throw new Error(`HTTP ${res.status}${txt ? `: ${txt.slice(0, 120)}` : ''}`);
    }
    return (await res.json()) as T;
  } finally {
    clearTimeout(timer);
  }
}

const inFlightRequests = new Map<string, Promise<unknown>>();

export async function fetchSwr<T>(
  cacheKey: string,
  maxAgeMs: number,
  fetcher: () => Promise<T>,
  onCached?: (data: T) => void,
  forceRefresh = false
): Promise<T> {
  const cached = await readCached<T>(cacheKey, maxAgeMs);
  if (cached) {
    onCached?.(cached.data);
    if (!forceRefresh && cached.fresh) return cached.data;
  }

  const dedupeKey = `${cacheKey}:${forceRefresh ? '1' : '0'}`;
  const existing = inFlightRequests.get(dedupeKey) as Promise<T> | undefined;
  if (existing) return existing;

  const task = (async () => {
    try {
      const fresh = await fetcher();
      await writeCached(cacheKey, fresh);
      return fresh;
    } catch (err) {
      if (cached) return cached.data;
      throw err;
    } finally {
      inFlightRequests.delete(dedupeKey);
    }
  })();

  inFlightRequests.set(dedupeKey, task);
  return task;
}

export const api = {
  health(cfg: ApiConfig): Promise<HealthResponse> {
    return fetchJson<HealthResponse>(cfg, '/health', {}, 10_000);
  },

  regime(cfg: ApiConfig, onCached?: (r: RegimeResponse) => void, force = false): Promise<RegimeResponse> {
    return fetchSwr('regime', 5 * 60_000, () => fetchJson<RegimeResponse>(cfg, '/api/regime'), onCached, force);
  },

  screener(
    cfg: ApiConfig,
    syariahOnly: boolean,
    onCached?: (r: ScreenerResponse) => void,
    force = false
  ): Promise<ScreenerResponse> {
    const key = `screener_${syariahOnly ? 'sy' : 'all'}`;
    return fetchSwr(
      key,
      5 * 60_000,
      () => fetchJson<ScreenerResponse>(cfg, `/api/screener?syariah_only=${syariahOnly}`, {}, 35_000),
      onCached,
      force
    );
  },

  screenerSearch(
    cfg: ApiConfig,
    syariahOnly: boolean,
    query: string
  ): Promise<ScreenerResponse> {
    const q = query.trim().toUpperCase();
    const key = `screener_q_${syariahOnly ? 'sy' : 'all'}_${q}`;
    return fetchSwr(
      key,
      2 * 60_000,
      () =>
        fetchJson<ScreenerResponse>(
          cfg,
          `/api/screener?syariah_only=${syariahOnly}&q=${encodeURIComponent(q)}`,
          {},
          25_000
        ),
      undefined,
      false
    );
  },

  mlRankings(
    cfg: ApiConfig,
    limit = 120,
    onCached?: (r: MlShadowRankingsResponse) => void,
    force = false
  ): Promise<MlShadowRankingsResponse> {
    return fetchSwr(
      'ml_rankings',
      15 * 60_000,
      () => fetchJson<MlShadowRankingsResponse>(cfg, `/api/ml-shadow/rankings?date=latest&limit=${limit}`),
      onCached,
      force
    );
  },

  stockDetail(
    cfg: ApiConfig,
    ticker: string,
    period = '6mo',
    interval = '1d',
    onCached?: (r: StockDetailResponse) => void,
    force = false
  ): Promise<StockDetailResponse> {
    const t = ticker.toUpperCase().trim().replace(/\.JK$/i, '');
    return fetchSwr(
      `detail_${t}_${period}_${interval}`,
      2 * 60_000,
      () => fetchJson<StockDetailResponse>(cfg, `/api/stocks/${t}/detail?period=${period}&interval=${interval}`),
      onCached,
      force
    );
  },

  stockbit(cfg: ApiConfig, ticker: string, force = false): Promise<StockbitEnrichment | null> {
    const t = ticker.toUpperCase().trim().replace(/\.JK$/i, '');
    return fetchSwr(
      `stockbit_${t}`,
      60_000,
      () => fetchJson<StockbitEnrichment>(cfg, `/api/stocks/${t}/stockbit`, {}, 12_000),
      undefined,
      force
    ).catch(() => null);
  },

  forensic(cfg: ApiConfig, ticker: string): Promise<ForensicFundamental | null> {
    const t = ticker.toUpperCase().trim().replace(/\.JK$/i, '');
    return fetchSwr(
      `forensic_${t}`,
      6 * 3600_000,
      () => fetchJson<ForensicFundamental>(cfg, `/api/stocks/${t}/forensic`, {}, 12_000)
    ).catch(() => null);
  },

  calendar(cfg: ApiConfig, ticker: string): Promise<StockCalendarEvents | null> {
    const t = ticker.toUpperCase().trim().replace(/\.JK$/i, '');
    return fetchSwr(
      `calendar_${t}`,
      6 * 3600_000,
      () => fetchJson<StockCalendarEvents>(cfg, `/api/stocks/${t}/calendar`, {}, 10_000)
    ).catch(() => null);
  },

  mlTicker(cfg: ApiConfig, ticker: string, force = false): Promise<MlShadowTickerResponse | null> {
    const t = ticker.toUpperCase().trim().replace(/\.JK$/i, '');
    return fetchSwr(
      `ml_ticker_${t}`,
      5 * 60_000,
      () => fetchJson<MlShadowTickerResponse>(cfg, `/api/ml-shadow/ticker/${t}`, {}, 10_000),
      undefined,
      force
    ).catch(() => null);
  },

  async labBundle(cfg: ApiConfig): Promise<{
    liveProgress: AlphaLiveProgress | null;
    warehouse: AlphaWarehouseStatus | null;
    shadowV2: ShadowV2Report | null;
    postFreeze: PostFreezeReadiness | null;
  }> {
    const [liveProgress, warehouse, shadowV2, postFreeze] = await Promise.all([
      fetchJson<AlphaLiveProgress>(cfg, '/report/live-progress?engine_version=v1', {}, 15_000).catch(() => null),
      fetchJson<AlphaWarehouseStatus>(cfg, '/report/warehouse-status', {}, 15_000).catch(() => null),
      fetchJson<ShadowV2Report>(cfg, '/api/shadow-v2/report', {}, 15_000).catch(() => null),
      fetchJson<PostFreezeReadiness>(cfg, '/api/shadow-v2/promotion-readiness', {}, 15_000).catch(() => null)
    ]);
    return { liveProgress, warehouse, shadowV2, postFreeze };
  },

  async aiCompactBrief(
    cfg: ApiConfig,
    detail: StockDetailResponse,
    stockbit?: StockbitEnrichment | null
  ): Promise<AiCompactBrief> {
    const systemPrompt =
      'Analis saham BEI ringkas. Jawab HANYA JSON valid: ' +
      '{"verdict":"BELI|TUNGGU|HINDARI","confidencePct":0-100,"plan":"maks 90 karakter","bulls":["maks 3 frasa <=40 char"],"risks":["maks 3 frasa <=40 char"]}.';
    const lv = detail.levels;
    const ps = detail.powerScore;
    const userPrompt = [
      `${detail.ticker} Rp${detail.price ?? 0} (${detail.changePercent ?? 0}%) Syariah=${detail.isSyariah}`,
      `Score=${ps?.pct ?? 0}/100 Verdict=${detail.cek?.verdict ?? '-'} Veto=${ps?.vetoCapped ? ps.vetoReasons?.join(',') : 'NONE'}`,
      `Entry=${lv?.entryPullbackMa20 ?? 0} SL=${lv?.sl1xAtr ?? 0} TP1=${lv?.tp1 ?? 0} RR=${lv?.netRiskRewardRatio ?? 0}x`,
      lv?.tripleBarrier
        ? `TB20D: TP=${lv.tripleBarrier.probTpPct}% SL=${lv.tripleBarrier.probSlPct}% E[R]=${lv.tripleBarrier.expectedR}`
        : '',
      stockbit?.available && stockbit.bandar
        ? `Bandar=${stockbit.bandar.brokerAccDist ?? '-'} NetForeign=${stockbit.bandar.netForeignValue ?? 0}`
        : ''
    ]
      .filter(Boolean)
      .join(' | ');

    try {
      const resp = await fetchJson<{ text?: string; model?: string }>(
        cfg,
        '/api/ai/generate',
        {
          method: 'POST',
          body: JSON.stringify({ systemPrompt, userPrompt, expectJson: true, temperature: 0.2 })
        },
        25_000
      );
      const clean = (resp.text || '')
        .replace(/^```json\s*/i, '')
        .replace(/^```\s*/i, '')
        .replace(/```$/i, '')
        .trim();
      const parsed = JSON.parse(clean) as Partial<AiCompactBrief>;
      return {
        verdict: (parsed.verdict || detail.cek?.verdict || 'TUNGGU').toUpperCase(),
        confidencePct: Math.max(0, Math.min(100, Math.round(Number(parsed.confidencePct ?? 60)))),
        plan: String(parsed.plan || 'Patuhi Entry, SL 1xATR & exit parsial 50%.').slice(0, 120),
        bulls: Array.isArray(parsed.bulls) ? parsed.bulls.slice(0, 3).map(String) : [],
        risks: Array.isArray(parsed.risks) ? parsed.risks.slice(0, 3).map(String) : [],
        model: resp.model || 'Gemini Proxy'
      };
    } catch {
      // Deterministic zero-latency compact fallback
      const pct = detail.powerScore?.pct ?? 0;
      const verdict = detail.powerScore?.vetoCapped
        ? 'HINDARI'
        : pct >= 60 && (lv?.netRiskRewardRatio ?? 0) >= 1.5
          ? 'BELI'
          : 'TUNGGU';
      return {
        verdict,
        confidencePct: Math.max(35, Math.min(88, Math.abs(pct))),
        plan: `Entry ${lv?.entryPullbackMa20 ?? detail.price ?? '-'} · SL ${lv?.sl1xAtr ?? '-'} · TP1 ${lv?.tp1 ?? '-'}`,
        bulls: (detail.cek?.bullPoints ?? []).slice(0, 3),
        risks: [...(detail.powerScore?.vetoReasons ?? []), ...(detail.cek?.warnings ?? [])].slice(0, 3),
        model: 'Quant Fallback'
      };
    }
  }
};
