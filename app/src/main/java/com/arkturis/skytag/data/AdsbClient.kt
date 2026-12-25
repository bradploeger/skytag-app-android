package com.arkturis.skytag.data

import com.arkturis.skytag.geo.CloudLayer
import com.arkturis.skytag.geo.CloudReport
import com.arkturis.skytag.geo.Clouds
import com.arkturis.skytag.geo.SatCloud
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
 * The app's only network calls, all to the Arkturis aircraft position forecaster: "aircraft within R nm of this grid cell",
 * every few minutes "airport cloud reports near this grid cell" (without `path` or the X-SkyTag-Auth header), and while the
 * 3D view is open, every 5 minutes "3D clouds and rain around the 3D view's grid cell" ([fetchCloud3d], also unsigned).
 *
 * What a request carries, and nothing else:
 *  - the cell centre, at 0.1-degree precision (it only accepts a [CoarseCell]);
 *  - a radius that is the same for everyone, except that the camera view asks for less when airports nearby report poor
 *    visibility ([com.arkturis.skytag.geo.Haze]);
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

    /** [seeNm]: nothing farther away than this can be seen in today's weather. */
    suspend fun fetch(cell: CoarseCell, seeNm: Int? = null): Feed = get("$baseUrl/v2/point/${cell.latText}/${cell.lonText}/${requestRadiusNm(seeNm)}?path=1", signed = true) { body, ageMs ->
        Feed(parse(body, System.currentTimeMillis() - ageMs), body)
    }

    /** Airport reports and the satellite's live cloud cover. [sat] is null when the server has no recent scan. */
    class CloudData(val reports: List<CloudReport>, val sat: SatCloud?)

    /**
     * Airport cloud reports around the same grid cell, and live satellite cloud cover, from the same server, which gets them from
     * the National Weather Service and NOAA in bulk.
     */
    suspend fun fetchClouds(cell: CoarseCell): CloudData =
        get("$baseUrl/v2/clouds/${cell.latText}/${cell.lonText}/$CLOUDS_RADIUS_NM", signed = false) { body, _ -> CloudData(parseClouds(body), parseSat(body)) }

    /**
     * The forecaster's 3D clouds and rain (MSCLO) around a grid cell: its binary answer (see [Cloud3d]), or null outside the lower 48.
     * Asked of the server's own name first, then its older one, which is kept once the first doesn't resolve.
     * [RetryLaterException] while the server is still building its first picture.
     */
    suspend fun fetchCloud3d(cell: CoarseCell, radiusNm: Int): ByteArray? = withContext(Dispatchers.IO) {
        for (i in cloudBase until cloudBases.size) {
            try {
                return@withContext getBytes("${cloudBases[i]}/v2/clouds/3d/${cell.latText}/${cell.lonText}/$radiusNm")
            } catch (e: java.net.UnknownHostException) {
                if (i == cloudBases.size - 1) throw e
                cloudBase = i + 1
            }
        }
        null
    }

    private val cloudBases = if (baseUrl == FORECASTER_BASE) listOf(CLOUD3D_BASE, FORECASTER_BASE) else listOf(baseUrl)
    @Volatile private var cloudBase = 0

    private fun getBytes(address: String): ByteArray? {
        val conn = URI(address).toURL().openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 8_000
            conn.readTimeout = 15_000
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", USER_AGENT)
            val code = conn.responseCode
            if (code == 404) return null                        // outside the picture
            if (code == 429 || code == 503) throw RetryLaterException(conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull() ?: 20L)
            if (code != 200) throw IOException("Cloud service answered HTTP $code")
            val body = conn.inputStream.use { input ->                     // Android undoes the gzip itself
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16_384)
                while (out.size() <= Cloud3d.MAX_BYTES) { val k = input.read(buf); if (k < 0) break; out.write(buf, 0, k) }
                out.toByteArray()
            }
            if (!Cloud3d.isValid(body)) throw IOException("Unexpected cloud answer")
            return body
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun <T> get(address: String, signed: Boolean, read: (body: String, ageMs: Long) -> T): T = withContext(Dispatchers.IO) {
        val conn = URI(address).toURL().openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            if (signed) RequestAuth.header(authSecretHex, System.currentTimeMillis())?.let { conn.setRequestProperty(RequestAuth.HEADER, it) }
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
            read(body, (conn.getHeaderField("Age")?.trim()?.toLongOrNull() ?: 0L).coerceIn(0L, 60L) * 1000)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val FORECASTER_BASE = "https://ads-b.arkturis.com"
        /** The same server under the name for its clouds (Mesoscale Satellite Cloud Layer Observations), once that name is live. */
        const val CLOUD3D_BASE = "https://msclo.arkturis.com"
        const val USER_AGENT = "SkyTag/1"

        /** Aircraft without a forecast are shown at their last real position for at most this long, s. */
        const val OBSERVED_MAX_S = 120.0

        /** Largest viewing range offered in the app, nm. */
        const val MAX_RANGE_NM = 40

        /** The usual request radius: the largest range plus the worst-case distance from the user to the cell centre. */
        val REQUEST_RADIUS_NM: Int = ceil(MAX_RANGE_NM + CoarseLocation.MAX_OFFSET_NM).toInt()

        internal fun requestRadiusNm(seeNm: Int?): Int =
            if (seeNm == null) REQUEST_RADIUS_NM else minOf(REQUEST_RADIUS_NM, ceil(seeNm + CoarseLocation.MAX_OFFSET_NM).toInt())

        /** Far enough to have a report for any aircraft in range. */
        val CLOUDS_RADIUS_NM: Int = ceil(MAX_RANGE_NM + CoarseLocation.MAX_OFFSET_NM + Clouds.MAX_STATION_NM).toInt()

        /** The "sat" part of a clouds answer, or null if it's missing or doesn't make sense. */
        fun parseSat(body: String): SatCloud? = runCatching {
            val s = JSONObject(body).optJSONObject("sat") ?: return null
            val bands = s.getJSONArray("bands_ft").let { a -> IntArray(a.length()) { a.getInt(it) } }
            SatCloud(
                timeMs = s.getLong("t") * 1000, north = s.getDouble("north"), west = s.getDouble("west"), step = s.getDouble("step"),
                nx = s.getInt("nx"), ny = s.getInt("ny"), bandsFt = bands,
                cover = java.util.Base64.getDecoder().decode(s.getString("cover")),
            )
        }.getOrNull()

        fun parseClouds(body: String): List<CloudReport> {
            val arr = JSONObject(body).optJSONArray("stations") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val s = arr.optJSONObject(i) ?: return@mapNotNull null
                val layers = s.optJSONArray("layers") ?: return@mapNotNull null
                CloudReport(
                    station = s.str("id") ?: return@mapNotNull null,
                    lat = s.num("lat") ?: return@mapNotNull null, lon = s.num("lon") ?: return@mapNotNull null,
                    elevFt = s.num("elev_ft")?.toInt() ?: return@mapNotNull null,
                    timeMs = (s.num("t") ?: return@mapNotNull null).toLong() * 1000,
                    visSm = s.num("vis_sm"),
                    layers = (0 until layers.length()).mapNotNull { j ->
                        val l = layers.optJSONArray(j)
                        val cover = CloudLayer.Cover.entries.firstOrNull { it.name == l?.optString(0) }
                        val base = l?.optInt(1, -1) ?: -1
                        if (cover == null || base < 0) null else CloudLayer(cover, base)
                    },
                )
            }
        }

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
