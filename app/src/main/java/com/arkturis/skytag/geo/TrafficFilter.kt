package com.arkturis.skytag.geo

import kotlin.math.abs

/** Which aircraft to leave off the display. Pure arithmetic, unit-tested. */
object TrafficFilter {
    /** Choices offered in Setup for HIDE TRAFFIC BELOW, degrees above the horizon (0 = off). */
    val MIN_ELEVATION_STEPS = listOf(0f, 1f, 2f, 3f, 5f, 8f)

    /** You count as flying above this ground speed (about 60 kt), so taxiing and driving don't trigger it. */
    const val OWN_MIN_SPEED_MPS = 30.0
    /** An aircraft this close to you, while you're flying, is taken to be the one you're on. */
    const val OWN_MAX_DIST_M = 0.25 * NM_TO_M
    const val OWN_MAX_HEIGHT_DIFF_M = 150.0

    /**
     * True for the aircraft you're riding in: you're moving at flying speed and it's within a quarter of a
     * mile and 500 ft of you. `enu` is the aircraft relative to you; `userSpeedMps` is the phone's GPS speed.
     */
    fun isOwnAircraft(enu: Enu, userSpeedMps: Double?): Boolean =
        (userSpeedMps ?: 0.0) >= OWN_MIN_SPEED_MPS && enu.groundDistM <= OWN_MAX_DIST_M && abs(enu.u) <= OWN_MAX_HEIGHT_DIFF_M

    /** True when the aircraft is lower in the sky than the cutoff (and the cutoff is on). */
    fun belowCutoff(enu: Enu, minElevationDeg: Double): Boolean =
        minElevationDeg > 0.0 && enu.elevationDeg < minElevationDeg
}
