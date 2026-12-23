package com.arkturis.skytag

import com.arkturis.skytag.data.Models
import com.arkturis.skytag.ui.ringFraction
import com.arkturis.skytag.ui.sweepGlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {
    @Test fun everyShapeLoads() {
        for (s in listOf("single", "twin", "prop4", "bizjet", "rjet", "narrow", "narrow4", "wide", "wide4", "fighter", "heli", "glider", "other")) {
            val faces = Models.faces(s)
            assertTrue(s, faces.size > 10)
            assertTrue(s, faces.all { it.pts.size % 3 == 0 && it.pts.size >= 9 && it.pts.all { v -> v in -2f..2f } })
        }
        assertEquals(Models.faces("other"), Models.faces("no such shape"))
    }

    @Test fun scopeDistancesAndSweep() {
        assertEquals(0.0, ringFraction(0.0, 100.0), 1e-9); assertEquals(1.0, ringFraction(150.0, 100.0), 1e-9)
        assertTrue(ringFraction(25.0, 100.0) > 0.25)
        assertEquals(1f, sweepGlow(40.0, 40.0), 1e-4f); assertEquals(1f, sweepGlow(-140.0, 40.0), 1e-4f)   // both ends of the ring
        assertTrue(sweepGlow(39.0, 40.0) > 0.95f); assertTrue(sweepGlow(41.0, 40.0) < 0.05f)
    }
}
