package com.arkturis.skytag

import com.arkturis.skytag.geo.CompassAligner
import com.arkturis.skytag.geo.Enu
import com.arkturis.skytag.geo.Platform
import com.arkturis.skytag.geo.Projector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PlatformTest {
    /** Rotation matrix (row-major, device to world) from a unit quaternion, as SensorManager.getRotationMatrixFromVector. */
    private fun matrix(q: FloatArray): FloatArray {
        val x = q[0].toDouble(); val y = q[1].toDouble(); val z = q[2].toDouble(); val w = q[3].toDouble()
        return doubleArrayOf(
            1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w),
            2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w),
            2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y),
        ).map { it.toFloat() }.toFloatArray()
    }

    private fun axisAngle(ax: Double, ay: Double, az: Double, rad: Double): FloatArray {
        val n = sqrt(ax * ax + ay * ay + az * az); val s = sin(rad / 2)
        return floatArrayOf((ax / n * s).toFloat(), (ay / n * s).toFloat(), (az / n * s).toFloat(), cos(rad / 2).toFloat())
    }

    private fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val (ax, ay, az, aw) = a; val (bx, by, bz, bw) = b
        return floatArrayOf(
            aw * bx + ax * bw + ay * bz - az * by,
            aw * by - ax * bz + ay * bw + az * bx,
            aw * bz + ax * by - ay * bx + az * bw,
            aw * bw - ax * bx - ay * by - az * bz,
        )
    }

    /** Phone held up, camera looking at [bearingDeg] (in whatever frame), tilted up [pitchDeg]. */
    private fun holding(bearingDeg: Double, pitchDeg: Double = 20.0): FloatArray {
        // Upright portrait phone facing north: device x east, y up, z south (toward the user). That's +90° about world x.
        val upright = axisAngle(1.0, 0.0, 0.0, Math.toRadians(90.0 + pitchDeg))
        val turn = axisAngle(0.0, 0.0, 1.0, Math.toRadians(-bearingDeg))
        return mul(turn, upright)
    }

    private fun cameraBearing(q: FloatArray): Double {
        val m = matrix(q)
        return Platform.bearingOf(-m[2].toDouble(), -m[5].toDouble())!!
    }

    private fun angleDiff(a: Double, b: Double) = abs(((a - b) % 360 + 540) % 360 - 180)

    @Test fun holdingHelperPointsTheCameraWhereAsked() {
        for (b in listOf(0.0, 45.0, 135.0, 270.0)) assertEquals(b, cameraBearing(holding(b)), 0.01)
    }

    @Test fun yawBetweenRecoversTheCompassTurn() {
        val game = holding(37.0, pitchDeg = 35.0)
        for (yaw in listOf(-2.5, -0.3, 0.0, 0.7, 3.0)) {
            val fused = Platform.rotateZ(yaw, game)
            assertEquals(Platform.wrapPi(yaw), Platform.yawBetween(fused, game), 1e-5)
        }
    }

    @Test fun compassAlignmentReproducesTheCompassAttitude() {
        val game = holding(200.0)
        val fused = Platform.rotateZ(1.1, game)
        val p = Platform()
        p.alignCompass(Platform.yawBetween(fused, game), 1000)
        assertEquals(Platform.Source.COMPASS, p.source)
        assertEquals(cameraBearing(fused), cameraBearing(p.apply(game)), 0.01)
    }

    @Test fun facingADirectionAlignsTheCameraToIt() {
        val p = Platform()
        p.alignCompass(0.4, 0)
        val game = holding(10.0)
        val now = cameraBearing(p.apply(game))
        p.alignTo(now, 90.0, Platform.Source.DIRECTION, 5)
        assertEquals(90.0, cameraBearing(p.apply(game)), 0.01)
        assertTrue(p.trueNorth)
        // And the gyros carry it: turn the phone 30° right and the camera reads 120°.
        assertEquals(120.0, cameraBearing(p.apply(holding(40.0))), 0.01)
    }

    @Test fun sightingPutsTheBodyWhereItIsHoweverFarOffTheCompassWas() {
        val p = Platform()
        p.alignCompass(Math.toRadians(-70.0), 0)   // steel: compass 70° out
        val game = holding(123.0, pitchDeg = 30.0)
        val proj = Projector(matrix(p.apply(game)), 1000f, 2000f, 1500f)
        // The real sun is in the middle of the picture, at true azimuth 240°.
        val measured = proj.unproject(500f, 1000f).bearingDeg
        p.alignTo(measured, 240.0, Platform.Source.SKY, 10)
        val after = Projector(matrix(p.apply(game)), 1000f, 2000f, 1500f)
        val sun = Enu(sin(Math.toRadians(240.0)) * cos(Math.toRadians(30.0)), cos(Math.toRadians(240.0)) * cos(Math.toRadians(30.0)), sin(Math.toRadians(30.0)))
        val sp = after.project(sun)
        assertEquals(500f, sp.x, 0.5f)
        assertEquals(1000f, sp.y, 0.5f)
    }

    @Test fun snapshotRestoresACancelledSighting() {
        val p = Platform()
        p.alignCompass(0.2, 100)
        val before = p.snapshot()
        p.alignTo(10.0, 50.0, Platform.Source.SKY, 200)
        p.restore(before)
        assertEquals(Platform.Source.COMPASS, p.source)
        assertEquals(0.2, p.yawRad, 1e-12)
        assertEquals(100L, p.alignedAtMs)
    }

    @Test fun flatPhoneHasNoCameraBearing() {
        assertNull(Platform.bearingOf(0.05, 0.1))
        assertNotNull(Platform.bearingOf(0.0, 0.5))
    }

    @Test fun compassAlignerWaitsToSettleThenAveragesSteadyReadings() {
        val a = CompassAligner()
        var t = 0L
        var got: Double? = null
        while (got == null && t < 10_000) {
            val noise = if ((t / 33) % 2 == 0L) 0.01 else -0.01
            got = a.offer(1.0 + noise, t)
            if (got == null) t += 33
        }
        assertNotNull(got)
        assertTrue("ready after settling and a full window, at $t ms", t in 800..2_000)
        assertEquals(1.0, got!!, 0.01)
    }

    @Test fun compassAlignerAveragesAcrossTheDateLine() {
        val a = CompassAligner(settleMs = 0, window = 4)
        a.offer(Math.PI - 0.01, 0); a.offer(-Math.PI + 0.01, 10); a.offer(Math.PI - 0.01, 20)
        val r = a.offer(-Math.PI + 0.01, 30)
        assertNotNull(r)
        assertEquals(Math.PI, abs(r!!), 0.001)
    }

    @Test fun compassAlignerGivesUpWaitingForAgreement() {
        val a = CompassAligner()
        var t = 0L
        var got: Double? = null
        var i = 0
        while (got == null && t < 10_000) {
            got = a.offer(if (i++ % 2 == 0) 0.3 else -0.3, t)   // wild disagreement
            if (got == null) t += 33
        }
        assertNotNull(got)
        assertTrue(t >= 4_000)
        assertEquals(0.0, got!!, 0.05)
    }

}

