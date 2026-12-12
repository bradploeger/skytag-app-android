package com.arkturis.skytag.geo

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Where a world direction lands on the screen. */
data class ScreenPoint(
    val x: Float,
    val y: Float,
    /** True when the point is in front of the camera and inside the view. */
    val onScreen: Boolean,
    /** Screen-plane angle from the view centre toward the point (radians, 0 = right, +pi/2 = up). Used for edge arrows. */
    val edgeAngle: Float,
)

/**
 * Pinhole projection of East-North-Up directions onto the screen.
 *
 * [rotation] is a row-major 3x3 matrix mapping screen coordinates (x right, y up, z out of the glass
 * toward the user) into the world frame (x east, y magnetic north, z up), as produced by
 * SensorManager.getRotationMatrixFromVector + remapCoordinateSystem for the current display rotation.
 * The back camera looks along screen -z.
 */
class Projector(
    private val rotation: FloatArray,
    private val width: Float,
    private val height: Float,
    /** Focal length in screen pixels. */
    private val focalPx: Float,
) {
    fun project(v: Enu): ScreenPoint {
        val r = rotation
        // screen = R^T * world
        val sx = r[0] * v.e + r[3] * v.n + r[6] * v.u
        val sy = r[1] * v.e + r[4] * v.n + r[7] * v.u
        val sz = r[2] * v.e + r[5] * v.n + r[8] * v.u
        val angle = atan2(sy, sx).toFloat()
        val depth = -sz
        if (depth <= 1e-3 * (abs(sx) + abs(sy) + 1.0)) {
            return ScreenPoint(Float.NaN, Float.NaN, false, angle)
        }
        val px = (width / 2 + focalPx * sx / depth).toFloat()
        val py = (height / 2 - focalPx * sy / depth).toFloat()
        val inside = px in 0f..width && py in 0f..height
        return ScreenPoint(px, py, inside, angle)
    }

    /** The world direction (sensor frame: x east, y magnetic north, z up) seen at screen pixel ([px], [py]). */
    fun unproject(px: Float, py: Float): Enu {
        val r = rotation
        val sx = ((px - width / 2) / focalPx).toDouble()
        val sy = (-(py - height / 2) / focalPx).toDouble()
        val sz = -1.0
        return Enu(
            r[0] * sx + r[1] * sy + r[2] * sz,
            r[3] * sx + r[4] * sy + r[5] * sz,
            r[6] * sx + r[7] * sy + r[8] * sz,
        )
    }

    /** Where the screen centre is pointing: compass bearing (magnetic) and elevation, degrees. */
    fun aim(): Pair<Double, Double> {
        val r = rotation
        // world vector of screen -z is minus the third column of R
        val e = -r[2].toDouble(); val n = -r[5].toDouble(); val u = -r[8].toDouble()
        val enu = Enu(e, n, u)
        return enu.bearingDeg to enu.elevationDeg
    }

    companion object {
        /**
         * Focal length in screen pixels for a camera preview that fills the view (center-crop).
         * The preview stream has the sensor's long side along the view's long side, and is scaled so it
         * covers the whole view, so the long side spans max(viewLong, viewShort * streamAspect) pixels.
         */
        fun focalForPreview(
            viewW: Float, viewH: Float,
            focalMm: Float, sensorLongMm: Float, streamAspect: Float,
        ): Float {
            val long = maxOf(viewW, viewH); val short = minOf(viewW, viewH)
            val displayedLong = maxOf(long, short * streamAspect)
            return displayedLong * focalMm / sensorLongMm
        }

        /** Focal length giving [fovDeg] across the view's short side (used when there's no camera). */
        fun focalForFov(viewW: Float, viewH: Float, fovDeg: Float): Float {
            val short = minOf(viewW, viewH)
            val half = Math.toRadians(fovDeg / 2.0)
            return (short / 2 / (sin(half) / cos(half))).toFloat()
        }
    }
}
