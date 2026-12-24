import { DEFAULT_BASE_URL, type ApiConfig } from './api';

export type NotifPermission = 'granted' | 'denied' | 'default' | 'unsupported';

export interface NotificationStatus {
  permission: NotifPermission;
  swSupported: boolean;
  pushSupported: boolean;
  subscribed: boolean;
  endpoint: string | null;
}

function normalizeBaseUrl(raw: string): string {
  const trimmed = (raw || DEFAULT_BASE_URL).trim().replace(/\/+$/, '');
  if (!trimmed) return DEFAULT_BASE_URL;
  return /^https?:\/\//i.test(trimmed) ? trimmed : `https://${trimmed}`;
}

function urlBase64ToUint8Array(base64String: string): Uint8Array<ArrayBuffer> {
  const padding = '='.repeat((4 - (base64String.length % 4)) % 4);
  const base64 = (base64String + padding).replace(/-/g, '+').replace(/_/g, '/');
  const raw = atob(base64);
  const buf = new ArrayBuffer(raw.length);
  const output = new Uint8Array(buf);
  for (let i = 0; i < raw.length; i++) {
    output[i] = raw.charCodeAt(i);
  }
  return output;
}

function arrayBufferToBase64Url(buf: ArrayBuffer | null): string {
  if (!buf) return '';
  const bytes = new Uint8Array(buf);
  let bin = '';
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

async function getSwRegistration(): Promise<ServiceWorkerRegistration | null> {
  if (typeof navigator === 'undefined' || !('serviceWorker' in navigator)) return null;
  try {
    const existing = await navigator.serviceWorker.getRegistration();
    if (existing?.active) return existing;
    const ready = await Promise.race([
      navigator.serviceWorker.ready,
      new Promise<null>((resolve) => setTimeout(() => resolve(null), 4000))
    ]);
    return ready ?? existing ?? null;
  } catch {
    return null;
  }
}

export async function getNotificationStatus(): Promise<NotificationStatus> {
  if (typeof window === 'undefined' || !('Notification' in window)) {
    return {
      permission: 'unsupported',
      swSupported: false,
      pushSupported: false,
      subscribed: false,
      endpoint: null
    };
  }
  const permission = Notification.permission as NotifPermission;
  const swSupported = 'serviceWorker' in navigator;
  const pushSupported = swSupported && 'PushManager' in window;
  let subscribed = false;
  let endpoint: string | null = null;
  if (pushSupported) {
    const reg = await getSwRegistration();
    const sub = await reg?.pushManager.getSubscription().catch(() => null);
    if (sub) {
      subscribed = true;
      endpoint = sub.endpoint;
    }
  }
  return { permission, swSupported, pushSupported, subscribed, endpoint };
}

export async function requestOsNotificationPermission(): Promise<NotifPermission> {
  if (typeof window === 'undefined' || !('Notification' in window)) return 'unsupported';
  if (Notification.permission === 'granted') return 'granted';
  try {
    const res = await Notification.requestPermission();
    return res as NotifPermission;
  } catch {
    return Notification.permission as NotifPermission;
  }
}

export async function showLocalNotification(opts: {
  title: string;
  body: string;
  tag?: string;
  ticker?: string;
  url?: string;
}): Promise<boolean> {
  if (typeof window === 'undefined' || !('Notification' in window)) return false;
  if (Notification.permission !== 'granted') return false;

  const payload = {
    body: opts.body,
    icon: './icon-192.png',
    badge: './icon-192.png',
    tag: opts.tag || `sahambot-${Date.now()}`,
    renotify: true,
    vibrate: [140, 60, 140],
    data: {
      ticker: opts.ticker || null,
      url: opts.url || (opts.ticker ? `./?ticker=${encodeURIComponent(opts.ticker)}` : './')
    }
  };

  try {
    const reg = await getSwRegistration();
    if (reg && 'showNotification' in reg) {
      await reg.showNotification(opts.title, payload as NotificationOptions);
      return true;
    }
    new Notification(opts.title, {
      body: opts.body,
      icon: './icon-192.png',
      tag: payload.tag
    });
    return true;
  } catch {
    return false;
  }
}

async function apiPushFetch<T>(cfg: ApiConfig, path: string, init: RequestInit = {}, timeoutMs = 15_000): Promise<T> {
  const base = normalizeBaseUrl(cfg.baseUrl);
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  const headers: Record<string, string> = {
    Accept: 'application/json',
    ...(init.body ? { 'Content-Type': 'application/json' } : {})
  };
  if (cfg.apiKey?.trim()) headers['X-API-Key'] = cfg.apiKey.trim();
  try {
    const res = await fetch(`${base}${path}`, { ...init, headers, signal: controller.signal });
    if (!res.ok) {
      const txt = await res.text().catch(() => '');
      throw new Error(`HTTP ${res.status}${txt ? `: ${txt.slice(0, 100)}` : ''}`);
    }
    return (await res.json()) as T;
  } finally {
    clearTimeout(timer);
  }
}

export async function subscribeWebPush(cfg: ApiConfig): Promise<{ subscribed: boolean; message: string }> {
  const perm = await requestOsNotificationPermission();
  if (perm !== 'granted') {
    return {
      subscribed: false,
      message: perm === 'denied' ? 'Izin notifikasi diblokir browser' : 'Izin notifikasi belum diberikan'
    };
  }

  const reg = await getSwRegistration();
  if (!reg || !('pushManager' in reg)) {
    return { subscribed: false, message: 'Notif OS aktif (browser tidak dukung background push)' };
  }

  try {
    const vapid = await apiPushFetch<{ configured: boolean; publicKey: string }>(
      cfg,
      '/api/push/vapid-public-key'
    );
    if (!vapid.configured || !vapid.publicKey) {
      return { subscribed: false, message: 'Notif OS aktif (VAPID server belum siap)' };
    }

    let sub = await reg.pushManager.getSubscription();
    if (sub) {
      const existingKey = arrayBufferToBase64Url(sub.options?.applicationServerKey ?? null);
      if (existingKey && existingKey !== vapid.publicKey) {
        await sub.unsubscribe().catch(() => {});
        sub = null;
      }
    }
    if (!sub) {
      sub = await reg.pushManager.subscribe({
        userVisibleOnly: true,
        applicationServerKey: urlBase64ToUint8Array(vapid.publicKey)
      });
    }

    const p256dh = arrayBufferToBase64Url(sub.getKey('p256dh'));
    const auth = arrayBufferToBase64Url(sub.getKey('auth'));
    await apiPushFetch(cfg, '/api/push/subscribe', {
      method: 'POST',
      body: JSON.stringify({
        endpoint: sub.endpoint,
        keys: { p256dh, auth },
        userAgent: typeof navigator !== 'undefined' ? navigator.userAgent.slice(0, 180) : ''
      })
    });
    return { subscribed: true, message: 'Notifikasi OS & Background Push aktif!' };
  } catch (err) {
    const msg = err instanceof Error ? err.message : 'Gagal daftar push';
    if (msg.includes('401') || msg.includes('403')) {
      return { subscribed: false, message: 'Notif OS aktif · isi API Key untuk background push' };
    }
    return { subscribed: false, message: `Notif OS aktif (${msg})` };
  }
}

export async function unsubscribeWebPush(cfg: ApiConfig): Promise<void> {
  const reg = await getSwRegistration();
  const sub = await reg?.pushManager.getSubscription().catch(() => null);
  if (!sub) return;
  const endpoint = sub.endpoint;
  await sub.unsubscribe().catch(() => {});
  await apiPushFetch(cfg, '/api/push/unsubscribe', {
    method: 'POST',
    body: JSON.stringify({ endpoint })
  }).catch(() => {});
}

export async function sendServerTestPush(cfg: ApiConfig): Promise<{ sent: number; message: string }> {
  return apiPushFetch<{ sent: number; message: string }>(cfg, '/api/push/test', { method: 'POST' });
}
