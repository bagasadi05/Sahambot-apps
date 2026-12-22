<script lang="ts">
  interface Props {
    exposureScale?: number | null;
    status?: string | null;
    size?: number;
  }

  let { exposureScale = 0.5, status = 'NETRAL', size = 68 }: Props = $props();

  const pct = $derived(Math.max(0, Math.min(100, Math.round((exposureScale ?? 0.5) * 100))));
  const accent = $derived.by(() => {
    const s = (status || '').toUpperCase();
    if (s.includes('BULL') || s.includes('RISK_ON') || pct >= 70) return 'var(--bull)';
    if (s.includes('BEAR') || s.includes('DEFENS') || pct <= 35) return 'var(--bear)';
    return 'var(--warn)';
  });

  // Semi-circle path from left (8, 40) to right (60, 40) with radius 26
  const r = 26;
  const semiCirc = Math.PI * r;
  const offset = $derived(semiCirc * (1 - pct / 100));
</script>

<div class="relative inline-flex flex-col items-center justify-end shrink-0" style="width:{size}px;height:{Math.round(size * 0.64)}px">
  <svg width={size} height={Math.round(size * 0.64)} viewBox="0 0 68 44" class="overflow-visible">
    <path
      d="M 8 38 A 26 26 0 0 1 60 38"
      fill="none"
      stroke="var(--bg-subtle)"
      stroke-width="6"
      stroke-linecap="round"
    />
    <path
      d="M 8 38 A 26 26 0 0 1 60 38"
      fill="none"
      stroke={accent}
      stroke-width="6"
      stroke-linecap="round"
      stroke-dasharray={semiCirc}
      stroke-dashoffset={offset}
      style="transition: stroke-dashoffset 320ms ease"
    />
  </svg>
  <span class="mono absolute bottom-0 text-[12px] font-bold leading-none" style="color:{accent}">
    {pct}%
  </span>
</div>
