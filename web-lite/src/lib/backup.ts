import { currentWibIsoDate } from './bei';
import type { LiteSettings, PortfolioPosition, PriceAlarm, RealizedTrade } from './types';

/**
 * 100% schema-compatible JSON backup with SahamBot Android v23.16 (schemaVersion = 3).
 * Security invariant: apiKey is NEVER exported to backup files and is preserved on restore.
 */
export interface SahamBotBackupV3 {
  schemaVersion: number;
  exportedAtWib: string;
  watchlist: Array<{ ticker: string; name: string; isSyariah: boolean; addedAt: number }>;
  portfolioPositions: Array<{
    ticker: string;
    name: string;
    isSyariah: boolean;
    status: string;
    orderValidity: string;
    lots: number;
    entryPrice: number;
    stopLoss: number;
    takeProfit1: number;
    orderDateWib: string;
    lastPrice?: number | null;
    notes?: string;
    createdAt: number;
  }>;
  realizedTrades: Array<{
    ticker: string;
    name: string;
    isSyariah: boolean;
    lots: number;
    entryPrice: number;
    exitPrice: number;
    buyCostIdr: number;
    sellProceedsNetIdr: number;
    realizedPnlIdr: number;
    realizedPnlPct: number;
    buyDateWib: string;
    sellDateWib: string;
    closedAt: number;
  }>;
  priceAlerts: Array<{
    ticker: string;
    stockName: string;
    condition: string;
    targetPrice: number;
    isActive: boolean;
    triggeredAt?: number | null;
    createdAt: number;
  }>;
  settings?: {
    baseUrl?: string;
    apiKey?: string;
    defaultCapitalIdr?: number;
    defaultRiskPct?: number;
    syariahOnlyDefault?: boolean;
    hidePortfolioBalance?: boolean;
    themeMode?: string;
  };
}

export function buildBackupJsonV3(input: {
  positions: PortfolioPosition[];
  realized: RealizedTrade[];
  alarms: PriceAlarm[];
  watchlist: string[];
  settings: LiteSettings;
}): string {
  const payload: SahamBotBackupV3 = {
    schemaVersion: 3,
    exportedAtWib: `${currentWibIsoDate()} WIB`,
    watchlist: input.watchlist.map((t) => ({ ticker: t, name: t, isSyariah: true, addedAt: Date.now() })),
    portfolioPositions: input.positions.map((p) => ({
      ticker: p.ticker,
      name: p.name,
      isSyariah: p.isSyariah,
      status: p.status,
      orderValidity: p.orderValidity,
      lots: p.lots,
      entryPrice: p.entryPrice,
      stopLoss: p.stopLoss,
      takeProfit1: p.takeProfit1,
      orderDateWib: p.orderDateWib,
      lastPrice: p.lastPrice ?? null,
      notes: p.notes ?? '',
      createdAt: p.createdAt
    })),
    realizedTrades: input.realized.map((r) => ({
      ticker: r.ticker,
      name: r.name,
      isSyariah: r.isSyariah,
      lots: r.lots,
      entryPrice: r.entryPrice,
      exitPrice: r.exitPrice,
      buyCostIdr: r.buyCostIdr,
      sellProceedsNetIdr: r.sellProceedsNetIdr,
      realizedPnlIdr: r.realizedPnlIdr,
      realizedPnlPct: r.realizedPnlPct,
      buyDateWib: r.buyDateWib,
      sellDateWib: r.sellDateWib,
      closedAt: r.closedAt
    })),
    priceAlerts: input.alarms.map((a) => ({
      ticker: a.ticker,
      stockName: a.ticker,
      condition: a.condition,
      targetPrice: a.targetPrice,
      isActive: a.isActive,
      triggeredAt: a.triggeredAt ?? null,
      createdAt: a.createdAt
    })),
    settings: {
      baseUrl: input.settings.baseUrl,
      apiKey: '',
      defaultCapitalIdr: input.settings.capitalIdr,
      defaultRiskPct: input.settings.riskPct,
      syariahOnlyDefault: input.settings.syariahOnly,
      hidePortfolioBalance: input.settings.hideBalance,
      themeMode: input.settings.theme === 'light' ? 'LIGHT' : 'DARK'
    }
  };
  return JSON.stringify(payload, null, 2);
}

