// Second Brain: Google sign-in helper (Cloudflare Worker)
//
// Lets the calendar stay connected without reconnecting every hour.
// It only swaps Google codes/keys for short-lived access passes.
// It stores nothing. The long-term key is kept only in your own browser.
//
// Setup (Cloudflare dashboard): paste this file as the Worker's code, then add
// a Secret named GOOGLE_CLIENT_SECRET with your Google OAuth client secret.
// For the meeting notetaker, also add a Secret named GROQ_API_KEY (console.groq.com).
//
// Reminders (namaz, office, meetings) as notifications, even when the app is closed:
//   1. Create a KV namespace and bind it to this Worker with the variable name PUSH.
//   2. Add a Cron Trigger that runs every minute:  * * * * *
// The Worker creates its own push signing keys and keeps them in that KV store.
// It stores: this PC's push address, your reminder settings, jamaat times and the
// title/time/join link of your next 7 days of meetings. Nothing else.

const GOOGLE_CLIENT_ID = '866829463248-64s5kvv0qnnk26ncgnmqd711fv1tp47m.apps.googleusercontent.com';
const ALLOWED_ORIGINS = ['https://umairxalii.github.io', 'http://localhost:8000'];

export default {
  async fetch(request, env) {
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
    const dead = [];
    await Promise.all(Object.entries(devs).map(async ([id, dev]) => {
      if (!dueItems(dev, t, t + 60000).length) return;
      const status = await sendPush(dev, env);
      if (status === 404 || status === 410) dead.push(id);
    }));
    if (dead.length) { dead.forEach(id => delete devs[id]); await env.PUSH.put('devices', JSON.stringify(devs)); }
  },
};

// ---------- Reminders (Web Push) ----------
// The push itself carries no content. When it arrives, the app's service worker asks /push/due
// what to show, so nothing needs encrypting and the reminder text never passes through Google's push servers.
const PRAYERS = [['fajr', 'Fajr'], ['dhuhr', 'Dhuhr'], ['asr', 'Asr'], ['maghrib', 'Maghrib'], ['isha', 'Isha']];
const SITE = 'https://umairxalii.github.io/second-brain/';

