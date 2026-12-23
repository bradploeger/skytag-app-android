package com.arkturis.skytag.geo

import com.arkturis.skytag.privacy.CoarseCell
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot

/** Poor visibility reported near the user: [visSm] statute miles at [station], whose field is [elevFt] above sea level. */
data class PoorVisibility(val visSm: Double, val station: String, val elevFt: Int)

/**
 * Which aircraft are lost in haze, mist, rain or snow, from the visibility airports report.
 *
 * That visibility is measured along the ground, and most of the murk is in the lowest few thousand feet. Looking up at a jet
 * high overhead, only the first part of the view goes through it; looking at something low and far away, all of it does. So
 * what counts is how much of the line of sight is in the murk, not how far away the aircraft is.
 */
object Haze {
    /** Taken as the top of the murk, in feet above the user. A typical depth; the reports don't give one. */
    const val TOP_FT = 5_000.0
    /** Airports report at most 10 miles, which means 10 or more. */
    const val UNLIMITED_SM = 10.0
    private const val SM_TO_M = 1609.344
    private const val HIGHEST_FT = 50_000.0
    private const val RADIUS_STEP_NM = 5

    /** The visibility at the airport used, if it's under 10 miles. */
    fun near(cell: CoarseCell, reports: List<CloudReport>, nowMs: Long): PoorVisibility? =
        station(cell, reports, nowMs)?.let { r -> r.visSm?.takeIf { it < UNLIMITED_SM }?.let { PoorVisibility(it, r.station, r.elevFt) } }

    /** The airport used: the one nearest the centre of the user's grid cell with a recent visibility. */
    fun station(cell: CoarseCell, reports: List<CloudReport>, nowMs: Long): CloudReport? {
        val k = cos(Math.toRadians(cell.lat))
        return reports
            .filter { it.visSm != null && nowMs - it.timeMs <= Clouds.MAX_AGE_MS }
            .map { it to hypot(it.lat - cell.lat, (it.lon - cell.lon) * k) * 60 }
            .filter { it.second <= Clouds.MAX_STATION_NM }
            .minByOrNull { it.second }?.first
    }

    /** Whether someone at [seaLevelFt] is up above the murk themselves, in an aircraft or on a mountain. */
    fun isAbove(v: PoorVisibility, seaLevelFt: Double) = seaLevelFt > v.elevFt + TOP_FT

    /** Whether an aircraft at [enu] from the user is lost in it. */
    fun hides(v: PoorVisibility, enu: Enu): Boolean {
        val topM = TOP_FT * FT_TO_M
        val inMurkM = if (enu.u <= topM) enu.rangeM else enu.rangeM * topM / enu.u
        return inMurkM > v.visSm * SM_TO_M
    }

    /** How far away the highest aircraft could still be seen, rounded up to 5 nm. No point asking for traffic beyond it. */
    fun farthestNm(v: PoorVisibility): Int {
        val nm = v.visSm * SM_TO_M / NM_TO_M * HIGHEST_FT / TOP_FT
        return (ceil(nm / RADIUS_STEP_NM).toInt() * RADIUS_STEP_NM).coerceAtLeast(RADIUS_STEP_NM)
    }
}