export function parseBackupJsonV3(raw: string, currentSettings: LiteSettings): {
  positions: PortfolioPosition[];
  realized: RealizedTrade[];
  alarms: PriceAlarm[];
  watchlist: string[];
  settings: LiteSettings;
} {
  const parsed = JSON.parse(raw) as Partial<SahamBotBackupV3>;
  const fallbackDate = currentWibIsoDate();

  const positions: PortfolioPosition[] = (parsed.portfolioPositions ?? [])
    .filter((p) => p.ticker && p.lots > 0 && p.entryPrice > 0)
    .map((p, i) => ({
      id: `pos_${p.ticker}_${p.createdAt || Date.now()}_${i}`,
      ticker: p.ticker.toUpperCase().trim().replace(/\.JK$/i, ''),
      name: p.name || p.ticker,
      isSyariah: Boolean(p.isSyariah),
      status: p.status?.toUpperCase() === 'OPEN' ? 'OPEN' : 'MATCHED',
      orderValidity: p.orderValidity?.toUpperCase() === 'DAY' ? 'DAY' : 'GTC',
      lots: Math.max(1, Math.round(p.lots)),
      entryPrice: Number(p.entryPrice),
      stopLoss: Math.max(0, Number(p.stopLoss || 0)),
      takeProfit1: Math.max(0, Number(p.takeProfit1 || 0)),
      orderDateWib: p.orderDateWib || fallbackDate,
      lastPrice: p.lastPrice != null ? Number(p.lastPrice) : undefined,
      notes: p.notes || '',
      createdAt: Number(p.createdAt || Date.now())
    }));

  const realized: RealizedTrade[] = (parsed.realizedTrades ?? [])
    .filter((r) => r.ticker && r.lots > 0 && r.entryPrice > 0 && r.exitPrice > 0)
    .map((r, i) => ({
      id: `rel_${r.ticker}_${r.closedAt || Date.now()}_${i}`,
      ticker: r.ticker.toUpperCase().trim().replace(/\.JK$/i, ''),
      name: r.name || r.ticker,
      isSyariah: Boolean(r.isSyariah),
      lots: Math.max(1, Math.round(r.lots)),
      entryPrice: Number(r.entryPrice),
      exitPrice: Number(r.exitPrice),
      buyCostIdr: Number(r.buyCostIdr || 0),
      sellProceedsNetIdr: Number(r.sellProceedsNetIdr || 0),
      realizedPnlIdr: Number(r.realizedPnlIdr || 0),
      realizedPnlPct: Number(r.realizedPnlPct || 0),
      buyDateWib: r.buyDateWib || fallbackDate,
      sellDateWib: r.sellDateWib || fallbackDate,
      closedAt: Number(r.closedAt || Date.now())
    }));

  const alarms: PriceAlarm[] = (parsed.priceAlerts ?? [])
    .filter((a) => a.ticker && a.targetPrice > 0)
    .map((a, i) => ({
      id: `al_${a.ticker}_${a.createdAt || Date.now()}_${i}`,
      ticker: a.ticker.toUpperCase().trim().replace(/\.JK$/i, ''),
      condition: a.condition?.toUpperCase() === 'BELOW' ? 'BELOW' : 'ABOVE',
      targetPrice: Number(a.targetPrice),
      isActive: Boolean(a.isActive),
      triggeredAt: a.triggeredAt ?? undefined,
      createdAt: Number(a.createdAt || Date.now())
    }));

  const watchlist = Array.from(
    new Set((parsed.watchlist ?? []).map((w) => w.ticker?.toUpperCase().trim()).filter(Boolean))
  ) as string[];

  const s = parsed.settings;
  const settings: LiteSettings = s
    ? {
        baseUrl: s.baseUrl?.trim() || currentSettings.baseUrl,
        apiKey: s.apiKey?.trim() || currentSettings.apiKey,
        syariahOnly: s.syariahOnlyDefault ?? currentSettings.syariahOnly,
        capitalIdr: Number(s.defaultCapitalIdr) > 0 ? Number(s.defaultCapitalIdr) : currentSettings.capitalIdr,
        riskPct: Number(s.defaultRiskPct) > 0 ? Number(s.defaultRiskPct) : currentSettings.riskPct,
        hideBalance: s.hidePortfolioBalance ?? currentSettings.hideBalance,
        theme: s.themeMode?.toUpperCase() === 'LIGHT' ? 'light' : 'dark'
      }
    : currentSettings;

  return { positions, realized, alarms, watchlist, settings };
}
