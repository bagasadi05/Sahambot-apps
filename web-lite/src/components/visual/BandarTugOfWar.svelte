<script lang="ts">
  import { formatRp } from '../../lib/bei';
  import type { StockbitEnrichment } from '../../lib/types';

  interface Props {
    stockbit?: StockbitEnrichment | null;
    proxyPhase?: string | null;
    proxyCmf?: number | null;
  }

  let { stockbit = null, proxyPhase = null, proxyCmf = null }: Props = $props();

  const bandar = $derived(stockbit?.available ? stockbit.bandar : null);
  const buyer = $derived(bandar?.totalBuyer ?? 0);
  const seller = $derived(bandar?.totalSeller ?? 0);
  const totalBs = $derived(Math.max(1, buyer + seller));
  const buyerPct = $derived(Math.round((buyer / totalBs) * 100));
  const accDist = $derived(bandar?.brokerAccDist || proxyPhase || 'NETRAL');
  const isAcc = $derived(/acc|akum/i.test(accDist));
  const isDist = $derived(/dist/i.test(accDist));
  const netForeign = $derived(bandar?.netForeignValue ?? stockbit?.orderbook?.netForeign ?? null);
  const topBuy = $derived((bandar?.brokersBuy ?? []).slice(0, 3));
  const topSell = $derived((bandar?.brokersSell ?? []).slice(0, 3));
</script>

<div class="space-y-2.5">
  <div class="flex items-center justify-between gap-2">
    <span class="pill {isAcc ? 'pill-bull' : isDist ? 'pill-bear' : 'pill-muted'}">
      {accDist}
    </span>
    {#if netForeign != null && Number.isFinite(netForeign)}
      <span class="mono text-[11px] font-bold {netForeign >= 0 ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
        Asing {netForeign >= 0 ? '+' : ''}{formatRp(netForeign, true)}
      </span>
    {:else if proxyCmf != null}
      <span class="mono text-[11px] font-bold {proxyCmf >= 0 ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
        CMF {proxyCmf >= 0 ? '+' : ''}{proxyCmf.toFixed(2)}
      </span>
    {/if}
  </div>

  {#if buyer + seller > 0}
    <div class="space-y-1">
      <div class="mono flex justify-between text-[10px] font-semibold">
        <span class="text-[var(--bull)]">B {buyer} ({buyerPct}%)</span>
        <span class="text-[var(--bear)]">{100 - buyerPct}% S {seller}</span>
      </div>
      <div class="flex h-2 w-full overflow-hidden rounded-full bg-[var(--bg-subtle)] gap-[2px]">
        <div style="width:{buyerPct}%;background:var(--bull)" class="h-full rounded-l-full"></div>
        <div style="width:{100 - buyerPct}%;background:var(--bear)" class="h-full rounded-r-full"></div>
      </div>
    </div>
  {/if}

  {#if topBuy.length > 0 || topSell.length > 0}
    <div class="grid grid-cols-2 gap-1.5 text-[10px]">
      <div class="flex flex-wrap gap-1">
        {#each topBuy as b}
          <span class="mono pill pill-bull !px-1.5 !py-0.5 !text-[10px]">{b.code}</span>
        {/each}
      </div>
      <div class="flex flex-wrap justify-end gap-1">
        {#each topSell as s}
          <span class="mono pill pill-bear !px-1.5 !py-0.5 !text-[10px]">{s.code}</span>
        {/each}
      </div>
    </div>
  {/if}
</div>
