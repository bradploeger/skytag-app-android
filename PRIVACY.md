# SkyTag Privacy Policy (draft)

*Draft for review. This isn't legal advice; have it checked before publishing.*

Last updated: [date]

SkyTag is published by Arkturis. It identifies aircraft overhead using public ADS-B data. It is
designed to work without collecting, storing or tracking information about you.

## What the app uses

**Your location.** The app uses your phone's location to work out where aircraft are relative to you.
Your exact location stays on your phone, is held only in memory while the app is open, and is never
saved or sent anywhere.

To fetch nearby aircraft, the app sends a rough area to our traffic service, the Arkturis aircraft
position forecaster: your location rounded to 0.1 degree (an area about 11 km across). This rough area
is used only to answer that request and is not stored or logged. To decide where to fetch fresh data,
the service counts which of 21 broad regions (each about 500 nautical miles across) people have asked
about in the last 15 minutes. That count records only the region and the time.

For its public status page, the service also counts how many requests of each type it answers each hour
(for example "aircraft near a point" or "airport cloud reports"), for the last 24 hours. That's all it keeps
about a request: no location, IP address, time finer than the hour, or anything else. You can see exactly
what it collects, live, on the status page at <https://ads-b.arkturis.com/status>, and the raw data behind it
at <https://ads-b.arkturis.com/v2/status>.

**Clouds and haze.** To gray out aircraft that are probably above the clouds, and leave out ones lost in haze, the app asks the same service for airport weather reports near the same
rough area, every few minutes. Our service downloads all of those reports from the U.S. National Weather Service at once, so the
Weather Service learns nothing about you. You can turn this off in Setup.

**The 3D view.** If you open it, the app asks first, then loads charts, airspace, satellite imagery and terrain for the
area around the aircraft you picked (rounded to 0.1°), not for your own area, from the FAA (hosted by Esri), the U.S. Geological Survey and Amazon Web Services, and a nationwide list of
flight restrictions from our own server, or from GitHub if ours is down. Those services receive your IP address and can
see which area you're viewing, under their own privacy policies. They aren't sent your location, exact or rough. (The
aircraft you can pick are within about 50 nautical miles of you.) Map files are kept temporarily while the view is open and deleted when you leave it.

While the 3D view is open, the app also asks our own service for 3D clouds and rain around that same area (rounded to 0.1°),
every 5 minutes. Our service builds them from data it downloads for the whole country at once (NOAA's GOES weather satellites,
the National Weather Service's radar and airport reports), so none of those learn which area you're viewing.

**Camera.** The camera image is shown on your screen behind the aircraft labels. While you
sight the sun or moon to calibrate the compass, the app also looks at it for a bright spot, on your phone. It is never
recorded, saved or sent anywhere.

**Motion sensors.** The compass and motion sensors tell the app which way your phone is pointing.
These readings stay on your phone and are not saved.

## What we don't collect

No account, name, email, contacts, photos, advertising ID, device identifiers or usage history. The app
contains no analytics, advertising, crash-reporting or tracking software.

**Settings.** The only thing the app saves is your display settings (range, colours, display skin,
ground traffic, clouds, haze), compass calibration and whether you've agreed to use the 3D view, in the app's private storage on your phone. They are never
sent anywhere, are left out of phone backups and device transfers, and are deleted when you uninstall
the app. "Reset all settings" in Setup clears them.

## Who handles the request

Traffic requests go over an encrypted connection to our service, which runs on our own server. Like
any internet service, it receives your IP address to deliver the response; it doesn't store or log it.

The service builds its picture of air traffic from several public sources, including the ADS-B network
adsb.lol, and answers your request from that. Your request, your rough area and your IP address are not
passed on to any of those sources.

If you tap "Track on globe.adsb.lol", that website opens in your browser under its own privacy policy.
The link contains only the aircraft's identifier, not your location.

## Children

The app doesn't collect personal information from anyone, including children.

## Changes and contact

We'll post any changes here. Questions: [contact email].
