<script lang="ts">
  import { calcExitPartialTarget, calcMatchedNetPnl, formatPct, formatPrice, formatRp } from '../lib/bei';
  import { store } from '../lib/store.svelte';
  import PriceLadderBar from '../components/visual/PriceLadderBar.svelte';

  let subTab = $state<'AKTIF' | 'RIWAYAT' | 'ALARM'>('AKTIF');
  let alarmTicker = $state('');
  let alarmCond = $state<'ABOVE' | 'BELOW'>('ABOVE');
  let alarmTarget = $state('');

  // Quick manual position modal
  let addOpen = $state(false);
  let formTicker = $state('');
  let formLots = $state('5');
  let formEntry = $state('');
  let formSl = $state('');
  let formTp = $state('');
  let formIsSyariah = $state(false);

  const matchedPositions = $derived(store.positions.filter((p) => p.status === 'MATCHED'));
  const openPositions = $derived(store.positions.filter((p) => p.status === 'OPEN'));

  const enrichedActive = $derived(
    [...matchedPositions, ...openPositions].map((pos) => {
      const cur = store.priceLookup[pos.ticker] ?? pos.lastPrice ?? pos.entryPrice;
      const pnl = calcMatchedNetPnl(pos.lots, pos.entryPrice, cur);
      const exit50 = calcExitPartialTarget(pos.entryPrice, pos.takeProfit1);
      const hitPartial = pos.status === 'MATCHED' && exit50 > 0 && cur >= exit50;
      return { pos, cur, pnl, hitPartial };
    })
  );

  const summary = $derived.by(() => {
    let invested = 0;
    let netPnl = 0;
    const slices: Array<{ ticker: string; value: number }> = [];
    for (const p of matchedPositions) {
      const cur = store.priceLookup[p.ticker] ?? p.lastPrice ?? p.entryPrice;
      const calc = calcMatchedNetPnl(p.lots, p.entryPrice, cur);
      invested += calc.buyCostIdr;
      netPnl += calc.pnlIdr;
      slices.push({ ticker: p.ticker, value: calc.buyCostIdr });
    }
    slices.sort((a, b) => b.value - a.value);
    const pct = invested > 0 ? (netPnl / invested) * 100 : 0;
    return { invested, netPnl, pct, slices };
  });

  const realizedStats = $derived.by(() => {
    const wins = store.realized.filter((r) => r.realizedPnlIdr > 0).length;
    const total = store.realized.length;
    const wr = total > 0 ? Math.round((wins / total) * 100) : 0;
    const sumIdr = store.realized.reduce((acc, r) => acc + r.realizedPnlIdr, 0);
    return { wins, losses: total - wins, total, wr, sumIdr };
  });

  const donutSegments = $derived.by(() => {
    const palette = ['#38bdf8', '#10b981', '#f59e0b', '#f43f5e', '#94a3b8'];
    const total = summary.invested || 1;
    let offset = 0;
    const circ = 2 * Math.PI * 24;
    return summary.slices.slice(0, 5).map((s, i) => {
      const frac = s.value / total;
      const len = frac * circ;
      const seg = { ticker: s.ticker, color: palette[i % palette.length], len, offset, pct: Math.round(frac * 100) };
      offset += len;
      return seg;
    });
  });

  function maskRp(val: number): string {
    return store.settings.hideBalance ? 'Rp ••••' : formatRp(val, true);
  }

  async function createAlarm() {
    const target = Number(alarmTarget);
    if (!alarmTicker.trim() || !Number.isFinite(target) || target <= 0) {
      store.notify('Isi kode saham & harga target yang valid');
      return;
    }
    await store.addAlarm(alarmTicker, alarmCond, target);
    alarmTicker = '';
    alarmTarget = '';
  }

  function openManualAdd() {
    formIsSyariah = store.settings.syariahOnly;
    addOpen = true;
  }

  async function submitManualPosition() {
    const ticker = formTicker.trim().toUpperCase().replace(/\.JK$/i, '');
    const lots = Math.max(1, Math.round(Number(formLots) || 1));
    const entry = Number(formEntry);
    if (ticker.length < 3 || !Number.isFinite(entry) || entry <= 0) {
      store.notify('Isi kode saham (min 3 huruf) & harga beli');
      return;
    }
    const known = store.screenerItems.find((i) => i.ticker.toUpperCase() === ticker);
    await store.addPosition({
      ticker,
      name: known?.name || ticker,
      isSyariah: known ? known.isSyariah : formIsSyariah,
      status: 'MATCHED',
      orderValidity: 'GTC',
      lots,
      entryPrice: entry,
      stopLoss: Math.max(0, Number(formSl) || Math.round(entry * 0.95)),
      takeProfit1: Math.max(0, Number(formTp) || Math.round(entry * 1.08))
    });
    formTicker = '';
    formEntry = '';
    formSl = '';
    formTp = '';
    addOpen = false;
  }
