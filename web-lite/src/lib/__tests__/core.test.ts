import { describe, expect, it } from 'vitest';
import {
  calcBeiLotSizing,
  calcExitPartialTarget,
  calcMatchedNetPnl,
  computeTripleBarrier20d,
  getBeiTickSize,
  normalizeVerdict,
  roundToBeiTick
} from '../bei';
import { buildBackupJsonV3, parseBackupJsonV3 } from '../backup';

describe('BEI Tick & Position Sizing Engine', () => {
  it('enforces exact IDX price tick fractions across all 5 bands', () => {
    expect(getBeiTickSize(120)).toBe(1);
    expect(getBeiTickSize(350)).toBe(2);
    expect(getBeiTickSize(1200)).toBe(5);
    expect(getBeiTickSize(3200)).toBe(10);
    expect(getBeiTickSize(9800)).toBe(25);
    expect(roundToBeiTick(9813, 'floor')).toBe(9800);
    expect(roundToBeiTick(9813, 'ceil')).toBe(9825);
  });

  it('computes exit_partial 50% at min(TP1, entry*1.04) floored to BEI tick', () => {
    expect(calcExitPartialTarget(1000, 1100)).toBe(1040);
    expect(calcExitPartialTarget(1000, 1025)).toBe(1025);
    expect(calcExitPartialTarget(9500, 10500)).toBe(9875);
  });

  it('computes net R:R and lot sizing with 0.15% buy / 0.25% sell fees', () => {
    const plan = calcBeiLotSizing({
      capitalIdr: 10_000_000,
      riskPct: 1.0,
      entryPrice: 1000,
      stopLoss: 950,
      tp1: 1120,
      exposureScale: 1.0
    });
    expect(plan.lots).toBe(18);
    expect(plan.netRr).toBeGreaterThan(2.0);
    expect(plan.exitPartialPrice).toBe(1040);
  });

  it('calculates net P&L accurately after BEI fees', () => {
    const pnl = calcMatchedNetPnl(10, 1000, 1000);
    // Buy 1,000,000 * 1.0015 = 1,001,500; Sell 1,000,000 * 0.9975 = 997,500 -> -4,000
    expect(Math.round(pnl.pnlIdr)).toBe(-4000);
    expect(pnl.pnlPct).toBeCloseTo(-0.3994, 2);
  });

  it('normalizes verdict strings cleanly to BELI / TUNGGU / HINDARI', () => {
    expect(normalizeVerdict('STRONG_BUY')).toBe('BELI');
    expect(normalizeVerdict('LAYAK')).toBe('BELI');
    expect(normalizeVerdict('TIDAK LAYAK')).toBe('HINDARI');
    expect(normalizeVerdict('BELUM LAYAK BELI')).toBe('HINDARI');
    expect(normalizeVerdict('NOT BUY')).toBe('HINDARI');
    expect(normalizeVerdict('NON-BUY')).toBe('HINDARI');
    expect(normalizeVerdict('JANGAN BELI')).toBe('HINDARI');
    expect(normalizeVerdict('AVOID')).toBe('HINDARI');
    expect(normalizeVerdict('WAIT')).toBe('TUNGGU');
  });

  it('computes calibrated Triple-Barrier 20D probabilities from historical candles', () => {
    // Steady uptrend candles: TP should dominate with positive expectedR
    const candles = Array.from({ length: 65 }, (_, i) => {
      const c = 1000 + i * 12;
      return { open: c - 4, high: c + 8, low: c - 6, close: c };
    });
    const tb = computeTripleBarrier20d(candles, 1500, 1425, 1620, 20);
    expect(tb).not.toBeNull();
    expect(tb!.rawSampleCount).toBeGreaterThanOrEqual(40);
    expect(tb!.probTpPct).toBeGreaterThan(70);
    expect(tb!.probTpPct + tb!.probSlPct + tb!.probTimeoutPct).toBe(100);
    expect(tb!.expectedR).toBeGreaterThan(0.5);
  });
});

describe('SahamBot v23.16 Compatible JSON Backup', () => {
  it('round-trips portfolio, alarms, watchlist while excluding apiKey from export', () => {
    const settings = {
      baseUrl: 'https://sahambot-apps.fly.dev',
      apiKey: 'super-secret-key',
      syariahOnly: true,
      capitalIdr: 15_000_000,
      riskPct: 1.0,
      hideBalance: false,
      theme: 'dark' as const
    };
    const json = buildBackupJsonV3({
      positions: [
        {
          id: 'p1',
          ticker: 'BRIS',
          name: 'Bank Syariah Indonesia',
          isSyariah: true,
          status: 'MATCHED',
          orderValidity: 'GTC',
          lots: 5,
          entryPrice: 2800,
          stopLoss: 2660,
          takeProfit1: 3100,
          orderDateWib: '2026-12-22',
          createdAt: 1700000000000
        }
      ],
      realized: [],
      alarms: [
        {
          id: 'a1',
          ticker: 'BBCA',
          condition: 'ABOVE',
          targetPrice: 10000,
          isActive: true,
          createdAt: 1700000000000
        }
      ],
      watchlist: ['BRIS', 'TLKM'],
      settings
    });

    expect(json).not.toContain('super-secret-key');
    const restored = parseBackupJsonV3(json, settings);
    expect(restored.positions).toHaveLength(1);
    expect(restored.positions[0].ticker).toBe('BRIS');
    expect(restored.alarms).toHaveLength(1);
    expect(restored.watchlist).toEqual(['BRIS', 'TLKM']);
    expect(restored.settings.apiKey).toBe('super-secret-key');
  });
});
