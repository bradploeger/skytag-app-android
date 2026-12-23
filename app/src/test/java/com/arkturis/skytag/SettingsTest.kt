package com.arkturis.skytag

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsTest {
    @Test fun roundTrip() {
        val s = Settings(rangeNm = 40f, scale = 1.12f, headingOffsetDeg = -7f, showGround = true, paletteId = "night", skinId = "scope", showSunMoon = false, askSightOnLaunch = false, minElevationDeg = 3f, lowPower = true, allow3d = true, contactAlert = ContactAlert.VIBRATE, alertLong = true, showViewIn3d = false, cloudCheck = false, hazeCheck = false)
        assertEquals(s, Settings.fromMap(s.toMap()))
    }

    @Test fun missingOrWrongTypesFallBack() {
        assertEquals(Settings(), Settings.fromMap(emptyMap()))
        val m = mapOf(Settings.K_RANGE to "far", Settings.K_SCALE to 2, Settings.K_GROUND to "yes", Settings.K_SKIN to 7, Settings.K_ALERT to "bell")
        assertEquals(Settings(), Settings.fromMap(m))
    }

    @Test fun outOfRangeIsClamped() {
        val m = mapOf(Settings.K_RANGE to 500f, Settings.K_SCALE to 0.1f, Settings.K_OFFSET to Float.NaN)
        val s = Settings.fromMap(m)
        assertEquals(40f, s.rangeNm); assertEquals(0.75f, s.scale); assertEquals(0f, s.headingOffsetDeg)
        assertEquals(-30f, Settings(headingOffsetDeg = -90f).sanitized().headingOffsetDeg)
    }
}
