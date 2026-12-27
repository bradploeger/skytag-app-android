package com.arkturis.skytag.data

import com.arkturis.skytag.geo.FT_TO_M
import com.arkturis.skytag.geo.GeoPoint
import kotlin.math.cos
import kotlin.math.sin

/**
 * Longest an aircraft without a forecast is moved on from its last report, s, when the forecaster doesn't say. It
 * normally does ("observed_max_s": 105% of the time between its adsb.lol queries), and that is used instead.
 */
const val DR_MAX_S = 120.0

private const val KT_TO_MPS = 1852.0 / 3600.0
private const val EARTH_M = 6_371_008.8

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
    /** Departure and arrival airport codes as filed in the FAA flight plan (KLGA, LGA, 1N7), when the feed knows them. */
    val departure: String? = null,
    val arrival: String? = null,
    /** Phone clock time (ms) when this position was current. */
    val positionTimeMs: Long,
    /** Phone clock time (ms) of the last real report. Earlier than [positionTimeMs] when the feed sends forecast positions. */
    val reportTimeMs: Long = positionTimeMs,
    /** Where the feed expects the aircraft to go, in time order, not including its position now. May be empty. */
    val path: List<PathPoint> = emptyList(),
    /** Longest this aircraft is extrapolated from its last report, s: as long as the forecaster lists it. */
    val extrapolateMaxS: Double = DR_MAX_S,
) {
    /** Best short name for a label. */
    val label: String get() = callsign ?: registration ?: hex.uppercase()

    /** Altitude shown to the user, feet: pressure altitude if present (what pilots and ATC use). */
    val displayAltFt: Int? get() = if (onGround) null else (altBaroFt ?: altGeomFt)

    /**
     * Position at [nowMs]. Aircraft with a forecast [path] (the feed only sends one when it has FAA
     * flight-plan data) move along it, so markers move smoothly between feed updates. Every other
     * aircraft is extrapolated in a straight line from its last report: along its track at its ground speed,
     * climbing or descending at its vertical rate, for the report's whole age (up to [extrapolateMaxS], as long as the forecaster lists it). Their reports
     * are usually 5–20 s old, so without this they'd be drawn behind where they really are. Aircraft without
     * a speed and track stay where they were reported.
     *
     * [userHeightM] and [geoidSepM] are only used to fill in heights the feed doesn't give:
     * aircraft on the ground are placed at the user's height, and pressure altitude is treated as
     * height above sea level and moved onto the ellipsoid with the local geoid separation.
     */
    fun positionAt(nowMs: Long, userHeightM: Double, geoidSepM: Double): GeoPoint {
        val dt = (nowMs - positionTimeMs) / 1000.0
        return when {
            hasForecast -> pointAfter(dt.coerceIn(0.0, pathEndS), userHeightM, geoidSepM)
            deadReckoned -> reckoned(dt.coerceIn(0.0, extrapolateMaxS), userHeightM, geoidSepM)
            else -> pointAfter(0.0, userHeightM, geoidSepM)
        }
    }

    /** True when the position is extrapolated: no forecast, and a speed and track to go on. */
    val deadReckoned: Boolean get() = !hasForecast && groundSpeedKt != null && trackDeg != null && groundSpeedKt > 0

    /** The reported position moved [dt] seconds along the reported track and ground speed. */
    private fun reckoned(dt: Double, userHeightM: Double, geoidSepM: Double): GeoPoint {
        val base = pointAfter(0.0, userHeightM, geoidSepM)
        val d = groundSpeedKt!! * KT_TO_MPS * dt
        val t = Math.toRadians(trackDeg!!)
        val la = lat + Math.toDegrees(d * cos(t) / EARTH_M)
        val lo = lon + Math.toDegrees(d * sin(t) / (EARTH_M * cos(Math.toRadians(lat))))
        val climbM = if (onGround) 0.0 else (verticalRateFpm ?: 0) / 60.0 * dt * FT_TO_M
        val floorM = base.hM - (displayAltFt ?: 0) * FT_TO_M       // about sea level: never reckoned below it
        return GeoPoint(la, lo, maxOf(base.hM + climbM, minOf(floorM, base.hM)))
    }

    /** How far ahead the forecast path runs (s after [positionTimeMs]); 0 without one. */
    private val pathEndS: Double get() = if (onGround) 0.0 else path.lastOrNull()?.tS ?: 0.0

    /** True when the feed gave a forecast from FAA route data. */
    val hasForecast: Boolean get() = !onGround && path.isNotEmpty()

    /**
     * Points along the forecast path from the displayed position at [nowMs] to [aheadS] seconds later,
     * every [stepS] seconds. Ends sooner if the forecast does (the aircraft is expected to land). Empty
     * without a forecast from FAA data.
     */
    fun pathAhead(
        nowMs: Long, userHeightM: Double, geoidSepM: Double,
        aheadS: Double = 300.0, stepS: Double = 10.0,
    ): List<GeoPoint> {
        if (!hasForecast) return emptyList()
        val from = ((nowMs - positionTimeMs) / 1000.0).coerceIn(0.0, pathEndS)
        val until = minOf(from + aheadS, pathEndS)
        if (until <= from) return emptyList()
        val out = ArrayList<GeoPoint>()
        var i = 0
        while (from + i * stepS < until - 0.5) out += pointAfter(from + i++ * stepS, userHeightM, geoidSepM)
        out += pointAfter(until, userHeightM, geoidSepM)
        return out
    }

    /** Position [dt] seconds after [positionTimeMs]: along the forecast path, or the reported position. */
    private fun pointAfter(dt: Double, userHeightM: Double, geoidSepM: Double): GeoPoint {
        var climbFt = 0.0
        var la = lat; var lo = lon
        if (hasForecast) {
            val startFt = (altBaroFt ?: altGeomFt)?.toDouble() ?: path.first().altFt
            val k = path.indexOfFirst { it.tS >= dt }.let { if (it < 0) path.lastIndex else it }
            val b = path[k]
            val a = if (k > 0) path[k - 1] else PathPoint(0.0, lat, lon, startFt)
            val f = if (b.tS > a.tS) ((dt - a.tS) / (b.tS - a.tS)).coerceIn(0.0, 1.0) else 1.0
            la = a.lat + (b.lat - a.lat) * f
            lo = a.lon + (b.lon - a.lon) * f
            climbFt = a.altFt + (b.altFt - a.altFt) * f - startFt
        }
        val h = when {
            onGround -> altGeomFt?.let { it * FT_TO_M } ?: userHeightM
            altGeomFt != null -> altGeomFt * FT_TO_M
            altBaroFt != null -> altBaroFt * FT_TO_M + geoidSepM
            else -> userHeightM
        }
        return GeoPoint(la, lo, h + climbFt * FT_TO_M)
    }
}
