package com.arkturis.skytag

import com.arkturis.skytag.data.AdsbClient
import com.arkturis.skytag.geo.CloudReport
import com.arkturis.skytag.geo.Enu
import com.arkturis.skytag.geo.FT_TO_M
import com.arkturis.skytag.geo.Haze
import com.arkturis.skytag.geo.NM_TO_M
import com.arkturis.skytag.geo.PoorVisibility
import com.arkturis.skytag.privacy.CoarseLocation
import com.arkturis.skytag.ui.Fmt
import org.junit.Assert.*
import org.junit.Test

class HazeTest {
    private val now = 1_800_000_000_000L
    private val cell = CoarseLocation.of(40.78, -73.97)
    private fun report(id: String, lat: Double, vis: Double?, ageMin: Int = 10) = CloudReport(id, lat, -73.97, 20, now - ageMin * 60_000L, emptyList(), vis)
    private fun ac(nm: Double, ft: Double) = Enu(nm * NM_TO_M, 0.0, ft * FT_TO_M)
    private fun vis(sm: Double) = PoorVisibility(sm, "KLGA", 20)

    @Test fun `low and far goes first, high overhead stays`() {
        val v = vis(3.0)
        assertFalse(Haze.hides(v, ac(2.0, 1500.0)))
        assertTrue(Haze.hides(v, ac(10.0, 3000.0)))
        assertFalse(Haze.hides(v, ac(10.0, 35000.0)))
        assertTrue(Haze.hides(v, ac(30.0, 35000.0)))
        // Light haze barely matters up high, thick fog hides nearly everything.
        assertFalse(Haze.hides(vis(9.0), ac(30.0, 35000.0)))
        assertTrue(Haze.hides(vis(0.25), ac(0.5, 35000.0)))
        assertTrue(Haze.hides(v, ac(10.0, -200.0)))
    }

    @Test fun `asking for less never drops an aircraft that would show`() {
        for (sm in listOf(0.0, 0.25, 1.0, 2.5, 3.0, 5.0, 9.0)) {
            val far = Haze.farthestNm(vis(sm))
            for (ft in 0..50_000 step 500) for (nm in far..60) assertTrue("$sm mi, $ft ft, $nm nm", Haze.hides(vis(sm), ac(nm + 0.01, ft.toDouble())))
        }
        assertEquals(AdsbClient.REQUEST_RADIUS_NM, AdsbClient.requestRadiusNm(null))
        assertEquals(AdsbClient.REQUEST_RADIUS_NM, AdsbClient.requestRadiusNm(Haze.farthestNm(vis(9.0))))
        assertEquals(35, AdsbClient.requestRadiusNm(Haze.farthestNm(vis(3.0))))
    }

    @Test fun `uses the nearest recent report, and only when it's under 10 miles`() {
        assertEquals(PoorVisibility(3.0, "NEAR", 20), Haze.near(cell, listOf(report("FAR", 41.0, 1.0), report("NEAR", 40.8, 3.0)), now))
        assertNull(Haze.near(cell, listOf(report("FAR", 41.0, 1.0), report("NEAR", 40.8, 10.0)), now))
        assertEquals("FAR", Haze.near(cell, listOf(report("FAR", 41.0, 1.0), report("NEAR", 40.8, null)), now)!!.station)
        assertEquals("FAR", Haze.near(cell, listOf(report("FAR", 41.0, 1.0), report("NEAR", 40.8, 10.0, ageMin = 200)), now)!!.station)
        assertNull(Haze.near(cell, listOf(report("TOOFAR", 42.0, 1.0)), now))
        // An hour-old fog report still counts; one over 65 minutes old doesn't, so it can't cut the range on a clear day.
        assertEquals(PoorVisibility(0.5, "NEAR", 20), Haze.near(cell, listOf(report("NEAR", 40.8, 0.5, ageMin = 64)), now))
        assertNull(Haze.near(cell, listOf(report("NEAR", 40.8, 0.5, ageMin = 66)), now))
        assertNull(Haze.station(cell, listOf(report("NEAR", 40.8, 0.5, ageMin = 66)), now))
        assertNull(Haze.near(cell, emptyList(), now))
    }

    @Test fun `doesn't count for someone up above it`() {
        assertFalse(Haze.isAbove(vis(3.0), 300.0))
        assertTrue(Haze.isAbove(vis(3.0), 12_000.0))
    }

    @Test fun `reads it from the server, and copes with a server that doesn't send it`() {
        fun one(extra: String) = AdsbClient.parseClouds("""{"stations":[{"id":"K","lat":40.0,"lon":-73.0,"elev_ft":1,"t":1,"layers":[]$extra}]}""").single().visSm
        assertEquals(2.5, one(""","vis_sm":2.5"""))
        assertNull(one(""))
    }

    @Test fun `says it in words`() {
        assertEquals("VISIBILITY 2.5 MI AT KLGA – 6 AIRCRAFT HIDDEN", Fmt.visibility(vis(2.5), 6))
        assertEquals("VISIBILITY 3 MI AT KLGA – 1 AIRCRAFT HIDDEN", Fmt.visibility(vis(3.0), 1))
        assertTrue(Fmt.visibility(vis(0.0), 1).startsWith("VISIBILITY UNDER ¼ MI"))
        // Shown even before anything is hidden, while the request area is cut.
        assertEquals("VISIBILITY 4 MI AT KLGA", Fmt.visibility(vis(4.0), 0))
    }
}
