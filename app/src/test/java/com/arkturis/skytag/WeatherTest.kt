package com.arkturis.skytag

import com.arkturis.skytag.geo.CloudLayer
import com.arkturis.skytag.geo.CloudLayer.Cover
import com.arkturis.skytag.geo.CloudReport
import com.arkturis.skytag.geo.FlightCategory
import com.arkturis.skytag.geo.GeoPoint
import com.arkturis.skytag.ui.Fmt
import com.arkturis.skytag.ui.spreadAngles
import com.arkturis.skytag.ui.stationsNear
import org.junit.Assert.*
import org.junit.Test

class WeatherTest {
    private fun report(vis: Double?, vararg layers: Pair<Cover, Int>, id: String = "KLGA", lat: Double = 40.78) =
        CloudReport(id, lat, -73.97, 20, 0, layers.map { CloudLayer(it.first, it.second) }, vis)
    private fun cat(vis: Double?, vararg layers: Pair<Cover, Int>) = FlightCategory.of(report(vis, *layers))

    @Test fun `category is the worse of ceiling and visibility`() {
        assertEquals(FlightCategory.VFR, cat(10.0))
        assertEquals(FlightCategory.VFR, cat(6.0, Cover.OVC to 3100))
        assertEquals(FlightCategory.MVFR, cat(10.0, Cover.OVC to 3000))
        assertEquals(FlightCategory.MVFR, cat(5.0))
        assertEquals(FlightCategory.MVFR, cat(3.0, Cover.BKN to 1000))
        assertEquals(FlightCategory.IFR, cat(10.0, Cover.BKN to 900))
        assertEquals(FlightCategory.IFR, cat(2.5))
        assertEquals(FlightCategory.IFR, cat(1.0, Cover.BKN to 500))
        assertEquals(FlightCategory.LIFR, cat(0.75))
        assertEquals(FlightCategory.LIFR, cat(10.0, Cover.OVC to 400))
        // Few and scattered layers aren't a ceiling.
        assertEquals(FlightCategory.VFR, cat(10.0, Cover.FEW to 300, Cover.SCT to 800))
    }

    @Test fun `without a visibility only a low ceiling is enough to tell`() {
        assertNull(cat(null))
        assertNull(cat(null, Cover.OVC to 2000))
        assertEquals(FlightCategory.IFR, cat(null, Cover.OVC to 800))
    }

    @Test fun `lists the nearest airports and any others in use`() {
        val all = (1..20).map { report(10.0, id = "K$it", lat = 40.0 + it * 0.1) }.shuffled()
        val got = stationsNear(GeoPoint(40.0, -73.97, 0.0), all, mapOf("K12" to 3), "K15")
        assertEquals((1..8).map { "K$it" } + "K12" + "K15", got.map { it.report.station })
        assertEquals(3, got[8].grayed)
        assertTrue(got[9].haze)
        assertEquals(1.0, Math.cos(Math.toRadians(got[0].bearingDeg)), 1e-6)
    }

    @Test fun `labels on the dial are kept apart, across north too`() {
        val got = spreadAngles(listOf(359.0, 1.0, 2.0, 180.0), 27.0)
        for (i in got.indices) for (j in 0 until i) {
            val d = Math.floorMod((got[i] - got[j]).toInt(), 360)
            assertTrue("$got", minOf(d, 360 - d) >= 25)
        }
        assertEquals(180.0, got[3], 0.01)
        assertEquals(listOf(90.0), spreadAngles(listOf(90.0), 27.0))
    }

    @Test fun `words for sky and visibility`() {
        assertEquals("No clouds reported", Fmt.sky(emptyList()))
        assertEquals("Few 900 ft, overcast 900 ft", Fmt.sky(listOf(CloudLayer(Cover.FEW, 900), CloudLayer(Cover.OVC, 900))))
        assertEquals("10+ mi", Fmt.visibility(10.0))
        assertEquals("2.5 mi", Fmt.visibility(2.5))
        assertEquals("<¼ mi", Fmt.visibility(0.1))
        assertEquals("—", Fmt.visibility(null))
    }
}
