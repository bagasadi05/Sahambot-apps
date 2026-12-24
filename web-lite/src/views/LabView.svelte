<script lang="ts">
  import { untrack } from 'svelte';
  import { api } from '../lib/api';
  import { store } from '../lib/store.svelte';
  import ApiKeyPromptCard from '../components/visual/ApiKeyPromptCard.svelte';
  import type {
    AlphaLiveProgress,
    AlphaWarehouseStatus,
    PostFreezeReadiness,
    ShadowV2Report
  } from '../lib/types';

  let loading = $state(false);
  let liveProgress = $state<AlphaLiveProgress | null>(null);
  let warehouse = $state<AlphaWarehouseStatus | null>(null);
  let shadowV2 = $state<ShadowV2Report | null>(null);
  let postFreeze = $state<PostFreezeReadiness | null>(null);
  let labSeq = 0;

  async function loadLab() {
    const seq = ++labSeq;
    const currentCfg = { baseUrl: store.settings.baseUrl, apiKey: store.settings.apiKey };
    loading = true;
    try {
      const res = await api.labBundle(currentCfg);
      if (seq !== labSeq) return;
      liveProgress = res.liveProgress;
      warehouse = res.warehouse;
      shadowV2 = res.shadowV2;
      postFreeze = res.postFreeze;
    } finally {
      if (seq === labSeq) loading = false;
    }
  }

  $effect(() => {
    if (!store.hydrated) return;
    void store.settings.baseUrl;
    void store.settings.apiKey;
    untrack(() => {
      void loadLab();
    });
  });

  const sbCron = $derived(warehouse?.stockbit_cron_session ?? null);
  const sbHealthy = $derived(Boolean(sbCron && sbCron.configured && sbCron.refreshValid && !sbCron.needsRenewalSoon));
  const t1 = $derived(liveProgress?.target_1_pillar_calibration ?? null);
  const t2 = $derived(liveProgress?.target_2_decision_edge ?? null);

  const engineBars = $derived.by(() => {
    const entries = shadowV2?.headToHeadLive ?? {};
    const keys = [
      { id: 'v1_frozen', label: 'v1 Frozen' },
      { id: 'rule_v1_2', label: 'Rule v1.2' },
      { id: 'ml_shadow_v2_1', label: 'ML v2.1' },
      { id: 'hybrid_70ml_30v1_2', label: 'Hybrid' }
    ];
    return keys.map((k) => {
      const e = entries[k.id];
      const ic = e?.meanRankIc ?? 0;
      const barW = Math.min(100, Math.max(6, Math.round((Math.abs(ic) / 0.15) * 100)));
      return { ...k, ic, barW, rows: e?.matureRows ?? 0 };
    });
  });

  const pfMeta = $derived.by(() => {
    if (!postFreeze) return null;
    const passed = postFreeze.promotionChecks.filter((c) => c.passed).length;
    const total = Math.max(1, postFreeze.promotionChecks.length);
    const mlv3 = postFreeze.mlV3WarehouseReadiness ?? null;
    const cov = mlv3?.coverageDays;
    const bars = mlv3
      ? [
          {
            label: 'Broker & Asing',
            cur: Math.max(cov?.brokerFlow ?? 0, cov?.foreignFlow ?? 0),
            tgt: mlv3.minTradingDaysRequired,
            color: 'var(--info)'
          },
          {
            label: 'ARA/ARB',
            cur: cov?.marketExtremes ?? 0,
            tgt: mlv3.minTradingDaysRequired,
            color: 'var(--warn)'
          },
          {
            label: 'Fundamental',
            cur: cov?.fundamentals ?? 0,
            tgt: mlv3.minFundamentalDaysRequired,
            color: 'var(--bull)'
          },
          {
            label: 'Sampel Matang',
            cur: mlv3.matureMlShadowRows,
            tgt: mlv3.minMatureSamplesRequired,
            color: 'var(--info)'
          }
        ].map((b) => ({ ...b, pct: Math.min(100, Math.round((b.cur / Math.max(1, b.tgt)) * 100)) }))
      : [];
    return { passed, total, mlv3, bars };
  });

  const needsAuth = $derived(!loading && !liveProgress && !shadowV2 && !postFreeze);

  function shortCheckLabel(id: string, fallback: string): string {
    if (id === 'v1_freeze_mature') return 'v1 Freeze Matang';
    if (id === 'shadow_v2_sample_gate') return 'Hybrid Top-Alpha';
    if (id === 'hybrid_beats_v1_rank_ic') return 'Hybrid IC > v1';
    if (id === 'rule_v1_2_non_negative_ic') return 'Rule v1.2 IC ≥ 0';
    return fallback.slice(0, 22);
  }
