<script lang="ts">
  import { onMount } from 'svelte';
  import { api } from '../lib/api';
  import { formatPct, formatPrice, normalizeVerdict } from '../lib/bei';
  import { store } from '../lib/store.svelte';
  import ExposureArc from '../components/visual/ExposureArc.svelte';
  import PriceLadderBar from '../components/visual/PriceLadderBar.svelte';
  import ScoreRing from '../components/visual/ScoreRing.svelte';
  import Sparkline from '../components/visual/Sparkline.svelte';
  import type { ScreenerItem } from '../lib/types';

  let loading = $state(false);
  let errorMsg = $state<string | null>(null);
  let query = $state('');
  let filterMode = $state<'ALL' | 'BELI' | 'ML' | 'WATCH'>('ALL');
  let selectedSector = $state<string | null>(null);

  const cfg = $derived({ baseUrl: store.settings.baseUrl, apiKey: store.settings.apiKey });

  async function loadRadar(force = false) {
    loading = true;
    errorMsg = null;
    try {
      const [regRes, scrRes, mlRes] = await Promise.allSettled([
        api.regime(cfg, (c) => (store.regime = c), force),
        api.screener(cfg, store.settings.syariahOnly, (c) => (store.screenerItems = c.items), force),
        api.mlRankings(
          cfg,
          120,
          (c) => {
            const m: Record<string, (typeof c.rankings)[number]> = {};
            for (const r of c.rankings) m[r.ticker.toUpperCase()] = r;
            store.mlMap = m;
          },
          force
        )
      ]);
      if (regRes.status === 'fulfilled') store.regime = regRes.value;
      if (scrRes.status === 'fulfilled') {
        store.screenerItems = scrRes.value.items;
        await store.evaluateAlarms();
      } else if (store.screenerItems.length === 0) {
        errorMsg = scrRes.reason instanceof Error ? scrRes.reason.message : 'Gagal memuat screener';
      }
      if (mlRes.status === 'fulfilled') {
        const m: Record<string, (typeof mlRes.value.rankings)[number]> = {};
        for (const r of mlRes.value.rankings) m[r.ticker.toUpperCase()] = r;
        store.mlMap = m;
      }
    } finally {
      loading = false;
    }
  }

  onMount(() => {
    void loadRadar(false);
  });

  // Top 4 sectors ranked by avg PowerScore
  const topSectors = $derived.by(() => {
    const groups = new Map<string, { sum: number; count: number }>();
    for (const item of store.screenerItems) {
      const sec = item.sector?.trim();
      if (!sec) continue;
      const prev = groups.get(sec) ?? { sum: 0, count: 0 };
      prev.sum += item.powerScore ?? 0;
      prev.count += 1;
      groups.set(sec, prev);
    }
    return Array.from(groups.entries())
      .map(([name, g]) => ({ name, avg: Math.round(g.sum / Math.max(1, g.count)), count: g.count }))
      .sort((a, b) => b.avg - a.avg)
      .slice(0, 4);
  });

  const filteredItems = $derived.by(() => {
    const q = query.trim().toUpperCase();
    const watchSet = new Set(store.watchlist);
    return store.screenerItems
      .filter((item) => {
        if (store.settings.syariahOnly && !item.isSyariah) return false;
        if (selectedSector && item.sector !== selectedSector) return false;
        if (q && !item.ticker.toUpperCase().includes(q) && !(item.name || '').toUpperCase().includes(q)) {
          return false;
        }
        if (filterMode === 'BELI') return normalizeVerdict(item.verdict) === 'BELI';
        if (filterMode === 'WATCH') return watchSet.has(item.ticker.toUpperCase());
        if (filterMode === 'ML') return Boolean(store.mlMap[item.ticker.toUpperCase()]);
        return true;
      })
      .sort((a, b) => {
        if (filterMode === 'ML') {
          const ma = store.mlMap[a.ticker.toUpperCase()]?.beatIhsgProbPct ?? 0;
          const mb = store.mlMap[b.ticker.toUpperCase()]?.beatIhsgProbPct ?? 0;
          return mb - ma;
        }
        return (b.powerScore ?? -99) - (a.powerScore ?? -99);
      });
  });

  const buyCount = $derived(
    store.screenerItems.filter((i) => (!store.settings.syariahOnly || i.isSyariah) && normalizeVerdict(i.verdict) === 'BELI').length
  );

  function verdictClass(item: ScreenerItem): string {
    const v = normalizeVerdict(item.verdict);
    return v === 'BELI' ? 'pill-bull' : v === 'HINDARI' ? 'pill-bear' : 'pill-warn';
  }
