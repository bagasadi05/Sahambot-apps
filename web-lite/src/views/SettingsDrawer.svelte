<script lang="ts">
  import { api, DEFAULT_BASE_URL } from '../lib/api';
  import { buildBackupJsonV3, parseBackupJsonV3 } from '../lib/backup';
  import { store } from '../lib/store.svelte';

  let baseUrl = $state(store.settings.baseUrl || DEFAULT_BASE_URL);
  let apiKey = $state(store.settings.apiKey);
  let capitalIdr = $state(String(store.settings.capitalIdr));
  let riskPct = $state(String(store.settings.riskPct));
  let pingResult = $state<string | null>(null);
  let pinging = $state(false);

  $effect(() => {
    if (store.settingsOpen && store.hydrated) {
      baseUrl = store.settings.baseUrl || DEFAULT_BASE_URL;
      apiKey = store.settings.apiKey;
      capitalIdr = String(store.settings.capitalIdr);
      riskPct = String(store.settings.riskPct);
      pingResult = null;
    }
  });

  async function save() {
    await store.updateSettings({
      baseUrl: baseUrl.trim() || DEFAULT_BASE_URL,
      apiKey: apiKey.trim(),
      capitalIdr: Math.max(100_000, Number(capitalIdr) || 10_000_000),
      riskPct: Math.max(0.25, Math.min(5, Number(riskPct) || 1))
    });
    store.notify('Pengaturan disimpan');
    store.settingsOpen = false;
  }

  async function testServer() {
    pinging = true;
    pingResult = null;
    const t0 = performance.now();
    try {
      const h = await api.health({ baseUrl, apiKey });
      const ms = Math.round(performance.now() - t0);
      pingResult = `OK · ${ms}ms · Umum & ${h.syariahCount ?? 242} Syariah`;
    } catch (err) {
      pingResult = err instanceof Error ? err.message : 'Gagal konek';
    } finally {
      pinging = false;
    }
  }

  function exportBackup() {
    const json = buildBackupJsonV3({
      positions: store.positions,
      realized: store.realized,
      alarms: store.alarms,
      watchlist: store.watchlist,
      settings: store.settings
    });
    const blob = new Blob([json], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `sahambot-backup-${new Date().toISOString().slice(0, 10)}.json`;
    a.click();
    URL.revokeObjectURL(url);
    store.notify('Backup JSON diekspor');
  }

  async function importBackup(e: Event) {
    const input = e.currentTarget as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;
    try {
      const text = await file.text();
      const parsed = parseBackupJsonV3(text, store.settings);
      await store.applyBackup(parsed);
      baseUrl = store.settings.baseUrl;
      capitalIdr = String(store.settings.capitalIdr);
      riskPct = String(store.settings.riskPct);
      store.notify(`Dipulihkan: ${parsed.positions.length} posisi`);
    } catch {
      store.notify('File backup JSON tidak valid');
    } finally {
      input.value = '';
    }
  }
</script>

{#if store.settingsOpen}
  <div class="fixed inset-0 z-50 flex justify-end bg-black/60" role="dialog" aria-modal="true">
    <div class="flex h-full w-full max-w-sm flex-col bg-[var(--bg-surface)] border-l border-[var(--border-hairline)] p-4 overflow-y-auto space-y-4">
      <div class="flex items-center justify-between">
        <span class="text-[15px] font-extrabold">Pengaturan</span>
        <button type="button" onclick={() => (store.settingsOpen = false)} class="px-2 text-sm font-bold text-[var(--text-muted)]">✕</button>
      </div>

      <div class="space-y-2.5">
        <label class="block space-y-1">
          <span class="text-[11px] font-bold text-[var(--text-secondary)]">Server Fly.io</span>
          <input
            type="url"
            bind:value={baseUrl}
            class="mono w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-elevated)] px-3 py-2 text-[12px]"
          />
        </label>

        <label class="block space-y-1">
          <span class="text-[11px] font-bold text-[var(--text-secondary)]">API Key Server (X-API-Key)</span>
          <input
            type="password"
            bind:value={apiKey}
            placeholder="Opsional untuk endpoint privat"
            class="mono w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-elevated)] px-3 py-2 text-[12px]"
          />
        </label>

        <div class="flex items-center justify-between gap-2">
          <button type="button" onclick={testServer} disabled={pinging} class="pill pill-info h-8 px-3 cursor-pointer">
            {pinging ? 'Ping...' : 'Tes Koneksi'}
          </button>
          {#if pingResult}
            <span class="mono text-[11px] font-bold {pingResult.startsWith('OK') ? 'text-[var(--bull)]' : 'text-[var(--bear)]'}">
              {pingResult}
            </span>
          {/if}
        </div>
      </div>

      <div class="grid grid-cols-2 gap-2.5">
        <label class="block space-y-1">
          <span class="text-[11px] font-bold text-[var(--text-secondary)]">Modal (Rp)</span>
          <input
            type="number"
            bind:value={capitalIdr}
            class="mono w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-elevated)] px-3 py-2 text-[12px]"
          />
        </label>
        <label class="block space-y-1">
          <span class="text-[11px] font-bold text-[var(--text-secondary)]">Risiko / Trade (%)</span>
          <input
            type="number"
            step="0.25"
            bind:value={riskPct}
            class="mono w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-elevated)] px-3 py-2 text-[12px]"
          />
        </label>
      </div>

      <!-- Market Universe Switch -->
      <div class="flex items-center justify-between surface-inset p-2.5">
        <span class="text-[12px] font-bold">Mode Pasar</span>
        <div class="flex gap-1">
          <button
            type="button"
            onclick={() => store.updateSettings({ syariahOnly: false })}
            class="pill cursor-pointer {!store.settings.syariahOnly ? 'pill-info' : 'pill-muted'}"
          >
            Umum
          </button>
          <button
            type="button"
            onclick={() => store.updateSettings({ syariahOnly: true })}
            class="pill cursor-pointer {store.settings.syariahOnly ? 'pill-bull' : 'pill-muted'}"
          >
            Syariah
          </button>
        </div>
      </div>

      <!-- Theme Switch -->
      <div class="flex items-center justify-between surface-inset p-2.5">
        <span class="text-[12px] font-bold">Tema</span>
        <div class="flex gap-1">
          <button
            type="button"
            onclick={() => store.updateSettings({ theme: 'dark' })}
            class="pill cursor-pointer {store.settings.theme === 'dark' ? 'pill-info' : 'pill-muted'}"
          >
            Gelap
          </button>
          <button
            type="button"
            onclick={() => store.updateSettings({ theme: 'light' })}
            class="pill cursor-pointer {store.settings.theme === 'light' ? 'pill-info' : 'pill-muted'}"
          >
            Terang
          </button>
        </div>
      </div>

      <!-- Notifications & Background Web Push -->
      <div class="surface-inset p-3 space-y-2">
        <div class="flex items-center justify-between">
          <span class="text-[12px] font-bold">Notifikasi & Push</span>
          <span
            class="pill !text-[10px] {store.pushSubscribed
              ? 'pill-bull'
              : store.notifPermission === 'granted'
                ? 'pill-info'
                : store.notifPermission === 'denied'
                  ? 'pill-bear'
                  : 'pill-muted'}"
          >
            {store.pushSubscribed
              ? 'Push Aktif'
              : store.notifPermission === 'granted'
                ? 'OS Aktif'
                : store.notifPermission === 'denied'
                  ? 'Diblokir'
                  : 'Nonaktif'}
          </span>
        </div>
        <div class="grid grid-cols-2 gap-2">
          {#if store.pushSubscribed}
            <button
              type="button"
              onclick={() => store.disablePushNotifications()}
              class="rounded-lg bg-[var(--bg-subtle)] py-2 text-[12px] font-bold cursor-pointer"
            >
              Matikan Push
            </button>
          {:else}
            <button
              type="button"
              onclick={() => store.enableNotifications()}
              class="rounded-lg bg-[var(--info-bg)] text-[var(--info)] py-2 text-[12px] font-bold cursor-pointer"
            >
              Aktifkan Push
            </button>
          {/if}
          <button
            type="button"
            onclick={() => store.testNotifications()}
            class="rounded-lg bg-[var(--bg-subtle)] py-2 text-[12px] font-bold cursor-pointer"
          >
            Tes Notif
          </button>
        </div>
      </div>

      <!-- Backup Compatible v23.16 -->
      <div class="surface-inset p-3 space-y-2">
        <div class="text-[11px] font-bold text-[var(--text-secondary)]">Backup Portofolio (Kompatibel v23.16)</div>
        <div class="grid grid-cols-2 gap-2">
          <button type="button" onclick={exportBackup} class="rounded-lg bg-[var(--bg-subtle)] py-2 text-[12px] font-bold cursor-pointer">
            Ekspor JSON
          </button>
          <label class="flex cursor-pointer items-center justify-center rounded-lg bg-[var(--bg-subtle)] py-2 text-[12px] font-bold">
            Impor JSON
            <input type="file" accept="application/json" onchange={importBackup} class="hidden" />
          </label>
        </div>
      </div>

      <button
        type="button"
        onclick={save}
        class="mt-auto w-full rounded-xl bg-[var(--bull)] py-2.5 text-[13px] font-extrabold text-[#04110b]"
      >
        Simpan
      </button>
    </div>
  </div>
{/if}
