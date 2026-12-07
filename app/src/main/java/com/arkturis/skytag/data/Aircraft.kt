package com.arkturis.skytag.data

import com.arkturis.skytag.geo.FT_TO_M
import com.arkturis.skytag.geo.Geo
import com.arkturis.skytag.geo.GeoPoint
import com.arkturis.skytag.geo.KT_TO_MPS

/** A point on a forecast path: [tS] seconds after the aircraft's own position time, at [altFt] feet. */
data class PathPoint(val tS: Double, val lat: Double, val lon: Double, val altFt: Double)

/** One aircraft from the ADS-B feed (ADSBExchange v2 format, as served by adsb.lol / airplanes.live). */
data class Aircraft(
    val hex: String,
    val callsign: String?,
    val registration: String?,
    val typeCode: String?,
    val typeDescription: String?,
    val operator: String?,
    val year: String?,
    val category: String?,
    val lat: Double,
    val lon: Double,
    /** GNSS altitude, feet above the WGS84 ellipsoid. */
    val altGeomFt: Int?,
    /** Pressure altitude, feet. */
    val altBaroFt: Int?,
    val onGround: Boolean,
    val groundSpeedKt: Double?,
    val trackDeg: Double?,
    val verticalRateFpm: Int?,
    val squawk: String?,
    val emergency: String?,
    /** How the position was obtained: adsb_icao, mlat, tisb_icao, adsr_icao, … */
    val source: String?,
    val military: Boolean,
    /** Phone clock time (ms) when this position was current. */
    val positionTimeMs: Long,
    /** Phone clock time (ms) of the last real report. Earlier than [positionTimeMs] when the feed sends forecast positions. */
    val reportTimeMs: Long = positionTimeMs,
    /** Where the feed expects the aircraft to go, in time order, not including its position now. May be empty. */
    val path: List<PathPoint> = emptyList(),
) {
    /** Best short name for a label. */
    val label: String get() = callsign ?: registration ?: hex.uppercase()

    /** Altitude shown to the user, feet: pressure altitude if present (what pilots and ATC use). */
    val displayAltFt: Int? get() = if (onGround) null else (altBaroFt ?: altGeomFt)

    /**
     * Estimated position at [nowMs], moved on from the feed's position for up to [maxExtrapolateS]
     * seconds, so markers move smoothly between feed updates. Follows the forecast [path] if there is
     * one, otherwise the last track at the last ground speed.
     *
     * [userHeightM] and [geoidSepM] are only used to fill in heights the feed doesn't give:
     * aircraft on the ground are placed at the user's height, and pressure altitude is treated as
     * height above sea level and moved onto the ellipsoid with the local geoid separation.
     */
    fun positionAt(nowMs: Long, userHeightM: Double, geoidSepM: Double, maxExtrapolateS: Double = 30.0): GeoPoint {
        return pointAfter(((nowMs - positionTimeMs) / 1000.0).coerceIn(0.0, maxExtrapolateS), userHeightM, geoidSepM)
    }

    /**
     * Points along the flight from its displayed position at [nowMs] to [aheadS] seconds later, every
     * [stepS] seconds. Ends sooner if the forecast does (the aircraft is expected to land). Empty for
     * aircraft on the ground or with no direction of travel.
     */
    fun pathAhead(
        nowMs: Long, userHeightM: Double, geoidSepM: Double,
        aheadS: Double = 300.0, stepS: Double = 10.0, maxExtrapolateS: Double = 30.0,
    ): List<GeoPoint> {
        if (onGround || (path.isEmpty() && (groundSpeedKt == null || trackDeg == null || groundSpeedKt < 20))) return emptyList()
        val from = ((nowMs - positionTimeMs) / 1000.0).coerceIn(0.0, maxExtrapolateS)
        val until = if (path.isEmpty()) from + aheadS else minOf(from + aheadS, path.last().tS)
        if (until <= from) return emptyList()
        val out = ArrayList<GeoPoint>()
        var i = 0
        while (from + i * stepS < until - 0.5) out += pointAfter(from + i++ * stepS, userHeightM, geoidSepM)
        out += pointAfter(until, userHeightM, geoidSepM)
        return out
    }

    /** Position [dt] seconds after [positionTimeMs]. */
    private fun pointAfter(dt: Double, userHeightM: Double, geoidSepM: Double): GeoPoint {
        var climbFt = if (onGround || verticalRateFpm == null) 0.0 else verticalRateFpm / 60.0 * minOf(dt, MAX_CLIMB_S)
        var la = lat; var lo = lon
        val gs = groundSpeedKt; val trk = trackDeg
        if (!onGround && path.isNotEmpty()) {
            val startFt = (altBaroFt ?: altGeomFt)?.toDouble() ?: path.first().altFt
            val k = path.indexOfFirst { it.tS >= dt }.let { if (it < 0) path.lastIndex else it }
            val b = path[k]
            val a = if (k > 0) path[k - 1] else PathPoint(0.0, lat, lon, startFt)
            val f = if (b.tS > a.tS) ((dt - a.tS) / (b.tS - a.tS)).coerceIn(0.0, 1.0) else 1.0
            la = a.lat + (b.lat - a.lat) * f
            lo = a.lon + (b.lon - a.lon) * f
            climbFt = a.altFt + (b.altFt - a.altFt) * f - startFt
        } else if (!onGround && gs != null && trk != null && gs > 0 && dt > 0) {
            val p = Geo.destination(lat, lon, trk, gs * KT_TO_MPS * dt)
            la = p.first; lo = p.second
        }
        val h = when {
            onGround -> altGeomFt?.let { it * FT_TO_M } ?: userHeightM
            altGeomFt != null -> altGeomFt * FT_TO_M
            altBaroFt != null -> altBaroFt * FT_TO_M + geoidSepM
            else -> userHeightM
        }
        return GeoPoint(la, lo, h + climbFt * FT_TO_M)
    }

    private companion object {
        /** With no forecast to follow, a climb or descent is continued this long, then held level. */
        const val MAX_CLIMB_S = 120.0
    }
}
