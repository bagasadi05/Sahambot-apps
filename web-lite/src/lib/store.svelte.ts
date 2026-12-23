import { DEFAULT_BASE_URL } from './api';
import { calcExitPartialTarget, calcMatchedNetPnl, currentWibIsoDate, formatPrice } from './bei';
import { readState, writeState } from './cache';
import {
  getNotificationStatus,
  sendServerTestPush,
  showLocalNotification,
  subscribeWebPush,
  unsubscribeWebPush,
  type NotifPermission
} from './notifications';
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
  syariahOnly: false,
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

  // Notification & Web Push live status
  notifPermission = $state<NotifPermission>('default');
  pushSubscribed = $state<boolean>(false);
  pushSupported = $state<boolean>(false);
  private firedPosAlerts = new Set<string>();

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
    void this.refreshNotificationStatus();
  }

  async refreshNotificationStatus(): Promise<void> {
    const st = await getNotificationStatus();
    this.notifPermission = st.permission;
    this.pushSubscribed = st.subscribed;
    this.pushSupported = st.pushSupported;
  }

  async enableNotifications(): Promise<void> {
    const res = await subscribeWebPush({
      baseUrl: this.settings.baseUrl,
      apiKey: this.settings.apiKey
    });
    await this.refreshNotificationStatus();
    this.notify(res.message);
  }

  async disablePushNotifications(): Promise<void> {
    await unsubscribeWebPush({
      baseUrl: this.settings.baseUrl,
      apiKey: this.settings.apiKey
    });
    await this.refreshNotificationStatus();
    this.notify('Background Push dimatikan');
  }

  async testNotifications(): Promise<void> {
    if (this.notifPermission !== 'granted') {
      await this.enableNotifications();
    }
    const localOk = await showLocalNotification({
      title: 'SahamBot Lite · Tes Notifikasi',
      body: 'Notifikasi OS untuk Alarm Harga, SL, Exit 50% & TP1 aktif!',
      tag: 'sahambot-local-test'
    });
    if (this.pushSubscribed) {
      try {
        const srv = await sendServerTestPush({
          baseUrl: this.settings.baseUrl,
          apiKey: this.settings.apiKey
        });
        this.notify(srv.sent > 0 ? 'Notif OS & Server Push terkirim!' : 'Notif OS terkirim');
        return;
      } catch {
        // Fallback to local confirmation
      }
    }
    this.notify(localOk ? 'Notifikasi OS terkirim!' : 'Izinkan notifikasi di browser terlebih dulu');
  }

  applyTheme(): void {
    if (typeof document === 'undefined') return;
    const html = document.documentElement;
    const isLight = this.settings.theme === 'light';
    if (isLight) {
      html.classList.remove('dark');
      html.classList.add('light');
    } else {
      html.classList.remove('light');
      html.classList.add('dark');
    }
    const metaTheme = document.querySelector('meta[name="theme-color"]');
    if (metaTheme) {
      metaTheme.setAttribute('content', isLight ? '#F4F6F9' : '#080B10');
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
    const todayWib = currentWibIsoDate();
    const hitAlarms: Array<{ ticker: string; cond: 'ABOVE' | 'BELOW'; target: number; cur: number }> = [];

    this.alarms = this.alarms.map((a) => {
      if (!a.isActive) return a;
      const cur = this.priceLookup[a.ticker];
      if (!cur) return a;
      const hit = a.condition === 'ABOVE' ? cur >= a.targetPrice : cur <= a.targetPrice;
      if (hit) {
        triggered++;
        hitAlarms.push({ ticker: a.ticker, cond: a.condition, target: a.targetPrice, cur });
        return { ...a, isActive: false, triggeredAt: now };
      }
      return a;
    });

    if (triggered > 0) {
      await writeState('alarms', $state.snapshot(this.alarms));
      this.notify(`${triggered} alarm harga tersentuh!`);
      for (const h of hitAlarms) {
        void showLocalNotification({
          title: `Alarm ${h.ticker} Tersentuh`,
          body: `Harga ${formatPrice(h.cur)} (${h.cond === 'ABOVE' ? '≥' : '≤'} ${formatPrice(h.target)})`,
          tag: `alarm-${h.ticker}-${todayWib}`,
          ticker: h.ticker
        });
      }
    }

    // Also evaluate active MATCHED portfolio positions for SL, TP1, and Exit 50%
    for (const pos of this.positions) {
      if (pos.status !== 'MATCHED') continue;
      const cur = this.priceLookup[pos.ticker.toUpperCase()];
      if (!cur) continue;
      const exit50 = calcExitPartialTarget(pos.entryPrice, pos.takeProfit1);

      let eventKey: string | null = null;
      let title = '';
      let body = '';
      if (pos.stopLoss > 0 && cur <= pos.stopLoss) {
        eventKey = `${pos.id}:SL:${todayWib}`;
        title = `Stop Loss ${pos.ticker} Tersentuh`;
        body = `Harga ${formatPrice(cur)} ≤ SL ${formatPrice(pos.stopLoss)} · Evaluasi proteksi risiko.`;
      } else if (pos.takeProfit1 > 0 && cur >= pos.takeProfit1) {
        eventKey = `${pos.id}:TP1:${todayWib}`;
        title = `Target TP1 ${pos.ticker} Tercapai`;
        body = `Harga ${formatPrice(cur)} ≥ TP1 ${formatPrice(pos.takeProfit1)} · Siap kunci profit.`;
      } else if (exit50 > 0 && cur >= exit50) {
        eventKey = `${pos.id}:EXIT50:${todayWib}`;
        title = `Exit Parsial 50% ${pos.ticker}`;
        body = `Harga ${formatPrice(cur)} mencapai target Exit 50% (${formatPrice(exit50)}).`;
      }

      if (eventKey && !this.firedPosAlerts.has(eventKey)) {
        this.firedPosAlerts.add(eventKey);
        triggered++;
        this.notify(`${title} (${formatPrice(cur)})`);
        void showLocalNotification({
          title,
          body,
          tag: eventKey,
          ticker: pos.ticker
        });
      }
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
