import { DEFAULT_BASE_URL } from './api';
import { calcMatchedNetPnl, currentWibIsoDate } from './bei';
import { readState, writeState } from './cache';
import type {
  LiteSettings,
  MlShadowRankingItem,
  PortfolioPosition,
  PriceAlarm,
  RealizedTrade,
  RegimeResponse,
  ScreenerItem
} from './types';

export type ActiveTab = 'radar' | 'detail' | 'portfolio' | 'lab';

const DEFAULT_SETTINGS: LiteSettings = {
  baseUrl: DEFAULT_BASE_URL,
  apiKey: '',
  syariahOnly: true,
  capitalIdr: 10_000_000,
  riskPct: 1.0,
  hideBalance: false,
  theme: 'dark'
};

class AppStore {
  activeTab = $state<ActiveTab>('radar');
  selectedTicker = $state<string>('BBCA');
  settingsOpen = $state<boolean>(false);

  settings = $state<LiteSettings>({ ...DEFAULT_SETTINGS });
  positions = $state<PortfolioPosition[]>([]);
  realized = $state<RealizedTrade[]>([]);
  alarms = $state<PriceAlarm[]>([]);
  watchlist = $state<string[]>(['BBCA', 'TLKM', 'BRIS']);

  // Live market snapshots shared across tabs
  regime = $state<RegimeResponse | null>(null);
  screenerItems = $state<ScreenerItem[]>([]);
  mlMap = $state<Record<string, MlShadowRankingItem>>({});
  hydrated = $state<boolean>(false);
  toast = $state<string | null>(null);
  private toastTimer: ReturnType<typeof setTimeout> | null = null;

  priceLookup = $derived.by(() => {
    const map: Record<string, number> = {};
    for (const item of this.screenerItems) {
      if (item.price && item.price > 0) map[item.ticker.toUpperCase()] = item.price;
    }
    return map;
  });

  async init(): Promise<void> {
    if (this.hydrated) return;
    const [settings, positions, realized, alarms, watchlist] = await Promise.all([
      readState<LiteSettings>('settings', DEFAULT_SETTINGS),
      readState<PortfolioPosition[]>('positions', []),
      readState<RealizedTrade[]>('realized', []),
      readState<PriceAlarm[]>('alarms', []),
      readState<string[]>('watchlist', ['BBCA', 'TLKM', 'BRIS'])
    ]);
    this.settings = { ...DEFAULT_SETTINGS, ...settings };
    this.positions = positions;
    this.realized = realized;
    this.alarms = alarms;
    this.watchlist = watchlist;
    this.applyTheme();
    this.hydrated = true;
  }

  applyTheme(): void {
    if (typeof document === 'undefined') return;
    const html = document.documentElement;
    if (this.settings.theme === 'light') {
      html.classList.remove('dark');
      html.classList.add('light');
    } else {
      html.classList.remove('light');
      html.classList.add('dark');
    }
  }

  notify(message: string): void {
    this.toast = message;
    if (this.toastTimer) clearTimeout(this.toastTimer);
    this.toastTimer = setTimeout(() => {
      this.toast = null;
    }, 2600);
  }

  openTicker(ticker: string): void {
    const clean = ticker.toUpperCase().trim().replace(/\.JK$/i, '');
    if (!clean) return;
    this.selectedTicker = clean;
    this.activeTab = 'detail';
  }

  async updateSettings(patch: Partial<LiteSettings>): Promise<void> {
    this.settings = { ...this.settings, ...patch };
    this.applyTheme();
    await writeState('settings', $state.snapshot(this.settings));
  }

  async toggleWatchlist(ticker: string): Promise<void> {
    const clean = ticker.toUpperCase().trim();
    if (this.watchlist.includes(clean)) {
      this.watchlist = this.watchlist.filter((t) => t !== clean);
    } else {
      this.watchlist = [clean, ...this.watchlist];
    }
    await writeState('watchlist', $state.snapshot(this.watchlist));
  }

  async addPosition(pos: Omit<PortfolioPosition, 'id' | 'createdAt' | 'orderDateWib'>): Promise<void> {
    const next: PortfolioPosition = {
      ...pos,
      id: `pos_${pos.ticker}_${Date.now()}`,
      orderDateWib: currentWibIsoDate(),
      createdAt: Date.now()
    };
    this.positions = [next, ...this.positions];
    await writeState('positions', $state.snapshot(this.positions));
    this.notify(`${pos.ticker} · ${pos.lots} lot disimpan`);
  }

