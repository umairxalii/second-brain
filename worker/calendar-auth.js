// Second Brain: Google sign-in helper (Cloudflare Worker)
//
// Lets the calendar stay connected without reconnecting every hour.
// It only swaps Google codes/keys for short-lived access passes.
// It stores nothing. The long-term key is kept only in your own browser.
//
// Setup (Cloudflare dashboard): paste this file as the Worker's code, then add
// a Secret named GOOGLE_CLIENT_SECRET with your Google OAuth client secret.
// For the meeting notetaker & voice dictation, also add a Secret named GEMINI_API_KEY (aistudio.google.com);
// optional GROQ_API_KEY (console.groq.com) works as an automatic fallback, and GEMINI_MODEL overrides the default model.
//
// Reminders (namaz, office, meetings) as notifications, even when the app is closed:
//   1. Create a KV namespace and bind it to this Worker with the variable name PUSH.
//   2. Add a Cron Trigger that runs every minute:  * * * * *
// The Worker creates its own push signing keys and keeps them in that KV store.
// It stores: each device's push address, your reminder settings, jamaat times, the
// title/time/join link of your upcoming meetings, and (so it can check your calendars
// while the app is closed) each connected Google account's long-term key, encrypted
// with a key derived from GOOGLE_CLIENT_SECRET. Nothing else.
//
// Sync between devices (PC, desktop app, phone):
//   Create a D1 database and bind it to this Worker with the variable name SYNC.
// The app encrypts every item on the device before sending it, with a key made from your
// sync code, so this Worker only ever stores scrambled data it cannot read. Attached files
// (chat attachments, notebook sources) are stored the same way, cut into ~900 KB pieces.
//
// Web pages as notebook sources: /fetch/page fetches a public page and returns its readable text,
// because a browser can't read other sites directly. Nothing is stored.
//
// Client connectors (/mcp/<private link>): add the link as a custom connector in another Claude account,
// and Claude there can send tasks and notes into this Second Brain. It can only add, never read.
// Each item is encrypted with a key made from that link (which is never stored here) and waits in the
// SYNC database until the app collects it on its next sync and deletes it. Uses the same SYNC binding.

const GOOGLE_CLIENT_ID = '866829463248-64s5kvv0qnnk26ncgnmqd711fv1tp47m.apps.googleusercontent.com';
const ALLOWED_ORIGINS = ['https://umairxalii.github.io', 'http://localhost:8000'];

