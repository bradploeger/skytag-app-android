# Live-traffic relay for Airspace 3D

Brad's Toolbox runs its own copy at `https://ads-b.arkturis.com`, and the viewer uses it by
default. You only need these steps to run a relay of your own, for example for a copy of the
viewer hosted elsewhere.

The free community ADS-B feeds the viewer uses ([adsb.lol](https://adsb.lol) and
[airplanes.live](https://airplanes.live)) don't allow requests from web pages on other sites
(they send no CORS headers). This tiny Cloudflare Worker sits in between: the viewer asks the
worker, the worker asks the feed, and the answer comes back with the headers a browser needs.

Cloudflare's free plan allows 100,000 requests a day. One open viewer polling every 10 seconds
uses about 8,600 a day, and the worker caches each answer for 5 seconds so tabs looking at the
same area share calls.

## Set it up (about 5 minutes)

1. Sign in or create a free account at <https://dash.cloudflare.com>.
2. Go to **Workers & Pages → Create → Create Worker**. Name it something like `airspace-relay`
   and click **Deploy** (it deploys a placeholder first).
3. Click **Edit code**, replace everything with the contents of [`worker.js`](worker.js), and
   click **Deploy**.
4. Copy the worker's address, e.g. `https://airspace-relay.yourname.workers.dev`.
5. Open the viewer, expand **Traffic → Live data source**, paste the address into **Relay
   address**, and choose **Live**. The address is saved in your browser.

To check it by hand, open
`https://airspace-relay.yourname.workers.dev/v2/point/40.64/-73.78/30` in a browser. You
should see JSON with an `ac` list of aircraft near JFK.

## Optional: keep the TFR list fresh

The TFR copy in this repo is refreshed by the "Refresh TFRs" GitHub workflow. GitHub runs its
schedule on a best-effort basis and can skip hours, so the worker can start the workflow on a timer instead:

1. On GitHub, create a **fine-grained personal access token** (Settings → Developer settings →
   Personal access tokens → Fine-grained tokens) with access to only this repository and the
   permission **Actions: Read and write**. Note its expiry date: the refresh stops when it expires.
2. In the Cloudflare dashboard, open the worker → **Settings → Variables and Secrets → Add**,
   type **Secret**, name `GITHUB_TOKEN`, value the token.
3. **Settings → Trigger Events → Add → Cron Triggers**, schedule `*/30 * * * *`.
4. Redeploy the worker with the current `worker.js` if you haven't since this section was added.

Each run of the timer makes one request to GitHub. The workflow then fetches the TFRs and
commits only when they changed. Failed starts show in the worker's logs.

## Privacy settings (required for the AeroSpotter app)

The relay also serves the AeroSpotter mobile app, which promises users that no location more
precise than 0.1 degree, and no personal or device data, is ever saved or logged. The worker code
keeps that promise (it rounds every location to 0.1 degree and logs nothing about requests), but
Cloudflare can also record requests on its side if logging is switched on. In the dashboard, open the
worker and check:

- **Settings → Observability**: Workers Logs **off**, Traces **off**. (In `wrangler.toml`, the
  equivalent is `[observability] enabled = false`.)
- **Analytics & Logs → Logpush** (account and zone): no jobs that include this worker or `ads-b.arkturis.com`.
- Don't attach Tail Workers or use `wrangler tail` against production; both stream full requests.

Cloudflare necessarily sees each visitor's IP address in order to answer the request. It does not
appear in anything the worker stores, and the upstream feeds only see Cloudflare's address.

## Notes

- **Who can use it.** `ALLOWED_ORIGINS` at the top of `worker.js` lists the sites allowed to
  call the relay from a browser. Add yours if you host a copy of the viewer elsewhere.
- **Fair use.** Both feeds are free, community-run services. adsb.lol data is licensed
  [ODbL 1.0](https://opendatacommons.org/licenses/odbl/summary/); airplanes.live is for
  non-commercial use. Keep the update interval at 5 seconds or slower.
- **A local receiver.** If you run your own readsb / tar1090 receiver, you don't need the relay
  for your own area: put its `aircraft.json` address in the Relay address box instead, as long as
  it sends `Access-Control-Allow-Origin` headers.
