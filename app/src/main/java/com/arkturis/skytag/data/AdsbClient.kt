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
 * The app's only network call: "aircraft within R nm of this grid cell" from the Arkturis ADS-B relay.
 *
 * What the request carries, and nothing else:
 *  - the cell centre, at 0.1-degree precision (it only accepts a [CoarseCell]);
 *  - a fixed radius, identical for every user, so nearby users share the relay's cache;
 *  - a generic User-Agent naming the app, replacing Android's default, which includes the phone
 *    model, Android version and build number;
 *  - no cookies, identifiers, API keys or query parameters.
 * Responses are not cached on the phone.
 */
/** The traffic service asked us to wait [seconds] before trying again. */
class RetryLaterException(val seconds: Long) : IOException("Traffic service busy; retry in $seconds s")

class AdsbClient(private val baseUrl: String = RELAY_BASE) {

    suspend fun fetch(cell: CoarseCell): List<Aircraft> = withContext(Dispatchers.IO) {
        val url = URI("$baseUrl/v2/point/${cell.latText}/${cell.lonText}/$REQUEST_RADIUS_NM").toURL()
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code == 429 || code == 503) {
                // The relay (or the feed behind it) is out of quota and says when to come back.
                val wait = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
                throw RetryLaterException(wait ?: 60L)
            }
            if (code != 200) throw IOException("Traffic service answered HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            // When the feeds are down the relay may answer with a recent cached copy; its Age header says
            // how old, so positions are dated correctly and dead reckoning moves them on from there.
            val ageMs = (conn.getHeaderField("Age")?.trim()?.toLongOrNull() ?: 0L).coerceIn(0L, 60L) * 1000
            parse(body, System.currentTimeMillis() - ageMs)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val RELAY_BASE = "https://ads-b.arkturis.com"
        const val USER_AGENT = "SkyTag/1"

        /** Largest viewing range offered in the app, nm. */
        const val MAX_RANGE_NM = 55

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
                if (seenPos > 60) continue // stale position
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
                    positionTimeMs = receivedAtMs - (seenPos * 1000).toLong(),
                )
            }
            // The feed occasionally lists an aircraft twice (e.g. ADS-B and MLAT); keep the freshest.
            return out.groupBy { it.hex }.map { (_, v) -> v.maxBy { it.positionTimeMs } }
        }

        private fun JSONObject.str(key: String): String? =
            if (!has(key) || isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }

        private fun JSONObject.num(key: String): Double? =
            if (!has(key) || isNull(key)) null else (opt(key) as? Number)?.toDouble()?.takeIf { it.isFinite() }
    }
}