export default {
  async fetch(request, env) {
    // The phone widget (a native Android app, so no web Origin) reads today's agenda with its private widget code.
    if (new URL(request.url).pathname === '/widget/today' && request.method === 'POST') return widget(request, env);
    // Client connectors: Claude (in another Claude account) calls this from Anthropic's servers, so there's no web Origin.
    if (new URL(request.url).pathname.startsWith('/mcp/')) return mcp(request, env);
    // Claude checks these before connecting; a plain 404 tells it the connector needs no sign-in (the private link is the key).
    if (new URL(request.url).pathname.startsWith('/.well-known/')) return new Response('Not found', { status: 404 });
    const origin = request.headers.get('Origin') || '';
    if (!ALLOWED_ORIGINS.includes(origin)) return new Response('Forbidden', { status: 403 });

    const cors = {
      'Access-Control-Allow-Origin': origin,
      'Access-Control-Allow-Methods': 'POST, OPTIONS',
      'Access-Control-Allow-Headers': 'content-type',
      'Access-Control-Max-Age': '86400',
      'Vary': 'Origin',
    };
    if (request.method === 'OPTIONS') return new Response(null, { status: 204, headers: cors });
    if (request.method !== 'POST') return reply({ error: 'method_not_allowed' }, 405, cors);
    if (new URL(request.url).pathname === '/transcribe') return transcribe(request, env, cors);
    if (new URL(request.url).pathname.startsWith('/push/')) return push(request, env, cors);
    if (new URL(request.url).pathname.startsWith('/sync/')) return sync(request, env, cors);
    if (new URL(request.url).pathname === '/fetch/page') return fetchPage(request, cors);
    if (!env.GOOGLE_CLIENT_SECRET) return reply({ error: 'server_not_configured', error_description: 'Add the GOOGLE_CLIENT_SECRET secret in Cloudflare.' }, 500, cors);

    let body = {};
    try { body = await request.json(); } catch (e) { /* empty body */ }

    const path = new URL(request.url).pathname;
    let params;
    if (path === '/exchange' && typeof body.code === 'string' && body.code.length < 2048) {
      params = { code: body.code, grant_type: 'authorization_code', redirect_uri: 'postmessage' };
    } else if (path === '/refresh' && typeof body.refresh_token === 'string' && body.refresh_token.length < 2048) {
      params = { refresh_token: body.refresh_token, grant_type: 'refresh_token' };
    } else {
      return reply({ error: 'bad_request' }, 400, cors);
    }

    let g;
    try {
      g = await fetch('https://oauth2.googleapis.com/token', {
        method: 'POST',
        headers: { 'content-type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({ ...params, client_id: GOOGLE_CLIENT_ID, client_secret: env.GOOGLE_CLIENT_SECRET }),
      });
    } catch (e) {
      return reply({ error: 'google_unreachable' }, 502, cors);
    }
    const j = await g.json().catch(() => ({ error: 'bad_google_response' }));
    return reply({
      access_token: j.access_token,
      expires_in: j.expires_in,
      scope: j.scope,
      refresh_token: j.refresh_token,
      error: j.error,
      error_description: j.error_description,
    }, g.status, cors);
  },

  // Runs every minute (Cron Trigger) and sends a push to each PC that has a reminder due this minute.
  async scheduled(event, env, ctx) {
    if (!env.PUSH) return;
    const t = Math.floor((event.scheduledTime || Date.now()) / 60000) * 60000;
    const devs = await loadDevices(env);
    const dead = []; let dirty = false;
    const slot = Math.floor(t / 60000) % 10;
    if (slot === 0) await env.PUSH.put('cron', String(t)); // "last checked" for the app's health card (written every 10 min to stay well inside KV's free write quota)
    await Promise.all(Object.entries(devs).map(async ([id, dev]) => {
      await Promise.all((dev.accounts || []).map((acc, i) => i % 10 === slot ? refreshMeetings(id, acc, env) : null));
      const now = { ...dev, meetings: await meetingsFor(id, dev, env) };
      if (!dueItems(now, t, t + 60000).length) return;
      const status = await sendPush(dev, env);
      dev.lastPush = { at: t, status }; dirty = true;
      if (status === 404 || status === 410) dead.push(id);
    }));
    if (dead.length || dirty) { dead.forEach(id => delete devs[id]); await env.PUSH.put('devices', JSON.stringify(devs)); }
  },
};

// ---------- Reminders (Web Push) ----------
// The push itself carries no content. When it arrives, the app's service worker asks /push/due
// what to show, so nothing needs encrypting and the reminder text never passes through Google's push servers.
const PRAYERS = [['fajr', 'Fajr'], ['dhuhr', 'Dhuhr'], ['asr', 'Asr'], ['maghrib', 'Maghrib'], ['isha', 'Isha']];
const SITE = 'https://umairxalii.github.io/second-brain/';
const VERSION = 7; // shown in the app so it can tell when this code needs re-pasting

async function push(request, env, cors) {
  if (!env.PUSH) return reply({ error: 'push_not_configured', error_description: 'Bind a KV namespace named PUSH to this Worker.' }, 500, cors);
  const path = new URL(request.url).pathname;
  let body = {};
  try { body = await request.json(); } catch (e) { /* empty body */ }
  if (path === '/push/key') { const k = await vapidKeys(env); return reply({ key: k.pub }, 200, cors); }
  if (path === '/push/version') return reply({ v: VERSION, cron: +(await env.PUSH.get('cron')) || 0 }, 200, cors);
  const id = String(body.id || '');
  if (!/^[A-Za-z0-9_-]{20,64}$/.test(id)) return reply({ error: 'bad_request' }, 400, cors);
  const devs = await loadDevices(env);

  if (path === '/push/sync') {
    const sub = body.subscription;
    if (!sub || typeof sub.endpoint !== 'string' || !/^https:\/\//.test(sub.endpoint) || sub.endpoint.length > 1000) return reply({ error: 'bad_request' }, 400, cors);
    const old = devs[id] || {};
    const accounts = await sealAccounts(body.accounts, old.accounts, env);
    const dev = {
      sub: { endpoint: sub.endpoint },
      tz: typeof body.tz === 'string' && body.tz.length < 60 ? body.tz : 'Asia/Karachi',
      rules: cleanRules(body.rules),
      meetings: (Array.isArray(body.meetings) ? body.meetings : []).slice(0, 300).map(m => ({
        id: String(m.id || '').slice(0, 120), at: +m.at || 0, end: +m.end || 0, title: String(m.title || 'Meeting').slice(0, 200), url: /^https:\/\//.test(m.url || '') ? String(m.url).slice(0, 500) : '', acc: String(m.acc || '').slice(0, 200),
        c: /^#[0-9a-fA-F]{6}$/.test(m.c || '') ? m.c : '',
      })).filter(m => m.at > Date.now() - 3600000),
      accounts,
      // personal to-do reminders (the app sends the next 7 days), and any "Snooze 1 hr" from a notification
      todos: (Array.isArray(body.todos) ? body.todos : []).slice(0, 200).map(x => ({
        id: String(x.id || '').slice(0, 80), tid: String(x.tid || '').slice(0, 40), date: /^\d{4}-\d{2}-\d{2}$/.test(x.date || '') ? x.date : '',
        at: Math.floor((+x.at || 0) / 60000) * 60000, title: String(x.title || 'To-do').slice(0, 200), body: String(x.body || '').slice(0, 120),
      })).filter(x => x.id && x.at > Date.now() - 3600000),
      snz: (old.snz || []).filter(x => x.at > Date.now() - 3600000),
      test: old.test || 0,
      // home-screen widget: today's open personal to-dos (title, date, time, list), its private code, and each calendar's colour
      wt: (Array.isArray(body.wtodos) ? body.wtodos : []).slice(0, 40).map(x => ({
        id: String(x.id || '').slice(0, 80), title: String(x.title || 'To-do').slice(0, 120), due: /^\d{4}-\d{2}-\d{2}$/.test(x.due || '') ? x.due : '',
        at: /^\d{2}:\d{2}$/.test(x.at || '') ? x.at : '', list: String(x.list || '').slice(0, 20),
      })).filter(x => x.id && x.due),
      wtok: /^[A-Za-z0-9_-]{32,64}$/.test(body.wtok || '') ? body.wtok : '',
      cc: Object.fromEntries(Object.entries(body.calColors && typeof body.calColors === 'object' ? body.calColors : {}).slice(0, 50)
        .filter(([k, v]) => typeof k === 'string' && k.length < 200 && /^#[0-9a-fA-F]{6}$/.test(v || ''))),
    };
    // forget calendars of accounts that were disconnected in the app
    const keep = new Set(accounts.map(a => a.email));
    await Promise.all((old.accounts || []).filter(a => !keep.has(a.email)).map(a => env.PUSH.delete(srvKey(id, a.email))));
    // check a newly added account straight away
    await Promise.all(accounts.filter(a => !(old.accounts || []).some(o => o.email === a.email)).map(a => refreshMeetings(id, a, env)));
    if (JSON.stringify(devs[id] || {}) !== JSON.stringify(dev)) { devs[id] = dev; await env.PUSH.put('devices', JSON.stringify(devs)); }
    return reply({ ok: true }, 200, cors);
  }
  const dev = devs[id];
  if (path === '/push/off') {
    if (dev) { await Promise.all((dev.accounts || []).map(a => env.PUSH.delete(srvKey(id, a.email)))); delete devs[id]; await env.PUSH.put('devices', JSON.stringify(devs)); }
    return reply({ ok: true }, 200, cors);
  }
  if (!dev) return reply({ error: 'not_registered' }, 404, cors);
  if (path === '/push/snooze') {
    const now = Date.now(); const at = Math.floor((+body.at || 0) / 60000) * 60000;
    if (!(at > now && at < now + 7 * 86400000)) return reply({ error: 'bad_request' }, 400, cors);
    const tid = String(body.tid || '').slice(0, 40);
    const kind = body.kind === 'food' ? 'food' : 'todo';
    const url = typeof body.url === 'string' && /^\.\/#[\w-]+$/.test(body.url) ? body.url : (kind === 'food' ? './#food' : './#personal');
    const x = { id: tid + '.s' + at, tid, kind, url, date: /^\d{4}-\d{2}-\d{2}$/.test(body.date || '') ? body.date : '', at, title: String(body.title || (kind === 'food' ? 'Log today’s food' : 'To-do')).slice(0, 200), body: String(body.body || 'Snoozed reminder').slice(0, 120) };
    dev.snz = [...(dev.snz || []).filter(s => s.at > now - 3600000 && s.tid !== tid), x].slice(-20);
    await env.PUSH.put('devices', JSON.stringify(devs));
    return reply({ ok: true }, 200, cors);
  }
  if (path === '/push/due') { const now = Date.now(); dev.meetings = await meetingsFor(id, dev, env); return reply({ items: dueItems(dev, now - 150000, now + 60000) }, 200, cors); }
  if (path === '/push/status') {
    const accounts = await Promise.all((dev.accounts || []).map(async a => {
      const x = JSON.parse(await env.PUSH.get(srvKey(id, a.email)) || 'null');
      return { email: a.email, ok: !!(x && !x.err), err: x && x.err || (x ? '' : 'pending'), meetings: x && x.list ? x.list.filter(m => m.at > Date.now()).length : 0 };
    }));
    const now = Date.now(); const full = { ...dev, meetings: await meetingsFor(id, dev, env) };
    return reply({ accounts, v: VERSION, key: (await vapidKeys(env)).pub, lastCron: +(await env.PUSH.get('cron')) || 0, lastPush: dev.lastPush || null,
      next: nextItems(full, now, now + 86400000).slice(0, 5).map(x => ({ at: x.fire, title: x.title, kind: x.kind })) }, 200, cors);
  }
  if (path === '/push/test') {
    dev.test = Date.now(); await env.PUSH.put('devices', JSON.stringify(devs));
    const status = await sendPush(dev, env);
    return reply({ ok: status >= 200 && status < 300, status }, 200, cors);
  }
  return reply({ error: 'bad_request' }, 400, cors);
}

function cleanRules(r) {
  r = r && typeof r === 'object' ? r : {};
  const hm = v => /^\d{2}:\d{2}$/.test(v || '') ? v : '';
  const times = {};
  PRAYERS.forEach(([k]) => { const v = hm(r.namaz && r.namaz.times && r.namaz.times[k]); if (v) times[k] = v; });
  const lead = (v, d) => { const n = Math.round(+v); return n >= 0 && n <= 120 ? n : d; };
  return {
    namaz: { on: !!(r.namaz && r.namaz.on), lead: lead(r.namaz && r.namaz.lead, 10), times },
    office: { on: !!(r.office && r.office.on), in: hm(r.office && r.office.in), out: hm(r.office && r.office.out),
      days: ((r.office && r.office.days) || []).map(Number).filter(d => d >= 1 && d <= 7).slice(0, 7) },
    meet: { on: !!(r.meet && r.meet.on), lead: lead(r.meet && r.meet.lead, 10), start: !!(r.meet && r.meet.start) },
    // per-company check-ins: name, in/out, time, group chat link and the message to send
    checks: { on: !!(r.checks && r.checks.on), days: ((r.checks && r.checks.days) || []).map(Number).filter(d => d >= 1 && d <= 7).slice(0, 7),
      list: ((r.checks && Array.isArray(r.checks.list) && r.checks.list) || []).slice(0, 20).map(c => ({
        name: String(c.name || 'Work').slice(0, 60), type: c.type === 'out' ? 'out' : 'in', at: hm(c.at),
        app: String(c.app || '').slice(0, 20), url: /^https:\/\//.test(c.url || '') ? String(c.url).slice(0, 500) : '', msg: String(c.msg || '').slice(0, 300),
      })).filter(c => c.at) },
    // end-of-day food log reminder with today's synced calorie summary
    food: {
      on: !!(r.food && r.food.on),
      at: hm(r.food && r.food.at) || '21:30',
      date: /^\d{4}-\d{2}-\d{2}$/.test(r.food && r.food.date || '') ? r.food.date : '',
      kcal: Math.max(0, Math.min(50000, Math.round(+(r.food && r.food.kcal) || 0))),
      count: Math.max(0, Math.min(500, Math.round(+(r.food && r.food.count) || 0))),
      target: Math.max(100, Math.min(20000, Math.round(+(r.food && r.food.target) || 2200))),
    },
  };
}

// ---------- Checking Google Calendar while the app is closed ----------
const srvKey = (id, email) => 'srv:' + id + ':' + email;

// Each account's long-term Google key is stored encrypted (AES-GCM, key derived from GOOGLE_CLIENT_SECRET).
async function rtKey(env) {
  const te = new TextEncoder();
  const ikm = await crypto.subtle.importKey('raw', te.encode(env.GOOGLE_CLIENT_SECRET), 'HKDF', false, ['deriveKey']);
  return crypto.subtle.deriveKey({ name: 'HKDF', hash: 'SHA-256', salt: te.encode('second-brain'), info: te.encode('push-refresh-token') }, ikm, { name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt']);
}
async function seal(env, text) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, await rtKey(env), new TextEncoder().encode(text));
  return { iv: b64u(iv), ct: b64u(ct) };
}
async function unseal(env, box) {
  try { return new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: b64uDec(box.iv) }, await rtKey(env), b64uDec(box.ct))); } catch (e) { return ''; }
}
async function sealAccounts(list, old, env) {
  if (!env.GOOGLE_CLIENT_SECRET || !Array.isArray(list)) return [];
  const out = [];
  for (const a of list.slice(0, 10)) {
    const email = String(a && a.email || '').slice(0, 200); const rt = String(a && a.rt || '');
    if (!email || !rt || rt.length > 2048) continue;
    const cals = (Array.isArray(a.cals) ? a.cals : []).map(String).filter(c => c.length < 300).slice(0, 20);
    const prev = (old || []).find(o => o.email === email);
    const box = prev && (await unseal(env, prev.rt)) === rt ? prev.rt : await seal(env, rt); // same key → keep the same ciphertext, so nothing is rewritten
    out.push({ email, rt: box, cals });
  }
  return out;
}

const VIDEO = /https:\/\/(?:[\w-]+\.)?(?:zoom\.us\/(?:j|my|w)\/|teams\.microsoft\.com\/l\/meetup-join\/|meet\.google\.com\/)[^\s"'<>)\]]+/i;
async function refreshMeetings(id, acc, env) {
  const key = srvKey(id, acc.email);
  const before = await env.PUSH.get(key);
  let next;
  try {
    const rt = await unseal(env, acc.rt);
    if (!rt) throw { err: 'locked' };
    const g = await fetch('https://oauth2.googleapis.com/token', { method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ refresh_token: rt, grant_type: 'refresh_token', client_id: GOOGLE_CLIENT_ID, client_secret: env.GOOGLE_CLIENT_SECRET }) });
    const tok = await g.json().catch(() => ({}));
    if (!tok.access_token) throw { err: tok.error === 'invalid_grant' ? 'expired' : 'google' };
    // A window that only moves once a day, so the stored list changes only when meetings really change.
    const day = Math.floor(Date.now() / 864e5) * 864e5;
    const q = 'singleEvents=true&orderBy=startTime&maxResults=250&timeMin=' + encodeURIComponent(new Date(day - 864e5).toISOString()) + '&timeMax=' + encodeURIComponent(new Date(day + 8 * 864e5).toISOString())
      + '&fields=' + encodeURIComponent('items(id,iCalUID,summary,status,eventType,transparency,start,end,hangoutLink,location,description,conferenceData(entryPoints(entryPointType,uri)),attendees(self,responseStatus))');
    const list = [];
    for (const cal of acc.cals.length ? acc.cals : ['primary']) {
      const r = await fetch('https://www.googleapis.com/calendar/v3/calendars/' + encodeURIComponent(cal) + '/events?' + q, { headers: { Authorization: 'Bearer ' + tok.access_token } });
      if (r.status === 401) throw { err: 'expired' };
      if (!r.ok) continue;
      const j = await r.json().catch(() => ({}));
      (j.items || []).forEach(e => {
        if (e.status === 'cancelled' || e.eventType === 'workingLocation' || !e.start || !e.start.dateTime || e.transparency === 'transparent') return;
        const me = (e.attendees || []).find(a => a.self);
        if (me && me.responseStatus === 'declined') return;
        const at = Date.parse(e.start.dateTime); if (!isFinite(at)) return;
        const vid = ((e.conferenceData && e.conferenceData.entryPoints) || []).find(p => p.entryPointType === 'video');
        const found = String(e.location || '').match(VIDEO) || String(e.description || '').replace(/&amp;/g, '&').match(VIDEO);
        const url = e.hangoutLink || (vid && vid.uri) || (found && found[0]) || '';
        const end = Date.parse((e.end && e.end.dateTime) || '');
        list.push({ id: ((e.iCalUID || e.id) + '|' + at).slice(0, 120), at, end: isFinite(end) && end > at ? end : at + 1800000, cal, title: String(e.summary || '(No title)').slice(0, 200), url: /^https:\/\//.test(url) ? url.slice(0, 500) : '' });
      });
    }
    const seen = new Set();
    next = JSON.stringify({ list: list.sort((a, b) => a.at - b.at).filter(m => !seen.has(m.id) && seen.add(m.id)).slice(0, 300) });
  } catch (e) {
    if (!e || !e.err) return; // network hiccup: keep what we had
    next = JSON.stringify({ err: e.err });
  }
  if (next !== before) await env.PUSH.put(key, next);
}

// Meetings to remind about: from the Worker's own calendar checks where they work, otherwise what the app last sent.
async function meetingsFor(id, dev, env) {
  const live = new Set(); const out = [];
  await Promise.all((dev.accounts || []).map(async a => {
    const x = JSON.parse(await env.PUSH.get(srvKey(id, a.email)) || 'null');
    if (x && x.list) { live.add(a.email); out.push(...x.list); }
  }));
  (dev.meetings || []).forEach(m => { if (!m.acc || !live.has(m.acc)) out.push(m); });
  const seen = new Set();
  return out.filter(m => !seen.has(m.id) && seen.add(m.id));
}

// Wall-clock time in the user's time zone: { hm: 'HH:MM', dow: 1 (Mon) … 7 (Sun), date: 'YYYY-MM-DD' }
function wall(ms, tz) {
  const p = {};
  new Intl.DateTimeFormat('en-GB', { timeZone: tz, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', weekday: 'short', hourCycle: 'h23' })
    .formatToParts(new Date(ms)).forEach(x => { p[x.type] = x.value; });
  return { hm: p.hour + ':' + p.minute, dow: ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'].indexOf(p.weekday) + 1, date: p.year + '-' + p.month + '-' + p.day };
}
const hmShift = (hm, d) => { const [h, m] = hm.split(':').map(Number); const x = ((h * 60 + m + d) % 1440 + 1440) % 1440; return String(Math.floor(x / 60)).padStart(2, '0') + ':' + String(x % 60).padStart(2, '0'); };
const hm12 = hm => { const [h, m] = hm.split(':').map(Number); return (h % 12 || 12) + ':' + String(m).padStart(2, '0') + (h < 12 ? ' AM' : ' PM'); };
const at12 = (ms, tz) => hm12(wall(ms, tz).hm);
const fmtNum = n => Math.round(+n || 0).toLocaleString('en-US');

// Every reminder due in [from, to)
function dueItems(dev, from, to) {
  const out = []; const R = dev.rules || {}; const tz = dev.tz || 'Asia/Karachi';
  for (let m = Math.ceil(from / 60000) * 60000; m < to; m += 60000) {
    const w = wall(m, tz);
    if (R.namaz && R.namaz.on) PRAYERS.forEach(([k, l]) => {
      const t = R.namaz.times && R.namaz.times[k]; if (!t) return;
      if (hmShift(t, -R.namaz.lead) !== w.hm) return;
      out.push({ id: 'n-' + k + '-' + w.date, kind: 'namaz', prayer: k, date: w.date, at: m + R.namaz.lead * 60000,
        title: R.namaz.lead ? l + ' · jamaat in ' + R.namaz.lead + ' min' : l + ' · jamaat now',
        body: R.namaz.lead ? 'Jamaat at ' + hm12(t) + '. Time to wrap up and make wudu.' : 'Jamaat at ' + hm12(t) + '.', url: './#habits', sticky: true });
    });
    if (R.office && R.office.on && (R.office.days || []).includes(w.dow)) {
      if (R.office.in === w.hm) out.push({ id: 'o-in-' + w.date, kind: 'office', title: 'Time to check in', body: 'It’s ' + hm12(w.hm) + '. Check in for the office.', url: './#myday', sticky: true });
      if (R.office.out === w.hm) out.push({ id: 'o-out-' + w.date, kind: 'office', title: 'Time to check out', body: 'It’s ' + hm12(w.hm) + '. Wrap up and check out.', url: './#myday', sticky: true });
    }
    if (R.checks && R.checks.on && (R.checks.days || []).includes(w.dow)) R.checks.list.forEach((c, i) => {
      if (c.at !== w.hm) return;
      const app = { slack: 'Slack', gchat: 'Google Chat', teams: 'Teams' }[c.app] || 'the group chat';
      out.push({ id: 'c-' + i + '-' + c.type + '-' + w.date, kind: 'check', at: m, title: (c.type === 'out' ? 'Check out' : 'Check in') + ' · ' + c.name,
        body: c.msg ? 'Send “' + c.msg + '” in ' + app + '.' : 'Time to ' + (c.type === 'out' ? 'check out' : 'check in') + ' on ' + app + '.', url: './#myday', join: c.url, sticky: true });
    });
    if (R.food && R.food.on && R.food.at === w.hm) {
      const logged = R.food.date === w.date && R.food.count > 0;
      out.push({ id: 'f-' + w.date + '-' + R.food.at, kind: 'food', tid: 'food-' + w.date, date: w.date, at: m,
        title: logged ? 'Finish today’s food log' : 'Log today’s food',
        body: logged ? fmtNum(R.food.kcal) + ' / ' + fmtNum(R.food.target) + ' kcal logged so far · anything else to add?' : 'Nothing logged today yet · tap to log your meals.',
        url: './#food', sticky: true });
    }
  }
  if (R.meet && R.meet.on) (dev.meetings || []).forEach(ev => {
    const pre = ev.at - R.meet.lead * 60000;
    if (R.meet.lead && pre >= from && pre < to) out.push({ id: 'm-' + ev.id + '-pre', kind: 'meet', at: ev.at, title: ev.title, body: 'In ' + R.meet.lead + ' min · ' + at12(ev.at, tz), url: './#calendar', join: ev.url, sticky: true });
    if (R.meet.start && ev.at >= from && ev.at < to) out.push({ id: 'm-' + ev.id + '-now', kind: 'meet', at: ev.at, title: ev.title, body: 'Starting now · ' + at12(ev.at, tz), url: './#calendar', join: ev.url, sticky: true });
  });
  [...(dev.todos || []), ...(dev.snz || [])].forEach(x => {
    const k = x.kind === 'food' ? 'food' : 'todo';
    if (x.at >= from && x.at < to) out.push({ id: (k === 'food' ? 'f-' : 't-') + x.id, kind: k, tid: x.tid, date: x.date, at: x.at, title: x.title, body: x.body || (k === 'food' ? 'Snoozed food log reminder' : 'Personal reminder'), url: x.url || (k === 'food' ? './#food' : './#personal'), sticky: true });
  });
  if (dev.test && dev.test >= from - 60000 && dev.test < to) out.push({ id: 'test-' + dev.test, kind: 'test', title: 'Notifications are working', body: 'Namaz, check-ins, meetings and food log reminders will arrive like this.', url: './#notifications' });
  return out;
}

// What the service will send in [from, to), for the app's health card. Walks the items, not the minutes, so it stays cheap.
function nextItems(dev, from, to) {
  const out = []; const R = dev.rules || {}; const tz = dev.tz || 'Asia/Karachi';
  for (const date of [wall(from, tz).date, wall(from + 86400000, tz).date]) {
    const dow = wall(atWall(date, '12:00', tz), tz).dow;
    if (R.namaz && R.namaz.on) PRAYERS.forEach(([k, l]) => { const t = R.namaz.times && R.namaz.times[k]; if (t) out.push({ fire: atWall(date, hmShift(t, -R.namaz.lead), tz), title: l + ' jamaat', kind: 'namaz' }); });
    if (R.office && R.office.on && (R.office.days || []).includes(dow)) {
      if (R.office.in) out.push({ fire: atWall(date, R.office.in, tz), title: 'Check in', kind: 'office' });
      if (R.office.out) out.push({ fire: atWall(date, R.office.out, tz), title: 'Check out', kind: 'office' });
    }
    if (R.checks && R.checks.on && (R.checks.days || []).includes(dow)) R.checks.list.forEach(c => out.push({ fire: atWall(date, c.at, tz), title: (c.type === 'out' ? 'Check out' : 'Check in') + ' · ' + c.name, kind: 'check' }));
    if (R.food && R.food.on && R.food.at) out.push({ fire: atWall(date, R.food.at, tz), title: 'Log today’s food', kind: 'food' });
  }
  if (R.meet && R.meet.on) (dev.meetings || []).forEach(ev => { if (R.meet.lead) out.push({ fire: ev.at - R.meet.lead * 60000, title: ev.title, kind: 'meet' }); if (R.meet.start) out.push({ fire: ev.at, title: ev.title, kind: 'meet' }); });
  [...(dev.todos || []), ...(dev.snz || [])].forEach(x => out.push({ fire: x.at, title: x.title, kind: x.kind === 'food' ? 'food' : 'todo' }));
  return out.filter(x => x.fire >= from && x.fire < to).sort((a, b) => a.fire - b.fire);
}

// ---------- Home-screen widget ----------
// Today's and tomorrow's agenda (meetings + jamaat times) for the device whose widget code matches, plus a
// 7-day strip with how many meetings each day has and today's open personal to-dos. Read-only: the code can't change or delete anything.
async function widget(request, env) {
  const out = (o, s = 200) => new Response(JSON.stringify(o), { status: s, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' } });
  if (!env.PUSH) return out({ error: 'push_not_configured' }, 500);
  let body = {}; try { body = await request.json(); } catch (e) { /* empty body */ }
  const tok = String(body.token || '');
  if (!/^[A-Za-z0-9_-]{32,64}$/.test(tok)) return out({ error: 'bad_request' }, 400);
  const devs = await loadDevices(env);
  const id = Object.keys(devs).find(k => devs[k].wtok === tok);
  if (!id) return out({ error: 'not_paired' }, 404);
  const dev = devs[id]; const tz = dev.tz || 'Asia/Karachi'; const now = Date.now(); const cc = dev.cc || {};
  const days = []; for (let i = 0; i < 7; i++) days.push(wall(now + i * 864e5, tz).date);
  const items = [];
  (await meetingsFor(id, dev, env)).forEach(m => {
    const d = wall(m.at, tz).date; if (!days.includes(d)) return;
    items.push({ kind: 'meet', day: d, at: m.at, end: m.end || m.at + 1800000, title: m.title, url: m.url || '', color: m.c || cc[m.cal] || '' });
  });
  const T = (dev.rules && dev.rules.namaz && dev.rules.namaz.times) || {};
  days.slice(0, 2).forEach(d => PRAYERS.forEach(([k, l]) => { if (!T[k]) return; const at = atWall(d, T[k], tz); items.push({ kind: 'namaz', day: d, at, end: at + 900000, title: l, prayer: k }); }));
  items.sort((a, b) => a.at - b.at);
  const todos = (dev.wt || []).filter(x => x.due <= days[0]).map(x => ({ id: x.id, title: x.title, due: x.due, at: x.at ? atWall(x.due, x.at, tz) : 0, list: x.list, overdue: x.due < days[0] }))
    .sort((a, b) => (a.overdue ? 0 : 1) - (b.overdue ? 0 : 1) || (a.at || 1e15) - (b.at || 1e15)).slice(0, 30);
  return out({ tz, now, days: days.map(d => ({ date: d, meetings: items.filter(x => x.day === d && x.kind === 'meet').length })), items: items.filter(x => x.day === days[0] || x.day === days[1]), todos });
}
// 'YYYY-MM-DD' + 'HH:MM' on the wall clock of tz -> time in ms
function atWall(date, hm, tz) {
  const [y, mo, d] = date.split('-').map(Number); const [h, mi] = hm.split(':').map(Number);
  const guess = Date.UTC(y, mo - 1, d, h, mi); const w = wall(guess, tz);
  const [wy, wmo, wd] = w.date.split('-').map(Number); const [wh, wmi] = w.hm.split(':').map(Number);
  return guess - (Date.UTC(wy, wmo - 1, wd, wh, wmi) - guess);
}

async function loadDevices(env) { try { return JSON.parse(await env.PUSH.get('devices') || '{}') || {}; } catch (e) { return {}; } }

// VAPID keys: created once, kept in KV. The public half goes to the browser; the private half never leaves Cloudflare.
async function vapidKeys(env) {
  const saved = await env.PUSH.get('vapid');
  if (saved) return JSON.parse(saved);
  const kp = await crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign', 'verify']);
  const k = { pub: b64u(await crypto.subtle.exportKey('raw', kp.publicKey)), jwk: await crypto.subtle.exportKey('jwk', kp.privateKey) };
  await env.PUSH.put('vapid', JSON.stringify(k));
  return k;
}

async function sendPush(dev, env) {
  try {
    const k = await vapidKeys(env);
    const key = await crypto.subtle.importKey('jwk', k.jwk, { name: 'ECDSA', namedCurve: 'P-256' }, false, ['sign']);
    const enc = o => b64u(new TextEncoder().encode(JSON.stringify(o)));
    const unsigned = enc({ typ: 'JWT', alg: 'ES256' }) + '.' + enc({ aud: new URL(dev.sub.endpoint).origin, exp: Math.floor(Date.now() / 1000) + 12 * 3600, sub: SITE });
    const sig = await crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, key, new TextEncoder().encode(unsigned));
    const r = await fetch(dev.sub.endpoint, { method: 'POST', headers: { TTL: '600', Urgency: 'high', Authorization: 'vapid t=' + unsigned + '.' + b64u(sig) + ', k=' + k.pub, 'Content-Length': '0' } });
    return r.status;
  } catch (e) { return 0; }
}

function b64uDec(s) { const b = atob(String(s).replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - String(s).length % 4) % 4)); return Uint8Array.from(b, c => c.charCodeAt(0)); }
function b64u(buf) {
  let s = ''; new Uint8Array(buf).forEach(b => { s += String.fromCharCode(b); });
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function bytesToBase64(buf) {
  const bytes = new Uint8Array(buf);
  const chunks = [];
  for (let i = 0; i < bytes.length; i += 0x8000) {
    chunks.push(String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000)));
  }
  return btoa(chunks.join(''));
}

function geminiAudioMime(type) {
  const t = (type || 'audio/webm').split(';')[0].trim().toLowerCase();
  if (t === 'audio/mp4' || t === 'audio/x-m4a' || t === 'video/mp4') return 'audio/m4a';
  if (t === 'video/webm') return 'audio/webm';
  if (t === 'audio/x-wav') return 'audio/wav';
  return t || 'audio/webm';
}

async function transcribeWithGemini(audio, type, prompt, env) {
  const model = (env.GEMINI_MODEL || 'gemini-3.5-flash-lite').trim();
  const systemText = [
    'You are a verbatim speech-to-text transcriber for Pakistani English and Roman Urdu.',
    'Rules:',
    '- Output ONLY the spoken words as plain text. No timestamps, speaker labels, commentary, markdown, or surrounding quotes.',
    '- Write Urdu words in natural Pakistani Roman Urdu using Latin letters ONLY (for example: "Acha suno, yeh kaam aaj khatam karna hai").',
    '- NEVER output Urdu/Arabic script or Devanagari/Hindi script.',
    '- Keep English words in normal English spelling. Do NOT translate Urdu to English or English to Urdu.',
    '- If the clip contains only silence, noise, breathing, or no intelligible speech, output an empty string.',
  ].join('\n');
  const userText = prompt
    ? 'Transcribe this audio clip verbatim in Roman Urdu and English (Latin letters only).\nContext / expected names and vocabulary (do NOT repeat unless actually spoken): ' + prompt
    : 'Transcribe this audio clip verbatim in Roman Urdu and English (Latin letters only).';

  let g;
  try {
    g = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`, {
      method: 'POST',
      headers: {
        'content-type': 'application/json',
        'x-goog-api-key': env.GEMINI_API_KEY,
      },
      body: JSON.stringify({
        systemInstruction: { parts: [{ text: systemText }] },
        contents: [{
          role: 'user',
          parts: [
            { inlineData: { mimeType: geminiAudioMime(type), data: bytesToBase64(audio) } },
            { text: userText },
          ],
        }],
        generationConfig: { maxOutputTokens: 2048 },
      }),
    });
  } catch (e) {
    return { ok: false, status: 502, error: 'gemini_unreachable', error_description: 'Could not reach Gemini API.' };
  }

  const j = await g.json().catch(() => ({}));
  if (!g.ok) {
    const msg = (j.error && j.error.message) || ('Gemini error ' + g.status);
    const code = (j.error && j.error.status) || 'gemini_error';
    return { ok: false, status: g.status, error: code, error_description: msg };
  }

  const parts = (j.candidates && j.candidates[0] && j.candidates[0].content && j.candidates[0].content.parts) || [];
  const raw = parts.filter(p => !p.thought && typeof p.text === 'string').map(p => p.text).join('').trim();
  const cleaned = raw.replace(/^["'`]+|["'`]+$/g, '').trim();
  if (/^[\[\(]?(no speech|silence|inaudible|background noise|music|empty|none)[\]\)]?[.!]?$/i.test(cleaned)) {
    return { ok: true, text: '' };
  }
  return { ok: true, text: cleaned };
}

async function transcribeWithGroq(audio, type, prompt, env) {
  const ext = type.includes('ogg') ? 'ogg' : type.includes('mp4') ? 'mp4' : type.includes('wav') ? 'wav' : 'webm';
  const form = new FormData();
  form.append('file', new Blob([audio], { type }), 'chunk.' + ext);
  form.append('model', 'whisper-large-v3');
  form.append('response_format', 'json');
  form.append('temperature', '0');
  if (prompt) form.append('prompt', prompt);
  let g;
  try {
    g = await fetch('https://api.groq.com/openai/v1/audio/transcriptions', {
      method: 'POST',
      headers: { Authorization: 'Bearer ' + env.GROQ_API_KEY },
      body: form,
    });
  } catch (e) {
    return { ok: false, status: 502, error: 'groq_unreachable', error_description: 'Could not reach Groq API.' };
  }
  const j = await g.json().catch(() => ({}));
  if (!g.ok) {
    return { ok: false, status: g.status, error: (j.error && j.error.code) || 'groq_error', error_description: (j.error && j.error.message) || ('Groq error ' + g.status) };
  }
  return { ok: true, text: j.text || '' };
}

// Meeting notetaker & voice dictation: transcribes one short audio chunk in Roman Urdu + English.
// Prefers Gemini (GEMINI_API_KEY, default model gemini-3.5-flash-lite) and falls back to Groq Whisper (GROQ_API_KEY)
// if Gemini is unset, rate-limited, or unavailable. Audio is passed through, never stored.
async function transcribe(request, env, cors) {
  if (!env.GEMINI_API_KEY && !env.GROQ_API_KEY) {
    return reply({ error: 'server_not_configured', error_description: 'Add the GEMINI_API_KEY secret in Cloudflare (or GROQ_API_KEY as fallback).' }, 500, cors);
  }
  const audio = await request.arrayBuffer();
  if (audio.byteLength < 1000) return reply({ text: '' }, 200, cors);
  if (audio.byteLength > 20 * 1024 * 1024) return reply({ error: 'too_large' }, 413, cors);
  const type = (request.headers.get('content-type') || 'audio/webm').split(';')[0];
  const prompt = (new URL(request.url).searchParams.get('prompt') || '').slice(0, 800);

  if (env.GEMINI_API_KEY) {
    const res = await transcribeWithGemini(audio, type, prompt, env);
    if (res.ok) return reply({ text: res.text }, 200, cors);
    if (env.GROQ_API_KEY) {
      const fallback = await transcribeWithGroq(audio, type, prompt, env);
      if (fallback.ok) return reply({ text: fallback.text }, 200, cors);
    }
    return reply({ error: res.error, error_description: res.error_description }, res.status, cors);
  }

  const res = await transcribeWithGroq(audio, type, prompt, env);
  if (!res.ok) return reply({ error: res.error, error_description: res.error_description }, res.status, cors);
  return reply({ text: res.text }, 200, cors);
}

// ---------- Sync between devices ----------
// One row per item: who it belongs to (a hash of the device's sync pass), the item's id, when it was last edited,
// whether it was deleted, the encrypted item, and a server stamp (microseconds) that devices use to ask "what changed since".
let syncReady = false;
async function sync(request, env, cors) {
  if (!env.SYNC) return reply({ error: 'sync_not_configured', error_description: 'Create a D1 database and bind it to this Worker as SYNC.' }, 500, cors);
  let body = {};
  try { body = await request.json(); } catch (e) { /* empty body */ }
  const token = String(body.token || '');
  if (!/^[A-Za-z0-9_-]{40,64}$/.test(token)) return reply({ error: 'bad_request' }, 400, cors);
  const acct = b64u(await crypto.subtle.digest('SHA-256', new TextEncoder().encode('sb-sync:' + token)));
  if (!syncReady) {
    await env.SYNC.batch([
      env.SYNC.prepare("CREATE TABLE IF NOT EXISTS sync_items (acct TEXT NOT NULL, id TEXT NOT NULL, upd INTEGER NOT NULL, del INTEGER NOT NULL DEFAULT 0, data TEXT NOT NULL DEFAULT '', ts INTEGER NOT NULL, PRIMARY KEY (acct, id))"),
      env.SYNC.prepare('CREATE INDEX IF NOT EXISTS sync_items_ts ON sync_items (acct, ts, id)'),
      env.SYNC.prepare('CREATE TABLE IF NOT EXISTS sync_files (acct TEXT NOT NULL, id TEXT NOT NULL, n INTEGER NOT NULL, total INTEGER NOT NULL, data TEXT NOT NULL, ts INTEGER NOT NULL, PRIMARY KEY (acct, id, n))'),
    ]);
    syncReady = true;
  }
  const path = new URL(request.url).pathname;
  if (path === '/sync/push') {
    const rows = Array.isArray(body.items) ? body.items : [];
    if (!rows.length) return reply({ ok: true }, 200, cors);
    if (rows.length > 200) return reply({ error: 'too_many' }, 400, cors);
    const base = Date.now() * 1000;
    const stmts = [];
    for (const [i, x] of rows.entries()) {
      const id = String(x && x.id || ''), upd = Math.floor(+(x && x.upd) || 0), del = !!(x && x.del), data = del ? '' : String(x && x.data || '');
      if (!/^[\w\-.~:@+]{1,190}$/.test(id) || upd < 0 || upd > 1e14 || data.length > 1.95e6 || (!del && !data)) return reply({ error: 'bad_request' }, 400, cors);
      stmts.push(env.SYNC.prepare('INSERT INTO sync_items (acct, id, upd, del, data, ts) VALUES (?1, ?2, ?3, ?4, ?5, ?6) ON CONFLICT (acct, id) DO UPDATE SET upd = excluded.upd, del = excluded.del, data = excluded.data, ts = excluded.ts WHERE excluded.upd >= sync_items.upd')
        .bind(acct, id, upd, del ? 1 : 0, data, base + i));
    }
    await env.SYNC.batch(stmts);
    return reply({ ok: true }, 200, cors);
  }
  if (path === '/sync/pull') {
    const ts = Math.max(0, Math.floor(+body.ts || 0)), id = String(body.id || '').slice(0, 190);
    const r = await env.SYNC.prepare('SELECT id, upd, del, data, ts FROM sync_items WHERE acct = ?1 AND (ts > ?2 OR (ts = ?2 AND id > ?3)) ORDER BY ts, id LIMIT 200').bind(acct, ts, id).all();
    const all = r.results || [];
    const items = []; let size = 0;
    for (const x of all) { if (items.length && size + x.data.length > 8e6) break; items.push({ id: x.id, upd: x.upd, del: !!x.del, data: x.data, ts: x.ts }); size += x.data.length; }
    return reply({ items, more: items.length < all.length || all.length === 200 }, 200, cors);
  }
  // Files: one row per ~900 KB piece of the encrypted file. Devices fetch piece 0 first, which tells them how many there are.
  const okId = id => /^[\w\-.~:@+]{1,190}$/.test(id);
  if (path === '/sync/file/put') {
    const id = String(body.id || ''), n = Math.floor(+body.n), total = Math.floor(+body.total), data = String(body.data || '');
    if (!okId(id) || !(n >= 0 && n < 64) || !(total >= 1 && total <= 64) || n >= total || !data || data.length > 1e6) return reply({ error: 'bad_request' }, 400, cors);
    await env.SYNC.prepare('INSERT INTO sync_files (acct, id, n, total, data, ts) VALUES (?1, ?2, ?3, ?4, ?5, ?6) ON CONFLICT (acct, id, n) DO UPDATE SET total = excluded.total, data = excluded.data, ts = excluded.ts')
      .bind(acct, id, n, total, data, Date.now()).run();
    return reply({ ok: true }, 200, cors);
  }
  if (path === '/sync/file/get') {
    const id = String(body.id || ''), n = Math.floor(+body.n) || 0;
    if (!okId(id) || n < 0 || n >= 64) return reply({ error: 'bad_request' }, 400, cors);
    const r = await env.SYNC.prepare('SELECT data, total FROM sync_files WHERE acct = ?1 AND id = ?2 AND n = ?3').bind(acct, id, n).first();
    if (!r) return reply({ error: 'not_found' }, 404, cors);
    return reply({ data: r.data, total: r.total }, 200, cors);
  }
  if (path === '/sync/file/del') {
    const id = String(body.id || '');
    if (!okId(id)) return reply({ error: 'bad_request' }, 400, cors);
    await env.SYNC.prepare('DELETE FROM sync_files WHERE acct = ?1 AND id = ?2').bind(acct, id).run();
    return reply({ ok: true }, 200, cors);
  }
  // Client connectors: the app registers each private link (only a fingerprint of it), collects what Claude sent, then deletes it.
  if (path.startsWith('/sync/mcp/')) {
    await mcpTables(env);
    const okLink = l => /^[A-Za-z0-9_-]{43}$/.test(l);
    if (path === '/sync/mcp/add') {
      const link = String(body.link || '');
      if (!okLink(link)) return reply({ error: 'bad_request' }, 400, cors);
      await env.SYNC.prepare('INSERT INTO mcp_links (link, acct, ts) VALUES (?1, ?2, ?3) ON CONFLICT (link) DO NOTHING').bind(link, acct, Date.now()).run();
      const r = await env.SYNC.prepare('SELECT acct FROM mcp_links WHERE link = ?1').bind(link).first();
      return r && r.acct === acct ? reply({ ok: true }, 200, cors) : reply({ error: 'taken' }, 409, cors);
    }
    if (path === '/sync/mcp/remove') {
      const link = String(body.link || '');
      if (!okLink(link)) return reply({ error: 'bad_request' }, 400, cors);
      await env.SYNC.batch([
        env.SYNC.prepare('DELETE FROM mcp_inbox WHERE link = ?1 AND link IN (SELECT link FROM mcp_links WHERE acct = ?2)').bind(link, acct),
        env.SYNC.prepare('DELETE FROM mcp_links WHERE link = ?1 AND acct = ?2').bind(link, acct),
      ]);
      return reply({ ok: true }, 200, cors);
    }
    if (path === '/sync/mcp/inbox') {
      const r = await env.SYNC.prepare('SELECT i.link, i.id, i.data, i.ts FROM mcp_inbox i JOIN mcp_links l ON l.link = i.link WHERE l.acct = ?1 ORDER BY i.ts, i.id LIMIT 200').bind(acct).all();
      return reply({ items: r.results || [] }, 200, cors);
    }
    if (path === '/sync/mcp/ack') {
      const rows = Array.isArray(body.items) ? body.items.slice(0, 200) : [];
      const stmts = rows.filter(x => x && okLink(String(x.link || '')) && /^[A-Za-z0-9_-]{1,40}$/.test(String(x.id || '')))
        .map(x => env.SYNC.prepare('DELETE FROM mcp_inbox WHERE link = ?1 AND id = ?2 AND link IN (SELECT link FROM mcp_links WHERE acct = ?3)').bind(String(x.link), String(x.id), acct));
      if (stmts.length) await env.SYNC.batch(stmts);
      return reply({ ok: true }, 200, cors);
    }
  }
  return reply({ error: 'bad_request' }, 400, cors);
}

// ---------- Client connectors (MCP) ----------
// A small remote MCP server, one private link per client. Claude in that client's Claude account can add tasks and
// notes; nothing can be read back. Each item is encrypted with a key made from the link and waits for the app.
let mcpReady = false;
async function mcpTables(env) {
  if (mcpReady) return;
  await env.SYNC.batch([
    env.SYNC.prepare('CREATE TABLE IF NOT EXISTS mcp_links (link TEXT PRIMARY KEY, acct TEXT NOT NULL, ts INTEGER NOT NULL)'),
    env.SYNC.prepare('CREATE TABLE IF NOT EXISTS mcp_inbox (link TEXT NOT NULL, id TEXT NOT NULL, data TEXT NOT NULL, ts INTEGER NOT NULL, PRIMARY KEY (link, id))'),
  ]);
  mcpReady = true;
}
const MCP_VERSIONS = ['2025-11-25', '2025-06-18', '2025-03-26', '2024-11-05'];
const NOTE_TYPES = ['Note', 'Meeting', 'Client call', 'Idea', 'Audit finding', 'Reference'];
const MCP_TOOLS = [
  {
    name: 'add_tasks',
    title: 'Add tasks to Second Brain',
    description: 'Adds concise action items to the user\'s Second Brain review queue for the client this connector belongs to. ' +
      'Use it for real actions the user needs to take (from emails, Slack, meetings, tickets, docs). ' +
      'Keep tasks simple: short verb-first titles (4-8 words, plain text), merge small sub-steps into one deliverable, skip FYI updates or already-done items, and keep notes to 1-2 brief lines. ' +
      'Add-only: it cannot read, edit or delete existing items.',
    inputSchema: {
      type: 'object',
      properties: {
        tasks: {
          type: 'array', minItems: 1, maxItems: 30,
          items: {
            type: 'object',
            properties: {
              title: { type: 'string', maxLength: 160, description: 'Short, plain verb-first action (4-8 words), e.g. "Fix canonical tags on /blog". No markdown or long clauses.' },
              notes: { type: 'string', maxLength: 1500, description: 'Optional 1-2 short lines of key context, URL or who asked. Omit if the title says it all.' },
              due: { type: 'string', description: 'Due date as YYYY-MM-DD, only if explicitly known.' },
              priority: { type: 'string', enum: ['high', 'medium', 'low'], description: 'Only set if clearly urgent or low priority.' },
              project: { type: 'string', description: 'Project or website name, if known. Matched automatically.' },
              source: { type: 'string', maxLength: 160, description: 'Short origin label, e.g. "Slack #seo" or "Weekly call".' },
            },
            required: ['title'],
          },
        },
      },
      required: ['tasks'],
    },
    annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: false, openWorldHint: false },
  },
  {
    name: 'add_note',
    title: 'Add a note to Second Brain',
    description: 'Saves a note (meeting summary, client call notes, audit finding, idea, reference) to the user\'s personal Second Brain app, filed under the client this connector belongs to. Add only; nothing can be read back.',
    inputSchema: {
      type: 'object',
      properties: {
        title: { type: 'string', maxLength: 200 },
        body: { type: 'string', maxLength: 60000, description: 'The note itself, in clean Markdown.' },
        type: { type: 'string', enum: NOTE_TYPES },
        project: { type: 'string', description: 'Project or website name, if known.' },
        source: { type: 'string', maxLength: 160, description: 'Where it came from, e.g. a meeting name or URL.' },
      },
      required: ['title'],
    },
    annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: false, openWorldHint: false },
  },
];
async function mcp(request, env) {
  const json = (obj, status = 200) => new Response(JSON.stringify(obj), { status, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' } });
  if (request.method === 'OPTIONS') return new Response(null, { status: 204, headers: { Allow: 'POST' } });
  if (request.method !== 'POST') return new Response('Method Not Allowed', { status: 405, headers: { Allow: 'POST' } });
  if (!env.SYNC) return json({ jsonrpc: '2.0', id: null, error: { code: -32000, message: 'The SYNC database is not set up on this Worker.' } }, 500);
  const secret = new URL(request.url).pathname.slice(5);
  if (!/^[A-Za-z0-9_-]{43}$/.test(secret)) return json({ jsonrpc: '2.0', id: null, error: { code: -32001, message: 'Unknown connector link.' } }, 404);
  await mcpTables(env);
  const link = b64u(await crypto.subtle.digest('SHA-256', new TextEncoder().encode('sb-mcp:' + secret)));
  if (!(await env.SYNC.prepare('SELECT 1 AS ok FROM mcp_links WHERE link = ?1').bind(link).first()))
    return json({ jsonrpc: '2.0', id: null, error: { code: -32001, message: 'This connector link was removed in Second Brain.' } }, 404);
  let msg;
  try { msg = await request.json(); } catch (e) { return json({ jsonrpc: '2.0', id: null, error: { code: -32700, message: 'Parse error' } }, 400); }
  const one = async m => {
    if (!m || m.jsonrpc !== '2.0' || typeof m.method !== 'string') return m && m.id !== undefined ? { jsonrpc: '2.0', id: m.id, error: { code: -32600, message: 'Invalid request' } } : null;
    if (m.id === undefined || m.id === null) return null; // a notification: nothing to answer
    const ok = result => ({ jsonrpc: '2.0', id: m.id, result });
    const p = m.params || {};
    if (m.method === 'initialize') return ok({
      protocolVersion: MCP_VERSIONS.includes(p.protocolVersion) ? p.protocolVersion : MCP_VERSIONS[1],
      capabilities: { tools: { listChanged: false } },
      serverInfo: { name: 'second-brain', title: 'Second Brain', version: String(VERSION) },
      instructions: 'Sends concise tasks and notes into the user\'s Second Brain app for the client this connector belongs to. Add-only: it cannot read anything back. Keep tasks simple: short 4-8 word verb-first titles, merge tiny sub-steps into one clear deliverable, skip FYIs, and keep notes brief (1-2 lines). Gather action items first, then call add_tasks once.',
    });
    if (m.method === 'ping') return ok({});
    if (m.method === 'tools/list') return ok({ tools: MCP_TOOLS });
    if (m.method === 'tools/call') return ok(await mcpCall(env, secret, link, String(p.name || ''), p.arguments || {}));
    if (m.method === 'resources/list') return ok({ resources: [] });
    if (m.method === 'prompts/list') return ok({ prompts: [] });
    return { jsonrpc: '2.0', id: m.id, error: { code: -32601, message: 'Method not found' } };
  };
  if (Array.isArray(msg)) {
    const out = (await Promise.all(msg.slice(0, 20).map(one))).filter(Boolean);
    return out.length ? json(out) : new Response(null, { status: 202 });
  }
  const out = await one(msg);
  return out ? json(out) : new Response(null, { status: 202 });
}
async function mcpCall(env, secret, link, name, a) {
  const fail = text => ({ content: [{ type: 'text', text }], isError: true });
  const str = (v, n) => typeof v === 'string' ? v.trim().slice(0, n) : '';
  const cleanTitle = v => str(v, 300)
    .replace(/^[\s\-*•]+(?:\[[ xX]\]\s*)?/, '')
    .replace(/^\d+[.)]\s+/, '')
    .replace(/^(?:task|todo|action(?: item)?)\s*:\s*/i, '')
    .replace(/\*\*([^*]+)\*\*/g, '$1')
    .replace(/\s+/g, ' ').trim().slice(0, 160);
  const day = v => typeof v === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(v.trim()) ? v.trim() : '';
  let items;
  if (name === 'add_tasks') {
    const list = Array.isArray(a.tasks) ? a.tasks : [];
    if (!list.length) return fail('Give at least one task in "tasks".');
    if (list.length > 30) return fail('At most 30 tasks per call. Combine small sub-steps into fewer, clearer tasks.');
    const seen = new Set();
    items = [];
    for (const t of list) {
      const title = cleanTitle(t && t.title);
      if (!title) return fail('Every task needs a title.');
      const key = title.toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim();
      if (key && seen.has(key)) continue;
      if (key) seen.add(key);
      items.push({ k: 'task', title, notes: str(t && t.notes, 1500), due: day(t && t.due),
        priority: ['high', 'medium', 'low'].includes(t && t.priority) ? t.priority : '', project: str(t && t.project, 200), source: str(t && t.source, 160) });
    }
    if (!items.length) return fail('Every task needs a title.');
  } else if (name === 'add_note') {
    const title = cleanTitle(a.title);
    if (!title) return fail('The note needs a title.');
    items = [{ k: 'note', title, body: str(a.body, 60000), type: NOTE_TYPES.includes(a.type) ? a.type : 'Note', project: str(a.project, 200), source: str(a.source, 160) }];
  } else return fail('Unknown tool: ' + name);
  const waiting = await env.SYNC.prepare('SELECT COUNT(*) AS n FROM mcp_inbox WHERE link = ?1').bind(link).first();
  if ((waiting && waiting.n || 0) + items.length > 500) return fail('The Second Brain inbox for this client is full. Ask the user to open the Second Brain app so it can collect what is waiting, then try again.');
  const key = await mcpKey(secret);
  const now = Date.now(), stmts = [];
  for (const [i, it] of items.entries()) {
    it.at = now;
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const ct = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, key, new TextEncoder().encode(JSON.stringify(it)));
    const id = b64u(crypto.getRandomValues(new Uint8Array(16)));
    stmts.push(env.SYNC.prepare('INSERT INTO mcp_inbox (link, id, data, ts) VALUES (?1, ?2, ?3, ?4)').bind(link, id, b64u(iv) + '.' + b64u(ct), now + i));
  }
  await env.SYNC.batch(stmts);
  const what = name === 'add_note' ? 'the note "' + items[0].title + '"' : items.length === 1 ? 'the task "' + items[0].title + '"' : items.length + ' tasks';
  return { content: [{ type: 'text', text: 'Sent ' + what + ' to Second Brain. ' + (name === 'add_note' ? 'It appears in Notes' : (items.length === 1 ? 'It appears' : 'They appear') + ' in Inbox → From Claude to review') + ' the next time the app syncs.' }] };
}
// The inbox key comes from the private link itself, which only the app and the Claude account using it know.
async function mcpKey(secret) {
  const base = await crypto.subtle.importKey('raw', new TextEncoder().encode(secret), 'HKDF', false, ['deriveKey']);
  return crypto.subtle.deriveKey({ name: 'HKDF', hash: 'SHA-256', salt: new TextEncoder().encode('second-brain-mcp'), info: new TextEncoder().encode('inbox') },
    base, { name: 'AES-GCM', length: 256 }, false, ['encrypt']);
}

// ---------- Web pages as notebook sources ----------
// Fetches a public page and returns its title and readable text (or the bytes of a PDF link). Nothing is stored.
async function fetchPage(request, cors) {
  let body = {}; try { body = await request.json(); } catch (e) { /* empty body */ }
  let u; try { u = new URL(String(body.url || '').trim()); } catch (e) { return reply({ error: 'bad_url', error_description: 'That doesn’t look like a web address.' }, 400, cors); }
  if (!/^https?:$/.test(u.protocol) || /^(localhost|127\.|10\.|0\.|169\.254\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|\[)/.test(u.hostname)) return reply({ error: 'bad_url', error_description: 'Only public http(s) pages can be fetched.' }, 400, cors);
  let r;
  try {
    r = await fetch(u.href, { redirect: 'follow', headers: { 'user-agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) SecondBrain/1.0', 'accept': 'text/html,application/xhtml+xml,application/pdf,text/plain;q=0.9,*/*;q=0.5', 'accept-language': 'en' } });
  } catch (e) { return reply({ error: 'unreachable', error_description: 'Couldn’t reach that page.' }, 502, cors); }
  if (!r.ok) return reply({ error: 'http_' + r.status, error_description: 'That page answered with status ' + r.status + (r.status === 403 ? ' (it blocks automated readers; copy the text and use Paste text instead).' : '.') }, 502, cors);
  const ct = (r.headers.get('content-type') || '').toLowerCase();
  const fallbackName = decodeURIComponent((u.pathname.split('/').filter(Boolean).pop() || u.hostname)).slice(0, 120);
  if (ct.includes('application/pdf') || /\.pdf$/i.test(u.pathname)) {
    const buf = await r.arrayBuffer();
    if (buf.byteLength > 20e6) return reply({ error: 'too_big', error_description: 'That PDF is over 20 MB.' }, 413, cors);
    return reply({ url: r.url, title: fallbackName, pdf: b64std(buf) }, 200, cors);
  }
  if (!/text\/|xml|json/.test(ct)) return reply({ error: 'not_text', error_description: 'That link isn’t a web page (' + (ct.split(';')[0] || 'unknown type') + ').' }, 415, cors);
  let html = await r.text(); if (html.length > 6e6) html = html.slice(0, 6e6);
  if (!/html/.test(ct)) return reply({ url: r.url, title: fallbackName, text: html.slice(0, 400000) }, 200, cors);
  const title = decodeEntities(((/<title[^>]*>([\s\S]*?)<\/title>/i.exec(html) || [])[1] || '').replace(/\s+/g, ' ').trim());
  const text = htmlText(html);
  if (text.length < 80) return reply({ error: 'empty', error_description: 'No readable text on that page (it may need JavaScript or a login). Copy the text and use Paste text instead.' }, 422, cors);
  return reply({ url: r.url, title: title || fallbackName, text: text.slice(0, 400000) }, 200, cors);
}
function htmlText(html) {
  let h = html.replace(/<!--[\s\S]*?-->/g, ' ').replace(/<(script|style|noscript|svg|template|iframe|form|nav|footer|aside)\b[\s\S]*?<\/\1>/gi, ' ');
  const main = /<(main|article)\b[^>]*>([\s\S]*?)<\/\1>/i.exec(h);
  if (main && main[2].replace(/<[^>]+>/g, '').trim().length > 400) h = main[2];
  h = h.replace(/<h([1-6])\b[^>]*>/gi, (m, n) => '\n' + '#'.repeat(+n) + ' ').replace(/<li\b[^>]*>/gi, '\n- ').replace(/<\/t[dh]>/gi, ' | ')
    .replace(/<\/(p|div|section|tr|h[1-6]|blockquote|pre|dd|dt|figcaption|table|ul|ol)>/gi, '\n').replace(/<tr\b[^>]*>/gi, '\n').replace(/<(br|hr)\s*\/?>/gi, '\n').replace(/<[^>]+>/g, ' ');
  return decodeEntities(h).replace(/[ \t\u00a0]+/g, ' ').replace(/ *\n */g, '\n').replace(/\n{3,}/g, '\n\n').trim();
}
function decodeEntities(s) {
  const m = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: ' ', ndash: '–', mdash: '—', hellip: '…', rsquo: '’', lsquo: '‘', rdquo: '”', ldquo: '“', copy: '©', middot: '·', bull: '•' };
  return s.replace(/&#x([0-9a-f]+);/gi, (x, h) => { try { return String.fromCodePoint(parseInt(h, 16)); } catch (e) { return ''; } })
    .replace(/&#(\d+);/g, (x, d) => { try { return String.fromCodePoint(+d); } catch (e) { return ''; } })
    .replace(/&([a-z]+);/gi, (x, n) => m[n.toLowerCase()] !== undefined ? m[n.toLowerCase()] : x);
}
function b64std(buf) { const u = new Uint8Array(buf); let s = ''; for (let i = 0; i < u.length; i += 0x8000) s += String.fromCharCode.apply(null, u.subarray(i, i + 0x8000)); return btoa(s); }

function reply(obj, status, headers) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { ...headers, 'content-type': 'application/json', 'cache-control': 'no-store' },
  });
}
