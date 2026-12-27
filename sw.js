// Network-first: always try the latest version from GitHub, fall back to the cached copy offline.
const CACHE = 'second-brain-v6';
self.addEventListener('install', e => { self.skipWaiting(); e.waitUntil(caches.open(CACHE).then(c => c.addAll(['./', './index.html', './manifest.webmanifest', './icon-192.png', './logo.svg', './notify/badge.png', './notify/n-namaz.png', './notify/n-check.png', './notify/n-meet.png', './notify/n-bell.png', './notify/n-food.png']).catch(() => {}))); });
self.addEventListener('activate', e => e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k.startsWith('second-brain-') && k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim())));
self.addEventListener('fetch', e => {
  const req = e.request;
  if (req.method !== 'GET' || new URL(req.url).origin !== self.location.origin) return;
  // the app page itself always asks GitHub "has this changed?" (no 10-minute browser cache), so updates show on the next open
  const page = req.mode === 'navigate' || /\/(index\.html)?$/.test(new URL(req.url).pathname);
  e.respondWith((page ? fetch(req.url, { cache: 'no-cache', credentials: 'same-origin' }) : fetch(req)).then(res => { const copy = res.clone(); caches.open(CACHE).then(c => c.put(req, copy)); return res; })
    .catch(() => caches.match(req).then(r => r || caches.match('./index.html'))));
});

// ---------- Reminders ----------
// The push carries no content: it just wakes this worker, which asks the sign-in helper what is due right now.
const WORKER = 'https://secondbrainauth.ua201386.workers.dev';
const PUSH_CACHE = 'sb-push';
// How each kind of reminder looks: picture on the right, vibration pattern (the status-bar badge is the same for all)
const LOOK = {
  namaz: { icon: 'notify/n-namaz.png', vibrate: [300, 120, 300] },
  check: { icon: 'notify/n-check.png', vibrate: [150] },
  office: { icon: 'notify/n-check.png', vibrate: [150] },
  meet: { icon: 'notify/n-meet.png', vibrate: [90, 60, 90, 60, 90] },
  todo: { icon: 'notify/n-bell.png', vibrate: [200, 100, 200] },
  food: { icon: 'notify/n-food.png', vibrate: [200, 100, 200] },
};
const look = k => LOOK[k] || { icon: 'notify/n-bell.png', vibrate: [150] };
const BADGE = 'notify/badge.png';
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
  // a quiz or assignment ticked Done on an earlier notification: stay quiet until the app is next open and tells the helper
  const ticked = (await pushGet('tdone', [])).map(s => String(s).split('|')[0]);
  const isStudy = x => /^st-/.test(x.tid || '');
  const fresh = items.filter(x => !shown.includes(x.id) && !(isStudy(x) && ticked.includes(x.tid)));
  if (!items.length) return self.registration.showNotification('Second Brain', { body: 'You have a reminder. Tap to open the app.', icon: look('').icon, badge: BADGE, tag: 'sb-generic' });
  for (const x of fresh) {
    await self.registration.showNotification(x.title, {
      body: x.body, icon: look(x.kind).icon, badge: BADGE, vibrate: look(x.kind).vibrate, tag: x.id, renotify: true,
      requireInteraction: !!x.sticky, timestamp: x.at || Date.now(),
      data: { url: isStudy(x) ? './#study' : x.url || './#home', join: x.join || '', kind: x.kind || '', prayer: x.prayer || '', date: x.date || '', tid: x.tid || '' },
      actions: x.kind === 'todo' && x.tid ? [{ action: 'tdone', title: 'Done' }, { action: 'snooze', title: 'Snooze 1 hr' }]
        : x.kind === 'food' ? [{ action: 'open', title: 'Log food' }, { action: 'snooze', title: 'Snooze 1 hr' }]
        : x.kind === 'namaz' && x.prayer ? [{ action: 'masjid', title: 'Masjid' }, { action: 'home', title: 'Home' }]
        : x.kind === 'check' && x.join ? [{ action: 'join', title: 'Open chat' }, { action: 'open', title: 'Open app' }]
        : x.join ? [{ action: 'join', title: 'Join' }, { action: 'open', title: 'Open app' }] : [],
    });
  }
  await pushSet('shown', [...shown, ...fresh.map(x => x.id)].slice(-300));
})()));

self.addEventListener('notificationclick', e => {
  e.notification.close();
  const d = e.notification.data || {};
  e.waitUntil((async () => {
    if (e.action === 'join' && d.join) return self.clients.openWindow(d.join);
    // personal to-do: Done is noted here and picked up next time the app is open; Snooze asks for the same reminder in an hour
    if (e.action === 'tdone' && d.tid) {
      await pushSet('tdone', [...await pushGet('tdone', []), d.tid + '|' + d.date].slice(-100));
      (await self.clients.matchAll({ type: 'window', includeUncontrolled: true })).forEach(c => c.postMessage({ sb: 'tdone' }));
      return;
    }
    if (e.action === 'snooze' && (d.tid || d.kind === 'food')) {
      const id = await pushGet('id', '');
      try { await fetch(WORKER + '/push/snooze', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ id, tid: d.tid || ('food-' + d.date), date: d.date, kind: d.kind || 'todo', url: d.url || '', title: e.notification.title, body: e.notification.body || '', at: Date.now() + 3600000 }) }); } catch (err) { /* offline */ }
      return;
    }
    // a check-in reminder: tapping the card opens the app (My Day); only the "Open chat" button opens the chat
    // namaz: Masjid / Home buttons open the app, which marks that prayer for that day
    const pray = (e.action === 'masjid' || e.action === 'home') && d.prayer ? '?pray=' + encodeURIComponent(d.prayer + '.' + e.action + '.' + d.date) : '';
    const url = new URL(pray ? pray + '#habits' : d.url || './#home', self.registration.scope).href;
    const wins = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    const w = wins.find(c => c.url.startsWith(self.registration.scope));
    if (w) { await w.focus(); try { await w.navigate(url); } catch (err) { /* keep the current page */ } return; }
    return self.clients.openWindow(url);
  })());
});
