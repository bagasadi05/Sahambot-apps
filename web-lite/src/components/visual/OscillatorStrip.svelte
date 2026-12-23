<script lang="ts">
  interface Props {
    rsi14?: number | null;
    stochK?: number | null;
    adx14?: number | null;
    price?: number | null;
    vwap20?: number | null;
    isSqueeze?: boolean;
  }

  let { rsi14 = null, stochK = null, adx14 = null, price = null, vwap20 = null, isSqueeze = false }: Props = $props();

  const vwapDelta = $derived(
    price != null && vwap20 != null && vwap20 > 0 ? ((price - vwap20) / vwap20) * 100 : null
  );

  const items = $derived([
    {
      label: 'RSI',
      val: rsi14 != null ? rsi14.toFixed(0) : '—',
      pct: rsi14 != null ? Math.max(0, Math.min(100, rsi14)) : 0,
      color: rsi14 == null ? 'var(--text-muted)' : rsi14 >= 70 ? 'var(--bear)' : rsi14 <= 35 ? 'var(--bull)' : 'var(--info)'
    },
    {
      label: 'STOCH',
      val: stochK != null ? stochK.toFixed(0) : '—',
      pct: stochK != null ? Math.max(0, Math.min(100, stochK)) : 0,
      color: stochK == null ? 'var(--text-muted)' : stochK >= 80 ? 'var(--bear)' : stochK <= 25 ? 'var(--bull)' : 'var(--info)'
    },
    {
      label: 'ADX',
      val: adx14 != null ? adx14.toFixed(0) : '—',
      pct: adx14 != null ? Math.max(0, Math.min(100, (adx14 / 60) * 100)) : 0,
      color: adx14 == null ? 'var(--text-muted)' : adx14 >= 25 ? 'var(--bull)' : 'var(--warn)'
    },
    {
      label: 'VWAP',
      val: vwapDelta != null ? `${vwapDelta >= 0 ? '+' : ''}${vwapDelta.toFixed(1)}%` : '—',
      pct: vwapDelta != null ? Math.max(10, Math.min(100, 50 + vwapDelta * 5)) : 0,
      color: vwapDelta == null ? 'var(--text-muted)' : vwapDelta >= 0 ? 'var(--bull)' : 'var(--bear)'
    }
  ]);
</script>

<div class="grid grid-cols-4 gap-1.5">
  {#each items as m}
    <div class="surface-inset p-2 space-y-1">
      <div class="flex items-center justify-between">
        <span class="text-[9.5px] font-bold text-[var(--text-muted)]">{m.label}</span>
        {#if m.label === 'ADX' && isSqueeze}
          <span class="h-1.5 w-1.5 rounded-full bg-[var(--warn)]" title="BB Squeeze"></span>
        {/if}
      </div>
      <div class="mono text-[12px] font-extrabold" style="color:{m.color}">{m.val}</div>
      <div class="h-1 w-full overflow-hidden rounded-full bg-[var(--bg-subtle)]">
        <div class="h-full rounded-full" style="width:{m.pct}%;background:{m.color}"></div>
      </div>
    </div>
  {/each}
</div>
