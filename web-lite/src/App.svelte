<script lang="ts">
  import { onMount, type Component } from 'svelte';
  import { api } from './lib/api';
  import { store, type ActiveTab } from './lib/store.svelte';
  import RadarView from './views/RadarView.svelte';
  import SettingsDrawer from './views/SettingsDrawer.svelte';

  let DetailViewComp = $state<Component | null>(null);
  let PortfolioViewComp = $state<Component | null>(null);
  let LabViewComp = $state<Component | null>(null);

  $effect(() => {
    const tab = store.activeTab;
    if (tab === 'detail' && !DetailViewComp) {
      void import('./views/DetailView.svelte').then((m) => (DetailViewComp = m.default));
    } else if (tab === 'portfolio' && !PortfolioViewComp) {
      void import('./views/PortfolioView.svelte').then((m) => (PortfolioViewComp = m.default));
    } else if (tab === 'lab' && !LabViewComp) {
      void import('./views/LabView.svelte').then((m) => (LabViewComp = m.default));
    }
  });

  interface BeforeInstallPromptEvent extends Event {
    prompt: () => Promise<void>;
    userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }>;
  }

  let deferredPrompt = $state<BeforeInstallPromptEvent | null>(null);
  let isStandalone = $state(false);
  let isIos = $state(false);
  let iosHelpOpen = $state(false);

  function isBeiMarketHoursWib(): boolean {
    const nowWib = new Date(Date.now() + 7 * 3600_000);
    const day = nowWib.getUTCDay();
    if (day === 0 || day === 6) return false;
    const mins = nowWib.getUTCHours() * 60 + nowWib.getUTCMinutes();
    return mins >= 8 * 60 + 55 && mins <= 16 * 60 + 15;
  }

  onMount(() => {
    void store.init().then(() => {
      const params = new URLSearchParams(window.location.search);
      const deepTicker = params.get('ticker');
      if (deepTicker) store.openTicker(deepTicker);
    });
    if ('serviceWorker' in navigator && location.protocol.startsWith('http')) {
      navigator.serviceWorker
        .register('./sw.js', { scope: './' })
        .then(() => store.refreshNotificationStatus())
        .catch(() => {});
    }

    const onSwMessage = (ev: MessageEvent) => {
      const msg = ev.data;
      if (!msg || typeof msg !== 'object') return;
      if (msg.type === 'OPEN_TICKER' && typeof msg.ticker === 'string') {
        store.openTicker(msg.ticker);
      } else if (msg.type === 'OPEN_TAB' && typeof msg.tab === 'string') {
        const t = msg.tab.toLowerCase();
        if (t === 'radar' || t === 'detail' || t === 'portfolio' || t === 'lab') {
          store.activeTab = t;
        }
      }
    };
    if ('serviceWorker' in navigator) {
      navigator.serviceWorker.addEventListener('message', onSwMessage);
    }

    // Lightweight 3-minute alarm & SL/TP1/Exit50% checker during BEI market hours
    const pollTimer = setInterval(async () => {
      if (!store.hydrated || document.visibilityState !== 'visible') return;
      if (!isBeiMarketHoursWib()) return;
      const hasActiveAlarms = store.alarms.some((a) => a.isActive);
      const hasMatchedPos = store.positions.some((p) => p.status === 'MATCHED');
      if (!hasActiveAlarms && !hasMatchedPos) return;
      try {
        const res = await api.screener(
          { baseUrl: store.settings.baseUrl, apiKey: store.settings.apiKey },
          store.settings.syariahOnly,
          undefined,
          true
        );
        store.screenerItems = res.items;
        await store.evaluateAlarms();
      } catch {
        // Silent background poll retry on next tick
      }
    }, 180_000);

    const standaloneMedia = window.matchMedia('(display-mode: standalone)');
    isStandalone = standaloneMedia.matches || Boolean((navigator as Navigator & { standalone?: boolean }).standalone);
    isIos = /iphone|ipad|ipod/i.test(navigator.userAgent);

    const onBeforeInstall = (e: Event) => {
      e.preventDefault();
      deferredPrompt = e as BeforeInstallPromptEvent;
    };
    const onInstalled = () => {
      deferredPrompt = null;
      isStandalone = true;
      store.notify('SahamBot Lite terpasang!');
    };

    window.addEventListener('beforeinstallprompt', onBeforeInstall);
    window.addEventListener('appinstalled', onInstalled);
    return () => {
      clearInterval(pollTimer);
      if ('serviceWorker' in navigator) {
        navigator.serviceWorker.removeEventListener('message', onSwMessage);
      }
      window.removeEventListener('beforeinstallprompt', onBeforeInstall);
      window.removeEventListener('appinstalled', onInstalled);
    };
  });

  async function triggerInstall() {
    if (deferredPrompt) {
      await deferredPrompt.prompt();
      const choice = await deferredPrompt.userChoice;
      if (choice.outcome === 'accepted') {
        deferredPrompt = null;
        isStandalone = true;
      }
      return;
    }
    iosHelpOpen = true;
  }

  const showInstallBtn = $derived(!isStandalone && (Boolean(deferredPrompt) || isIos));

  const navItems: Array<{ id: ActiveTab; label: string }> = [
    { id: 'radar', label: 'Radar' },
    { id: 'detail', label: 'Chart' },
    { id: 'portfolio', label: 'Porto' },
    { id: 'lab', label: 'Lab' }
  ];