  async markPositionMatched(id: string): Promise<void> {
    this.positions = this.positions.map((p) => (p.id === id ? { ...p, status: 'MATCHED' } : p));
    await writeState('positions', $state.snapshot(this.positions));
  }

  async closePosition(id: string, exitPrice: number): Promise<void> {
    const target = this.positions.find((p) => p.id === id);
    if (!target || exitPrice <= 0) return;
    const pnl = calcMatchedNetPnl(target.lots, target.entryPrice, exitPrice);
    const closed: RealizedTrade = {
      id: `rel_${target.ticker}_${Date.now()}`,
      ticker: target.ticker,
      name: target.name,
      isSyariah: target.isSyariah,
      lots: target.lots,
      entryPrice: target.entryPrice,
      exitPrice,
      buyCostIdr: pnl.buyCostIdr,
      sellProceedsNetIdr: pnl.sellNetIdr,
      realizedPnlIdr: pnl.pnlIdr,
      realizedPnlPct: pnl.pnlPct,
      buyDateWib: target.orderDateWib,
      sellDateWib: currentWibIsoDate(),
      closedAt: Date.now()
    };
    this.positions = this.positions.filter((p) => p.id !== id);
    this.realized = [closed, ...this.realized];
    await Promise.all([
      writeState('positions', $state.snapshot(this.positions)),
      writeState('realized', $state.snapshot(this.realized))
    ]);
    this.notify(`${target.ticker} ditutup · ${pnl.pnlPct >= 0 ? '+' : ''}${pnl.pnlPct.toFixed(1)}%`);
  }

  async deletePosition(id: string): Promise<void> {
    this.positions = this.positions.filter((p) => p.id !== id);
    await writeState('positions', $state.snapshot(this.positions));
  }

  async addAlarm(ticker: string, condition: 'ABOVE' | 'BELOW', targetPrice: number): Promise<void> {
    const next: PriceAlarm = {
      id: `al_${ticker}_${Date.now()}`,
      ticker: ticker.toUpperCase().trim(),
      condition,
      targetPrice,
      isActive: true,
      createdAt: Date.now()
    };
    this.alarms = [next, ...this.alarms];
    await writeState('alarms', $state.snapshot(this.alarms));
    this.notify(`Alarm ${next.ticker} ${condition === 'ABOVE' ? '≥' : '≤'} ${Math.round(targetPrice)}`);
  }

  async toggleAlarm(id: string): Promise<void> {
    this.alarms = this.alarms.map((a) => (a.id === id ? { ...a, isActive: !a.isActive } : a));
    await writeState('alarms', $state.snapshot(this.alarms));
  }

  async deleteAlarm(id: string): Promise<void> {
    this.alarms = this.alarms.filter((a) => a.id !== id);
    await writeState('alarms', $state.snapshot(this.alarms));
  }

  async evaluateAlarms(): Promise<number> {
    let triggered = 0;
    const now = Date.now();
    this.alarms = this.alarms.map((a) => {
      if (!a.isActive) return a;
      const cur = this.priceLookup[a.ticker];
      if (!cur) return a;
      const hit = a.condition === 'ABOVE' ? cur >= a.targetPrice : cur <= a.targetPrice;
      if (hit) {
        triggered++;
        return { ...a, isActive: false, triggeredAt: now };
      }
      return a;
    });
    if (triggered > 0) {
      await writeState('alarms', $state.snapshot(this.alarms));
      this.notify(`${triggered} alarm harga tersentuh!`);
    }
    return triggered;
  }

  async applyBackup(data: {
    positions: PortfolioPosition[];
    realized: RealizedTrade[];
    alarms: PriceAlarm[];
    watchlist: string[];
    settings: LiteSettings;
  }): Promise<void> {
    this.positions = data.positions;
    this.realized = data.realized;
    this.alarms = data.alarms;
    this.watchlist = data.watchlist;
    this.settings = data.settings;
    this.applyTheme();
    await Promise.all([
      writeState('positions', $state.snapshot(this.positions)),
      writeState('realized', $state.snapshot(this.realized)),
      writeState('alarms', $state.snapshot(this.alarms)),
      writeState('watchlist', $state.snapshot(this.watchlist)),
      writeState('settings', $state.snapshot(this.settings))
    ]);
  }
}

export const store = new AppStore();
