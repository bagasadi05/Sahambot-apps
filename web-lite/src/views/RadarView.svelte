<script lang="ts">
  import { untrack } from 'svelte';
  import { api } from '../lib/api';
  import { formatPct, formatPrice, normalizeVerdict } from '../lib/bei';
  import { store } from '../lib/store.svelte';
  import ApiKeyPromptCard from '../components/visual/ApiKeyPromptCard.svelte';
  import ExposureArc from '../components/visual/ExposureArc.svelte';
  import PriceLadderBar from '../components/visual/PriceLadderBar.svelte';
  import ScoreRing from '../components/visual/ScoreRing.svelte';
  import Sparkline from '../components/visual/Sparkline.svelte';

  let loading = $state(false);
  let errorMsg = $state<string | null>(null);
  let needsAuth = $state(false);
  let query = $state('');
  let filterMode = $state<'ALL' | 'BELI' | 'ML' | 'WATCH'>('ALL');
  let sortMode = $state<'SCORE' | 'CHG' | 'RR' | 'ML'>('SCORE');
  let selectedSector = $state<string | null>(null);
  let requestSeq = 0;

  async function loadRadar(force = false) {
    const seq = ++requestSeq;
    const syMode = store.settings.syariahOnly;
    const currentCfg = { baseUrl: store.settings.baseUrl, apiKey: store.settings.apiKey };
    loading = true;
    errorMsg = null;
    needsAuth = false;
    try {
      const [regRes, scrRes, mlRes] = await Promise.allSettled([
        api.regime(currentCfg, (c) => {
          if (seq === requestSeq) store.regime = c;
        }, force),
        api.screener(currentCfg, syMode, (c) => {
          if (seq === requestSeq) store.screenerItems = c.items;
        }, force),
        api.mlRankings(
          currentCfg,
          120,
          (c) => {
            if (seq !== requestSeq) return;
            const m: Record<string, (typeof c.rankings)[number]> = {};
            for (const r of c.rankings) m[r.ticker.toUpperCase()] = r;
            store.mlMap = m;
          },
          force
        )
      ]);
      if (seq !== requestSeq) return;
      if (regRes.status === 'fulfilled') store.regime = regRes.value;
      if (scrRes.status === 'fulfilled') {
        store.screenerItems = scrRes.value.items;
        await store.evaluateAlarms();
      } else if (store.screenerItems.length === 0) {
        const msg = scrRes.reason instanceof Error ? scrRes.reason.message : 'Gagal memuat screener';
        if (msg.includes('401') || msg.includes('403')) {
          needsAuth = true;
        } else {
          errorMsg = msg;
        }
      }
      if (mlRes.status === 'fulfilled') {
        const m: Record<string, (typeof mlRes.value.rankings)[number]> = {};
        for (const r of mlRes.value.rankings) m[r.ticker.toUpperCase()] = r;
        store.mlMap = m;
      }
    } finally {
      if (seq === requestSeq) loading = false;
    }
  }

  $effect(() => {
    if (!store.hydrated) return;
    void store.settings.syariahOnly;
    void store.settings.baseUrl;
    void store.settings.apiKey;
    untrack(() => {
      selectedSector = null;
      void loadRadar(false);
    });
  });

  let serverSearchItems = $state<typeof store.screenerItems>([]);
  let searchingServer = $state(false);
  let searchSeq = 0;

  $effect(() => {
    const q = query.trim().toUpperCase();
    const syMode = store.settings.syariahOnly;
    if (q.length < 2 || !store.hydrated) {
      serverSearchItems = [];
      searchingServer = false;
      return;
    }
    const localExact = untrack(() =>
      store.screenerItems.some((i) => (!syMode || i.isSyariah) && i.ticker.toUpperCase() === q)
    );
    if (localExact) {
      serverSearchItems = [];
      searchingServer = false;
      return;
    }
    const seq = ++searchSeq;
    const timer = setTimeout(async () => {
      searchingServer = true;
      try {
        const res = await api.screenerSearch(
          { baseUrl: store.settings.baseUrl, apiKey: store.settings.apiKey },
          syMode,
          q
        );
        if (seq === searchSeq) serverSearchItems = res.items;
      } catch {
        if (seq === searchSeq) serverSearchItems = [];
      } finally {
        if (seq === searchSeq) searchingServer = false;
      }
    }, 350);
    return () => clearTimeout(timer);
  });

  async function setMarketMode(syariahOnly: boolean) {
    if (store.settings.syariahOnly === syariahOnly) return;
    await store.updateSettings({ syariahOnly });
  }

  const scopedItems = $derived.by(() => {
    const map = new Map<string, (typeof store.screenerItems)[number]>();
    for (const item of store.screenerItems) {
      if (!store.settings.syariahOnly || item.isSyariah) {
        map.set(item.ticker.toUpperCase(), item);
      }
    }
    for (const item of serverSearchItems) {
      if (!store.settings.syariahOnly || item.isSyariah) {
        const k = item.ticker.toUpperCase();
        if (!map.has(k)) map.set(k, item);
      }
    }
    return Array.from(map.values());
  });

  // Market breadth visual bar (Green vs Red)
  const breadth = $derived.by(() => {
    let up = 0;
    let down = 0;
    for (const item of scopedItems) {
      if ((item.changePercent ?? 0) > 0) up++;
      else if ((item.changePercent ?? 0) < 0) down++;
    }
    const tot = Math.max(1, up + down);
    return { up, down, upPct: Math.round((up / tot) * 100) };
  });

  const topSectors = $derived.by(() => {
    const groups = new Map<string, { sum: number; count: number }>();
    for (const item of scopedItems) {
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

  const displayRows = $derived.by(() => {
    const q = query.trim().toUpperCase();
    const watchSet = new Set(store.watchlist);
    const list = scopedItems.filter((item) => {
      if (selectedSector && item.sector !== selectedSector) return false;
      if (q && !item.ticker.toUpperCase().includes(q) && !(item.name || '').toUpperCase().includes(q)) {
        return false;
      }
      if (filterMode === 'BELI') return normalizeVerdict(item.verdict) === 'BELI';
      if (filterMode === 'WATCH') return watchSet.has(item.ticker.toUpperCase());
      if (filterMode === 'ML') return Boolean(store.mlMap[item.ticker.toUpperCase()]);
      return true;
    });

    list.sort((a, b) => {
      const activeSort = filterMode === 'ML' ? 'ML' : sortMode;
      if (activeSort === 'ML') {
        return (store.mlMap[b.ticker.toUpperCase()]?.beatIhsgProbPct ?? 0) - (store.mlMap[a.ticker.toUpperCase()]?.beatIhsgProbPct ?? 0);
      }
      if (activeSort === 'CHG') return (b.changePercent ?? -99) - (a.changePercent ?? -99);
      if (activeSort === 'RR') return (b.netRiskReward ?? -1) - (a.netRiskReward ?? -1);
      return (b.powerScore ?? -99) - (a.powerScore ?? -99);
    });

    return list.slice(0, 80).map((item) => ({
      item,
      ml: store.mlMap[item.ticker.toUpperCase()] ?? null,
      chg: item.changePercent ?? 0,
      verdict: normalizeVerdict(item.verdict)
    }));
  });

  const buyCount = $derived(scopedItems.filter((i) => normalizeVerdict(i.verdict) === 'BELI').length);

  function cycleSort() {
    const order: Array<typeof sortMode> = ['SCORE', 'RR', 'CHG', 'ML'];
    sortMode = order[(order.indexOf(sortMode) + 1) % order.length];
  }

  function sortLabel(m: typeof sortMode): string {
    return m === 'SCORE' ? 'Skor ↓' : m === 'RR' ? 'R:R ↓' : m === 'CHG' ? 'Δ% ↓' : 'ML ↓';
  }

  function verdictClass(v: ReturnType<typeof normalizeVerdict>): string {
    return v === 'BELI' ? 'pill-bull' : v === 'HINDARI' ? 'pill-bear' : 'pill-warn';
  }
</script>

<div class="space-y-3 pb-4">
  {#if needsAuth}
    <ApiKeyPromptCard onConnected={() => void loadRadar(true)} />
  {/if}

  <!-- Compact Visual IHSG Regime, Breadth & Top Sector Strip -->
  <section class="surface-card p-3 space-y-2.5">
    <div class="flex items-center justify-between gap-3">
      <div class="flex items-center gap-3 min-w-0">
        <ExposureArc exposureScale={store.regime?.exposureScale} status={store.regime?.status} size={64} />
        <div class="min-w-0">
          <div class="flex items-center gap-1.5">
            <span class="text-[12px] font-extrabold tracking-tight">IHSG</span>
            <span class="pill {(store.regime?.exposureScale ?? 0.5) >= 0.7 ? 'pill-bull' : (store.regime?.exposureScale ?? 0.5) <= 0.35 ? 'pill-bear' : 'pill-warn'} !text-[10px]">
              {store.regime?.status ?? (needsAuth ? 'TERKUNCI' : 'MEMUAT')}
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

      <div class="flex items-center gap-2.5">
        <div class="text-right">
          <div class="mono text-[15px] font-extrabold text-[var(--bull)]">{buyCount}</div>
          <div class="text-[9.5px] font-bold text-[var(--text-muted)]">BELI</div>
        </div>
        <button
          type="button"
          onclick={() => loadRadar(true)}
          disabled={loading}
          aria-label="Muat ulang radar"
          class="flex h-9 w-9 items-center justify-center rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-hairline)] text-[var(--info)] active:scale-95 transition-transform cursor-pointer"
        >
          <svg class="h-4 w-4 {loading ? 'animate-spin' : ''}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2">
            <path d="M21 12a9 9 0 1 1-2.64-6.36" stroke-linecap="round" />
            <path d="M21 3v6h-6" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </button>
      </div>
    </div>

    <!-- Market Breadth Bar -->
    {#if breadth.up + breadth.down > 0}
      <div class="space-y-1">
        <div class="mono flex justify-between text-[9.5px] font-bold">
          <span class="text-[var(--bull)]">▲ {breadth.up} ({breadth.upPct}%)</span>
          <span class="text-[var(--bear)]">{100 - breadth.upPct}% · {breadth.down} ▼</span>
        </div>
        <div class="flex h-1.5 w-full overflow-hidden rounded-full bg-[var(--bg-subtle)] gap-[2px]">
          <div style="width:{breadth.upPct}%;background:var(--bull)" class="h-full rounded-l-full"></div>
          <div style="width:{100 - breadth.upPct}%;background:var(--bear)" class="h-full rounded-r-full"></div>
        </div>
      </div>
    {/if}

    {#if topSectors.length > 0}
      <div class="no-scrollbar flex items-center gap-1.5 overflow-x-auto">
        {#each topSectors as sec}
          <button
            type="button"
            onclick={() => (selectedSector = selectedSector === sec.name ? null : sec.name)}
            class="pill cursor-pointer transition-colors {selectedSector === sec.name ? 'pill-info' : 'pill-muted'}"
          >
            <span>{sec.name.slice(0, 12)}</span>
            <span class="mono opacity-80">{sec.avg}</span>
          </button>
        {/each}
      </div>
    {/if}
  </section>

  <!-- Market Universe Switcher: Umum (Semua BEI) vs Syariah (DES OJK) -->
  <div
    class="grid grid-cols-2 gap-1 rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-1"
    role="tablist"
    aria-label="Mode Pasar"
  >
    <button
      id="mode-umum-btn"
      type="button"
      role="tab"
      aria-selected={!store.settings.syariahOnly}
      onclick={() => setMarketMode(false)}
      class="flex items-center justify-center gap-1.5 rounded-lg py-1.5 text-[12px] font-extrabold transition-colors cursor-pointer {!store.settings.syariahOnly
        ? 'bg-[var(--info-bg)] text-[var(--info)]'
        : 'text-[var(--text-muted)]'}"
    >
      <span class="h-1.5 w-1.5 rounded-full {!store.settings.syariahOnly ? 'bg-[var(--info)]' : 'bg-[var(--text-muted)]/40'}"></span>
      <span>Umum (BEI)</span>
    </button>
    <button
      id="mode-syariah-btn"
      type="button"
      role="tab"
      aria-selected={store.settings.syariahOnly}
      onclick={() => setMarketMode(true)}
      class="flex items-center justify-center gap-1.5 rounded-lg py-1.5 text-[12px] font-extrabold transition-colors cursor-pointer {store.settings.syariahOnly
        ? 'bg-[var(--bull-bg)] text-[var(--bull)]'
        : 'text-[var(--text-muted)]'}"
    >
      <span class="h-1.5 w-1.5 rounded-full {store.settings.syariahOnly ? 'bg-[var(--bull)]' : 'bg-[var(--text-muted)]/40'}"></span>
      <span>Syariah</span>
    </button>
  </div>

  <!-- Search + Sort Toggle -->
  <div class="flex items-center gap-1.5">
    <div class="relative flex-1 min-w-0">
      <input
        id="radar-search"
        type="text"
        bind:value={query}
        placeholder={store.settings.syariahOnly ? 'Cari emiten Syariah (BRIS, TLKM...)' : 'Cari 290 BEI (BBCA, BBRI, BRIS...)'}
        onkeydown={(e) => {
          if (e.key === 'Enter' && query.trim().length >= 3) {
            store.openTicker(query.trim());
          }
        }}
        class="w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] pl-3 pr-8 py-2 text-[13px] font-semibold text-[var(--text-primary)] placeholder:text-[var(--text-muted)] focus:border-[var(--info)] focus:outline-none"
      />
      {#if searchingServer}
        <span class="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 h-3.5 w-3.5 rounded-full border-2 border-[var(--info)] border-t-transparent animate-spin"></span>
      {:else if query}
        <button
          type="button"
          onclick={() => (query = '')}
          aria-label="Hapus pencarian"
          class="absolute right-2 top-1/2 -translate-y-1/2 px-1 text-[11px] font-bold text-[var(--text-muted)] cursor-pointer"
        >
          ✕
        </button>
      {/if}
    </div>
    <button
      type="button"
      onclick={cycleSort}
      class="mono pill pill-muted h-9 px-2.5 cursor-pointer"
      title="Ubah urutan"
    >
      {sortLabel(sortMode)}
    </button>
  </div>

  <!-- Filter Chips -->
  <div class="no-scrollbar flex items-center gap-1.5 overflow-x-auto">
    {#each [
      { id: 'ALL', label: `Semua (${displayRows.length})` },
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

  {#if errorMsg}
    <div class="surface-card flex items-center justify-between gap-2 p-3 text-[12px] text-[var(--bear)]">
      <span class="truncate">{errorMsg}</span>
      <button type="button" onclick={() => loadRadar(true)} class="pill pill-bear cursor-pointer">Coba</button>
    </div>
  {/if}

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
  {:else if displayRows.length === 0 && !needsAuth}
    <div class="surface-card p-6 text-center text-[12px] text-[var(--text-muted)]">
      Tidak ada emiten cocok · tekan Enter pada kolom cari untuk buka langsung.
    </div>
  {:else}
    <div class="space-y-1.5">
      {#each displayRows as row (row.item.ticker)}
        <button
          type="button"
          onclick={() => store.openTicker(row.item.ticker)}
          class="surface-card flex w-full items-center gap-2.5 px-3 py-2.5 text-left transition-colors hover:border-[var(--border-strong)] active:scale-[0.99] cursor-pointer"
        >
          <div class="min-w-0 flex-1 space-y-1">
            <div class="flex items-center gap-1.5">
              <span class="mono text-[14px] font-extrabold tracking-tight">{row.item.ticker}</span>
              {#if row.item.isSyariah}
                <span class="h-2 w-2 rounded-full bg-[var(--bull)]" title="Syariah DES OJK"></span>
              {/if}
              {#if row.ml && row.ml.beatIhsgProbPct >= 55}
                <span class="mono pill pill-info !px-1.5 !py-0 !text-[9.5px]">ML {Math.round(row.ml.beatIhsgProbPct)}%</span>
              {/if}
              {#if row.item.netRiskReward && row.item.netRiskReward >= 1.5}
                <span class="mono text-[10px] font-semibold text-[var(--text-muted)]">{row.item.netRiskReward.toFixed(1)}R</span>
              {/if}
            </div>
            <div class="flex items-center gap-2">
              <span class="mono text-[12px] font-bold">{formatPrice(row.item.price)}</span>
              <span class="mono text-[11px] font-semibold {row.chg >= 0 ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
                {formatPct(row.chg)}
              </span>
              {#if row.item.entryPrice && row.item.stopLoss && row.item.takeProfit1}
                <div class="w-16">
                  <PriceLadderBar
                    price={row.item.price}
                    entry={row.item.entryPrice}
                    sl={row.item.stopLoss}
                    tp1={row.item.takeProfit1}
                    compact={true}
                  />
                </div>
              {/if}
            </div>
          </div>

          <Sparkline prices={row.item.sparklinePrices} width={52} height={22} />

          <div class="flex items-center gap-2 shrink-0">
            <span class="pill {verdictClass(row.verdict)} !px-2 !py-0.5 !text-[10px]">
              {row.verdict}
            </span>
            <ScoreRing score={row.item.powerScore} veto={row.item.vetoCapped} size={36} />
          </div>
        </button>
      {/each}
    </div>
  {/if}
</div>
