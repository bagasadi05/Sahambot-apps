const CACHE_NAME = 'sahambot-lite-shell-v8';
const SHELL_ASSETS = [
  './',
  './index.html',
  './manifest.webmanifest',
  './icon-192.png',
  './icon-512.png',
  './icon.svg'
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(SHELL_ASSETS)).then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) => Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener('push', (event) => {
  let payload = {
    title: 'SahamBot Lite',
    body: 'Ada pembaruan sinyal saham BEI.',
    tag: 'sahambot-push',
    url: './',
    data: {}
  };
  try {
    if (event.data) {
      const parsed = event.data.json();
      if (parsed && typeof parsed === 'object') {
        payload = { ...payload, ...parsed };
      }
    }
  } catch {
    const txt = event.data ? event.data.text() : '';
    if (txt) payload.body = txt;
  }

  event.waitUntil(
    self.registration.showNotification(payload.title, {
      body: payload.body,
      icon: './icon-192.png',
      badge: './icon-192.png',
      tag: payload.tag || 'sahambot-push',
      renotify: true,
      vibrate: [140, 60, 140],
      data: {
        url: payload.url || './',
        ticker: payload.data?.ticker || null,
        targetTab: payload.data?.target_tab || null
      }
    })
  );
});

function resolveSafeTargetUrl(rawUrl) {
  const base = (self.registration && self.registration.scope) || self.location.href;
  try {
    const resolved = new URL(rawUrl || './', base);
    if (resolved.origin === self.location.origin) {
      return resolved.href;
    }
  } catch {
    // fallback to scoped app root
  }
  return new URL('./', base).href;
}

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  const notifData = event.notification.data || {};
  const targetUrl = resolveSafeTargetUrl(notifData.url);

  event.waitUntil(
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((windowClients) => {
      for (const client of windowClients) {
        if ('focus' in client) {
          client.focus();
          if (notifData.ticker) {
            client.postMessage({ type: 'OPEN_TICKER', ticker: notifData.ticker });
          } else if (notifData.targetTab) {
            client.postMessage({ type: 'OPEN_TAB', tab: notifData.targetTab });
          }
          return;
        }
      }
      if (self.clients.openWindow) {
        return self.clients.openWindow(targetUrl);
      }
    })
  );
});

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;
  // Never intercept API/report/admin endpoints — let app SWR IndexedDB handle those
  if (url.pathname.startsWith('/api/') || url.pathname.startsWith('/report/') || url.pathname.startsWith('/health')) {
    return;
  }

  // Network-first for HTML navigations so users always get fresh app builds
  if (req.mode === 'navigate' || url.pathname.endsWith('.html') || url.pathname.endsWith('/lite/')) {
    event.respondWith(
      fetch(req)
        .then((res) => {
          if (res.ok) {
            const clone = res.clone();
            caches.open(CACHE_NAME).then((c) => c.put(req, clone));
          }
          return res;
        })
        .catch(() => caches.match(req).then((r) => r || caches.match('./index.html')))
    );
    return;
  }

  // Cache-first with background refresh for static assets (hashed JS/CSS/PNG)
  event.respondWith(
    caches.match(req).then((cached) => {
      const net = fetch(req)
        .then((res) => {
          if (res.ok) {
            const clone = res.clone();
            caches.open(CACHE_NAME).then((c) => c.put(req, clone));
          }
          return res;
        })
        .catch(() => cached);
      return cached || net;
    })
  );
});
