<script lang="ts">
  import { formatPrice } from '../../lib/bei';

  interface Level {
    price: number;
    volume: number;
  }

  interface Props {
    bids?: Level[];
    offers?: Level[];
    ara?: number | null;
    arb?: number | null;
  }

  let { bids = [], offers = [], ara = null, arb = null }: Props = $props();

  const topBids = $derived(bids.slice(0, 5));
  const topOffers = $derived(offers.slice(0, 5));
  const rows = $derived.by(() => {
    const count = Math.max(topBids.length, topOffers.length);
    const maxVol = Math.max(
      1,
      ...topBids.map((b) => b.volume || 0),
      ...topOffers.map((o) => o.volume || 0)
    );
    return Array.from({ length: count }, (_, i) => {
      const b = topBids[i];
      const o = topOffers[i];
      return {
        bidPrice: b?.price ?? 0,
        bidVol: b?.volume ?? 0,
        bidPct: b ? Math.max(6, Math.round((b.volume / maxVol) * 100)) : 0,
        askPrice: o?.price ?? 0,
        askVol: o?.volume ?? 0,
        askPct: o ? Math.max(6, Math.round((o.volume / maxVol) * 100)) : 0
      };
    });
  });

  function fmtLot(v: number): string {
    if (v >= 1_000_000) return `${(v / 1_000_000).toFixed(1)}M`;
    if (v >= 1_000) return `${(v / 1_000).toFixed(1)}k`;
    return String(Math.round(v));
  }
</script>

{#if rows.length > 0}
  <div class="space-y-2">
    <div class="flex items-center justify-between">
      <span class="text-[11px] font-bold text-[var(--text-secondary)]">Orderbook (Top 5)</span>
      <div class="mono flex items-center gap-1.5 text-[10px]">
        {#if arb}<span class="text-[var(--bear)]">ARB {formatPrice(arb)}</span>{/if}
        {#if ara}<span class="text-[var(--bull)]">ARA {formatPrice(ara)}</span>{/if}
      </div>
    </div>

    <div class="space-y-1">
      {#each rows as r}
        <div class="mono grid grid-cols-2 gap-1.5 text-[10.5px]">
          <!-- Bid side (right-aligned depth bar) -->
          <div class="relative flex items-center justify-between overflow-hidden rounded-md bg-[var(--bg-elevated)] px-2 py-1">
            {#if r.bidPct > 0}
              <div
                class="absolute inset-y-0 right-0 opacity-22"
                style="width:{r.bidPct}%;background:var(--bull)"
              ></div>
            {/if}
            <span class="relative text-[var(--text-muted)]">{r.bidVol > 0 ? fmtLot(r.bidVol) : '—'}</span>
            <span class="relative font-bold text-[var(--bull)]">{r.bidPrice > 0 ? formatPrice(r.bidPrice) : '—'}</span>
          </div>

          <!-- Offer side (left-aligned depth bar) -->
          <div class="relative flex items-center justify-between overflow-hidden rounded-md bg-[var(--bg-elevated)] px-2 py-1">
            {#if r.askPct > 0}
              <div
                class="absolute inset-y-0 left-0 opacity-22"
                style="width:{r.askPct}%;background:var(--bear)"
              ></div>
            {/if}
            <span class="relative font-bold text-[var(--bear)]">{r.askPrice > 0 ? formatPrice(r.askPrice) : '—'}</span>
            <span class="relative text-[var(--text-muted)]">{r.askVol > 0 ? fmtLot(r.askVol) : '—'}</span>
          </div>
        </div>
      {/each}
    </div>
  </div>
{/if}
