package com.arkturis.skytag

import com.arkturis.skytag.data.AdsbClient
import com.arkturis.skytag.geo.Enu
import com.arkturis.skytag.geo.EnuFrame
import com.arkturis.skytag.geo.Geo
import com.arkturis.skytag.geo.GeoPoint
import com.arkturis.skytag.geo.NM_TO_M
import com.arkturis.skytag.geo.Projector
import com.arkturis.skytag.privacy.CoarseLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CoreTest {
    private val oneDecimal = Regex("^-?\\d{1,3}\\.\\d$")

    @Test fun coarseCellNeverCarriesMoreThanOneDecimal() {
        val rnd = java.util.Random(42)
        repeat(200_000) {
            val lat = rnd.nextDouble() * 180 - 90
            val lon = rnd.nextDouble() * 360 - 180
            val c = CoarseLocation.of(lat, lon)
            assertTrue(c.latText, oneDecimal.matches(c.latText))
            assertTrue(c.lonText, oneDecimal.matches(c.lonText))
            assertTrue(abs(c.latText.toDouble() - lat) <= 0.05 + 1e-9)
            val dLon = abs(((c.lonText.toDouble() - lon + 540) % 360) - 180)
            assertTrue(dLon <= 0.05 + 1e-9)
        }
    }

    @Test fun coarseCellEdgeCases() {
        assertEquals("40.6", CoarseLocation.of(40.6449, -73.7781).latText)
        assertEquals("-73.8", CoarseLocation.of(40.6449, -73.7781).lonText)
        assertEquals("0.0", CoarseLocation.of(-0.04, 0.0).latText) // no "-0.0"
        assertEquals("180.0", CoarseLocation.of(10.0, 179.97).lonText)
        assertEquals("-180.0", CoarseLocation.of(10.0, -179.97).lonText)
        assertEquals("90.0", CoarseLocation.of(89.99, 0.0).latText)
    }

    @Test fun requestRadiusCoversRangePlusCellOffset() {
        // Worst case: user in a cell corner looking the far way.
        val worstOffsetNm = Math.hypot(0.05 * 60, 0.05 * 60) // 0.05 deg lat = 3 nm; lon is never longer
        assertTrue(AdsbClient.REQUEST_RADIUS_NM >= AdsbClient.MAX_RANGE_NM + worstOffsetNm)
        assertTrue(CoarseLocation.MAX_OFFSET_NM >= worstOffsetNm)
    }

    @Test fun enuOfPointsAroundObserver() {
        val f = EnuFrame(GeoPoint(40.0, -74.0, 10.0))
        val up = f.toEnu(GeoPoint(40.0, -74.0, 1010.0))
        assertEquals(0.0, up.e, 1e-6); assertEquals(0.0, up.n, 1e-6); assertEquals(1000.0, up.u, 1e-6)
        val north = f.toEnu(GeoPoint(40.1, -74.0, 10.0))
        assertEquals(0.0, (north.bearingDeg + 180) % 360 - 180, 0.01)
        assertEquals(11_100.0, north.groundDistM, 30.0)
        assertTrue(north.u < 0) // Earth curves away
        val east = f.toEnu(GeoPoint(40.0, -73.9, 10.0))
        assertEquals(90.0, east.bearingDeg, 0.1)
        // A plane 20 nm away at 35,000 ft is about 15 degrees up.
        val (la, lo) = Geo.destination(40.0, -74.0, 45.0, 20 * NM_TO_M)
        val plane = f.toEnu(GeoPoint(la, lo, 35_000 * 0.3048))
        assertEquals(45.0, plane.bearingDeg, 0.2)
        assertEquals(15.0, plane.elevationDeg, 1.0)
    }

    @Test fun declinationRotationTurnsTrueIntoMagnetic() {
        // Target due true north; declination 10 deg east → magnetic bearing 350.
        val v = Enu(0.0, 1000.0, 0.0).rotatedBearing(10.0)
        assertEquals(350.0, v.bearingDeg, 1e-6)
    }

    // Rotation for a phone held upright in portrait, back camera facing world-north:
    // screen x → east, screen y → up, screen z (toward user) → south.
    private val facingNorthUpright = floatArrayOf(
        1f, 0f, 0f,
        0f, 0f, -1f,
        0f, 1f, 0f,
    )

    @Test fun projectionStraightAheadIsCenter() {
        val p = Projector(facingNorthUpright, 1000f, 2000f, 800f)
        val sp = p.project(Enu(0.0, 5000.0, 0.0))
        assertTrue(sp.onScreen)
        assertEquals(500f, sp.x, 0.01f); assertEquals(1000f, sp.y, 0.01f)
        val aim = p.aim()
        assertEquals(0.0, aim.first, 1e-6); assertEquals(0.0, aim.second, 1e-6)
    }

    @Test fun projectionRightAndUp() {
        val p = Projector(facingNorthUpright, 1000f, 2000f, 800f)
        val right = p.project(Enu(1000.0, 5000.0, 0.0)) // a bit east of north
        assertTrue(right.x > 500f); assertEquals(1000f, right.y, 0.01f)
        assertEquals(500f + 800f * 0.2f, right.x, 0.01f)
        val upper = p.project(Enu(0.0, 5000.0, 1000.0))
        assertTrue(upper.y < 1000f)
    }

    @Test fun behindIsOffScreenWithSensibleArrow() {
        val p = Projector(facingNorthUpright, 1000f, 2000f, 800f)
        val behindLeft = p.project(Enu(-1000.0, -5000.0, 0.0))
        assertFalse(behindLeft.onScreen)
        assertTrue(abs(behindLeft.edgeAngle) > Math.PI / 2) // points left
    }

    @Test fun previewFocal() {
        // 4:3 stream on a 1080x2400 portrait view: long side shown = max(2400, 1080*4/3=1440) = 2400 px.
        val f = Projector.focalForPreview(1080f, 2400f, focalMm = 5.5f, sensorLongMm = 7.4f, streamAspect = 4f / 3f)
        assertEquals(2400f * 5.5f / 7.4f, f, 0.01f)
    }

    @Test fun deadReckoningWithoutForecast() {
        val ac = com.arkturis.skytag.data.Aircraft(
            hex = "abc123", callsign = "TEST1", registration = null, typeCode = null, typeDescription = null,
            operator = null, year = null, category = null, lat = 40.0, lon = -74.0, altGeomFt = 10_000, altBaroFt = 9_900,
            onGround = false, groundSpeedKt = 360.0, trackDeg = 90.0, verticalRateFpm = 2000, squawk = null,
            emergency = null, source = null, military = false, positionTimeMs = 0L,
        )
        val p = ac.positionAt(10_000L, 0.0, 0.0) // no forecast path: 10 s east at 360 kt (1 nm), climbing 2,000 fpm
        assertEquals(40.0, p.lat, 1e-9)
        assertEquals(1852.0, (p.lon + 74.0) * Math.PI / 180 * 6_371_008.8 * Math.cos(Math.toRadians(40.0)), 0.5)
        assertEquals((10_000 + 2000 / 6.0) * 0.3048, p.hM, 1e-6)
        val parked = ac.copy(groundSpeedKt = null)
        assertEquals(-74.0, parked.positionAt(10_000L, 0.0, 0.0).lon, 1e-12)
    }
}
