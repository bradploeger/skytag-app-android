package com.arkturis.aerospotter.privacy

import java.util.Locale
import kotlin.math.round

/**
 * The only form in which the user's location ever leaves the phone.
 *
 * The precise fix from the GPS stays in memory on the device and is used only to aim labels on screen.
 * Anything sent over the network goes through [CoarseLocation.of], which snaps it to the centre of a
 * 0.1-degree grid cell (about 11 km north-south) and formats it with exactly one decimal place, so a
 * value more precise than 0.1 degree cannot be produced from this type.
 */
class CoarseCell private constructor(val lat: Double, val lon: Double) {
    /** Latitude as sent on the wire, e.g. "40.6". Always exactly one decimal place. */
    val latText: String get() = fmt(lat)
    /** Longitude as sent on the wire, e.g. "-73.8". Always exactly one decimal place. */
    val lonText: String get() = fmt(lon)

    override fun equals(other: Any?) = other is CoarseCell && other.latText == latText && other.lonText == lonText
    override fun hashCode() = latText.hashCode() * 31 + lonText.hashCode()
    override fun toString() = "CoarseCell($latText, $lonText)"

    companion object {
        internal fun create(lat: Double, lon: Double) = CoarseCell(lat, lon)
        private fun fmt(v: Double) = String.format(Locale.US, "%.1f", v)
    }
}

object CoarseLocation {
    const val STEP_DEG = 0.1

    /**
     * Farthest the user can be from the centre of their cell, in nautical miles: half a cell each way
     * (0.05 deg of latitude = 3.0 nm, 0.05 deg of longitude <= 3.0 nm), so at most sqrt(2) * 3.0 = 4.25 nm.
     * Requests add this to the radius so the area the user can see is always fully covered.
     */
    const val MAX_OFFSET_NM = 4.3

    fun of(lat: Double, lon: Double): CoarseCell {
        require(lat.isFinite() && lon.isFinite()) { "invalid coordinate" }
        val la = (round(lat / STEP_DEG) * STEP_DEG).coerceIn(-90.0, 90.0)
        var lo = round(lon / STEP_DEG) * STEP_DEG
        while (lo > 180.0) lo -= 360.0
        while (lo < -180.0) lo += 360.0
        // Re-round after the arithmetic above so binary floating-point noise can't add digits.
        return CoarseCell.create(clean(la), clean(lo))
    }

    private fun clean(v: Double): Double {
        val r = round(v * 10.0) / 10.0
        return if (r == 0.0) 0.0 else r // turns -0.0 into 0.0
    }
}
