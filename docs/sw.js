const CACHE_NAME = 'billsnap-v1';
const ASSETS = [
  './',
  'index.html',
  'styles.css',
  'app.js',
  'manifest.webmanifest',
  'icon.svg',
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(ASSETS))
  );
  self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))
    )
  );
  self.clients.claim();
});

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);

  // Same-origin: cache-first, falling back to network and caching on the fly.
  if (url.origin === self.location.origin) {
    event.respondWith(
      caches.match(req).then((cached) =>
        cached ||
        fetch(req).then((res) => {
          if (res.ok) {
            const clone = res.clone();
            caches.open(CACHE_NAME).then((c) => c.put(req, clone));
          }
          return res;
        }).catch(() => cached)
      )
    );
    return;
  }

  // CDN (Tesseract, language data): cache in background for offline use.
  if (/tesseract|jsdelivr|unpkg|cdn/.test(url.host)) {
    event.respondWith(
      caches.match(req).then((cached) => {
        const net = fetch(req).then((res) => {
          if (res.ok) {
            const clone = res.clone();
            caches.open(CACHE_NAME).then((c) => c.put(req, clone));
          }
          return res;
        }).catch(() => cached);
        return cached || net;
      })
    );
  }
});

// Clicking a notification opens / focuses the app.
self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  event.waitUntil((async () => {
    const clientsArr = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    const target = clientsArr.find((c) => new URL(c.url).pathname.endsWith('/') || c.url.includes('index.html'));
    if (target) {
      target.focus();
    } else if (self.clients.openWindow) {
      await self.clients.openWindow('./');
    }
  })());
});

// Periodic background sync (Chrome Android PWA only).
self.addEventListener('periodicsync', (event) => {
  if (event.tag !== 'bill-check') return;
  event.waitUntil(checkBillsAndNotify());
});

async function checkBillsAndNotify() {
  // Reach into localStorage via a client, since SW has no direct access.
  const clients = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
  for (const client of clients) {
    client.postMessage({ type: 'CHECK_BILLS' });
  }
  // If no clients: we can't read localStorage. Best-effort only; user needs to open the app.
}
