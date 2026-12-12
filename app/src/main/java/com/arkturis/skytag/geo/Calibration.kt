package com.arkturis.skytag.geo

import kotlin.math.abs

/** Turns a sun or moon sighting into compass and scale corrections. Pure arithmetic, unit-tested. */
object Calibration {
    /** Largest compass correction the app keeps (matches Settings). */
    const val MAX_OFFSET_DEG = 30.0
    const val MIN_SCALE = 0.75f
    const val MAX_SCALE = 1.35f

    fun wrap180(d: Double) = ((d % 360) + 540) % 360 - 180

    /**
     * Compass correction from one sighting: [trueAzDeg] is where the body really is, [sensorBearingDeg]
     * is the bearing the phone's (magnetic-north) sensor frame gives for the spot on screen where you
     * placed it, and [declinationDeg] is the local magnetic declination.
     */
    fun headingOffset(trueAzDeg: Double, sensorBearingDeg: Double, declinationDeg: Double): Double =
        wrap180(trueAzDeg - sensorBearingDeg - declinationDeg)

    /**
     * Scale correction from a sighting away from the centre. [predictedPx] and [actualPx] are the
     * body's distances from the screen centre (along the vertical) as drawn and as placed. Returns null
     * when the body is too near the centre for a useful answer.
     */
    fun scale(current: Float, predictedPx: Float, actualPx: Float, minPx: Float): Float? {
        if (abs(predictedPx) < minPx || predictedPx * actualPx <= 0f) return null
        return current * actualPx / predictedPx
    }
}
