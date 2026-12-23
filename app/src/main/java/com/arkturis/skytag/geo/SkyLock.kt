package com.arkturis.skytag.geo

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max

/** Finds small bright spots in a picture. No Android code, so it can be unit tested. */
object BrightSpots {
    /** [x] and [y] are pixels in the picture given. [weight] is higher for brighter, larger spots. */
    data class Spot(val x: Float, val y: Float, val weight: Float)

    /** The Sun with its glare stays under this share of the picture; bright clouds, windows and open sky don't. */
    private const val MAX_AREA = 0.03
    private const val MIN_PEAK = 150
    private const val MIN_ABOVE_AVERAGE = 60

    /** Spots in a picture of packed ARGB [pixels], strongest first. Empty if nothing stands out. */
    fun find(pixels: IntArray, width: Int, height: Int): List<Spot> {
        val n = width * height
        if (n == 0 || pixels.size < n) return emptyList()
        val luma = IntArray(n)
        var peak = 0; var sum = 0L
        for (i in 0 until n) {
            val p = pixels[i]
            val l = (((p shr 16) and 255) * 77 + ((p shr 8) and 255) * 150 + (p and 255) * 29) shr 8
            luma[i] = l; sum += l; if (l > peak) peak = l
        }
        val mean = (sum / n).toInt()
        if (peak < MIN_PEAK || peak - mean < MIN_ABOVE_AVERAGE) return emptyList()
        val cut = max(mean + MIN_ABOVE_AVERAGE / 2, peak * 3 / 4)

        // Group touching bright pixels.
        val seen = BooleanArray(n)
        val stack = IntArray(n)
        val out = ArrayList<Spot>()
        for (start in 0 until n) {
            if (seen[start] || luma[start] < cut) continue
            var top = 0
            stack[top++] = start; seen[start] = true
            var area = 0; var w = 0.0; var sx = 0.0; var sy = 0.0
            while (top > 0) {
                val i = stack[--top]
                val x = i % width; val y = i / width
                val v = (luma[i] - cut + 1).toDouble()
                area++; w += v; sx += v * x; sy += v * y
                if (x > 0 && !seen[i - 1] && luma[i - 1] >= cut) { seen[i - 1] = true; stack[top++] = i - 1 }
                if (x < width - 1 && !seen[i + 1] && luma[i + 1] >= cut) { seen[i + 1] = true; stack[top++] = i + 1 }
                if (y > 0 && !seen[i - width] && luma[i - width] >= cut) { seen[i - width] = true; stack[top++] = i - width }
                if (y < height - 1 && !seen[i + width] && luma[i + width] >= cut) { seen[i + width] = true; stack[top++] = i + width }
            }
            if (area <= n * MAX_AREA) out += Spot((sx / w).toFloat() + 0.5f, (sy / w).toFloat() + 0.5f, w.toFloat())
        }
        return out.sortedByDescending { it.weight }
    }
}

/**
 * Decides which bright spot is the Sun or Moon, and when it's been in one place long enough to trust.
 *
 * The compass may be off by tens of degrees, but the phone knows which way is down very well. So a spot only counts if
 * it's at the right height in the sky, which rules out most street lights, windows and reflections.
 */
class SkyLock {
    /** How far the real body is from where it's drawn, in degrees. */
    private data class Miss(val bearing: Double, val elevation: Double)
    private val recent = ArrayDeque<Miss>()

    fun reset() = recent.clear()

    /**
     * Give it the [spots] of one picture, in screen pixels, the [projector] in use when it was taken, and where the body
     * is drawn. [compassSet] is true once the compass has been corrected, so the bearing must match too. Returns where
     * the body is on screen, or null until [NEEDED] pictures in a row agree.
     */
    fun offer(spots: List<BrightSpots.Spot>, projector: Projector, predictedX: Float, predictedY: Float, compassSet: Boolean): BrightSpots.Spot? {
        val want = projector.unproject(predictedX, predictedY)
        val aimEl = projector.unproject(projector.width / 2, projector.height / 2).elevationDeg
        val fits = spots.mapNotNull { s ->
            val got = projector.unproject(s.x, s.y)
            val el = got.elevationDeg - want.elevationDeg
            // The scale may be off by up to a third, which matters more the farther the spot is from the centre.
            val slack = 2.5 + 0.35 * abs(got.elevationDeg - aimEl)
            val az = wrap(got.bearingDeg - want.bearingDeg)
            val azOk = if (compassSet) abs(az) * cos(Math.toRadians(want.elevationDeg)) <= slack + 2 else abs(az) <= Calibration.MAX_OFFSET_DEG
            val ok = abs(el) <= slack && azOk
            if (ok) s to Miss(az, el) else null
        }
        val best = fits.firstOrNull()
        // Two about as bright as each other: don't guess.
        if (best == null || (fits.size > 1 && fits[1].first.weight > best.first.weight * 0.6f)) { reset(); return null }
        val first = recent.firstOrNull()
        if (first != null && (abs(wrap(first.bearing - best.second.bearing)) > STEADY_DEG || abs(first.elevation - best.second.elevation) > STEADY_DEG)) reset()
        recent.addLast(best.second)
        while (recent.size > NEEDED) recent.removeFirst()
        return if (recent.size >= NEEDED) best.first else null
    }

    private fun wrap(d: Double) = ((d % 360) + 540) % 360 - 180

    companion object {
        const val NEEDED = 3
        const val STEADY_DEG = 1.2
    }
}
