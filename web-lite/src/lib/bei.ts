/**
 * IDX / BEI exact tick fraction, net broker fee (0.15% buy / 0.25% sell),
 * position sizing, and exit_partial 50% guidance helpers.
 */

export const BEI_BUY_FEE_RATE = 0.0015;
export const BEI_SELL_FEE_RATE = 0.0025;
export const SHARES_PER_LOT = 100;

export function getBeiTickSize(price: number): number {
  if (!Number.isFinite(price) || price <= 0) return 1;
  if (price < 200) return 1;
  if (price < 500) return 2;
  if (price < 2000) return 5;
  if (price < 5000) return 10;
  return 25;
}

export function roundToBeiTick(price: number, mode: 'nearest' | 'floor' | 'ceil' = 'nearest'): number {
  if (!Number.isFinite(price) || price <= 0) return 0;
  const tick = getBeiTickSize(price);
  if (mode === 'floor') return Math.max(tick, Math.floor(price / tick) * tick);
  if (mode === 'ceil') return Math.ceil(price / tick) * tick;
  return Math.max(tick, Math.round(price / tick) * tick);
}

export function calcExitPartialTarget(entryPrice: number, tp1?: number | null): number {
  if (!Number.isFinite(entryPrice) || entryPrice <= 0) return 0;
  const target4Pct = entryPrice * 1.04;
  const raw = tp1 && Number.isFinite(tp1) && tp1 > entryPrice ? Math.min(tp1, target4Pct) : target4Pct;
  return roundToBeiTick(raw, 'floor');
}

export interface LotSizingPlan {
  lots: number;
  grossCostIdr: number;
  totalCashIdr: number;
  riskIdr: number;
  netRr: number;
  exitPartialPrice: number;
}

export function calcBeiLotSizing(params: {
  capitalIdr: number;
  riskPct: number;
  entryPrice: number;
  stopLoss: number;
  tp1?: number;
  exposureScale?: number;
}): LotSizingPlan {
  const { capitalIdr, riskPct, entryPrice, stopLoss, tp1, exposureScale = 1 } = params;
  const safeCap = Math.max(0, capitalIdr);
  const safeRiskPct = Math.max(0.1, Math.min(10, riskPct));
  const safeScale = Math.max(0.25, Math.min(1, exposureScale));

  if (!Number.isFinite(entryPrice) || entryPrice <= 0) {
    return { lots: 0, grossCostIdr: 0, totalCashIdr: 0, riskIdr: 0, netRr: 0, exitPartialPrice: 0 };
  }

  const effectiveSl = stopLoss > 0 && stopLoss < entryPrice ? stopLoss : roundToBeiTick(entryPrice * 0.95, 'floor');
  const riskPerShare = Math.max(1, entryPrice - effectiveSl + entryPrice * (BEI_BUY_FEE_RATE + BEI_SELL_FEE_RATE));
  const maxRiskIdr = safeCap * (safeRiskPct / 100) * safeScale;
  const lotsByRisk = Math.floor(maxRiskIdr / (riskPerShare * SHARES_PER_LOT));
  const costPerLot = entryPrice * SHARES_PER_LOT * (1 + BEI_BUY_FEE_RATE);
  const lotsByCash = costPerLot > 0 ? Math.floor((safeCap * safeScale) / costPerLot) : 0;
  const lots = Math.max(0, Math.min(lotsByRisk, lotsByCash));

  const grossCostIdr = lots * SHARES_PER_LOT * entryPrice;
  const totalCashIdr = grossCostIdr * (1 + BEI_BUY_FEE_RATE);
  const riskIdr = lots * SHARES_PER_LOT * riskPerShare;

  let netRr = 0;
  if (tp1 && tp1 > entryPrice && effectiveSl < entryPrice) {
    const netReward = tp1 * (1 - BEI_SELL_FEE_RATE) - entryPrice * (1 + BEI_BUY_FEE_RATE);
    const netRisk = entryPrice * (1 + BEI_BUY_FEE_RATE) - effectiveSl * (1 - BEI_SELL_FEE_RATE);
    if (netRisk > 0 && netReward > 0) netRr = netReward / netRisk;
  }

  return {
    lots,
    grossCostIdr,
    totalCashIdr,
    riskIdr,
    netRr,
    exitPartialPrice: calcExitPartialTarget(entryPrice, tp1)
  };
}

export function calcMatchedNetPnl(lots: number, entryPrice: number, currentPrice: number): {
  buyCostIdr: number;
  sellNetIdr: number;
  pnlIdr: number;
  pnlPct: number;
} {
  if (lots <= 0 || entryPrice <= 0 || currentPrice <= 0) {
    return { buyCostIdr: 0, sellNetIdr: 0, pnlIdr: 0, pnlPct: 0 };
  }
  const shares = lots * SHARES_PER_LOT;
  const buyCostIdr = shares * entryPrice * (1 + BEI_BUY_FEE_RATE);
  const sellNetIdr = shares * currentPrice * (1 - BEI_SELL_FEE_RATE);
  const pnlIdr = sellNetIdr - buyCostIdr;
  const pnlPct = buyCostIdr > 0 ? (pnlIdr / buyCostIdr) * 100 : 0;
  return { buyCostIdr, sellNetIdr, pnlIdr, pnlPct };
}

export function formatRp(value?: number | null, compact = false): string {
  if (value == null || !Number.isFinite(value)) return '—';
  const sign = value < 0 ? '-' : '';
  const abs = Math.abs(value);
  if (compact) {
    if (abs >= 1e12) return `${sign}Rp${(abs / 1e12).toFixed(1)}T`;
    if (abs >= 1e9) return `${sign}Rp${(abs / 1e9).toFixed(1)}M`;
    if (abs >= 1e6) return `${sign}Rp${(abs / 1e6).toFixed(1)}jt`;
    if (abs >= 1e3) return `${sign}Rp${(abs / 1e3).toFixed(0)}rb`;
  }
  return `${sign}Rp${Math.round(abs).toLocaleString('id-ID')}`;
}

export function formatPrice(value?: number | null): string {
  if (value == null || !Number.isFinite(value) || value <= 0) return '—';
  return Math.round(value).toLocaleString('id-ID');
}

export function formatPct(value?: number | null, digits = 1): string {
  if (value == null || !Number.isFinite(value)) return '—';
  const sign = value > 0 ? '+' : '';
  return `${sign}${value.toFixed(digits)}%`;
}

export function normalizeVerdict(raw?: string | null): 'BELI' | 'TUNGGU' | 'HINDARI' {
  const v = (raw || '').toUpperCase();
  if (
    v.includes('TIDAK LAYAK') ||
    v.includes('BELUM LAYAK') ||
    v.includes('NOT BUY') ||
    v.includes('NON-BUY') ||
    v.includes('JANGAN BELI') ||
    v.includes('HINDARI') ||
    v.includes('AVOID') ||
    v.includes('SELL')
  ) {
    return 'HINDARI';
  }
  if (v.includes('BUY') || v.includes('BELI') || v.includes('LAYAK') || v.includes('ACCUM')) return 'BELI';
  return 'TUNGGU';
}

export function currentWibIsoDate(): string {
  const now = new Date();
  const wib = new Date(now.getTime() + 7 * 3600 * 1000);
  return wib.toISOString().slice(0, 10);
}