</script>

<div class="mx-auto flex min-h-dvh w-full max-w-lg flex-col bg-[var(--bg-canvas)] text-[var(--text-primary)]">
  <!-- Minimal Institutional Top Bar -->
  <header class="sticky top-0 z-30 flex items-center justify-between border-b border-[var(--border-hairline)] bg-[var(--bg-canvas)]/92 px-3.5 py-2.5 backdrop-blur-md">
    <div class="flex items-center gap-2">
      <div class="flex h-7 w-7 items-center justify-center rounded-lg bg-[var(--bg-surface)] border border-[var(--border-hairline)]">
        <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none">
          <path d="M4 17 L9 12 L13 14 L20 6" stroke="#10B981" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" />
          <path d="M15 6 H20 V11" stroke="#38BDF8" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
      </div>
      <span class="text-[14px] font-extrabold tracking-tight">SahamBot</span>
      <span class="mono pill pill-info !px-1.5 !py-0 !text-[9.5px]">LITE</span>
    </div>

    <div class="flex items-center gap-1.5">
      <button
        id="header-market-mode-btn"
        type="button"
        onclick={async () => {
          const next = !store.settings.syariahOnly;
          await store.updateSettings({ syariahOnly: next });
          store.notify(next ? 'Mode: Syariah (DES OJK)' : 'Mode: Umum (Semua BEI)');
        }}
        title="Ganti mode Umum / Syariah"
        class="pill h-8 px-2.5 cursor-pointer active:scale-95 transition-transform {store.settings.syariahOnly
          ? 'pill-bull'
          : 'pill-info'}"
      >
        {store.settings.syariahOnly ? 'SYARIAH' : 'UMUM'}
      </button>

      {#if showInstallBtn}
        <button
          id="install-pwa-btn"
          type="button"
          onclick={triggerInstall}
          class="pill pill-bull h-8 px-2.5 cursor-pointer active:scale-95 transition-transform"
        >
          <svg class="h-3.5 w-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5">
            <path d="M12 3v12m0 0l-4-4m4 4l4-4" stroke-linecap="round" stroke-linejoin="round" />
            <path d="M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-2" stroke-linecap="round" />
          </svg>
          <span>Install</span>
        </button>
      {/if}

      <button
        id="open-settings-btn"
        type="button"
        onclick={() => (store.settingsOpen = true)}
        aria-label="Pengaturan"
        class="flex h-8 w-8 items-center justify-center rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-surface)] text-[var(--text-secondary)] active:scale-95 cursor-pointer"
      >
        <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
          <circle cx="12" cy="12" r="3" />
          <path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9c.26.6.85 1 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z" />
        </svg>
      </button>
    </div>
  </header>

  <!-- Main Content -->
  <main class="flex-1 px-3 pt-3 pb-20">
    {#if store.activeTab === 'radar'}
      <RadarView />
    {:else if store.activeTab === 'detail'}
      {#if DetailViewComp}
        <DetailViewComp />
      {:else}
        <div class="space-y-3">
          <div class="skeleton h-8 w-40"></div>
          <div class="skeleton h-[240px] w-full"></div>
          <div class="skeleton h-28 w-full"></div>
        </div>
      {/if}
    {:else if store.activeTab === 'portfolio'}
      {#if PortfolioViewComp}
        <PortfolioViewComp />
      {:else}
        <div class="space-y-3">
          <div class="skeleton h-24 w-full"></div>
          <div class="skeleton h-32 w-full"></div>
        </div>
      {/if}
    {:else if LabViewComp}
      <LabViewComp />
    {:else}
      <div class="space-y-3">
        <div class="skeleton h-28 w-full"></div>
        <div class="skeleton h-32 w-full"></div>
      </div>
    {/if}
  </main>

  <!-- Toast Pill -->
  {#if store.toast}
    <div class="fixed bottom-20 left-1/2 z-40 -translate-x-1/2 rounded-full bg-[var(--bg-elevated)] border border-[var(--border-strong)] px-4 py-1.5 text-[12px] font-bold shadow-lg whitespace-nowrap">
      {store.toast}
    </div>
  {/if}

  <!-- iOS / Manual PWA Install Visual Guide Sheet -->
  {#if iosHelpOpen}
    <div class="fixed inset-0 z-50 flex items-end justify-center bg-black/60 p-3" role="dialog" aria-modal="true">
      <div class="surface-card w-full max-w-md p-4 space-y-3">
        <div class="flex items-center justify-between">
          <span class="text-[14px] font-extrabold">Install SahamBot Lite</span>
          <button type="button" onclick={() => (iosHelpOpen = false)} class="px-2 text-sm font-bold text-[var(--text-muted)]">✕</button>
        </div>
        <div class="grid grid-cols-2 gap-2 text-center">
          <div class="surface-inset p-3 space-y-1">
            <div class="text-lg">⬆️ / ⋮</div>
            <div class="text-[11px] font-bold">1. Menu Share / ⋮</div>
          </div>
          <div class="surface-inset p-3 space-y-1">
            <div class="text-lg">➕</div>
            <div class="text-[11px] font-bold">2. Tambah ke Layar</div>
          </div>
        </div>
        <button
          type="button"
          onclick={() => (iosHelpOpen = false)}
          class="w-full rounded-xl bg-[var(--info)] py-2 text-[12px] font-extrabold text-[#04111a]"
        >
          Mengerti
        </button>
      </div>
    </div>
  {/if}

  <!-- Crisp 4-Tab Bottom Navigation -->
  <nav
    aria-label="Navigasi utama"
    class="fixed bottom-0 left-1/2 z-30 w-full max-w-lg -translate-x-1/2 border-t border-[var(--border-hairline)] bg-[var(--bg-surface)]/95 px-2 py-1.5 backdrop-blur-md"
    style="padding-bottom: max(6px, env(safe-area-inset-bottom))"
  >
    <div class="grid grid-cols-4 gap-1">
      {#each navItems as item}
        <button
          id={`nav-${item.id}`}
          type="button"
          onclick={() => (store.activeTab = item.id)}
          class="flex flex-col items-center justify-center gap-0.5 rounded-xl py-1.5 transition-colors cursor-pointer {store.activeTab === item.id
            ? 'bg-[var(--info-bg)] text-[var(--info)]'
            : 'text-[var(--text-muted)]'}"
        >
          {#if item.id === 'radar'}
            <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2">
              <circle cx="12" cy="12" r="9" />
              <circle cx="12" cy="12" r="4" />
              <line x1="12" y1="12" x2="18.5" y2="5.5" />
            </svg>
          {:else if item.id === 'detail'}
            <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2">
              <path d="M3 17l6-6 4 4 8-8" stroke-linecap="round" stroke-linejoin="round" />
              <path d="M16 7h5v5" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          {:else if item.id === 'portfolio'}
            <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2">
              <rect x="3" y="6" width="18" height="14" rx="2" />
              <path d="M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2" />
            </svg>
          {:else}
            <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2">
              <path d="M9 3v5l-5 9a2 2 0 0 0 1.7 3h12.6a2 2 0 0 0 1.7-3l-5-9V3" stroke-linecap="round" stroke-linejoin="round" />
              <line x1="8" y1="3" x2="16" y2="3" stroke-linecap="round" />
            </svg>
          {/if}
          <span class="text-[10.5px] font-bold">{item.label}</span>
        </button>
      {/each}
    </div>
  </nav>

  <SettingsDrawer />
</div>