async function push(request, env, cors) {
  if (!env.PUSH) return reply({ error: 'push_not_configured', error_description: 'Bind a KV namespace named PUSH to this Worker.' }, 500, cors);
  const path = new URL(request.url).pathname;
  let body = {};
  try { body = await request.json(); } catch (e) { /* empty body */ }
  if (path === '/push/key') { const k = await vapidKeys(env); return reply({ key: k.pub }, 200, cors); }
  const id = String(body.id || '');
  if (!/^[A-Za-z0-9_-]{20,64}$/.test(id)) return reply({ error: 'bad_request' }, 400, cors);
  const devs = await loadDevices(env);

  if (path === '/push/sync') {
    const sub = body.subscription;
    if (!sub || typeof sub.endpoint !== 'string' || !/^https:\/\//.test(sub.endpoint) || sub.endpoint.length > 1000) return reply({ error: 'bad_request' }, 400, cors);
    const dev = {
      sub: { endpoint: sub.endpoint },
      tz: typeof body.tz === 'string' && body.tz.length < 60 ? body.tz : 'Asia/Karachi',
      rules: cleanRules(body.rules),
      meetings: (Array.isArray(body.meetings) ? body.meetings : []).slice(0, 300).map(m => ({
        id: String(m.id || '').slice(0, 120), at: +m.at || 0, title: String(m.title || 'Meeting').slice(0, 200), url: /^https:\/\//.test(m.url || '') ? String(m.url).slice(0, 500) : '',
      })).filter(m => m.at > Date.now() - 3600000),
      test: devs[id] && devs[id].test || 0,
    };
    if (JSON.stringify(devs[id] || {}) !== JSON.stringify(dev)) { devs[id] = dev; await env.PUSH.put('devices', JSON.stringify(devs)); }
    return reply({ ok: true }, 200, cors);
  }
  const dev = devs[id];
  if (path === '/push/off') { if (dev) { delete devs[id]; await env.PUSH.put('devices', JSON.stringify(devs)); } return reply({ ok: true }, 200, cors); }
  if (!dev) return reply({ error: 'not_registered' }, 404, cors);
  if (path === '/push/due') { const now = Date.now(); return reply({ items: dueItems(dev, now - 150000, now + 60000) }, 200, cors); }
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
  };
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

// Every reminder due in [from, to)
function dueItems(dev, from, to) {
  const out = []; const R = dev.rules || {}; const tz = dev.tz || 'Asia/Karachi';
  for (let m = Math.ceil(from / 60000) * 60000; m < to; m += 60000) {
    const w = wall(m, tz);
    if (R.namaz && R.namaz.on) PRAYERS.forEach(([k, l]) => {
      const t = R.namaz.times && R.namaz.times[k]; if (!t) return;
      if (hmShift(t, -R.namaz.lead) !== w.hm) return;
      out.push({ id: 'n-' + k + '-' + w.date, kind: 'namaz', title: R.namaz.lead ? l + ' jamaat in ' + R.namaz.lead + ' min' : l + ' jamaat now',
        body: 'Jamaat at ' + hm12(t) + '. Time to wrap up and make wudu.', url: './#habits', sticky: true });
    });
    if (R.office && R.office.on && (R.office.days || []).includes(w.dow)) {
      if (R.office.in === w.hm) out.push({ id: 'o-in-' + w.date, kind: 'office', title: 'Time to check in', body: 'It’s ' + hm12(w.hm) + '. Check in for the office.', url: './#myday', sticky: true });
      if (R.office.out === w.hm) out.push({ id: 'o-out-' + w.date, kind: 'office', title: 'Time to check out', body: 'It’s ' + hm12(w.hm) + '. Wrap up and check out.', url: './#myday', sticky: true });
    }
  }
  if (R.meet && R.meet.on) (dev.meetings || []).forEach(ev => {
    const pre = ev.at - R.meet.lead * 60000;
    if (R.meet.lead && pre >= from && pre < to) out.push({ id: 'm-' + ev.id + '-pre', kind: 'meet', title: ev.title, body: 'Starts in ' + R.meet.lead + ' min · ' + at12(ev.at, tz), url: './#calendar', join: ev.url, sticky: true });
    if (R.meet.start && ev.at >= from && ev.at < to) out.push({ id: 'm-' + ev.id + '-now', kind: 'meet', title: 'Starting now: ' + ev.title, body: at12(ev.at, tz) + (ev.url ? ' · click Join to open the call' : ''), url: './#calendar', join: ev.url, sticky: true });
  });
  if (dev.test && dev.test >= from - 60000 && dev.test < to) out.push({ id: 'test-' + dev.test, kind: 'test', title: 'Notifications are working', body: 'This is how your namaz, office and meeting reminders will look.', url: './#notifications' });
  return out;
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

function b64u(buf) {
  let s = ''; new Uint8Array(buf).forEach(b => { s += String.fromCharCode(b); });
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

// Meeting notetaker: forwards one short audio chunk to Groq's Whisper and returns the text.
// Needs a Secret named GROQ_API_KEY. Audio is passed through, never stored.
async function transcribe(request, env, cors) {
  if (!env.GROQ_API_KEY) return reply({ error: 'server_not_configured', error_description: 'Add the GROQ_API_KEY secret in Cloudflare.' }, 500, cors);
  const audio = await request.arrayBuffer();
  if (audio.byteLength < 1000) return reply({ text: '' }, 200, cors);
  if (audio.byteLength > 20 * 1024 * 1024) return reply({ error: 'too_large' }, 413, cors);
  const type = (request.headers.get('content-type') || 'audio/webm').split(';')[0];
  const ext = type.includes('ogg') ? 'ogg' : type.includes('mp4') ? 'mp4' : type.includes('wav') ? 'wav' : 'webm';
  const form = new FormData();
  form.append('file', new Blob([audio], { type }), 'chunk.' + ext);
  form.append('model', 'whisper-large-v3');
  form.append('response_format', 'json');
  form.append('temperature', '0');
  const prompt = (new URL(request.url).searchParams.get('prompt') || '').slice(0, 800);
  if (prompt) form.append('prompt', prompt);
  let g;
  try {
    g = await fetch('https://api.groq.com/openai/v1/audio/transcriptions', {
      method: 'POST',
      headers: { Authorization: 'Bearer ' + env.GROQ_API_KEY },
      body: form,
    });
  } catch (e) {
    return reply({ error: 'groq_unreachable' }, 502, cors);
  }
  const j = await g.json().catch(() => ({}));
  if (!g.ok) return reply({ error: (j.error && j.error.code) || 'groq_error', error_description: (j.error && j.error.message) || ('Groq error ' + g.status) }, g.status, cors);
  return reply({ text: j.text || '' }, 200, cors);
}

function reply(obj, status, headers) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { ...headers, 'content-type': 'application/json', 'cache-control': 'no-store' },
  });
}
