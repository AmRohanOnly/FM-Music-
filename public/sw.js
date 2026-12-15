const SHELL_CACHE_PREFIX = 'fm-music-shell-';
const CACHE_NAME = 'fm-music-shell-v3';
const SHELL_ASSETS = [
  '/',
  '/manifest.webmanifest',
  '/icon-180.png',
  '/icon-192.png',
  '/icon-512.png',
  '/app-icon.svg',
];

async function precacheShellAndCoreAssets(cache) {
  await Promise.allSettled(SHELL_ASSETS.map((asset) => cache.add(asset)));
  try {
    const shellResp = await caches.match('/');
    if (!shellResp) return;
    const html = await shellResp.text();
    const assetPaths = new Set();
    const assetRe = /(?:src|href)=["']([^"']*\/assets\/[^"']+\.(?:js|css))["']/g;
    let match;
    while ((match = assetRe.exec(html)) !== null && assetPaths.size < 24) {
      const candidate = match[1];
      if (!candidate) continue;
      try {
        const resolved = new URL(candidate, self.location.origin);
        if (resolved.origin === self.location.origin) {
          assetPaths.add(resolved.pathname);
        }
      } catch {}
    }
    if (assetPaths.size > 0) {
      await Promise.allSettled(Array.from(assetPaths).map((p) => cache.add(p)));
    }
  } catch {
    // Best-effort core asset precaching
  }
}

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches
      .open(CACHE_NAME)
      .then((cache) => precacheShellAndCoreAssets(cache))
      .catch(() => {})
  );
  self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) =>
        Promise.all(
          keys
            .filter((k) => k.startsWith(SHELL_CACHE_PREFIX) && k !== CACHE_NAME)
            .map((k) => caches.delete(k))
        )
      )
      .then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;
  if (req.headers.has('range')) return;
  if (req.destination === 'audio' || req.destination === 'video') return;

  const url = new URL(req.url);
  if (url.protocol !== 'http:' && url.protocol !== 'https:') return;
  if (url.origin !== self.location.origin) return;
  if (url.pathname.startsWith('/api/') || url.pathname.includes('/api/')) return;

  if (req.mode === 'navigate') {
    event.respondWith(
      fetch(req)
        .then((resp) => {
          if (resp && resp.ok && resp.type === 'basic') {
            const copy = resp.clone();
            event.waitUntil(caches.open(CACHE_NAME).then((c) => c.put(req, copy)).catch(() => {}));
          }
          return resp;
        })
        .catch(async () => {
          const exactMatch = await caches.match(req);
          if (exactMatch) return exactMatch;
          const pathMatch = await caches.match(req, { ignoreSearch: true });
          if (pathMatch) return pathMatch;
          const rootMatch = await caches.match('/');
          return rootMatch || Response.error();
        })
    );
    return;
  }

  if (url.pathname.includes('/assets/')) {
    event.respondWith(
      caches.match(req).then((cached) => {
        if (cached) return cached;
        return fetch(req)
          .then((resp) => {
            if (resp && resp.ok && resp.type === 'basic') {
              const copy = resp.clone();
              event.waitUntil(caches.open(CACHE_NAME).then((c) => c.put(req, copy)).catch(() => {}));
            }
            return resp;
          })
          .catch(() => Response.error());
      })
    );
    return;
  }

  if (
    url.pathname.endsWith('.png') ||
    url.pathname.endsWith('.svg') ||
    url.pathname.endsWith('.ico') ||
    url.pathname.endsWith('.webmanifest')
  ) {
    event.respondWith(
      caches.match(req).then((cached) => {
        const netFetch = fetch(req)
          .then((resp) => {
            if (resp && resp.ok && resp.type === 'basic') {
              const copy = resp.clone();
              caches.open(CACHE_NAME).then((c) => c.put(req, copy)).catch(() => {});
            }
            return resp;
          })
          .catch(() => cached || Response.error());
        if (cached) {
          event.waitUntil(netFetch.catch(() => {}));
          return cached;
        }
        return netFetch;
      })
    );
  }
});
