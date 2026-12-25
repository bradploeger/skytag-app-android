# SkyTag

A "star finder" for aircraft: hold up your phone and live aircraft are labelled in the camera view.
Tap a label for the flight's details. Android first (Kotlin + Jetpack Compose); iOS later.

Traffic comes from the Arkturis aircraft position forecaster (`https://ads-b.arkturis.com`,
[aircraft-position-forecaster](https://github.com/bradploeger/aircraft-position-forecaster)), which
gathers positions and flight plans from several public sources, including adsb.lol, and also feeds
Airspace 3D on Brad's Projects. Forecast paths come only from flight-plan data; other aircraft are
shown where they were last reported.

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
| The two network calls (traffic and cloud reports) and their parsers | `data/AdsbClient.kt` |
| Aircraft model + dead reckoning between updates | `data/Aircraft.kt` |
| Whether clouds are probably in the way of an aircraft | `geo/Clouds.kt` |
| Whether an aircraft is lost in haze | `geo/Haze.kt` |
| VFR, MVFR, IFR or LIFR at an airport | `geo/FlightCategory.kt` |
| Geodesy (WGS84 → East-North-Up) and camera projection | `geo/Geo.kt`, `geo/Projector.kt` |
| Colour schemes, softkeys, panel style | `ui/Pfd.kt` |
| Overlay drawing (brackets, lock markers, data tags, horizon, edge chevrons) | `ui/SkyOverlay.kt` |
| 3D scope and lock markers | `ui/Scope.kt` |
| 3D view: screen, web view, and messages to the page | `ui/Airspace3dScreen.kt`, `view3d/AirspaceWeb.kt`, `view3d/AirspaceBridge.kt` |
| Screens and panels | `ui/SpotterScreen.kt`, `ui/Panels.kt`, `ui/WeatherSheet.kt`, `ui/IntroScreen.kt` |

Every 5 seconds while the app is on screen (20 in low power mode), it asks the forecaster for aircraft within 45 nm of
your 0.1° grid cell, then works out on the phone where each one is relative to your exact position,
moves aircraft with a forecast along their path between updates (others stay where they were last
reported), and projects them onto the screen using the camera's real focal length. On the Minimal skin, off-screen aircraft get arrows at the screen edge; pick one from
**CONTACTS** and an arrow guides you to it.

**Look.** Every screen uses one design, modelled on a sci-fi warship console and matched to Airspace 3D: dark panels with cut
corners, fixed-width readouts, condensed labels, and lower-case units ("4,500 ft", "9.6 nm"). The pieces are in `ui/Pfd.kt`
(`pfdPanel`, `Softkey`, `PfdSheet`, `drawTag`, `Readout`, `monoText`, `condensedText`); build new screens from them rather than from
stock Material components. There are six colour schemes. The fonts are Barlow Semi Condensed and JetBrains Mono (SIL Open
Font License; the licences are in `app/src/main/assets/airspace/vendor/fonts/`).

**Displays** (SETUP → DISPLAY):
- **Vector Scope** (default, `ui/Scope.kt`): a 3D scope across the bottom of the screen, drawn as an oval volume with you at its
  centre. The flat oval through the middle is your level: up is where the phone points, contacts behind you are in the near
  half, and the brighter part of the rim is what the camera sees. Contacts are squares that grow as traffic gets
  closer, on stalks that show elevation angle (square-root scaled; dashed and hanging down below the horizon). A ring turns
  around you like a radar sweep and contacts light up as it passes. The sun and moon sit on the outside. The contact list and
  details card take its place while they're open, and an arrow at the edge points to a selected aircraft that's out of view.
- **Minimal**: corner brackets and data tags, a small centre cross and a data bar across the top, with no scope.

**New contact alert** (SETUP → TRAFFIC, off by default, `ContactPing.kt`): a soft tone or a vibration, each short or long,
when a new aircraft comes into range. The tone is made in code rather than played from a recording, and stays quiet when the phone
is on silent. Several arrivals at once make one alert, at least 5 seconds apart.

The main screen has only CONTACTS, WEATHER and SETUP (plus CAMERA while the camera is off); range and ground traffic are set in
Setup.

**Above the clouds** (SETUP → TRAFFIC → Gray out traffic above clouds, on by default, `geo/Clouds.kt`, `geo/Ceiling.kt`): aircraft that are
probably hidden by cloud turn gray and say ABOVE CLOUDS, going by airport weather reports (METARs). The sky is treated as a volume of cloud: each
reported layer is a band about 2,000 ft deep filling the share of the sky its cover says (FEW about 2 eighths, SCT 3 to 4, BKN 6, OVC nearly all;
overcast above 20,000 ft counts for 70% because it's usually thin). The airports are joined into triangles, and the cloud anywhere inside one is a mix
of its three corners, so the deck changes smoothly between airports instead of jumping to whichever is nearest. Outside the triangles (or where
airports are over 50 nm apart) the nearest airport within 25 nm stands in. The line of sight to each aircraft is followed through that volume, and the
chance it gets through every bit of cloud is multiplied up: a shallow look crosses a layer sideways for miles and meets cloud after cloud, a look
straight up only once. Under a 10% chance of a clear view the aircraft is grayed out; under 35%, the details card says clouds may hide it at times.
Where the forecaster has a live scan from the **GOES-East satellite** (NOAA's Cloud Cover Layers, every 5 minutes, day and night, `geo/SatCloud.kt`),
its cover in five height bands above sea level (0, 5,000, 10,000, 18,000 and 24,000 ft up) is the cloud instead, so the check follows the sky as it is
now rather than as an airport saw it up to an hour ago. The satellite sees tops, not bases, so where nearby airports put the lowest base partway up
a band, the cloud starts there. Where it has no reading, or the scan is over 20 minutes old, airport reports alone build the volume.
Reports older than 65 minutes are ignored, by every check that uses them. The forecaster downloads every report from the National Weather Service at once and answers `/v2/clouds/{lat}/{lon}/{nm}`,
so the phone contacts nobody new. Without that endpoint the app works as before.

**IMC reduction** (switch at the top of WEATHER, `geo/Haze.kt`): when the airport nearest your grid cell reports
visibility under 10 miles, aircraft you probably can't see through it are left out, and a note at the top says so and how many. It isn't a saved
setting: it's on again every time the app opens, and it never changes Range in Setup. Most
murk is in the lowest few thousand feet (5,000 ft is assumed), so what counts is how much of your line of sight is in it: in 3-mile visibility a low
aircraft 10 nm away is hidden, and a jet at 35,000 ft at the same distance isn't. The selected aircraft and emergencies aren't hidden. Under about 5 miles,
the app also asks the server for a smaller area, and nothing beyond it shows.

**Weather** (the WEATHER key, or tap the visibility note, `ui/WeatherSheet.kt`): the airport reports behind those two checks. You're in the middle, north
up, with an arrow toward each of the 8 nearest airports; distances are square-root scaled. The list gives each one's clouds, visibility, report age
and VFR, MVFR, IFR or LIFR (`geo/FlightCategory.kt`), and says which one the haze check goes by and which are graying out aircraft. It only shows
reports the checks already downloaded, so it needs at least one of them on.

**From and to.** The details card shows the departure and arrival airports of aircraft with an FAA flight plan, when the
forecaster sends them (`dep`, `arr`). Cities come from a table built into the app (`scripts/build-airports.py`, data from
[OurAirports](https://ourairports.com/data/), public domain), so looking one up never uses the network.

**Aircraft models.** The details card shows a turning model of the aircraft's class, the same shapes as Airspace 3D
(`ui/ModelView.kt`). After rebuilding the 3D page, run `node scripts/build-models.js` to update them.

<img src="docs/ui-preview.png" width="300" alt="SkyTag with an aircraft selected"> <img src="docs/setup-preview.png" width="300" alt="Setup">

*Rendered from the app's own code with made-up traffic and no camera; not device screenshots.*

**3D view.** Tap an aircraft, then VIEW IN 3D, to see it among the traffic, FAA airspace, charts and terrain
around you. This is [Airspace 3D](https://bradploeger.com/tools/airspace/) in its app mode, bundled in
`app/src/main/assets/airspace/` and shown in a web view; SkyTag draws the controls and passes in the traffic it
already fetched. A cyan wedge from your position shows the part of the sky your phone is pointed at, in real distances and
altitudes, so an aircraft inside it is one the camera view would show (Setup → DISPLAY → Show your view in 3D). The camera
is off while it's open, and with that switch off so is the compass. Don't edit the bundled copy by hand: change the page in
the [website repo](https://github.com/bradploeger/bradploeger.github.io), then rebuild it from a checkout next to this one:

```sh
node ../bradploeger.github.io/tools/airspace/scripts/build-app.js app/src/main/assets/airspace
```

**Calibration.** Phone compasses are often a few degrees off. Setup → SIGHT THE SUN OR MOON
(`ui/Sighting.kt`) corrects this against the sky: the app computes the body's position on the phone
from the time and your location (`geo/Astro.kt`: Meeus, *Astronomical Algorithms*, ch. 25 and 47, with
the Moon's parallax and refraction; about 0.01° for the Sun and a few hundredths of a degree for the
Moon), draws it at its true size and phase where the compass says it is, and you drag that marker onto
the real disc. The first sighting, near the centre, sets the compass correction; an optional second
one, with the body in a target circle above or below the centre, sets the scale
(`geo/Calibration.kt`). Setup → SHOW SUN AND MOON (on by default) marks both in the main view, so a
compass that has drifted is obvious: if the marker isn't on the real disc, aircraft labels are off by
the same amount. The scope marks the sun and moon at their direction and height.

**Battery.** The overlay and scope redraw at most 15 times a second rather than at the
display's full rate (up to 120 Hz), and the app asks for a 60 Hz display mode. The camera preview uses
the SurfaceView path at about 960×720 and 10-15 fps, location comes from the fused provider alone
every 10 s, and the orientation sensor samples at 30 Hz. Setup → LOW POWER MODE (also on automatically
with Battery Saver) polls every 20 s instead of 5 s and takes a location every 60 s instead of 10 s.

**Traffic filters.** Setup → HIDE TRAFFIC BELOW (off, 1°, 2°, 3°, 5° or 8°) leaves off aircraft lower in
the sky than the cutoff, such as approaches to a nearby airport hidden by buildings and trees; the
angle already accounts for distance. A selected aircraft always shows, and the contact list shows
everything. When the phone's GPS says you're moving faster than about 60 kt, an aircraft within a
quarter mile and 500 ft of you is taken to be the one you're riding in and left off
(`geo/TrafficFilter.kt`). When the app opens with the sun or moon up, it offers a sighting; untick "Ask me each
time" to stop that, or switch it in Setup → ASK TO SIGHT WHEN THE APP OPENS. The preview exposure is turned
down while sighting so the disc is easier to see, and SkyTag moves the marker onto a bright spot at the right height in
the sky (`geo/SkyLock.kt`); check it and press SET or Volume Up, or drag the marker yourself. Nothing is fetched for this. The compass and scale
sliders remain in Setup for manual adjustment.

## Privacy design

Requirement: no personal, device or location data more precise than 0.1° is ever saved or logged,
anywhere in the system.

**On the phone**
- Precise location stays in memory and is only used for on-screen geometry. It's dropped when the app
  goes to the background.
- Apart from the 3D view's maps (below), the app makes two network requests, both to the forecaster and both with only the grid cell:
  traffic (`/v2/point/40.6/-73.8/45`) and, every 5 minutes, cloud reports and satellite cloud cover (`/v2/clouds/40.6/-73.8/70`). `CoarseCell` is the only
  type the network code accepts, and it can only format one decimal place (tested against 200,000
  random positions).
- The radius is 45 nm (largest range 40 nm + worst-case 4.3 nm cell offset) for everyone, whatever range they choose. The one exception: when the
  airport nearest the grid cell reports poor visibility, the camera view asks for less, in 5 nm steps. That depends on
  the public weather, on the grid cell, and on whether IMC reduction is on, the 3D view is open or the phone is high above the haze. It never carries a finer location.
- `X-SkyTag-Auth: v1.<8-digit TOTP>` (RFC 6238, 30 s) proves a request comes from SkyTag, so only the app
  steers where the forecaster spends its adsb.lol queries. Every copy shares the secret, so the code is
  the same for all users at any moment and identifies no one. The secret is supplied at build time
  (`skytag.authSecret` in `local.properties`) and is not in the repo.
- Android's default User-Agent includes the phone model and build; the app replaces it with
  `SkyTag/1`. No cookies, IDs or API keys. The only query parameter is `path=1` (traffic only), the same for
  everyone, which returns forecast paths for all aircraft in the area (never just the one tapped).
- Saves only display settings and compass calibration (range, scale, compass correction, ground
  traffic, colour scheme, skin), in app-private Jetpack DataStore (`SettingsStore.kt`). Nothing about the
  user, their location or the device's identity. Backup and device transfer are disabled
  (`allowBackup="false"`, `data_extraction_rules.xml` excludes everything), so settings never reach a
  Google Drive backup; uninstalling deletes them; Setup → RESET ALL SETTINGS clears them.
- **The 3D view** is the one part that contacts anyone else: the FAA's map services (hosted by Esri), USGS, Amazon Web
  Services (terrain), `tfr.arkturis.com` and, if that is down, GitHub (the same nationwide TFR list). It asks before the
  first use. They see the phone's IP address and map requests for the area around the selected aircraft, rounded
  to 0.1°. The user's own grid cell is never sent to them. The exact position is passed to the bundled page only to draw where
  the phone is pointed (`AirspaceBridge.setViewer`); no request uses it, and the page doesn't keep it. The aircraft can be up to about 50 nm away, so the request does
  hint at the wider region. Any other server is refused
  (`AirspaceBridge.ALLOWED_HOSTS`), and all code is bundled. It sends `SkyTag/1` as its User-Agent, keeps no cookies or page
  storage, and wipes its map cache when it opens and closes (and at the next launch, if the app was killed). WebView
  usage metrics and Safe Browsing lookups are switched off.
- No analytics, crash reporting, ads, Firebase or Google Play services. Location uses the platform
  `LocationManager`.
- Release builds strip all `android.util.Log` calls (R8 rule in `proguard-rules.pro`).
- HTTPS only; user-installed certificate authorities are not trusted.
- Camera: preview only, with no capture use case bound. While sighting the sun or moon, the picture on screen is checked on
  the phone for a bright spot (`camera/CameraPreview.kt`, `geo/SkyLock.kt`) and thrown away.

**On the server** ([aircraft-position-forecaster](https://github.com/bradploeger/aircraft-position-forecaster))
- Rounds every location to 0.1° again on arrival, writes no access log, and checks the TOTP without
  storing it. nginx logging is off for the site.
- Records demand only as which of its 21 query regions was requested, and when.
- Queries adsb.lol itself for whole 250 NM regions; no user request, location or IP address is passed on.

**What can't be promised.** The server has to see each user's IP address to answer the request; it
doesn't store or log it. Google Play and Android themselves collect data under Google's terms,
outside the app's control.

`relay/` holds the older Cloudflare relay, kept for reference only.

## Before publishing on Google Play

- **Name and icon.** Search both stores for apps already called SkyTag, and replace the placeholder icon.
- **Data safety form.** The 3D view sends map requests for the area around the selected aircraft to FAA/Esri, USGS and AWS servers; check whether
  Play counts that as *shared* approximate location. Otherwise: declare *Approximate location* as collected (it is sent off the device),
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
- **Feed terms.** adsb.lol data is ODbL-licensed; check that its terms, and those of any other source the
  forecaster uses, allow use in a paid app, and add attribution in the app's about text.

## Toward iOS

The core is small and plain on purpose (`privacy/`, `geo/`, `data/` have no Android code), so it
ports to Swift almost line for line. On iOS, CoreMotion's `xTrueNorthZVertical` reference frame and
CoreLocation give the same inputs; the rest is SwiftUI + AVFoundation preview.

## Manifesto

I build every project by the principles in my personal manifesto on privacy, freedom, transparency and authenticity. SkyTag never saves or logs your personal data, device data or any location finer than a tenth of a degree, and SETUP → ABOUT links to the manifesto. Read the full text at [bradploeger.com/manifesto](https://bradploeger.com/manifesto/).
