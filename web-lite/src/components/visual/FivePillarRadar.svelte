<script lang="ts">
  import type { PillarScores } from '../../lib/types';

  interface Props {
    pillars: PillarScores;
    size?: number;
  }

  let { pillars, size = 152 }: Props = $props();

  const cx = $derived(size / 2);
  const cy = $derived(size / 2 + 4);
  const radius = $derived(size * 0.33);

  function polar(idx: number, pct: number, rScale = 1): [number, number] {
    const angle = (-90 + idx * 72) * (Math.PI / 180);
    const r = radius * (pct / 100) * rScale;
    return [cx + r * Math.cos(angle), cy + r * Math.sin(angle)];
  }

  const axes = $derived.by(() => {
    const raw = [
      { label: 'Tren', val: Math.max(0, Math.min(100, pillars.trendMtf ?? 0)) },
      { label: 'Mom', val: Math.max(0, Math.min(100, pillars.momentum ?? 0)) },
      { label: 'Bandar', val: Math.max(0, Math.min(100, pillars.bandarmologi ?? 0)) },
      { label: 'Fund', val: pillars.fundamental != null && pillars.fundamental >= 0 ? Math.min(100, pillars.fundamental) : 50 },
      { label: 'R:R', val: Math.max(0, Math.min(100, pillars.riskReward ?? 0)) }
    ];
    return raw.map((a, i) => {
      const [x2, y2] = polar(i, 100);
      const [dx, dy] = polar(i, Math.max(12, a.val));
      const [lx, ly] = polar(i, 100, 1.36);
      const color = a.val >= 65 ? 'var(--bull)' : a.val >= 40 ? 'var(--info)' : 'var(--bear)';
      return { ...a, x2, y2, dx, dy, lx, ly, color };
    });
  });

  function polyPath(pct: number): string {
    return [0, 1, 2, 3, 4].map((i) => polar(i, pct).map((n) => n.toFixed(1)).join(',')).join(' ');
  }

  const dataPoints = $derived(axes.map((a) => `${a.dx.toFixed(1)},${a.dy.toFixed(1)}`).join(' '));
</script>

<div class="flex flex-col items-center justify-center">
  <svg width={size} height={size} viewBox={`0 0 ${size} ${size}`} class="overflow-visible">
    {#each [33, 66, 100] as ring}
      <polygon points={polyPath(ring)} fill="none" stroke="var(--border-hairline)" stroke-width="1" />
    {/each}
    {#each axes as a}
      <line x1={cx} y1={cy} x2={a.x2} y2={a.y2} stroke="var(--border-hairline)" stroke-width="1" />
    {/each}

    <polygon
      points={dataPoints}
      fill="rgba(56, 189, 248, 0.22)"
      stroke="var(--info)"
      stroke-width="1.8"
      stroke-linejoin="round"
    />

    {#each axes as a}
      <circle cx={a.dx} cy={a.dy} r="2.8" fill={a.color} />
      <text
        x={a.lx}
        y={a.ly}
        text-anchor="middle"
        dominant-baseline="middle"
        fill="var(--text-secondary)"
        font-size="9.5"
        font-weight="700"
      >
        {a.label}
      </text>
      <text
        x={a.lx}
        y={a.ly + 10}
        text-anchor="middle"
        dominant-baseline="middle"
        fill="var(--text-primary)"
        font-size="9"
        font-family="JetBrains Mono, monospace"
        font-weight="700"
      >
        {a.val}
      </text>
    {/each}
  </svg>
</div>