</script>

<div class="space-y-3 pb-4">
  <!-- Hero Visual Equity Donut + Net P&L -->
  <section class="surface-card flex items-center justify-between gap-3 p-3.5">
    <div class="flex items-center gap-3">
      <div class="relative h-16 w-16 shrink-0">
        <svg viewBox="0 0 64 64" class="h-16 w-16 -rotate-90">
          <circle cx="32" cy="32" r="24" fill="none" stroke="var(--bg-subtle)" stroke-width="8" />
          {#each donutSegments as seg}
            <circle
              cx="32"
              cy="32"
              r="24"
              fill="none"
              stroke={seg.color}
              stroke-width="8"
              stroke-dasharray={`${seg.len} 999`}
              stroke-dashoffset={-seg.offset}
            />
          {/each}
        </svg>
        <span class="mono absolute inset-0 flex items-center justify-center text-[11px] font-bold">
          {matchedPositions.length}
        </span>
      </div>

      <div>
        <div class="text-[11px] font-bold text-[var(--text-muted)]">Modal Aktif</div>
        <div class="mono text-[17px] font-extrabold">{maskRp(summary.invested)}</div>
        <div class="mono mt-0.5 flex items-center gap-1.5 text-[12px] font-bold {summary.netPnl >= 0 ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
          <span>{store.settings.hideBalance ? '•••' : formatRp(summary.netPnl, true)}</span>
          <span>({formatPct(summary.pct)})</span>
        </div>
      </div>
    </div>

    <div class="flex items-center gap-1.5">
      <button
        type="button"
        onclick={openManualAdd}
        aria-label="Catat posisi manual"
        class="flex h-9 w-9 items-center justify-center rounded-xl bg-[var(--bull)] text-[#04110b] font-extrabold text-base cursor-pointer active:scale-95"
      >
        +
      </button>
      <button
        type="button"
        onclick={() => store.updateSettings({ hideBalance: !store.settings.hideBalance })}
        aria-label="Sembunyikan saldo"
        class="flex h-9 w-9 items-center justify-center rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-elevated)] text-[var(--text-secondary)] cursor-pointer"
      >
        {store.settings.hideBalance ? '🙈' : '👁'}
      </button>
    </div>
  </section>

  <!-- Sub-tab Pills -->
  <div class="flex gap-1.5">
    {#each [
      { id: 'AKTIF', label: `Aktif (${store.positions.length})` },
      { id: 'RIWAYAT', label: `Riwayat (${store.realized.length})` },
      { id: 'ALARM', label: `Alarm (${store.alarms.filter((a) => a.isActive).length})` }
    ] as t}
      <button
        type="button"
        onclick={() => (subTab = t.id as typeof subTab)}
        class="pill h-8 px-3 cursor-pointer {subTab === t.id ? 'pill-info' : 'pill-muted'}"
      >
        {t.label}
      </button>
    {/each}
  </div>

  {#if subTab === 'AKTIF'}
    {#if enrichedActive.length === 0}
      <div class="surface-card p-6 text-center text-[12px] text-[var(--text-muted)]">
        Belum ada posisi · tap <b>+</b> di atas atau <b>+ Porto</b> dari tab Chart.
      </div>
    {:else}
      <div class="space-y-2">
        {#each enrichedActive as row (row.pos.id)}
          <article class="surface-card p-3 space-y-2">
            <div class="flex items-center justify-between gap-2">
              <button type="button" onclick={() => store.openTicker(row.pos.ticker)} class="flex items-center gap-1.5 text-left cursor-pointer">
                <span class="mono text-[15px] font-extrabold">{row.pos.ticker}</span>
                <span class="pill {row.pos.status === 'MATCHED' ? 'pill-info' : 'pill-warn'} !text-[10px]">
                  {row.pos.status === 'MATCHED' ? `${row.pos.lots}L` : `OPEN ${row.pos.lots}L`}
                </span>
                {#if row.hitPartial}
                  <span class="pill pill-bull !text-[10px]">Exit 50%</span>
                {/if}
              </button>

              <div class="mono text-right">
                <div class="text-[13px] font-extrabold {row.pnl.pnlPct >= 0 ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
                  {formatPct(row.pnl.pnlPct)}
                </div>
                <div class="text-[10.5px] text-[var(--text-muted)]">{maskRp(row.pnl.pnlIdr)}</div>
              </div>
            </div>

            <PriceLadderBar price={row.cur} entry={row.pos.entryPrice} sl={row.pos.stopLoss} tp1={row.pos.takeProfit1} />

            <div class="flex items-center justify-end gap-1.5 pt-0.5">
              {#if row.pos.status === 'OPEN'}
                <button type="button" onclick={() => store.markPositionMatched(row.pos.id)} class="pill pill-bull cursor-pointer">
                  Match
                </button>
              {:else}
                <button type="button" onclick={() => store.closePosition(row.pos.id, row.cur)} class="pill pill-info cursor-pointer">
                  Jual @ {formatPrice(row.cur)}
                </button>
              {/if}
              <button type="button" onclick={() => store.deletePosition(row.pos.id)} class="pill pill-muted cursor-pointer">
                Hapus
              </button>
            </div>
          </article>
        {/each}
      </div>
    {/if}
  {:else if subTab === 'RIWAYAT'}
    {#if realizedStats.total > 0}
      <section class="surface-card p-3 space-y-2">
        <div class="mono flex items-center justify-between text-[12px] font-bold">
          <span>WinRate {realizedStats.wr}% ({realizedStats.wins}W/{realizedStats.losses}L)</span>
          <span class="{realizedStats.sumIdr >= 0 ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
            {maskRp(realizedStats.sumIdr)}
          </span>
        </div>
        <div class="flex h-2 w-full overflow-hidden rounded-full bg-[var(--bg-subtle)] gap-[2px]">
          <div style="width:{realizedStats.wr}%;background:var(--bull)" class="h-full rounded-l-full"></div>
          <div style="width:{100 - realizedStats.wr}%;background:var(--bear)" class="h-full rounded-r-full"></div>
        </div>
      </section>
    {/if}
    {#if store.realized.length === 0}
      <div class="surface-card p-6 text-center text-[12px] text-[var(--text-muted)]">Belum ada transaksi ditutup.</div>
    {:else}
      <div class="space-y-1.5">
        {#each store.realized as tr (tr.id)}
          <div class="surface-card flex items-center justify-between p-3">
            <div>
              <div class="mono text-[14px] font-extrabold">{tr.ticker} · {tr.lots}L</div>
              <div class="mono text-[11px] text-[var(--text-muted)]">
                {formatPrice(tr.entryPrice)} → {formatPrice(tr.exitPrice)} · {tr.sellDateWib}
              </div>
            </div>
            <div class="mono text-right">
              <div class="text-[13px] font-bold {tr.realizedPnlPct >= 0 ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
                {formatPct(tr.realizedPnlPct)}
              </div>
              <div class="text-[10.5px] text-[var(--text-muted)]">{maskRp(tr.realizedPnlIdr)}</div>
            </div>
          </div>
        {/each}
      </div>
    {/if}
  {:else}
    <!-- Compact Notification Status Strip -->
    <div class="surface-card flex items-center justify-between gap-2 px-3 py-2">
      <div class="flex items-center gap-2 min-w-0">
        <span
          class="h-2 w-2 rounded-full shrink-0 {store.pushSubscribed
            ? 'bg-[var(--bull)]'
            : store.notifPermission === 'granted'
              ? 'bg-[var(--info)]'
              : 'bg-[var(--warn)]'}"
        ></span>
        <span class="truncate text-[11.5px] font-bold">
          {store.pushSubscribed
            ? 'Push & Alarm OS Aktif'
            : store.notifPermission === 'granted'
              ? 'Alarm OS Aktif · Push belum'
              : store.notifPermission === 'denied'
                ? 'Izin notifikasi diblokir browser'
                : 'Notifikasi OS belum aktif'}
        </span>
      </div>
      {#if !store.pushSubscribed && store.notifPermission !== 'denied'}
        <button
          type="button"
          onclick={() => store.enableNotifications()}
          class="pill pill-info h-7 px-2.5 cursor-pointer shrink-0"
        >
          Aktifkan
        </button>
      {:else if store.notifPermission === 'granted'}
        <button
          type="button"
          onclick={() => store.testNotifications()}
          class="pill pill-muted h-7 px-2.5 cursor-pointer shrink-0"
        >
          Tes
        </button>
      {/if}
    </div>

    <div class="surface-card flex items-center gap-1.5 p-2.5">
      <input
        type="text"
        bind:value={alarmTicker}
        placeholder="BBCA"
        class="mono w-20 rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-elevated)] px-2 py-1.5 text-[12px] font-bold uppercase"
      />
      <button
        type="button"
        onclick={() => (alarmCond = alarmCond === 'ABOVE' ? 'BELOW' : 'ABOVE')}
        class="mono rounded-lg bg-[var(--bg-subtle)] px-2.5 py-1.5 text-[12px] font-bold cursor-pointer"
      >
        {alarmCond === 'ABOVE' ? '≥' : '≤'}
      </button>
      <input
        type="number"
        bind:value={alarmTarget}
        placeholder="Harga"
        class="mono flex-1 rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-elevated)] px-2 py-1.5 text-[12px] font-bold"
      />
      <button type="button" onclick={createAlarm} class="pill pill-bull h-8 px-3 cursor-pointer">+</button>
    </div>

    {#if store.alarms.length === 0}
      <div class="surface-card p-6 text-center text-[12px] text-[var(--text-muted)]">
        Belum ada alarm harga · masukkan ticker & target di atas atau tap ikon lonceng di tab Chart.
      </div>
    {:else}
      <div class="space-y-1.5">
        {#each store.alarms as al (al.id)}
          <div class="surface-card flex items-center justify-between p-3">
            <div class="mono flex items-center gap-2">
              <span class="text-[14px] font-extrabold">{al.ticker}</span>
              <span class="pill {al.condition === 'ABOVE' ? 'pill-bull' : 'pill-bear'}">
                {al.condition === 'ABOVE' ? '≥' : '≤'} {formatPrice(al.targetPrice)}
              </span>
            </div>
            <div class="flex items-center gap-1.5">
              <button type="button" onclick={() => store.toggleAlarm(al.id)} class="pill cursor-pointer {al.isActive ? 'pill-info' : 'pill-muted'}">
                {al.isActive ? 'Aktif' : 'Selesai'}
              </button>
              <button type="button" onclick={() => store.deleteAlarm(al.id)} class="pill pill-muted cursor-pointer">✕</button>
            </div>
          </div>
        {/each}
      </div>
    {/if}
  {/if}
</div>

<!-- Quick Manual Add Position Modal -->
{#if addOpen}
  <div class="fixed inset-0 z-50 flex items-end justify-center bg-black/60 p-3" role="dialog" aria-modal="true">
    <div class="surface-card w-full max-w-md p-4 space-y-3">
      <div class="flex items-center justify-between">
        <span class="text-[14px] font-extrabold">Catat Posisi Cepat</span>
        <button type="button" onclick={() => (addOpen = false)} class="px-2 text-sm font-bold text-[var(--text-muted)]">✕</button>
      </div>
      <div class="grid grid-cols-2 gap-2">
        <input type="text" bind:value={formTicker} placeholder="Ticker (BBCA / BRIS)" class="mono rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-elevated)] px-3 py-2 text-[12px] font-bold uppercase" />
        <input type="number" min="1" bind:value={formLots} placeholder="Lot" class="mono rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-elevated)] px-3 py-2 text-[12px] font-bold" />
        <input type="number" bind:value={formEntry} placeholder="Harga Beli" class="mono rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-elevated)] px-3 py-2 text-[12px] font-bold" />
        <input type="number" bind:value={formSl} placeholder="SL (opsional)" class="mono rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-elevated)] px-3 py-2 text-[12px] font-bold" />
      </div>
      <div class="flex items-center gap-2">
        <input type="number" bind:value={formTp} placeholder="Target TP1 (opsional)" class="mono flex-1 rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-elevated)] px-3 py-2 text-[12px] font-bold" />
        <button
          type="button"
          onclick={() => (formIsSyariah = !formIsSyariah)}
          class="pill h-9 px-3 cursor-pointer {formIsSyariah ? 'pill-bull' : 'pill-muted'}"
        >
          {formIsSyariah ? 'Syariah' : 'Umum'}
        </button>
      </div>
      <button type="button" onclick={submitManualPosition} class="w-full rounded-xl bg-[var(--bull)] py-2.5 text-[13px] font-extrabold text-[#04110b] cursor-pointer">
        Simpan Posisi
      </button>
    </div>
  </div>
{/if}
