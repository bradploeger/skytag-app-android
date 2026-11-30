// Airspace 3D: live-traffic relay (Cloudflare Worker).
//
// The free community ADS-B feeds (adsb.lol, airplanes.live) don't send CORS headers, so a web page
// can't read them directly. This worker forwards one kind of request, "aircraft within R nautical
// miles of a point", adds CORS headers for the viewer's site, and caches each answer for a few
// seconds so several open tabs share one upstream call. Setup steps are in README.md next to this file.
//
// Privacy (also serves the AeroSpotter mobile app):
//  - Locations are rounded to 0.1 degree (about 11 km) before they are used for anything, including the
//    cache key and the upstream request, so nothing more precise is ever stored or passed on.
//  - The worker never logs requests, IP addresses or locations. Keep Workers Logs / Observability, Traces
//    and Logpush switched OFF for this worker in the Cloudflare dashboard (see README.md).
//  - Upstream feeds see Cloudflare's address, not the user's: no client headers are forwarded.

// Sites allowed to use this relay. Add your own if you host a copy of the viewer elsewhere.
const ALLOWED_ORIGINS = [
  'https://bradploeger.github.io',
  'http://localhost:8000',
  'http://127.0.0.1:8000',
];

// Tried in order; the first that answers wins. Both speak the ADSBExchange v2 format.
const UPSTREAMS = [
  (lat, lon, r) => `https://api.adsb.lol/v2/point/${lat}/${lon}/${r}`,
  (lat, lon, r) => `https://api.airplanes.live/v2/point/${lat}/${lon}/${r}`,
];

const CACHE_SECONDS = 5;

// Optional: start the "Refresh TFRs" GitHub workflow on a timer. GitHub's own schedule for it is best-effort and
// often skips hours. Does nothing unless the worker has a GITHUB_TOKEN secret and a Cron Trigger (see README.md).
const TFR_WORKFLOW = 'https://api.github.com/repos/bradploeger/bradploeger.github.io/actions/workflows/tfr.yml/dispatches';

export default {
  async scheduled(event, env, ctx) {
    if (!env.GITHUB_TOKEN) return;
    const res = await fetch(TFR_WORKFLOW, {
      method: 'POST',
      headers: {
        'Authorization': `Bearer ${env.GITHUB_TOKEN}`,
        'Accept': 'application/vnd.github+json',
        'X-GitHub-Api-Version': '2022-11-28',
        'User-Agent': 'Airspace3D-relay',
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ ref: 'main' }),
    });
    if (res.status !== 204) console.log('TFR workflow dispatch failed: HTTP ' + res.status + ' ' + (await res.text()).slice(0, 300));
  },

  async fetch(request, env, ctx) {
    const origin = request.headers.get('Origin') || '';
    const allowed = ALLOWED_ORIGINS.includes(origin);
    const cors = {
      'Access-Control-Allow-Origin': allowed ? origin : ALLOWED_ORIGINS[0],
      'Access-Control-Allow-Methods': 'GET, OPTIONS',
      'Access-Control-Max-Age': '86400',
      'Vary': 'Origin',
    };
    if (request.method === 'OPTIONS') return new Response(null, { status: 204, headers: cors });
    if (request.method !== 'GET') return new Response('Method not allowed', { status: 405, headers: cors });
    if (origin && !allowed) return new Response('Origin not allowed', { status: 403, headers: cors });

    const m = new URL(request.url).pathname.match(/^\/v2\/point\/(-?\d+(?:\.\d+)?)\/(-?\d+(?:\.\d+)?)\/(\d+(?:\.\d+)?)\/?$/);
    if (!m) return new Response('Use /v2/point/{lat}/{lon}/{radius_nm}', { status: 404, headers: cors });
    // Privacy: snap to a 0.1-degree grid (about 11 km). The AeroSpotter app already sends grid values; a
    // request that wasn't on the grid gets its radius widened by the most the snap can move the centre
    // (half a cell each way, about 4.3 nm), so it still covers the whole area that was asked for.
    const onGrid = GRID_VALUE.test(m[1]) && GRID_VALUE.test(m[2]);
    const lat = snap(Math.max(-90, Math.min(90, +m[1])));
    const lon = snap(Math.max(-180, Math.min(180, +m[2])));
    const r = Math.max(1, Math.min(250, Math.ceil(+m[3] + (onGrid ? 0 : 4.3))));

    const cache = caches.default;
    const key = new Request(`https://relay.cache/v2/point/${lat}/${lon}/${r}`);
    let hit = await cache.match(key);
    if (hit) return withHeaders(hit, cors, 'HIT');

    let lastErr = 'no upstream';
    for (const make of UPSTREAMS) {
      const url = make(lat, lon, r);
      try {
        const res = await fetch(url, {
          headers: { 'Accept': 'application/json', 'User-Agent': 'Airspace3D-relay (+https://bradploeger.github.io/tools/airspace/)' },
          signal: AbortSignal.timeout(8000),
        });
        if (!res.ok) { lastErr = `${new URL(url).host} HTTP ${res.status}`; continue; }
        const body = await res.text();
        const out = new Response(body, {
          headers: { 'Content-Type': 'application/json', 'Cache-Control': `public, max-age=${CACHE_SECONDS}`, 'X-Upstream': new URL(url).host },
        });
        ctx.waitUntil(cache.put(key, out.clone()));
        return withHeaders(out, cors, 'MISS');
      } catch (e) {
        lastErr = `${new URL(url).host}: ${e.message}`;
      }
    }
    return new Response(JSON.stringify({ error: lastErr }), { status: 502, headers: { ...cors, 'Content-Type': 'application/json' } });
  },
};

const GRID_VALUE = /^-?\d+(?:\.\d)?$/;

// Round to one decimal place and return it as text, e.g. 40.6449 -> "40.6", -0.04 -> "0.0".
function snap(v) {
  const r = Math.round(v * 10) / 10;
  return (r === 0 ? 0 : r).toFixed(1);
}

function withHeaders(res, extra, cacheState) {
  const h = new Headers(res.headers);
  for (const [k, v] of Object.entries(extra)) h.set(k, v);
  h.set('X-Relay-Cache', cacheState);
  return new Response(res.body, { status: res.status, headers: h });
}
