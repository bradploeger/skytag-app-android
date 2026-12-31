package com.arkturis.skytag.geo

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A gyro stable platform: the phone's gyro and accelerometer attitude (Android's game rotation vector, which never looks
 * at the magnetometer) turned about the vertical by one fixed angle, the alignment. The alignment is set once, from the
 * compass, a known direction, or a sun or moon sighting, and after that only the gyros move the picture. Nearby steel
 * can't pull it around, because the magnetometer isn't read at all once it's aligned.
 *
 * Quaternions are (x, y, z, w) in Android's world frame (x east, y north, z up). No Android code, so it's unit tested.
 */
class Platform {
    /** What the alignment came from. */
    enum class Source {
        /** Not aligned yet. */
        NONE,
        /** The magnetometer, once, at start. The frame is then magnetic north, so bearings still need declination and the compass trim. */
        COMPASS,
        /** The user faced a known direction (N, E, S or W). The frame is true north. */
        DIRECTION,
        /** A sun or moon sighting. The frame is true north. */
        SKY,
    }

    /** Everything needed to put the alignment back, for a cancelled sighting. */
    data class Snapshot(val yawRad: Double, val source: Source, val alignedAtMs: Long)

    /** Turn about the vertical applied to the gyro attitude, radians (counter-clockwise seen from above, so bearings drop by it). */
    var yawRad = 0.0
        private set
    var source = Source.NONE
        private set
    /** When the alignment was set (elapsedRealtime ms), 0 before then. */
    var alignedAtMs = 0L
        private set

    /** True north frame: bearings in it need no declination or compass trim. */
    val trueNorth: Boolean get() = source == Source.DIRECTION || source == Source.SKY

    fun snapshot() = Snapshot(yawRad, source, alignedAtMs)
    fun restore(s: Snapshot) { yawRad = s.yawRad; source = s.source; alignedAtMs = s.alignedAtMs }
    fun reset() { yawRad = 0.0; source = Source.NONE; alignedAtMs = 0L }

    /** [game] carried into the platform frame, written to [out] (both x, y, z, w). */
    fun apply(game: FloatArray, out: FloatArray = FloatArray(4)): FloatArray = rotateZ(yawRad, game, out)

    /** Sets the alignment directly, from a compass turn found by [CompassAligner]. */
    fun alignCompass(yawRad: Double, nowMs: Long) {
        this.yawRad = wrapPi(yawRad); source = Source.COMPASS; alignedAtMs = nowMs
    }

    /**
     * Turns the platform so that a direction now at [platformBearingDeg] (measured in the current platform frame) reads
     * [trueBearingDeg] instead. Used for both a sighting (the body's true azimuth) and facing a known direction.
     */
    fun alignTo(platformBearingDeg: Double, trueBearingDeg: Double, source: Source, nowMs: Long) {
        val d = Math.toRadians(trueBearingDeg - platformBearingDeg)
        yawRad = wrapPi(yawRad - d)   // bearings rise by d when the turn drops by d
        this.source = source
        alignedAtMs = nowMs
    }

    companion object {
        /** Bearing (degrees from north, clockwise) of a world vector's horizontal part, or null when it's nearly vertical. */
        fun bearingOf(x: Double, y: Double, minHorizontal: Double = 0.35): Double? {
            if (hypot(x, y) < minHorizontal) return null
            return (Math.toDegrees(atan2(x, y)) + 360.0) % 360.0
        }

        /**
         * The turn about the vertical that takes the [game] attitude onto the [fused] (magnetometer) attitude, radians.
         * This is the twist about z of fused * game⁻¹; the two agree on which way is down, so the rest is tiny.
         */
        fun yawBetween(fused: FloatArray, game: FloatArray): Double {
            // d = fused * conj(game); only its z and w parts matter.
            val (ax, ay, az, aw) = norm(fused)
            val (bx, by, bz, bw) = norm(game)
            val cx = -bx; val cy = -by; val cz = -bz
            val dz = aw * cz + az * bw + ax * cy - ay * cx
            val dw = aw * bw - ax * cx - ay * cy - az * cz
            return wrapPi(2.0 * atan2(dz, dw))
        }

        /** Quaternion for a turn of [rad] about world z, times [q]. */
        fun rotateZ(rad: Double, q: FloatArray, out: FloatArray = FloatArray(4)): FloatArray {
            val s = sin(rad / 2); val c = cos(rad / 2)
            val x = q[0].toDouble(); val y = q[1].toDouble(); val z = q[2].toDouble(); val w = q[3].toDouble()
            // (0, 0, s, c) * (x, y, z, w)
            out[0] = (c * x - s * y).toFloat()
            out[1] = (c * y + s * x).toFloat()
            out[2] = (c * z + s * w).toFloat()
            out[3] = (c * w - s * z).toFloat()
            return out
        }

        fun wrapPi(a: Double): Double {
            var r = a % (2 * Math.PI)
            if (r > Math.PI) r -= 2 * Math.PI
            if (r <= -Math.PI) r += 2 * Math.PI
            return r
        }

        private fun norm(q: FloatArray): DoubleArray {
            val x = q[0].toDouble(); val y = q[1].toDouble(); val z = q[2].toDouble()
            val w = if (q.size >= 4) q[3].toDouble() else sqrt((1 - x * x - y * y - z * z).coerceAtLeast(0.0))
            val n = sqrt(x * x + y * y + z * z + w * w).takeIf { it > 1e-9 } ?: 1.0
            return doubleArrayOf(x / n, y / n, z / n, w / n)
        }
        private operator fun DoubleArray.component4() = this[3]
    }
}

/**
 * Finds the one-time compass alignment: the turn between the magnetometer's fused attitude and the gyro attitude,
 * averaged once it has settled. The fused sensor needs a moment after it starts, so the first [settleMs] are ignored,
 * then it waits for [window] readings that agree. If they never agree (the phone keeps moving, or the field is
 * disturbed), it takes their average anyway after [giveUpMs].
 */
class CompassAligner(
    private val settleMs: Long = 800,
    private val window: Int = 30,
    private val giveUpMs: Long = 4_000,
    /** Mean resultant length the readings must reach to count as agreeing (0.998 is a spread of about 3.6°). */
    private val agree: Double = 0.998,
) {
    private var startMs = -1L
    private val sins = ArrayDeque<Double>()
    private val coss = ArrayDeque<Double>()

    fun reset() { startMs = -1L; sins.clear(); coss.clear() }

    /** Offers one reading taken at [nowMs]. Returns the alignment turn (radians) once it's ready, else null. */
    fun offer(yawRad: Double, nowMs: Long): Double? {
        if (startMs < 0) startMs = nowMs
        val age = nowMs - startMs
        if (age < settleMs) return null
        sins.addLast(sin(yawRad)); coss.addLast(cos(yawRad))
        while (sins.size > window) { sins.removeFirst(); coss.removeFirst() }
        val n = sins.size
        val s = sins.sum() / n; val c = coss.sum() / n
        val r = hypot(s, c)
        val ready = (n >= window && r >= agree) || (age >= giveUpMs && n >= 3)
        return if (ready) atan2(s, c) else null
    }
}
