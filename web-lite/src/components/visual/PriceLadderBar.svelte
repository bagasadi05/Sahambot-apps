<script lang="ts">
  import { formatPrice } from '../../lib/bei';

  interface Props {
    price?: number | null;
    entry?: number | null;
    sl?: number | null;
    tp1?: number | null;
    tp2?: number | null;
    compact?: boolean;
  }

  let { price, entry, sl, tp1, tp2, compact = false }: Props = $props();

  const pts = $derived.by(() => {
    const vals = [sl, entry, price, tp1, tp2].filter((v): v is number => typeof v === 'number' && Number.isFinite(v) && v > 0);
    if (vals.length < 2) return null;
    const min = Math.min(...vals);
    const max = Math.max(...vals);
    const span = max - min || 1;
    const pos = (v?: number | null) =>
      typeof v === 'number' && Number.isFinite(v) && v > 0 ? Math.max(0, Math.min(100, ((v - min) / span) * 100)) : null;
    const pSl = pos(sl);
    const pEntry = pos(entry);
    const pPrice = pos(price);
    const pTp1 = pos(tp1);
    const pTp2 = pos(tp2);
    const tpEnd = pTp2 ?? pTp1 ?? pEntry;
    return { sl: pSl, entry: pEntry, price: pPrice, tp1: pTp1, tp2: pTp2, tpEnd };
  });
</script>

{#if pts}
  <div class="w-full">
    <div class="relative w-full {compact ? 'h-2' : 'h-2.5'} rounded-full bg-[var(--bg-subtle)] overflow-visible">
      {#if pts.sl != null && pts.entry != null}
        <div
          class="absolute top-0 bottom-0 rounded-l-full opacity-45"
          style="left:{Math.min(pts.sl, pts.entry)}%;width:{Math.abs(pts.entry - pts.sl)}%;background:var(--bear)"
        ></div>
      {/if}
      {#if pts.entry != null && pts.tpEnd != null && (pts.tp1 != null || pts.tp2 != null)}
        <div
          class="absolute top-0 bottom-0 rounded-r-full opacity-45"
          style="left:{Math.min(pts.entry, pts.tpEnd)}%;width:{Math.abs(pts.tpEnd - pts.entry)}%;background:var(--bull)"
        ></div>
      {/if}

      {#if pts.entry != null}
        <div
          class="absolute top-1/2 -translate-y-1/2 -translate-x-1/2 w-1.5 h-3 rounded-full"
          style="left:{pts.entry}%;background:var(--info)"
          title="Entry"
        ></div>
      {/if}
      {#if pts.tp1 != null}
        <div
          class="absolute top-1/2 -translate-y-1/2 -translate-x-1/2 w-1.5 h-3 rounded-full"
          style="left:{pts.tp1}%;background:var(--bull)"
          title="TP1"
        ></div>
      {/if}
      {#if pts.price != null}
        <div
          class="absolute top-1/2 -translate-y-1/2 -translate-x-1/2 {compact ? 'w-2.5 h-2.5' : 'w-3 h-3'} rounded-full border-2 border-[var(--bg-surface)]"
          style="left:{pts.price}%;background:var(--text-primary)"
          title="Harga"
        ></div>
      {/if}
    </div>

    {#if !compact}
      <div class="mono mt-1.5 flex items-center justify-between text-[10px]">
        <span class="text-[var(--bear)]">SL {formatPrice(sl)}</span>
        <span class="text-[var(--info)]">E {formatPrice(entry)}</span>
        <span class="text-[var(--bull)]">TP {formatPrice(tp1)}{tp2 ? `/${formatPrice(tp2)}` : ''}</span>
      </div>
    {/if}
  </div>
{/if}
