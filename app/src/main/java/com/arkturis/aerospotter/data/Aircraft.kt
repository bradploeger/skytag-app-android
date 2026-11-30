package com.arkturis.aerospotter.data

import com.arkturis.aerospotter.geo.FT_TO_M
import com.arkturis.aerospotter.geo.Geo
import com.arkturis.aerospotter.geo.GeoPoint
import com.arkturis.aerospotter.geo.KT_TO_MPS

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
) {
    /** Best short name for a label. */
    val label: String get() = callsign ?: registration ?: hex.uppercase()

    /** Altitude shown to the user, feet: pressure altitude if present (what pilots and ATC use). */
    val displayAltFt: Int? get() = if (onGround) null else (altBaroFt ?: altGeomFt)

    /**
     * Estimated position at [nowMs], dead-reckoned along the last track at the last ground speed for up
     * to [maxExtrapolateS] seconds, so markers move smoothly between feed updates.
     *
     * [userHeightM] and [geoidSepM] are only used to fill in heights the feed doesn't give:
     * aircraft on the ground are placed at the user's height, and pressure altitude is treated as
     * height above sea level and moved onto the ellipsoid with the local geoid separation.
     */
    fun positionAt(nowMs: Long, userHeightM: Double, geoidSepM: Double, maxExtrapolateS: Double = 30.0): GeoPoint {
        val dt = ((nowMs - positionTimeMs) / 1000.0).coerceIn(0.0, maxExtrapolateS)
        var la = lat; var lo = lon
        val gs = groundSpeedKt; val trk = trackDeg
        if (!onGround && gs != null && trk != null && gs > 0 && dt > 0) {
            val p = Geo.destination(lat, lon, trk, gs * KT_TO_MPS * dt)
            la = p.first; lo = p.second
        }
        val h = when {
            onGround -> altGeomFt?.let { it * FT_TO_M } ?: userHeightM
            altGeomFt != null -> altGeomFt * FT_TO_M
            altBaroFt != null -> altBaroFt * FT_TO_M + geoidSepM
            else -> userHeightM
        } + (if (!onGround && verticalRateFpm != null) verticalRateFpm * FT_TO_M * dt / 60.0 else 0.0)
        return GeoPoint(la, lo, h)
    }
}
