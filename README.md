# SkyTag

A "star finder" for aircraft: hold up your phone and live aircraft are labelled in the camera view.
Tap a label for the flight's details. Android first (Kotlin + Jetpack Compose); iOS later.

Traffic comes from the Arkturis ADS-B relay (`https://ads-b.arkturis.com`), the same Cloudflare
Worker that feeds Airspace 3D on Brad's Toolbox.

## Build and run

1. Install the latest **Android Studio** and open this folder (`File → Open`). Let it sync; it will
   download Gradle 8.14.3, the Android Gradle Plugin and the libraries.
   - If Studio offers to upgrade the Android Gradle Plugin or libraries, accepting is fine.
2. Plug in an Android phone with **USB debugging** on (Settings → About → tap Build number 7 times,
   then Developer options → USB debugging), choose it in the toolbar and press **Run**.
   An emulator works for the UI but has no real compass or camera, so test on a phone.
3. Unit tests: `./gradlew test` (or right-click `app/src/test` → Run tests).

Requirements baked in: `minSdk 26` (Android 8.0), `targetSdk 36` (required by Google Play for new
apps since 31 Aug 2026).

## How it works

| Piece | File |
|---|---|
| Camera preview (display only, nothing captured) | `camera/CameraPreview.kt` |
| Which way the phone points (rotation-vector sensor, smoothed) | `sensors/OrientationTracker.kt` |
| Your position + magnetic declination, memory only | `sensors/LocationTracker.kt` |
| The 0.1° privacy grid | `privacy/CoarseLocation.kt` |
| The one network call, and the feed parser | `data/AdsbClient.kt` |
| Aircraft model + dead reckoning between updates | `data/Aircraft.kt` |
| Geodesy (WGS84 → East-North-Up) and camera projection | `geo/Geo.kt`, `geo/Projector.kt` |
| Colour schemes, softkeys, panel style | `ui/Pfd.kt` |
| Overlay drawing (brackets, data tags, horizon, boresight, edge chevrons) | `ui/SkyOverlay.kt` |
| Azimuth and elevation tapes | `ui/Tapes.kt` |
| Screens and panels | `ui/SpotterScreen.kt`, `ui/Panels.kt`, `ui/IntroScreen.kt` |

Every 5 seconds while the app is on screen, it asks the relay for aircraft within 60 nm of your
0.1° grid cell, then works out on the phone where each one is relative to your exact position,
moves it forward along its track between updates, and projects it onto the screen using the
camera's real focal length. Off-screen aircraft get arrows at the screen edge; pick one from
**Nearby** and an arrow guides you to it.

**Display.** The interface is modelled on a Garmin G1000 primary flight display: a data bar across the
top, an azimuth tape (like the heading tape) and an elevation tape (like the altitude tape) that move
with the phone at the same scale as the view, a fixed boresight symbol, corner brackets around each
aircraft and data tags that grow as traffic gets closer, a selected target in magenta with bugs on both
tapes, yellow advisories and softkeys along the bottom (NRST, RNG−/RNG+, GND, SETUP). Setup offers five
colour schemes: G1000, Night (red), Green phosphor, Amber and High contrast. Colours are defined in
`ui/Pfd.kt`.

<img src="docs/ui-preview.png" width="300" alt="Design preview of the SkyTag display">

*Design preview (drawn from the same layout values; not a device screenshot).*

**Calibration.** Phone compasses are often a few degrees off. Settings has a compass correction
and a scale slider; the horizon line and compass points help you see whether things line up.

## Privacy design

Requirement: no personal, device or location data more precise than 0.1° is ever saved or logged,
anywhere in the system.

**On the phone**
- Precise location stays in memory and is only used for on-screen geometry. It's dropped when the app
  goes to the background.
- The only network request carries the grid cell (`/v2/point/40.6/-73.8/60`). `CoarseCell` is the only
  type the network code accepts, and it can only format one decimal place (tested against 200,000
  random positions).
- The radius is fixed (60 nm = largest range 55 nm + worst-case 4.3 nm cell offset), so it reveals
  nothing and nearby users share the relay's cache.
- Android's default User-Agent includes the phone model and build; the app replaces it with
  `SkyTag/1`. No cookies, IDs or API keys. The only query parameter is `path=1`, the same for
  everyone, which returns forecast paths for all aircraft in the area (never just the one tapped).
- Writes nothing to storage: no preferences, files or databases (settings reset on close). Backup and
  device transfer are disabled.
- No analytics, crash reporting, ads, Firebase or Google Play services. Location uses the platform
  `LocationManager`.
- Release builds strip all `android.util.Log` calls (R8 rule in `proguard-rules.pro`).
- HTTPS only; user-installed certificate authorities are not trusted.
- Camera: preview only. No capture or analysis use case is bound.

**On the relay** (`relay/`)
- The updated `worker.js` rounds every location to 0.1° before using it for the cache key or the
  upstream request (it used to keep 0.01°), and widens the radius for off-grid requests from the web
  viewer so Airspace 3D still gets full coverage.
- It never logs requests. **You need to check three Cloudflare settings** (Workers Logs/Traces off,
  no Logpush, no tail). They're listed in `relay/README.md`.
- Upstream feeds (adsb.lol, airplanes.live) see only Cloudflare's address and the 0.1° cell.

**What can't be promised.** Cloudflare has to see each user's IP address to answer the request, and
handles it under its own policy. The worker doesn't store it. Google Play and Android themselves
collect data under Google's terms, outside the app's control.

The relay's source lives in `bradploeger.github.io` (`tools/airspace/proxy/`); `relay/` here is a
copy for reference. The privacy change is
[PR #7](https://github.com/bradploeger/bradploeger.github.io/pull/7) there. After merging it, paste
`worker.js` into the Cloudflare worker and deploy.

## Before publishing on Google Play

- **Name and icon.** Search both stores for apps already called SkyTag, and replace the placeholder icon.
- **Data safety form.** Declare *Approximate location* as collected (it is sent off the device),
  processed ephemerally, not stored, required for core functionality, encrypted in transit. Declare no
  other data types. Precise location is used only on the device, which Play doesn't count as
  collection, but say so in the privacy policy.
- **Privacy policy URL.** Required because the app uses location and camera. A draft is in
  `PRIVACY.md`; host it (e.g. on arkturis.com) and link it in the listing.
- **Location permission.** The app asks for precise location for continuous use while it's open (not a
  one-off action), so the Android 17 "location button" rule for one-time precise access shouldn't
  apply at `targetSdk 36`. Approximate-only works, with a warning that labels may be off.
- **Signing.** Create an upload key in Android Studio (Build → Generate Signed App Bundle) and keep the
  keystore out of git (`.gitignore` already excludes `*.jks`).
- **Feed terms.** adsb.lol data is ODbL-licensed and airplanes.live has its own terms; check both allow
  use in a paid app, and add attribution in the app's about text.

## Toward iOS

The core is small and plain on purpose (`privacy/`, `geo/`, `data/` have no Android code), so it
ports to Swift almost line for line. On iOS, CoreMotion's `xTrueNorthZVertical` reference frame and
CoreLocation give the same inputs; the rest is SwiftUI + AVFoundation preview.
