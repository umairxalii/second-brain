// Network-first: always try the latest version from GitHub, fall back to the cached copy offline.
const CACHE = 'second-brain-v3';
self.addEventListener('install', e => { self.skipWaiting(); e.waitUntil(caches.open(CACHE).then(c => c.addAll(['./', './index.html', './manifest.webmanifest', './icon-192.png', './logo.svg']).catch(() => {}))); });
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));
self.addEventListener('fetch', e => {
  const req = e.request;
  if (req.method !== 'GET' || new URL(req.url).origin !== self.location.origin) return;
  e.respondWith(fetch(req).then(res => { const copy = res.clone(); caches.open(CACHE).then(c => c.put(req, copy)); return res; })
    .catch(() => caches.match(req).then(r => r || caches.match('./index.html'))));
});

// ---------- Reminders ----------
// The push carries no content: it just wakes this worker, which asks the sign-in helper what is due right now.
const WORKER = 'https://secondbrainauth.ua201386.workers.dev';
const PUSH_CACHE = 'sb-push';
async function pushGet(k, d) { try { const r = await (await caches.open(PUSH_CACHE)).match('/__' + k); return r ? await r.json() : d; } catch (e) { return d; } }
async function pushSet(k, v) { await (await caches.open(PUSH_CACHE)).put('/__' + k, new Response(JSON.stringify(v))); }

self.addEventListener('push', e => e.waitUntil((async () => {
  const id = await pushGet('id', '');
  let items = [];
  try {
    const r = await fetch(WORKER + '/push/due', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ id }) });
    items = (await r.json()).items || [];
  } catch (err) { /* offline: fall through to the generic reminder */ }
  const shown = await pushGet('shown', []);
  const fresh = items.filter(x => !shown.includes(x.id));
  if (!items.length) return self.registration.showNotification('Second Brain', { body: 'You have a reminder. Open the app to see it.', icon: 'icon-192.png', badge: 'icon-192.png', tag: 'sb-generic' });
  for (const x of fresh) {
    await self.registration.showNotification(x.title, {
      body: x.body, icon: 'icon-192.png', badge: 'icon-192.png', tag: x.id, renotify: true,
      requireInteraction: !!x.sticky, timestamp: Date.now(),
      data: { url: x.url || './#home', join: x.join || '' },
      actions: x.join ? [{ action: 'join', title: 'Join' }, { action: 'open', title: 'Open app' }] : [],
    });
  }
  await pushSet('shown', [...shown, ...fresh.map(x => x.id)].slice(-300));
})()));

self.addEventListener('notificationclick', e => {
  e.notification.close();
  const d = e.notification.data || {};
  e.waitUntil((async () => {
    if (e.action === 'join' && d.join) return self.clients.openWindow(d.join);
    const url = new URL(d.url || './#home', self.registration.scope).href;
    const wins = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    const w = wins.find(c => c.url.startsWith(self.registration.scope));
    if (w) { await w.focus(); try { await w.navigate(url); } catch (err) { /* keep the current page */ } return; }
    return self.clients.openWindow(url);
  })());
});
