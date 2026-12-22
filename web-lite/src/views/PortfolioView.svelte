<script lang="ts">
  import { calcExitPartialTarget, calcMatchedNetPnl, formatPct, formatPrice, formatRp } from '../lib/bei';
  import { store } from '../lib/store.svelte';
  import PriceLadderBar from '../components/visual/PriceLadderBar.svelte';

  let subTab = $state<'AKTIF' | 'RIWAYAT' | 'ALARM'>('AKTIF');
  let alarmTicker = $state('');
  let alarmCond = $state<'ABOVE' | 'BELOW'>('ABOVE');
  let alarmTarget = $state('');

  const matchedPositions = $derived(store.positions.filter((p) => p.status === 'MATCHED'));
  const openPositions = $derived(store.positions.filter((p) => p.status === 'OPEN'));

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
    if (!alarmTicker.trim() || !Number.isFinite(target) || target <= 0) return;
    await store.addAlarm(alarmTicker, alarmCond, target);
    alarmTicker = '';
    alarmTarget = '';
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

    <button
      type="button"
      onclick={() => store.updateSettings({ hideBalance: !store.settings.hideBalance })}
      aria-label="Sembunyikan saldo"
      class="flex h-9 w-9 items-center justify-center rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-elevated)] text-[var(--text-secondary)]"
    >
      {store.settings.hideBalance ? '🙈' : '👁'}
    </button>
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
    {#if store.positions.length === 0}
      <div class="surface-card p-6 text-center text-[12px] text-[var(--text-muted)]">
        Belum ada posisi · buka saham di tab Radar lalu tap <b>+ Porto</b>.
      </div>
    {:else}
      <div class="space-y-2">
        {#each [...matchedPositions, ...openPositions] as pos (pos.id)}
          {@const cur = store.priceLookup[pos.ticker] ?? pos.lastPrice ?? pos.entryPrice}
          {@const pnl = calcMatchedNetPnl(pos.lots, pos.entryPrice, cur)}
          {@const exit50 = calcExitPartialTarget(pos.entryPrice, pos.takeProfit1)}
          {@const hitPartial = pos.status === 'MATCHED' && exit50 > 0 && cur >= exit50}
          <article class="surface-card p-3 space-y-2">
            <div class="flex items-center justify-between gap-2">
              <button type="button" onclick={() => store.openTicker(pos.ticker)} class="flex items-center gap-1.5 text-left">
                <span class="mono text-[15px] font-extrabold">{pos.ticker}</span>
                <span class="pill {pos.status === 'MATCHED' ? 'pill-info' : 'pill-warn'} !text-[10px]">
                  {pos.status === 'MATCHED' ? `${pos.lots}L` : `OPEN ${pos.lots}L`}
                </span>
                {#if hitPartial}
                  <span class="pill pill-bull !text-[10px]">Exit 50%</span>
                {/if}
              </button>

              <div class="mono text-right">
                <div class="text-[13px] font-extrabold {pnl.pnlPct >= 0 ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
                  {formatPct(pnl.pnlPct)}
                </div>
                <div class="text-[10.5px] text-[var(--text-muted)]">{maskRp(pnl.pnlIdr)}</div>
              </div>
            </div>

            <PriceLadderBar price={cur} entry={pos.entryPrice} sl={pos.stopLoss} tp1={pos.takeProfit1} />

            <div class="flex items-center justify-end gap-1.5 pt-0.5">
              {#if pos.status === 'OPEN'}
                <button type="button" onclick={() => store.markPositionMatched(pos.id)} class="pill pill-bull cursor-pointer">
                  Match
                </button>
              {:else}
                <button type="button" onclick={() => store.closePosition(pos.id, cur)} class="pill pill-info cursor-pointer">
                  Jual @ {formatPrice(cur)}
                </button>
              {/if}
              <button type="button" onclick={() => store.deletePosition(pos.id)} class="pill pill-muted cursor-pointer">
                Hapus
              </button>
            </div>
          </article>
        {/each}
      </div>
    {/if}
  {:else if subTab === 'RIWAYAT'}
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
    <!-- Compact Alarm Creator & List -->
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
        class="mono rounded-lg bg-[var(--bg-subtle)] px-2.5 py-1.5 text-[12px] font-bold"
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
            <button type="button" onclick={() => store.toggleAlarm(al.id)} class="pill {al.isActive ? 'pill-info' : 'pill-muted'}">
              {al.isActive ? 'Aktif' : 'Selesai'}
            </button>
            <button type="button" onclick={() => store.deleteAlarm(al.id)} class="pill pill-muted">✕</button>
          </div>
        </div>
      {/each}
    </div>
  {/if}
</div>
