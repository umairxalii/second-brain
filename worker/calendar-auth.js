// Second Brain: Google sign-in helper (Cloudflare Worker)
//
// Lets the calendar stay connected without reconnecting every hour.
// It only swaps Google codes/keys for short-lived access passes.
// It stores nothing. The long-term key is kept only in your own browser.
//
// Setup (Cloudflare dashboard): paste this file as the Worker's code, then add
// a Secret named GOOGLE_CLIENT_SECRET with your Google OAuth client secret.
// For the meeting notetaker, also add a Secret named GROQ_API_KEY (console.groq.com).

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
};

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
