<script lang="ts">
  import { onMount } from 'svelte';
  import { store, type ActiveTab } from './lib/store.svelte';
  import RadarView from './views/RadarView.svelte';
  import DetailView from './views/DetailView.svelte';
  import PortfolioView from './views/PortfolioView.svelte';
  import LabView from './views/LabView.svelte';
  import SettingsDrawer from './views/SettingsDrawer.svelte';

  onMount(() => {
    void store.init();
    if ('serviceWorker' in navigator && location.protocol.startsWith('http')) {
      navigator.serviceWorker.register('./sw.js').catch(() => {});
    }
  });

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
      {#if store.settings.syariahOnly}
        <span class="pill pill-bull !px-2 !py-0.5 !text-[10px]">SYARIAH</span>
      {/if}
      <button
        id="open-settings-btn"
        type="button"
        onclick={() => (store.settingsOpen = true)}
        aria-label="Pengaturan"
        class="flex h-8 w-8 items-center justify-center rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-surface)] text-[var(--text-secondary)] active:scale-95"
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
      <DetailView />
    {:else if store.activeTab === 'portfolio'}
      <PortfolioView />
    {:else}
      <LabView />
    {/if}
  </main>

  <!-- Toast Pill -->
  {#if store.toast}
    <div class="fixed bottom-20 left-1/2 z-40 -translate-x-1/2 rounded-full bg-[var(--bg-elevated)] border border-[var(--border-strong)] px-4 py-1.5 text-[12px] font-bold shadow-lg">
      {store.toast}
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
        {@const active = store.activeTab === item.id}
        <button
          id={`nav-${item.id}`}
          type="button"
          onclick={() => (store.activeTab = item.id)}
          class="flex flex-col items-center justify-center gap-0.5 rounded-xl py-1.5 transition-colors {active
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