</script>

<div class="space-y-3 pb-4">
  <div class="flex items-center justify-between">
    <div class="flex items-center gap-2">
      <h2 class="text-[16px] font-extrabold">Lab Kuantitatif</h2>
      {#if liveProgress?.contract_version}
        <span class="mono pill pill-warn !text-[10px]">{liveProgress.contract_version}</span>
      {/if}
    </div>
    <button type="button" onclick={loadLab} disabled={loading} class="pill pill-info cursor-pointer">
      {loading ? 'Memuat...' : 'Refresh'}
    </button>
  </div>

  {#if loading && !liveProgress && !postFreeze}
    <div class="space-y-2.5">
      <div class="skeleton h-28 w-full"></div>
      <div class="skeleton h-32 w-full"></div>
      <div class="skeleton h-36 w-full"></div>
    </div>
  {:else if needsAuth}
    <ApiKeyPromptCard onConnected={() => void loadLab()} />
  {/if}

  {#if sbCron}
    <div class="surface-card flex items-center justify-between px-3 py-2 text-[12px]">
      <span class="font-bold {sbHealthy ? 'text-[var(--bull)]' : 'text-[var(--warn)]'}">
        {sbHealthy ? '● Stockbit Server Sehat' : !sbCron.refreshValid ? '▲ Token Stockbit Expired' : '▲ Token Sisa < 36j'}
      </span>
      {#if sbCron.refreshRemainingHours != null}
        <span class="mono text-[11px] font-bold text-[var(--text-secondary)]">
          {sbCron.refreshRemainingHours >= 24
            ? `${Math.floor(sbCron.refreshRemainingHours / 24)}h ${Math.floor(sbCron.refreshRemainingHours % 24)}j`
            : `${Math.round(sbCron.refreshRemainingHours)}j`}
        </span>
      {/if}
    </div>
  {/if}

  {#if liveProgress}
    <section class="surface-card p-3 space-y-2.5">
      {#if t1}
        <div class="space-y-1">
          <div class="flex justify-between text-[11px] font-bold">
            <span>T1 Kalibrasi Pilar</span>
            <span class="mono text-[var(--info)]">{t1.effective_mature}/{t1.goal_effective_n}</span>
          </div>
          <div class="h-2 w-full overflow-hidden rounded-full bg-[var(--bg-subtle)]">
            <div class="h-full rounded-full bg-[var(--info)]" style="width:{Math.min(100, t1.pct_complete)}%"></div>
          </div>
        </div>
      {/if}
      {#if t2}
        <div class="space-y-1">
          <div class="flex justify-between text-[11px] font-bold">
            <span>T2 BUY/ACCUM</span>
            <span class="mono text-[var(--bull)]">{t2.effective_mature}/{t2.goal_effective_n}</span>
          </div>
          <div class="h-2 w-full overflow-hidden rounded-full bg-[var(--bg-subtle)]">
            <div class="h-full rounded-full bg-[var(--bull)]" style="width:{Math.min(100, t2.pct_complete)}%"></div>
          </div>
        </div>
      {/if}

      {#if warehouse}
        <div class="grid grid-cols-3 gap-1.5 pt-1 text-center">
          <div class="surface-inset py-1.5">
            <div class="mono text-[13px] font-bold">{warehouse.broker_flow_rows}</div>
            <div class="text-[9.5px] text-[var(--text-muted)]">Broker</div>
          </div>
          <div class="surface-inset py-1.5">
            <div class="mono text-[13px] font-bold text-[var(--bull)]">{warehouse.foreign_flow_rows}</div>
            <div class="text-[9.5px] text-[var(--text-muted)]">Asing</div>
          </div>
          <div class="surface-inset py-1.5">
            <div class="mono text-[13px] font-bold text-[var(--warn)]">{warehouse.fca_flagged_count}</div>
            <div class="text-[9.5px] text-[var(--text-muted)]">FCA</div>
          </div>
        </div>
      {/if}
    </section>
  {/if}

  {#if shadowV2}
    <section class="surface-card p-3 space-y-2.5">
      <div class="flex items-center justify-between">
        <span class="text-[13px] font-extrabold">Shadow v2 · 4 Engine</span>
        <span class="mono pill pill-muted !text-[10px]">{shadowV2.primaryExitRule ?? 'HOLD 20D'}</span>
      </div>
      <div class="space-y-2">
        {#each engineBars as eng}
          <div class="space-y-1">
            <div class="flex items-center justify-between text-[11px]">
              <span class="font-bold text-[var(--text-secondary)]">{eng.label}</span>
              <span class="mono font-bold {eng.ic >= 0 ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
                IC {eng.ic >= 0 ? '+' : ''}{eng.ic.toFixed(3)} · N={eng.rows}
              </span>
            </div>
            <div class="h-1.5 w-full overflow-hidden rounded-full bg-[var(--bg-subtle)]">
              <div
                class="h-full rounded-full"
                style="width:{eng.barW}%;background:{eng.ic >= 0 ? 'var(--bull)' : 'var(--bear)'}"
              ></div>
            </div>
          </div>
        {/each}
      </div>
    </section>
  {/if}

  {#if postFreeze && pfMeta}
    <section class="surface-card p-3 space-y-2.5">
      <div class="flex items-center justify-between">
        <span class="text-[13px] font-extrabold">Post-Freeze ({pfMeta.passed}/{pfMeta.total})</span>
        <span class="mono pill {postFreeze.readyForPostFreezePromotion ? 'pill-bull' : 'pill-warn'}">
          {postFreeze.readyForPostFreezePromotion ? 'SIAP' : 'TAHAP UJI'}
        </span>
      </div>

      <div class="grid grid-cols-2 gap-1.5">
        {#each postFreeze.promotionChecks as chk}
          <div class="surface-inset flex items-center justify-between px-2.5 py-1.5 text-[11px]">
            <span class="truncate font-semibold">{shortCheckLabel(chk.id, chk.label)}</span>
            <span class="font-bold {chk.passed ? 'text-[var(--bull)]' : 'text-[var(--text-muted)]'}">
              {chk.passed ? '✓' : '○'}
            </span>
          </div>
        {/each}
      </div>

      {#if pfMeta.mlv3}
        <div class="border-t border-[var(--border-hairline)] pt-2.5 space-y-2">
          <div class="flex items-center justify-between text-[11px]">
            <span class="font-bold">ML v3 Warehouse ({pfMeta.mlv3.featureCount} Fitur)</span>
            <span class="mono pill {pfMeta.mlv3.readyToTrain ? 'pill-bull' : 'pill-info'} !text-[10px]">
              {pfMeta.mlv3.readyToTrain ? 'SIAP' : `H-${pfMeta.mlv3.estimatedTradingDaysRemaining}`}
            </span>
          </div>
          {#each pfMeta.bars as b}
            <div class="space-y-0.5">
              <div class="mono flex justify-between text-[10.5px]">
                <span class="text-[var(--text-secondary)]">{b.label}</span>
                <span>{b.cur}/{b.tgt}</span>
              </div>
              <div class="h-1.5 w-full overflow-hidden rounded-full bg-[var(--bg-subtle)]">
                <div class="h-full rounded-full" style="width:{b.pct}%;background:{b.color}"></div>
              </div>
            </div>
          {/each}
        </div>
      {/if}
    </section>
  {/if}
</div>
