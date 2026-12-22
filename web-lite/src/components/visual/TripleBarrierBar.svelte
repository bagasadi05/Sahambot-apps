<script lang="ts">
  interface Props {
    tpPct: number;
    slPct: number;
    timeoutPct?: number;
    expectedR?: number | null;
    horizonDays?: number;
  }

  let { tpPct, slPct, timeoutPct, expectedR = null, horizonDays = 20 }: Props = $props();

  const safeTp = $derived(Math.max(0, Math.min(100, Math.round(tpPct))));
  const safeSl = $derived(Math.max(0, Math.min(100 - safeTp, Math.round(slPct))));
  const safeTo = $derived(
    timeoutPct != null ? Math.max(0, Math.round(timeoutPct)) : Math.max(0, 100 - safeTp - safeSl)
  );
  const erPos = $derived((expectedR ?? 0) >= 0);
</script>

<div class="w-full space-y-1.5">
  <div class="flex items-center justify-between text-[11px]">
    <div class="mono flex items-center gap-2 font-semibold">
      <span class="text-[var(--bull)]">TP {safeTp}%</span>
      <span class="text-[var(--text-muted)]">·</span>
      <span class="text-[var(--bear)]">SL {safeSl}%</span>
      <span class="text-[var(--text-muted)] text-[10px]">{horizonDays}H</span>
    </div>
    {#if expectedR != null && Number.isFinite(expectedR)}
      <span class="mono pill {erPos ? 'pill-bull' : 'pill-bear'}">
        E[R] {expectedR >= 0 ? '+' : ''}{expectedR.toFixed(2)}R
      </span>
    {/if}
  </div>

  <div class="flex h-2 w-full overflow-hidden rounded-full bg-[var(--bg-subtle)] gap-[1px]">
    {#if safeTp > 0}
      <div style="width:{safeTp}%;background:var(--bull)" class="h-full"></div>
    {/if}
    {#if safeTo > 0}
      <div style="width:{safeTo}%;background:var(--text-muted)" class="h-full opacity-40"></div>
    {/if}
    {#if safeSl > 0}
      <div style="width:{safeSl}%;background:var(--bear)" class="h-full"></div>
    {/if}
  </div>
</div>
