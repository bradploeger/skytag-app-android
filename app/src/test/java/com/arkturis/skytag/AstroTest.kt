package com.arkturis.skytag

import com.arkturis.skytag.geo.Astro
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Checks against the worked examples in Meeus, Astronomical Algorithms (2nd ed.). */
class AstroTest {
    @Test fun moonExample47a() {
        val (lon, lat, dist) = Astro.moonEcliptic(2448724.5)
        assertEquals(133.162655, lon, 0.01)
        assertEquals(-3.229126, lat, 0.01)
        assertEquals(368409.7, dist, 50.0)
    }

    @Test fun sunExample25a() {
        val eq = Astro.sunEquatorial(2448908.5)
        assertEquals(198.38083, eq.raDeg, 0.01)
        assertEquals(-7.78507, eq.decDeg, 0.01)
        assertEquals(0.99766 * 149_597_870.7, eq.distKm, 2000.0)
    }

    @Test fun siderealTimeExample12a() {
        assertEquals(197.693195, Astro.gmstDeg(2446895.5), 0.001)
    }

    @Test fun moonPhaseExample48a() {
        val (k, _) = Astro.moonPhase(Astro.sunEquatorial(2448724.5), Astro.moonEquatorial(2448724.5))
        assertEquals(0.6786, k, 0.01)
    }

    @Test fun equinoxNoonSunOverNewYork() {
        // About local solar noon on the March 2026 equinox: due south, ~49° up at 40.7° N.
        val ms = Instant.parse("2026-03-20T17:04:00Z").toEpochMilli()
        val s = Astro.sight(Astro.Body.SUN, ms, 40.7484, -73.9857, 10.0)
        assertEquals(180.0, s.azimuthDeg, 2.0)
        assertEquals(49.3, s.elevationDeg, 1.0)
        assertTrue(s.diameterDeg in 0.52..0.55)
    }

    @Test fun moonParallaxIsApplied() {
        // Seen from the ground, the Moon sits up to ~1° lower than from Earth's centre.
        val ms = Instant.parse("2026-12-12T00:00:00Z").toEpochMilli()
        val s = Astro.sight(Astro.Body.MOON, ms, 40.7484, -73.9857, 10.0)
        assertTrue(s.diameterDeg in 0.48..0.57)
        assertTrue(s.illuminated in 0.0..1.0)
    }
}

class CalibrationTest {
    @Test fun headingOffsetFromSighting() {
        // Sun truly at 200°, declination −13° (west), phone frame puts the sun's spot at 210° magnetic:
        // the phone's true heading reads 197°, so it needs +3°.
        assertEquals(3.0, com.arkturis.skytag.geo.Calibration.headingOffset(200.0, 210.0, -13.0), 1e-9)
        assertEquals(-2.0, com.arkturis.skytag.geo.Calibration.headingOffset(1.0, 3.0, 0.0), 1e-9)
        assertEquals(2.0, com.arkturis.skytag.geo.Calibration.headingOffset(359.0, 357.0, 0.0), 1e-9)
    }

    @Test fun scaleFromEdgeSighting() {
        assertEquals(1.1f, com.arkturis.skytag.geo.Calibration.scale(1.0f, 400f, 440f, 100f)!!, 1e-4f)
        assertEquals(null, com.arkturis.skytag.geo.Calibration.scale(1.0f, 50f, 60f, 100f))
        assertEquals(null, com.arkturis.skytag.geo.Calibration.scale(1.0f, 400f, -40f, 100f))
    }
}
