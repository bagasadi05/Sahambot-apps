<script lang="ts">
  import { untrack } from 'svelte';
  import { api } from '../lib/api';
  import {
    calcBeiLotSizing,
    computeTripleBarrier20d,
    formatPct,
    formatPrice,
    formatRp,
    normalizeVerdict
  } from '../lib/bei';
  import { store } from '../lib/store.svelte';
  import ApiKeyPromptCard from '../components/visual/ApiKeyPromptCard.svelte';
  import BandarTugOfWar from '../components/visual/BandarTugOfWar.svelte';
  import CandlestickChart from '../components/visual/CandlestickChart.svelte';
  import FivePillarRadar from '../components/visual/FivePillarRadar.svelte';
  import ForensicDots from '../components/visual/ForensicDots.svelte';
  import OrderbookDepth from '../components/visual/OrderbookDepth.svelte';
  import OscillatorStrip from '../components/visual/OscillatorStrip.svelte';
  import PriceLadderBar from '../components/visual/PriceLadderBar.svelte';
  import ScoreRing from '../components/visual/ScoreRing.svelte';
  import TripleBarrierBar from '../components/visual/TripleBarrierBar.svelte';
  import type {
    AiCompactBrief,
    ForensicFundamental,
    MlShadowTickerResponse,
    StockbitEnrichment,
    StockCalendarEvents,
    StockDetailResponse
  } from '../lib/types';

  let detail = $state<StockDetailResponse | null>(null);
  let stockbit = $state<StockbitEnrichment | null>(null);
  let forensic = $state<ForensicFundamental | null>(null);
  let calendar = $state<StockCalendarEvents | null>(null);
  let mlTicker = $state<MlShadowTickerResponse | null>(null);
  let loading = $state(false);
  let needsAuth = $state(false);
  let period = $state<'1mo' | '3mo' | '6mo' | '1y'>('6mo');
  let searchInput = $state('');

  // Compact modals
  let lotModalOpen = $state(false);
  let aiSheetOpen = $state(false);
  let aiLoading = $state(false);
  let aiBrief = $state<AiCompactBrief | null>(null);
  let customLots = $state(1);

  const cfg = $derived({ baseUrl: store.settings.baseUrl, apiKey: store.settings.apiKey });
  const isWatch = $derived(store.watchlist.includes(store.selectedTicker.toUpperCase()));
  const latestRsi = $derived(detail?.candles?.[detail.candles.length - 1]?.rsi14 ?? null);
  const tb = $derived(
    detail?.levels?.tripleBarrier ??
      computeTripleBarrier20d(
        detail?.candles,
        detail?.levels?.entryPullbackMa20 ?? detail?.price,
        detail?.levels?.sl1xAtr,
        detail?.levels?.tp1
      )
  );
  const mlPred = $derived(mlTicker?.prediction ?? null);
  const ob = $derived(stockbit?.available ? stockbit.orderbook ?? null : null);

  let detailSeq = 0;

  async function loadDetail(ticker: string, tf: typeof period, force = false) {
    const seq = ++detailSeq;
    const currentCfg = { baseUrl: store.settings.baseUrl, apiKey: store.settings.apiKey };
    loading = true;
    needsAuth = false;
    aiBrief = null;
    if (detail?.ticker?.toUpperCase() !== ticker.toUpperCase()) {
      detail = null;
    }
    stockbit = null;
    forensic = null;
    calendar = null;
    mlTicker = null;

    const pDetail = api
      .stockDetail(currentCfg, ticker, tf, '1d', (c) => {
        if (seq === detailSeq) detail = c;
      }, force)
      .then((d) => {
        if (seq === detailSeq) detail = d;
      })
      .catch((err) => {
        if (seq !== detailSeq) return;
        const msg = err instanceof Error ? err.message : 'Gagal memuat detail';
        if (msg.includes('401') || msg.includes('403')) {
          needsAuth = true;
        } else {
          store.notify(msg);
        }
      });

    const pSb = api.stockbit(currentCfg, ticker, force).then((v) => {
      if (seq === detailSeq) stockbit = v;
    });
    const pFn = api.forensic(currentCfg, ticker).then((v) => {
      if (seq === detailSeq) forensic = v;
    });
    const pCal = api.calendar(currentCfg, ticker).then((v) => {
      if (seq === detailSeq) calendar = v;
    });
    const pMl = api.mlTicker(currentCfg, ticker, force).then((v) => {
      if (seq === detailSeq) mlTicker = v;
    });

    try {
      await pDetail;
    } finally {
      if (seq === detailSeq) loading = false;
    }
    await Promise.allSettled([pSb, pFn, pCal, pMl]);
  }

  $effect(() => {
    if (!store.hydrated) return;
    const t = store.selectedTicker;
    const tf = period;
    void store.settings.baseUrl;
    void store.settings.apiKey;
    untrack(() => {
      void loadDetail(t, tf, false);
    });
  });

  const lotPlan = $derived.by(() => {
    const entry = detail?.levels?.entryPullbackMa20 ?? detail?.price ?? 0;
    const sl = detail?.levels?.sl1xAtr ?? 0;
    const tp1 = detail?.levels?.tp1 ?? 0;
    return calcBeiLotSizing({
      capitalIdr: store.settings.capitalIdr,
      riskPct: store.settings.riskPct,
      entryPrice: entry,
      stopLoss: sl,
      tp1,
      exposureScale: store.regime?.exposureScale ?? 1
    });
  });

  const verdict = $derived(normalizeVerdict(detail?.cek?.verdict));

  const eventPills = $derived.by(() => {
    const pills: Array<{ label: string; tone: 'info' | 'warn' | 'bear' }> = [];
    if (calendar?.exDividendDate) pills.push({ label: `Div ${calendar.exDividendDate.slice(5)}`, tone: 'info' });
    if (calendar?.earningsDateStart) pills.push({ label: `Laba ${calendar.earningsDateStart.slice(5)}`, tone: 'warn' });
    for (const act of (calendar?.corporateActions ?? []).slice(0, 2)) {
      if (act.title) pills.push({ label: act.title.slice(0, 18), tone: act.severity === 'HIGH' ? 'bear' : 'warn' });
    }
    return pills;
  });

  async function openAiBrief() {
    aiSheetOpen = true;
    if (aiBrief || !detail) return;
    aiLoading = true;
    try {
      const enrichedDetail = tb && detail.levels && !detail.levels.tripleBarrier
        ? { ...detail, levels: { ...detail.levels, tripleBarrier: tb } }
        : detail;
      aiBrief = await api.aiCompactBrief(cfg, enrichedDetail, stockbit);
    } finally {
      aiLoading = false;
    }
  }

  function openLotModal() {
    customLots = Math.max(1, lotPlan.lots || 1);
    lotModalOpen = true;
  }

  async function quickAddTpAlarm() {
    if (!detail) return;
    const target = detail.levels?.tp1 ?? detail.levels?.entryPullbackMa20 ?? detail.price;
    if (!target || target <= 0) return;
    const cond = detail.price && target < detail.price ? 'BELOW' : 'ABOVE';
    await store.addAlarm(detail.ticker, cond, target);
  }

  async function saveToPortfolio(status: 'MATCHED' | 'OPEN') {
    if (!detail) return;
    const entry = detail.levels?.entryPullbackMa20 ?? detail.price ?? 0;
    if (entry <= 0) return;
    await store.addPosition({
      ticker: detail.ticker,
      name: detail.name || detail.ticker,
      isSyariah: detail.isSyariah,
      status,
      orderValidity: 'GTC',
      lots: Math.max(1, customLots),
      entryPrice: entry,
      stopLoss: detail.levels?.sl1xAtr ?? 0,
      takeProfit1: detail.levels?.tp1 ?? 0,
      lastPrice: detail.price
    });
    lotModalOpen = false;
  }
