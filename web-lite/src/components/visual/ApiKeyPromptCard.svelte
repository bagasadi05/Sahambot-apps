<script lang="ts">
  import { store } from '../../lib/store.svelte';

  interface Props {
    onConnected: () => void;
  }

  let { onConnected }: Props = $props();
  let keyInput = $state(store.settings.apiKey);
  let saving = $state(false);

  async function submit() {
    const k = keyInput.trim();
    if (!k) return;
    saving = true;
    try {
      await store.updateSettings({ apiKey: k });
      store.notify('API Key tersimpan · memuat data...');
      onConnected();
    } finally {
      saving = false;
    }
  }
</script>

<div class="surface-card p-4 space-y-3">
  <div class="flex items-center justify-between">
    <div class="flex items-center gap-2">
      <span class="flex h-8 w-8 items-center justify-center rounded-xl bg-[var(--warn-bg)] text-[var(--warn)]">
        <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2">
          <path d="M21 2l-2 2m-7.61 7.61a5.5 5.5 0 1 1-7.778 7.778 5.5 5.5 0 0 1 7.777-7.777zm0 0L15.5 7.5m0 0l3 3L22 7l-3-3m-3.5 3.5L19 4" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
      </span>
      <div>
        <div class="text-[13px] font-extrabold">Kunci Server Fly.io</div>
        <div class="mono text-[10.5px] text-[var(--text-muted)]">{store.settings.baseUrl.replace(/^https?:\/\//, '')}</div>
      </div>
    </div>
    <span class="pill pill-warn">401</span>
  </div>

  <div class="flex gap-2">
    <input
      type="password"
      bind:value={keyInput}
      placeholder="Tempel X-API-Key server..."
      onkeydown={(e) => {
        if (e.key === 'Enter') void submit();
      }}
      class="mono flex-1 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-elevated)] px-3 py-2 text-[12px] focus:border-[var(--info)] focus:outline-none"
    />
    <button
      type="button"
      onclick={submit}
      disabled={saving || !keyInput.trim()}
      class="rounded-xl bg-[var(--bull)] px-3.5 py-2 text-[12px] font-extrabold text-[#04110b] disabled:opacity-40 cursor-pointer"
    >
      Hubungkan
    </button>
  </div>
</div>
