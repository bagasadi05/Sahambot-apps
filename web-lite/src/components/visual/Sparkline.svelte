<script lang="ts">
  interface Props {
    prices?: number[];
    width?: number;
    height?: number;
  }

  let { prices = [], width = 58, height = 22 }: Props = $props();

  const valid = $derived(prices.filter((p) => Number.isFinite(p) && p > 0));
  const isUp = $derived(valid.length >= 2 ? valid[valid.length - 1] >= valid[0] : true);
  const stroke = $derived(isUp ? 'var(--bull)' : 'var(--bear)');

  const points = $derived.by(() => {
    if (valid.length < 2) return '';
    const min = Math.min(...valid);
    const max = Math.max(...valid);
    const span = max - min || 1;
    const padY = 2;
    const usableH = height - padY * 2;
    return valid
      .map((v, idx) => {
        const x = (idx / (valid.length - 1)) * width;
        const y = padY + (1 - (v - min) / span) * usableH;
        return `${x.toFixed(1)},${y.toFixed(1)}`;
      })
      .join(' ');
  });
</script>

{#if points}
  <svg {width} {height} viewBox={`0 0 ${width} ${height}`} class="shrink-0 overflow-visible">
    <polyline
      fill="none"
      {stroke}
      stroke-width="1.6"
      stroke-linecap="round"
      stroke-linejoin="round"
      {points}
    />
  </svg>
{:else}
  <div style="width:{width}px;height:{height}px" class="flex items-center justify-center text-[10px] text-[var(--text-muted)]">
    —
  </div>
{/if}