</script>

<div class="space-y-3 pb-4">
  <!-- Compact Visual IHSG Regime & Top Sector Strip -->
  <section class="surface-card p-3">
    <div class="flex items-center justify-between gap-3">
      <div class="flex items-center gap-3 min-w-0">
        <ExposureArc exposureScale={store.regime?.exposureScale} status={store.regime?.status} size={64} />
        <div class="min-w-0">
          <div class="flex items-center gap-1.5">
            <span class="text-[12px] font-extrabold tracking-tight">IHSG</span>
            <span class="pill {(store.regime?.exposureScale ?? 0.5) >= 0.7 ? 'pill-bull' : (store.regime?.exposureScale ?? 0.5) <= 0.35 ? 'pill-bear' : 'pill-warn'} !text-[10px]">
              {store.regime?.status ?? 'MEMUAT'}
            </span>
          </div>
          <div class="mono mt-0.5 flex items-baseline gap-2">
            <span class="text-[15px] font-bold">{formatPrice(store.regime?.close)}</span>
            {#if store.regime?.gapPct != null}
              <span class="text-[11px] font-semibold {store.regime.gapPct >= 0 ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
                {formatPct(store.regime.gapPct)}
              </span>
            {/if}
          </div>
        </div>
      </div>

      <div class="flex items-center gap-2">
        <div class="text-right">
          <div class="mono text-[15px] font-bold text-[var(--bull)]">{buyCount}</div>
          <div class="text-[10px] font-semibold text-[var(--text-muted)]">BELI</div>
        </div>
        <button
          type="button"
          onclick={() => loadRadar(true)}
          disabled={loading}
          aria-label="Muat ulang radar"
          class="flex h-9 w-9 items-center justify-center rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-hairline)] text-[var(--info)] active:scale-95 transition-transform"
        >
          <svg class="h-4 w-4 {loading ? 'animate-spin' : ''}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2">
            <path d="M21 12a9 9 0 1 1-2.64-6.36" stroke-linecap="round" />
            <path d="M21 3v6h-6" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </button>
      </div>
    </div>

    {#if topSectors.length > 0}
      <div class="no-scrollbar mt-2.5 flex items-center gap-1.5 overflow-x-auto">
        {#each topSectors as sec}
          <button
            type="button"
            onclick={() => (selectedSector = selectedSector === sec.name ? null : sec.name)}
            class="pill transition-colors {selectedSector === sec.name ? 'pill-info' : 'pill-muted'}"
          >
            <span>{sec.name.slice(0, 12)}</span>
            <span class="mono opacity-80">{sec.avg}</span>
          </button>
        {/each}
      </div>
    {/if}
  </section>

  <!-- Filter Bar + Instant Search -->
  <div class="flex items-center gap-2">
    <div class="relative flex-1">
      <input
        id="radar-search"
        type="text"
        bind:value={query}
        placeholder="Cari ticker (BBCA, BRIS...)"
        onkeydown={(e) => {
          if (e.key === 'Enter' && query.trim().length >= 3) {
            store.openTicker(query.trim());
          }
        }}
        class="w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] px-3 py-2 text-[13px] font-semibold text-[var(--text-primary)] placeholder:text-[var(--text-muted)] focus:border-[var(--info)] focus:outline-none"
      />
    </div>
    <button
      type="button"
      onclick={async () => {
        await store.updateSettings({ syariahOnly: !store.settings.syariahOnly });
        void loadRadar(false);
      }}
      class="pill h-9 px-3 cursor-pointer {store.settings.syariahOnly ? 'pill-bull' : 'pill-muted'}"
    >
      Syariah
    </button>
  </div>

  <div class="no-scrollbar flex items-center gap-1.5 overflow-x-auto">
    {#each [
      { id: 'ALL', label: `Semua (${filteredItems.length})` },
      { id: 'BELI', label: `BELI (${buyCount})` },
      { id: 'ML', label: 'ML Top' },
      { id: 'WATCH', label: `Pantau (${store.watchlist.length})` }
    ] as tab}
      <button
        type="button"
        onclick={() => (filterMode = tab.id as typeof filterMode)}
        class="pill h-7 px-3 cursor-pointer transition-colors {filterMode === tab.id ? 'pill-info' : 'pill-muted'}"
      >
        {tab.label}
      </button>
    {/each}
  </div>

  <!-- Error banner -->
  {#if errorMsg}
    <div class="surface-card flex items-center justify-between gap-2 p-3 text-[12px] text-[var(--bear)]">
      <span class="truncate">{errorMsg}</span>
      <button type="button" onclick={() => loadRadar(true)} class="pill pill-bear">Coba</button>
    </div>
  {/if}

  <!-- Skeletons on cold empty load -->
  {#if loading && store.screenerItems.length === 0}
    <div class="space-y-2">
      {#each [1, 2, 3, 4, 5, 6] as _}
        <div class="surface-card flex items-center justify-between p-3">
          <div class="space-y-1.5">
            <div class="skeleton h-4 w-16"></div>
            <div class="skeleton h-3 w-24"></div>
          </div>
          <div class="skeleton h-6 w-14"></div>
          <div class="skeleton h-9 w-9 rounded-full"></div>
        </div>
      {/each}
    </div>
  {:else if filteredItems.length === 0}
    <div class="surface-card p-6 text-center text-[12px] text-[var(--text-muted)]">
      Tidak ada emiten cocok · tekan Enter pada kolom cari untuk buka langsung.
    </div>
  {:else}
    <!-- Ultra-Compact Visual Screener Rows -->
    <div class="space-y-1.5">
      {#each filteredItems.slice(0, 80) as item (item.ticker)}
        {@const ml = store.mlMap[item.ticker.toUpperCase()]}
        {@const chg = item.changePercent ?? 0}
        <button
          type="button"
          onclick={() => store.openTicker(item.ticker)}
          class="surface-card flex w-full items-center gap-2.5 px-3 py-2.5 text-left transition-colors hover:border-[var(--border-strong)] active:scale-[0.99]"
        >
          <!-- Left: Ticker + Price + Mini Ladder -->
          <div class="min-w-0 flex-1 space-y-1">
            <div class="flex items-center gap-1.5">
              <span class="mono text-[14px] font-extrabold tracking-tight">{item.ticker}</span>
              {#if item.isSyariah}
                <span class="h-2 w-2 rounded-full bg-[var(--bull)]" title="Syariah DES OJK"></span>
              {/if}
              {#if ml && ml.beatIhsgProbPct >= 55}
                <span class="mono pill pill-info !px-1.5 !py-0 !text-[9.5px]">ML {Math.round(ml.beatIhsgProbPct)}%</span>
              {/if}
              {#if item.netRiskReward && item.netRiskReward >= 1.5}
                <span class="mono text-[10px] font-semibold text-[var(--text-muted)]">{item.netRiskReward.toFixed(1)}R</span>
              {/if}
            </div>
            <div class="flex items-center gap-2">
              <span class="mono text-[12px] font-bold">{formatPrice(item.price)}</span>
              <span class="mono text-[11px] font-semibold {chg >= 0 ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
                {formatPct(chg)}
              </span>
              {#if item.entryPrice && item.stopLoss && item.takeProfit1}
                <div class="w-16">
                  <PriceLadderBar
                    price={item.price}
                    entry={item.entryPrice}
                    sl={item.stopLoss}
                    tp1={item.takeProfit1}
                    compact={true}
                  />
                </div>
              {/if}
            </div>
          </div>

          <!-- Mid: 20D Sparkline -->
          <Sparkline prices={item.sparklinePrices} width={52} height={22} />

          <!-- Right: Score Ring + Verdict Pill -->
          <div class="flex items-center gap-2 shrink-0">
            <span class="pill {verdictClass(item)} !px-2 !py-0.5 !text-[10px]">
              {normalizeVerdict(item.verdict)}
            </span>
            <ScoreRing score={item.powerScore} veto={item.vetoCapped} size={36} />
          </div>
        </button>
      {/each}
    </div>
  {/if}
</div>
