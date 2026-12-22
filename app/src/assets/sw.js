/* Pemutar Lagu: cache offline. Naikkan VERSI setiap kali index.html diganti. */
const VERSI = 'pemutar-lagu-v12';
const INTI = ['./', './index.html', './manifest.webmanifest', './sw.js'];
self.addEventListener('install', e => {
  e.waitUntil(caches.open(VERSI).then(c => c.addAll(INTI)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== VERSI).map(k => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener('fetch', e => {
  const r = e.request;
  if (r.method !== 'GET') return;
  if (new URL(r.url).pathname.indexOf('/api/') === 0) return;
  e.respondWith(caches.match(r, { ignoreSearch: true }).then(hit => hit || fetch(r).then(res => {
    if (res && (res.ok || res.type === 'opaque')) { const cp = res.clone(); caches.open(VERSI).then(c => c.put(r, cp)); }
    return res;
  }).catch(() => caches.match('./index.html'))));
});
