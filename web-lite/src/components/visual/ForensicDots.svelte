<script lang="ts">
  import type { ForensicFundamental } from '../../lib/types';

  interface Props {
    forensic?: ForensicFundamental | null;
    fallback?: { per?: number; pbv?: number; roePct?: number; derRatio?: number; scorePct?: number } | null;
  }

  let { forensic = null, fallback = null }: Props = $props();

  type DotStatus = 'good' | 'warn' | 'bad' | 'na';

  interface DotItem {
    key: string;
    status: DotStatus;
    val: string;
  }

  let selectedKey = $state<string | null>(null);

  const dots = $derived.by((): DotItem[] => {
    const ocf = forensic?.ocfToNetIncomeRatio;
    const roe = forensic?.roePct ?? fallback?.roePct;
    const per = forensic?.per ?? fallback?.per;
    const der = forensic?.netDebtToEbitda ?? fallback?.derRatio;
    const cov = forensic?.interestCoverageRatio;

    return [
      {
        key: 'OCF',
        status: ocf == null ? 'na' : ocf >= 0.8 ? 'good' : ocf >= 0.3 ? 'warn' : 'bad',
        val: ocf != null ? `${ocf.toFixed(2)}x` : 'n/a'
      },
      {
        key: 'ROE',
        status: roe == null ? 'na' : roe >= 12 ? 'good' : roe >= 5 ? 'warn' : 'bad',
        val: roe != null ? `${roe.toFixed(1)}%` : 'n/a'
      },
      {
        key: 'PER',
        status: per == null || per <= 0 ? 'na' : per <= 18 ? 'good' : per <= 30 ? 'warn' : 'bad',
        val: per != null ? `${per.toFixed(1)}x` : 'n/a'
      },
      {
        key: 'DEBT',
        status: der == null ? 'na' : der <= 2 ? 'good' : der <= 4 ? 'warn' : 'bad',
        val: der != null ? `${der.toFixed(1)}x` : 'n/a'
      },
      {
        key: 'COV',
        status: cov == null ? 'na' : cov >= 4 ? 'good' : cov >= 1.5 ? 'warn' : 'bad',
        val: cov != null ? `${cov.toFixed(1)}x` : 'n/a'
      }
    ];
  });

  const healthPct = $derived.by(() => {
    if (fallback?.scorePct != null) return Math.max(0, Math.min(100, fallback.scorePct));
    const scored = dots.filter((d) => d.status !== 'na');
    if (scored.length === 0) return 0;
    const pts = scored.reduce((acc, d) => acc + (d.status === 'good' ? 100 : d.status === 'warn' ? 55 : 15), 0);
    return Math.round(pts / scored.length);
  });

  const activeDot = $derived(dots.find((d) => d.key === selectedKey) ?? null);

  function dotColor(s: DotStatus): string {
    if (s === 'good') return 'var(--bull)';
    if (s === 'warn') return 'var(--warn)';
    if (s === 'bad') return 'var(--bear)';
    return 'var(--text-muted)';
  }
</script>

<div class="space-y-2.5">
  <div class="flex items-center justify-between">
    <span class="text-[11px] font-bold text-[var(--text-secondary)]">Forensik</span>
    <span class="mono text-[11px] font-bold" style="color:{healthPct >= 65 ? 'var(--bull)' : healthPct >= 40 ? 'var(--warn)' : 'var(--bear)'}">
      {healthPct > 0 ? `${healthPct}%` : '—'}
    </span>
  </div>

  <div class="h-1.5 w-full overflow-hidden rounded-full bg-[var(--bg-subtle)]">
    <div
      class="h-full rounded-full transition-all duration-300"
      style="width:{healthPct}%;background:{healthPct >= 65 ? 'var(--bull)' : healthPct >= 40 ? 'var(--warn)' : 'var(--bear)'}"
    ></div>
  </div>

  <div class="grid grid-cols-5 gap-1">
    {#each dots as d}
      <button
        type="button"
        onclick={() => (selectedKey = selectedKey === d.key ? null : d.key)}
        class="flex flex-col items-center gap-1 rounded-lg py-1.5 transition-colors {selectedKey === d.key ? 'bg-[var(--bg-subtle)]' : 'hover:bg-[var(--bg-elevated)]'}"
      >
        <span class="h-2.5 w-2.5 rounded-full" style="background:{dotColor(d.status)}"></span>
        <span class="mono text-[9.5px] font-bold text-[var(--text-secondary)]">{d.key}</span>
      </button>
    {/each}
  </div>

  {#if activeDot}
    <div class="mono flex items-center justify-between rounded-lg bg-[var(--bg-elevated)] px-2.5 py-1 text-[11px]">
      <span class="text-[var(--text-secondary)]">{activeDot.key}</span>
      <span class="font-bold" style="color:{dotColor(activeDot.status)}">{activeDot.val}</span>
    </div>
  {/if}
</div>
