const cacheName = 'lifeos-public-v1';
const offlinePage = '/offline.html';
const offlineStyles = '/offline.css';

self.addEventListener('install', (event) => {
  const assets = [offlinePage, offlineStyles].map((url) => new Request(url, { credentials: 'omit', cache: 'reload' }));
  event.waitUntil(caches.open(cacheName).then((cache) => cache.addAll(assets)));
});

self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    const keys = await caches.keys();
    await Promise.all(keys.filter((key) => key.startsWith('lifeos-public-') && key !== cacheName)
      .map((key) => caches.delete(key)));
    await self.clients.claim();
  })());
});

self.addEventListener('fetch', (event) => {
  const url = new URL(event.request.url);
  if (event.request.method !== 'GET' || url.origin !== self.location.origin) return;
  if (event.request.mode === 'navigate' && ['/', '/app', '/app/'].includes(url.pathname)) {
    event.respondWith(fetch(event.request).catch(async () =>
      await caches.match(offlinePage, { cacheName }) ?? Response.error()));
  } else if (url.pathname === offlineStyles) {
    event.respondWith(caches.match(offlineStyles, { cacheName }).then((cached) => cached ?? fetch(event.request)));
  }
});
