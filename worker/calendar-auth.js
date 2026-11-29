// Second Brain: Google sign-in helper (Cloudflare Worker)
//
// Lets the calendar stay connected without reconnecting every hour.
// It only swaps Google codes/keys for short-lived access passes.
// It stores nothing. The long-term key is kept only in your own browser.
//
// Setup (Cloudflare dashboard): paste this file as the Worker's code, then add
// a Secret named GOOGLE_CLIENT_SECRET with your Google OAuth client secret.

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

function reply(obj, status, headers) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { ...headers, 'content-type': 'application/json', 'cache-control': 'no-store' },
  });
}
