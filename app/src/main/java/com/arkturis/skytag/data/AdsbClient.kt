package com.arkturis.skytag.data

import com.arkturis.skytag.privacy.CoarseCell
import com.arkturis.skytag.privacy.CoarseLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlin.math.ceil

/**
 * The app's only network call: "aircraft within R nm of this grid cell" from the Arkturis aircraft position forecaster.
 *
 * What the request carries, and nothing else:
 *  - the cell centre, at 0.1-degree precision (it only accepts a [CoarseCell]);
 *  - a fixed radius, identical for every user, so nearby users share the server's cache;
 *  - a generic User-Agent naming the app, replacing Android's default, which includes the phone
 *    model, Android version and build number;
 *  - `path=1`, the same for every user, which asks for forecast paths. Paths come for all aircraft at
 *    once, so the service never learns which one the user tapped;
 *  - an X-SkyTag-Auth header ([RequestAuth]): a TOTP code that is the same for every copy of the app
 *    at any moment, so the server can tell SkyTag from bots without telling users apart;
 *  - no cookies, identifiers, API keys or other query parameters.
 * Responses are not cached on the phone.
 */
/** The traffic service asked us to wait [seconds] before trying again. */
class RetryLaterException(val seconds: Long) : IOException("Traffic service busy; retry in $seconds s")

/** One answer from the traffic service: the parsed aircraft, and the text it came from (the 3D view reads that itself). */
class Feed(val aircraft: List<Aircraft>, val body: String)

class AdsbClient(
    private val baseUrl: String = FORECASTER_BASE,
    /** Shared TOTP secret (hex) from the build; empty in development builds, which then send no code. */
    private val authSecretHex: String = "",
) {

    suspend fun fetch(cell: CoarseCell): Feed = withContext(Dispatchers.IO) {
        val url = URI("$baseUrl/v2/point/${cell.latText}/${cell.lonText}/$REQUEST_RADIUS_NM?path=1").toURL()
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            RequestAuth.header(authSecretHex, System.currentTimeMillis())?.let { conn.setRequestProperty(RequestAuth.HEADER, it) }
            val code = conn.responseCode
            if (code == 429 || code == 503) {
                // The server (or the feed behind it) is out of quota and says when to come back.
                val wait = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
                throw RetryLaterException(wait ?: 60L)
            }
            if (code != 200) throw IOException("Traffic service answered HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            // When the feeds are down the server may answer with a recent cached copy; its Age header says
            // how old, so positions are dated correctly and dead reckoning moves them on from there.
            val ageMs = (conn.getHeaderField("Age")?.trim()?.toLongOrNull() ?: 0L).coerceIn(0L, 60L) * 1000
            Feed(parse(body, System.currentTimeMillis() - ageMs), body)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val FORECASTER_BASE = "https://ads-b.arkturis.com"
        const val USER_AGENT = "SkyTag/1"

        /** Aircraft without a forecast are shown at their last real position for at most this long, s. */
        const val OBSERVED_MAX_S = 120.0

        /** Largest viewing range offered in the app, nm. */
        const val MAX_RANGE_NM = 40

        /** Fixed request radius: the largest range plus the worst-case distance from the user to the cell centre. */
        val REQUEST_RADIUS_NM: Int = ceil(MAX_RANGE_NM + CoarseLocation.MAX_OFFSET_NM).toInt()

        fun parse(body: String, receivedAtMs: Long): List<Aircraft> {
            val root = JSONObject(body)
            val arr = root.optJSONArray("ac") ?: return emptyList()
            val out = ArrayList<Aircraft>(arr.length())
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                val lat = a.num("lat") ?: continue
                val lon = a.num("lon") ?: continue
                val hex = a.str("hex") ?: continue
                val seenPos = a.num("seen_pos") ?: a.num("seen") ?: 0.0
                // "forecast": a position for right now along FAA route data (its last real report may be
                // older). Anything else is a real report as of seen_pos, shown only while it is recent.
                val forecast = a.str("type") == "forecast"
                if (!forecast && seenPos > OBSERVED_MAX_S) continue
                val reportMs = receivedAtMs - (seenPos * 1000).toLong()
                val baroRaw = if (a.isNull("alt_baro")) null else a.opt("alt_baro")
                val onGround = baroRaw is String && baroRaw.equals("ground", ignoreCase = true)
                out += Aircraft(
                    hex = hex.removePrefix("~"),
                    callsign = a.str("flight"),
                    registration = a.str("r"),
                    typeCode = a.str("t"),
                    typeDescription = a.str("desc"),
                    operator = a.str("ownOp"),
                    year = a.str("year"),
                    category = a.str("category"),
                    lat = lat,
                    lon = lon,
                    altGeomFt = a.num("alt_geom")?.toInt(),
                    altBaroFt = (baroRaw as? Number)?.toInt(),
                    onGround = onGround,
                    groundSpeedKt = a.num("gs"),
                    trackDeg = a.num("track") ?: a.num("true_heading"),
                    verticalRateFpm = (a.num("baro_rate") ?: a.num("geom_rate"))?.toInt(),
                    squawk = a.str("squawk"),
                    emergency = a.str("emergency")?.takeUnless { it == "none" },
                    source = a.str("type"),
                    military = ((a.num("dbFlags")?.toInt() ?: 0) and 1) != 0,
                    departure = a.str("dep"),
                    arrival = a.str("arr"),
                    positionTimeMs = if (forecast) receivedAtMs else reportMs,
                    reportTimeMs = reportMs,
                    path = if (forecast && !onGround) parsePath(a) else emptyList(),
                )
            }
            // The feed occasionally lists an aircraft twice (e.g. ADS-B and MLAT); keep the freshest.
            return out.groupBy { it.hex }.map { (_, v) -> v.maxBy { it.reportTimeMs } }
        }

        /** "path": [[seconds from now, lat, lon, alt ft, ...], ...], cut off at the expected landing time if there is one. */
        private fun parsePath(a: JSONObject): List<PathPoint> {
            val arr = a.optJSONArray("path") ?: return emptyList()
            val landsIn = a.optJSONObject("forecast")?.num("arrive_s")
            val out = ArrayList<PathPoint>(arr.length())
            for (i in 0 until arr.length()) {
                val p = arr.optJSONArray(i) ?: continue
                val v = DoubleArray(4) { p.optDouble(it, Double.NaN) }
                val lastT = out.lastOrNull()?.tS ?: 0.0
                if (v.any { !it.isFinite() } || v[0] <= lastT) continue
                val pt = PathPoint(v[0], v[1], v[2], v[3])
                if (landsIn != null && pt.tS >= landsIn) {
                    val from = out.lastOrNull() ?: PathPoint(0.0, a.num("lat") ?: pt.lat, a.num("lon") ?: pt.lon, a.num("alt_baro") ?: pt.altFt)
                    val f = ((landsIn - from.tS) / (pt.tS - from.tS)).coerceIn(0.0, 1.0)
                    if (landsIn > from.tS) {
                        out += PathPoint(landsIn, from.lat + (pt.lat - from.lat) * f, from.lon + (pt.lon - from.lon) * f, from.altFt + (pt.altFt - from.altFt) * f)
                    }
                    break
                }
                out += pt
            }
            return out
        }

        private fun JSONObject.str(key: String): String? =
            if (!has(key) || isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }

        private fun JSONObject.num(key: String): Double? =
            if (!has(key) || isNull(key)) null else (opt(key) as? Number)?.toDouble()?.takeIf { it.isFinite() }
    }
}