</script>

<div class="space-y-3 pb-4">
  {#if needsAuth}
    <ApiKeyPromptCard onConnected={() => void loadDetail(store.selectedTicker, period, true)} />
  {/if}

  <!-- Quick-Jump Watchlist Strip -->
  {#if store.watchlist.length > 0}
    <div class="no-scrollbar flex items-center gap-1.5 overflow-x-auto">
      {#each store.watchlist.slice(0, 10) as t}
        <button
          type="button"
          onclick={() => store.openTicker(t)}
          class="mono pill h-6 px-2.5 cursor-pointer {store.selectedTicker === t ? 'pill-info' : 'pill-muted'}"
        >
          {t}
        </button>
      {/each}
    </div>
  {/if}

  <!-- Compact Ticker Header & Actions -->
  <div class="flex items-center justify-between gap-2">
    <div class="flex items-center gap-2 min-w-0">
      <h1 class="mono text-[20px] font-extrabold tracking-tight">{detail?.ticker ?? store.selectedTicker}</h1>
      {#if detail}
        <span class="pill {detail.isSyariah ? 'pill-bull' : 'pill-muted'} !px-1.5 !text-[10px]">
          {detail.isSyariah ? 'SYARIAH' : 'UMUM'}
        </span>
      {/if}
      {#if detail?.price}
        <span class="mono text-[15px] font-bold">{formatPrice(detail.price)}</span>
        <span class="mono text-[12px] font-bold {(detail.changePercent ?? 0) >= 0 ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
          {formatPct(detail.changePercent)}
        </span>
      {/if}
    </div>

    <div class="flex items-center gap-1.5">
      <input
        type="text"
        bind:value={searchInput}
        placeholder="Kode"
        onkeydown={(e) => {
          if (e.key === 'Enter' && searchInput.trim().length >= 3) {
            store.openTicker(searchInput.trim());
            searchInput = '';
          }
        }}
        class="mono w-14 rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-surface)] px-1.5 py-1 text-center text-[11px] font-bold uppercase focus:border-[var(--info)] focus:outline-none"
      />
      <button
        type="button"
        onclick={quickAddTpAlarm}
        aria-label="Pasang alarm harga cepat"
        title="Pasang alarm TP1/Entry"
        class="flex h-8 w-8 items-center justify-center rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-surface)] text-[var(--text-secondary)] cursor-pointer active:scale-95"
      >
        <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
          <path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9" stroke-linecap="round" stroke-linejoin="round" />
          <path d="M13.73 21a2 2 0 0 1-3.46 0" stroke-linecap="round" />
        </svg>
      </button>
      <button
        type="button"
        onclick={async () => {
          await store.toggleWatchlist(store.selectedTicker);
          store.notify(isWatch ? `${store.selectedTicker} masuk Pantau` : `${store.selectedTicker} dihapus dari Pantau`);
        }}
        aria-label="Toggle watchlist"
        class="flex h-8 w-8 items-center justify-center rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-surface)] cursor-pointer active:scale-95 {isWatch ? 'text-[var(--warn)]' : 'text-[var(--text-muted)]'}"
      >
        <svg class="h-4 w-4" viewBox="0 0 24 24" fill={isWatch ? 'currentColor' : 'none'} stroke="currentColor" stroke-width="2">
          <polygon points="12 2 15.09 8.26 22 9.27 17 14.14 18.18 21.02 12 17.77 5.82 21.02 7 14.14 2 9.27 8.91 8.26 12 2" />
        </svg>
      </button>
    </div>
  </div>

  <!-- TradingView Lightweight Candlestick Chart -->
  <section class="surface-card overflow-hidden p-2">
    <div class="mb-1.5 flex items-center justify-between px-1">
      <div class="flex gap-1">
        {#each ['1mo', '3mo', '6mo', '1y'] as tf}
          <button
            type="button"
            onclick={() => (period = tf as typeof period)}
            class="mono rounded-md px-2 py-0.5 text-[10.5px] font-bold cursor-pointer {period === tf ? 'bg-[var(--info-bg)] text-[var(--info)]' : 'text-[var(--text-muted)]'}"
          >
            {tf.toUpperCase()}
          </button>
        {/each}
      </div>
      {#if detail?.multiTimeframe?.alignment}
        <span class="mono text-[10px] font-bold {detail.multiTimeframe.alignment.includes('BULL') ? 'text-[var(--bull)]' : 'text-[var(--text-muted)]'}">
          1W:{detail.multiTimeframe.weeklyTrend?.slice(0, 4) ?? '-'} · 1D:{detail.multiTimeframe.dailyTrend?.slice(0, 4) ?? '-'}
        </span>
      {/if}
    </div>

    {#if detail?.candles && detail.candles.length > 0}
      <CandlestickChart candles={detail.candles} levels={detail.levels} theme={store.settings.theme} height={240} />
    {:else if loading}
      <div class="skeleton h-[240px] w-full"></div>
    {:else}
      <div class="flex h-[240px] items-center justify-center text-[12px] text-[var(--text-muted)]">Data grafik belum tersedia</div>
    {/if}
  </section>

  <!-- Sticky Visual Action Strip -->
  {#if detail}
    <section class="surface-card p-3 space-y-3">
      <div class="flex items-center justify-between gap-2">
        <div class="flex items-center gap-2.5">
          <ScoreRing score={detail.powerScore?.pct} veto={detail.powerScore?.vetoCapped} size={44} />
          <div>
            <div class="flex items-center gap-1.5">
              <span class="pill {verdict === 'BELI' ? 'pill-bull' : verdict === 'HINDARI' ? 'pill-bear' : 'pill-warn'}">
                {verdict}
              </span>
              {#if detail.levels?.netRiskRewardRatio}
                <span class="mono pill pill-info">{detail.levels.netRiskRewardRatio.toFixed(1)}x R:R</span>
              {/if}
            </div>
            {#if lotPlan.lots > 0}
              <div class="mono mt-1 text-[11px] font-semibold text-[var(--text-secondary)]">
                {lotPlan.lots}L · {formatRp(lotPlan.totalCashIdr, true)} · Exit50% {formatPrice(lotPlan.exitPartialPrice)}
              </div>
            {/if}
          </div>
        </div>

        <div class="flex items-center gap-1.5">
          <button
            type="button"
            onclick={openAiBrief}
            class="pill h-8 px-2.5 bg-[var(--info-bg)] text-[var(--info)] cursor-pointer active:scale-95"
          >
            ✨ AI
          </button>
          <button
            type="button"
            onclick={openLotModal}
            class="pill h-8 px-3 bg-[var(--bull)] text-[#04110b] font-extrabold cursor-pointer active:scale-95"
          >
            + Porto
          </button>
        </div>
      </div>

      <PriceLadderBar
        price={detail.price}
        entry={detail.levels?.entryPullbackMa20}
        sl={detail.levels?.sl1xAtr}
        tp1={detail.levels?.tp1}
        tp2={detail.levels?.tp2}
      />

      {#if tb}
        <TripleBarrierBar
          tpPct={tb.probTpPct}
          slPct={tb.probSlPct}
          timeoutPct={tb.probTimeoutPct}
          expectedR={tb.expectedR}
          horizonDays={tb.horizonDays}
        />
      {/if}
    </section>

    <!-- 4-Cell Visual Oscillator Strip -->
    <OscillatorStrip
      rsi14={latestRsi}
      stochK={detail.oscillators?.stochK}
      adx14={detail.oscillators?.adx14}
      price={detail.price}
      vwap20={detail.bandarmologi?.vwap20}
      isSqueeze={detail.oscillators?.isBollingerSqueeze}
    />

    <!-- 2-Column Visual Intelligence Grid -->
    <div class="grid grid-cols-2 gap-2.5">
      {#if detail.pillarScores}
        <section class="surface-card flex flex-col items-center justify-center p-2.5">
          <FivePillarRadar pillars={detail.pillarScores} size={146} />
        </section>
      {/if}

      <div class="space-y-2.5">
        <section class="surface-card p-2.5">
          <BandarTugOfWar
            {stockbit}
            proxyPhase={detail.bandarmologi?.phase}
            proxyCmf={detail.bandarmologi?.cmf20}
          />
        </section>
        <section class="surface-card p-2.5">
          <ForensicDots {forensic} fallback={detail.fundamental} />
        </section>
      </div>
    </div>

    <!-- Live Stockbit Orderbook Depth Ladder (when available) -->
    {#if ob && ((ob.bids?.length ?? 0) > 0 || (ob.offers?.length ?? 0) > 0)}
      <section class="surface-card p-3">
        <OrderbookDepth bids={ob.bids} offers={ob.offers} ara={ob.ara} arb={ob.arb} />
      </section>
    {/if}

    <!-- ML Shadow & Event Pills Strip -->
    {#if mlPred || eventPills.length > 0}
      <section class="surface-card flex flex-wrap items-center justify-between gap-2 p-2.5">
        {#if mlPred}
          <div class="flex items-center gap-2">
            <span class="mono pill pill-info">ML P(Top) {Math.round(mlPred.beatIhsgProbPct)}%</span>
            <span class="mono text-[11px] font-bold text-[var(--text-secondary)]">Rank {Math.round(mlPred.csRankPct)}</span>
          </div>
        {/if}
        <div class="flex flex-wrap gap-1.5">
          {#each eventPills as ev}
            <span class="mono pill {ev.tone === 'bear' ? 'pill-bear' : ev.tone === 'warn' ? 'pill-warn' : 'pill-info'} !text-[10px]">
              {ev.label}
            </span>
          {/each}
        </div>
      </section>
    {/if}
  {/if}
</div>

<!-- Compact BEI Lot Calculator Modal -->
{#if lotModalOpen && detail}
  <div class="fixed inset-0 z-50 flex items-end justify-center bg-black/60 p-3" role="dialog" aria-modal="true">
    <div class="surface-card w-full max-w-md p-4 space-y-3">
      <div class="flex items-center justify-between">
        <span class="mono text-[15px] font-extrabold">{detail.ticker} · Kalkulator Lot BEI</span>
        <button type="button" onclick={() => (lotModalOpen = false)} class="text-[var(--text-muted)] text-sm font-bold px-2">✕</button>
      </div>
      <div class="grid grid-cols-3 gap-2 text-center">
        <div class="surface-inset p-2">
          <div class="text-[10px] text-[var(--text-muted)]">Entry</div>
          <div class="mono text-[13px] font-bold text-[var(--info)]">{formatPrice(detail.levels?.entryPullbackMa20 ?? detail.price)}</div>
        </div>
        <div class="surface-inset p-2">
          <div class="text-[10px] text-[var(--text-muted)]">SL</div>
          <div class="mono text-[13px] font-bold text-[var(--bear)]">{formatPrice(detail.levels?.sl1xAtr)}</div>
        </div>
        <div class="surface-inset p-2">
          <div class="text-[10px] text-[var(--text-muted)]">TP1</div>
          <div class="mono text-[13px] font-bold text-[var(--bull)]">{formatPrice(detail.levels?.tp1)}</div>
        </div>
      </div>

      <div class="flex items-center justify-between gap-3">
        <span class="text-[12px] font-bold text-[var(--text-secondary)]">Jumlah Lot</span>
        <div class="flex items-center gap-2">
          <button type="button" onclick={() => (customLots = Math.max(1, customLots - 1))} class="h-8 w-8 rounded-lg bg-[var(--bg-subtle)] font-bold">-</button>
          <input type="number" min="1" bind:value={customLots} class="mono w-16 rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-elevated)] py-1 text-center font-bold" />
          <button type="button" onclick={() => (customLots += 1)} class="h-8 w-8 rounded-lg bg-[var(--bg-subtle)] font-bold">+</button>
        </div>
      </div>

      <div class="mono flex justify-between text-[11px] text-[var(--text-secondary)]">
        <span>Kas: {formatRp(customLots * 100 * (detail.levels?.entryPullbackMa20 ?? detail.price ?? 0) * 1.0015, true)}</span>
        <span>Exit 50%: {formatPrice(lotPlan.exitPartialPrice)}</span>
      </div>

      <div class="grid grid-cols-2 gap-2">
        <button type="button" onclick={() => saveToPortfolio('OPEN')} class="rounded-xl border border-[var(--border-strong)] py-2.5 text-[12px] font-bold cursor-pointer">
          Simpan Antrean
        </button>
        <button type="button" onclick={() => saveToPortfolio('MATCHED')} class="rounded-xl bg-[var(--bull)] py-2.5 text-[12px] font-extrabold text-[#04110b] cursor-pointer">
          Catat MATCHED
        </button>
      </div>
    </div>
  </div>
{/if}

<!-- Ultra-Compact AI 3-Bullet Sheet -->
{#if aiSheetOpen}
  <div class="fixed inset-0 z-50 flex items-end justify-center bg-black/60 p-3" role="dialog" aria-modal="true">
    <div class="surface-card w-full max-w-md p-4 space-y-3">
      <div class="flex items-center justify-between">
        <span class="text-[14px] font-extrabold">✨ Ringkasan AI · {store.selectedTicker}</span>
        <button type="button" onclick={() => (aiSheetOpen = false)} class="text-[var(--text-muted)] text-sm font-bold px-2">✕</button>
      </div>

      {#if aiLoading}
        <div class="space-y-2">
          <div class="skeleton h-6 w-32"></div>
          <div class="skeleton h-10 w-full"></div>
          <div class="skeleton h-12 w-full"></div>
        </div>
      {:else if aiBrief}
        <div class="flex items-center justify-between">
          <span class="pill {aiBrief.verdict === 'BELI' ? 'pill-bull' : aiBrief.verdict === 'HINDARI' ? 'pill-bear' : 'pill-warn'}">
            {aiBrief.verdict} · {aiBrief.confidencePct}%
          </span>
          <span class="mono text-[10px] text-[var(--text-muted)]">{aiBrief.model}</span>
        </div>
        <div class="surface-inset mono p-2.5 text-[12px] font-semibold">{aiBrief.plan}</div>
        {#if aiBrief.bulls.length > 0}
          <div class="flex flex-wrap gap-1.5">
            {#each aiBrief.bulls as b}
              <span class="pill pill-bull !whitespace-normal !text-[11px]">▲ {b}</span>
            {/each}
          </div>
        {/if}
        {#if aiBrief.risks.length > 0}
          <div class="flex flex-wrap gap-1.5">
            {#each aiBrief.risks as r}
              <span class="pill pill-bear !whitespace-normal !text-[11px]">▼ {r}</span>
            {/each}
          </div>
        {/if}
      {/if}
    </div>
  </div>
{/if}
