package com.arkturis.skytag

import com.arkturis.skytag.geo.BrightSpots
import com.arkturis.skytag.geo.BrightSpots.Spot
import com.arkturis.skytag.geo.Enu
import com.arkturis.skytag.geo.Projector
import com.arkturis.skytag.geo.SkyLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class SkyLockTest {
    private val w = 360; private val h = 800

    /** A picture with an even background and round spots of (x, y, radius, brightness). */
    private fun picture(background: Int, vararg spots: List<Int>) = IntArray(w * h) { i ->
        val v = spots.filter { (x, y, r) -> hypot((i % w - x).toDouble(), (i / w - y).toDouble()) <= r }.maxOfOrNull { it[3] } ?: background
        (255 shl 24) or (v shl 16) or (v shl 8) or v
    }

    @Test fun findsASmallBrightDisc() {
        val s = BrightSpots.find(picture(20, listOf(200, 300, 3, 240)), w, h)
        assertEquals(1, s.size); assertEquals(200.5f, s[0].x, 0.6f); assertEquals(300.5f, s[0].y, 0.6f)
    }

    @Test fun ignoresPlainSkyCloudsAndFaintMoons() {
        assertTrue(BrightSpots.find(picture(230), w, h).isEmpty())                               // bright all over
        assertTrue(BrightSpots.find(picture(20, listOf(180, 400, 90, 240)), w, h).isEmpty())      // a big bright cloud or window
        assertTrue(BrightSpots.find(picture(120, listOf(200, 300, 3, 165)), w, h).isEmpty())      // a faint moon by day
        assertTrue(BrightSpots.find(IntArray(0), 0, 0).isEmpty())
    }

    @Test fun strongestSpotFirst() {
        val s = BrightSpots.find(picture(20, listOf(60, 700, 2, 240), listOf(200, 300, 8, 250)), w, h)
        assertEquals(2, s.size); assertEquals(200.5f, s[0].x, 0.6f)
    }

    /** Phone upright, facing north, tipped back to look [el] degrees up. */
    private fun projector(el: Double): Projector {
        val c = cos(Math.toRadians(el)).toFloat(); val s = sin(Math.toRadians(el)).toFloat()
        return Projector(floatArrayOf(1f, 0f, 0f, 0f, -s, -c, 0f, c, -s), 1080f, 2400f, 1500f)
    }
    private fun dir(az: Double, el: Double): Enu {
        val a = Math.toRadians(az); val e = Math.toRadians(el)
        return Enu(cos(e) * sin(a), cos(e) * cos(a), sin(e))
    }
    private fun Projector.at(az: Double, el: Double) = project(dir(az, el)).let { Spot(it.x, it.y, 100f) }

    @Test fun locksAfterAFewSteadyPicturesDespiteABadCompass() {
        val p = projector(30.0); val lock = SkyLock()
        val drawn = p.at(12.0, 30.0); val real = p.at(-3.0, 30.4)
        repeat(SkyLock.NEEDED - 1) { assertNull(lock.offer(listOf(real), p, drawn.x, drawn.y, false)) }
        assertEquals(real, lock.offer(listOf(real), p, drawn.x, drawn.y, false))
        // The phone moves a little: still the same spot in the sky.
        val q = projector(33.0); val drawn2 = q.at(12.0, 30.0)
        assertNotNull(lock.offer(listOf(q.at(-3.0, 30.4)), q, drawn2.x, drawn2.y, false))
        lock.reset(); assertNull(lock.offer(listOf(real), p, drawn.x, drawn.y, false))
    }

    @Test fun ignoresLightsAtTheWrongHeight() {
        val p = projector(20.0); val lock = SkyLock(); val drawn = p.at(5.0, 30.0)
        val lamp = p.at(-4.0, 8.0).copy(weight = 900f); val moon = p.at(-4.0, 30.0)
        repeat(5) { assertNull(lock.offer(listOf(lamp), p, drawn.x, drawn.y, false)) }
        var hit: Spot? = null
        repeat(SkyLock.NEEDED) { hit = lock.offer(listOf(lamp, moon), p, drawn.x, drawn.y, false) }
        assertEquals(moon, hit)
    }

    @Test fun doesNotGuessBetweenTwoLikelySpotsOrAJumpingOne() {
        val p = projector(30.0); val lock = SkyLock(); val drawn = p.at(5.0, 30.0)
        repeat(5) { assertNull(lock.offer(listOf(p.at(-4.0, 30.0), p.at(8.0, 31.0)), p, drawn.x, drawn.y, false)) }
        repeat(8) { i -> assertNull(lock.offer(listOf(p.at(if (i % 2 == 0) -4.0 else 4.0, 30.0)), p, drawn.x, drawn.y, false)) }
        // Once the compass is set, a spot well to one side isn't it.
        repeat(5) { assertNull(lock.offer(listOf(p.at(-10.0, 30.0)), p, drawn.x, drawn.y, true)) }
    }
}
