package com.arkturis.skytag.geo

import kotlin.math.cos
import kotlin.math.hypot

/** One layer in an airport's report. [baseFt] is feet above that airport. */
data class CloudLayer(val cover: Cover, val baseFt: Int) {
    enum class Cover { FEW, SCT, BKN, OVC }
}

/**
 * The sky as an airport last reported it. No layers means clear, at least as high as its sensor looks (12,000 ft at many airports).
 * [visSm] is the visibility at ground level in statute miles, where 10 means 10 or more, or null if it isn't given.
 */
class CloudReport(
    val station: String, val lat: Double, val lon: Double, val elevFt: Int, val timeMs: Long, val layers: List<CloudLayer>,
    val visSm: Double? = null,
)

/**
 * What the clouds do to the view of one aircraft. [hidden]: there's a solid overcast in between, so it's probably out of
 * sight. Otherwise the layer in between is broken, or high enough to be thin, and it may come and go.
 */
data class CloudCheck(val hidden: Boolean, val layer: CloudLayer, val station: String, val reportMs: Long)

/**
 * Whether clouds are likely to be in the way of an aircraft, from airport reports.
 *
 * What matters is the cloud where the line of sight goes through it. That's close by for an aircraft high overhead, and
 * can be many miles away for one low in the sky, so the report used is the one from the airport nearest that spot.
 * It's an estimate: a report describes the sky over an airport, up to 65 minutes ago.
 */
object Clouds {
    /** Reports say little about the sky farther away than this. */
    const val MAX_STATION_NM = 25.0
    /** Reports older than this aren't used for anything: cloud decks, visibility or the Weather screen's IMC count. */
    const val MAX_AGE_MS = 65 * 60_000L
    /** An overcast this far up is usually thin cirrus, which airliners and their trails show through. */
    const val THIN_ABOVE_FT = 20_000
    /** Bases are rounded and altimeters differ, so an aircraft has to be clearly above one. */
    private const val MARGIN_FT = 300

    /** [user] and [aircraft] have ellipsoid heights; [geoidSepM] turns those into heights above sea level. Null: nothing in the way, or no report nearby. */
    fun check(user: GeoPoint, aircraft: GeoPoint, geoidSepM: Double, reports: List<CloudReport>, nowMs: Long): CloudCheck? {
        val eyeFt = (user.hM - geoidSepM) / FT_TO_M
        val altFt = (aircraft.hM - geoidSepM) / FT_TO_M
        if (altFt <= eyeFt + MARGIN_FT) return null
        val k = cos(Math.toRadians(user.lat))
        val dLat = aircraft.lat - user.lat
        val dLon = aircraft.lon - user.lon
        // Start with the airport nearest the user, find where the view goes through its clouds, and look again from there.
        var f = 0.0
        var found: CloudCheck? = null
        var last: CloudReport? = null
        repeat(3) {
            val la = user.lat + dLat * f
            val lo = user.lon + dLon * f
            var best: CloudReport? = null
            var bestNm = MAX_STATION_NM
            for (r in reports) {
                if (nowMs - r.timeMs > MAX_AGE_MS) continue
                val nm = hypot(r.lat - la, (r.lon - lo) * k) * 60
                if (nm <= bestNm) { best = r; bestNm = nm }
            }
            if (best == null || best === last) return found
            last = best
            val between = best.layers.filter { it.cover >= CloudLayer.Cover.BKN && best.elevFt + it.baseFt > eyeFt && best.elevFt + it.baseFt + MARGIN_FT < altFt }
            val solid = between.filter { it.cover == CloudLayer.Cover.OVC && it.baseFt < THIN_ABOVE_FT }.minByOrNull { it.baseFt }
            val layer = solid ?: between.minByOrNull { it.baseFt }
            found = layer?.let { CloudCheck(solid != null, it, best.station, best.timeMs) }
            if (layer == null) return null
            f = ((best.elevFt + layer.baseFt - eyeFt) / (altFt - eyeFt)).coerceIn(0.0, 1.0)
        }
        return found
    }
}
