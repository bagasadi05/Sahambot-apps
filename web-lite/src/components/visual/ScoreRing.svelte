<script lang="ts">
  interface Props {
    score?: number | null;
    size?: number;
    veto?: boolean;
  }

  let { score = 0, size = 40, veto = false }: Props = $props();

  const clamped = $derived(Math.max(0, Math.min(100, Math.round(score ?? 0))));
  const strokeWidth = $derived(size <= 38 ? 3.2 : 4);
  const r = $derived((size - strokeWidth * 2) / 2);
  const circ = $derived(2 * Math.PI * r);
  const dashOffset = $derived(circ * (1 - clamped / 100));

  const ringColor = $derived(
    veto
      ? 'var(--bear)'
      : clamped >= 70
        ? 'var(--bull)'
        : clamped >= 45
          ? 'var(--warn)'
          : 'var(--bear)'
  );
</script>

<div class="relative inline-flex items-center justify-center shrink-0" style="width:{size}px;height:{size}px">
  <svg width={size} height={size} viewBox={`0 0 ${size} ${size}`} class="-rotate-90">
    <circle
      cx={size / 2}
      cy={size / 2}
      r={r}
      fill="none"
      stroke="var(--bg-subtle)"
      stroke-width={strokeWidth}
    />
    <circle
      cx={size / 2}
      cy={size / 2}
      r={r}
      fill="none"
      stroke={ringColor}
      stroke-width={strokeWidth}
      stroke-linecap="round"
      stroke-dasharray={circ}
      stroke-dashoffset={dashOffset}
      style="transition: stroke-dashoffset 280ms ease"
    />
  </svg>
  <span
    class="mono absolute font-bold leading-none"
    style="font-size:{size <= 38 ? 11 : 13}px;color:{ringColor}"
  >
    {score == null ? '—' : Math.round(score)}
  </span>
</div>
