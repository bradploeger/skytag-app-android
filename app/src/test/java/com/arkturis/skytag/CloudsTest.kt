package com.arkturis.skytag

import com.arkturis.skytag.data.AdsbClient
import com.arkturis.skytag.geo.CloudCheck
import com.arkturis.skytag.geo.CloudLayer
import com.arkturis.skytag.geo.CloudLayer.Cover.*
import com.arkturis.skytag.geo.CloudReport
import com.arkturis.skytag.geo.Clouds
import com.arkturis.skytag.geo.FT_TO_M
import com.arkturis.skytag.geo.GeoPoint
import com.arkturis.skytag.ui.Fmt
import org.junit.Assert.*
import org.junit.Test

class CloudsTest {
    private val now = 1_800_000_000_000L
    private val geoid = -33.0
    private fun at(lat: Double, lon: Double, ft: Double) = GeoPoint(lat, lon, ft * FT_TO_M + geoid)
    private val me = at(40.78, -73.97, 100.0)
    private fun report(id: String, lat: Double, lon: Double, vararg l: CloudLayer, elev: Int = 20, ageMin: Int = 10) = CloudReport(id, lat, lon, elev, now - ageMin * 60_000L, l.toList())
    private fun check(ac: GeoPoint, vararg r: CloudReport, from: GeoPoint = me) = Clouds.check(from, ac, geoid, r.toList(), now)

    private val overcast = report("KLGA", 40.78, -73.88, CloudLayer(SCT, 1200), CloudLayer(OVC, 2500))

    @Test fun `solid overcast hides what's above it and not what's below`() {
        assertEquals(CloudCheck(true, CloudLayer(OVC, 2500), "KLGA", overcast.timeMs), check(at(40.9, -73.9, 34000.0), overcast))
        assertNull(check(at(40.9, -73.9, 2000.0), overcast))
        assertNull(check(at(40.9, -73.9, 2600.0), overcast))   // too close to the base to say
        assertTrue(check(at(40.9, -73.9, 3000.0), overcast)!!.hidden)
    }

    @Test fun `few and scattered clouds don't count, broken and high thin ones only might`() {
        assertNull(check(at(40.9, -73.9, 34000.0), report("A", 40.78, -73.88, CloudLayer(FEW, 1000), CloudLayer(SCT, 4000))))
        assertNull(check(at(40.9, -73.9, 34000.0), report("A", 40.78, -73.88)))
        assertFalse(check(at(40.9, -73.9, 34000.0), report("A", 40.78, -73.88, CloudLayer(BKN, 4000)))!!.hidden)
        assertFalse(check(at(40.9, -73.9, 34000.0), report("A", 40.78, -73.88, CloudLayer(OVC, 25000)))!!.hidden)
        // A solid layer above a broken one still hides it.
        assertTrue(check(at(40.9, -73.9, 34000.0), report("A", 40.78, -73.88, CloudLayer(BKN, 4000), CloudLayer(OVC, 9000)))!!.hidden)
    }

    @Test fun `uses the airport where the view goes through the clouds`() {
        val clearHere = report("HERE", 40.78, -73.95)
        val greyThere = report("THERE", 40.78, -73.35, CloudLayer(OVC, 5000))
        val low = at(40.78, -73.2, 6000.0)     // 35 nm east, just above the far overcast
        val high = at(40.78, -73.9, 36000.0)   // almost overhead
        assertNull(check(high, clearHere, greyThere))
        // From under an overcast, looking at something far away: it goes through the cloud near the far airport.
        val overcastHere = report("HERE", 40.78, -73.95, CloudLayer(OVC, 5000))
        assertEquals("THERE", check(low, overcastHere, greyThere)!!.station)
        assertEquals("HERE", check(high, overcastHere, greyThere)!!.station)
        assertNull(check(low, overcastHere, report("THERE", 40.78, -73.35)))
    }

    @Test fun `old, distant or missing reports say nothing`() {
        val ac = at(40.9, -73.9, 34000.0)
        assertNull(check(ac))
        assertNull(check(ac, report("OLD", 40.78, -73.88, CloudLayer(OVC, 2500), ageMin = 130)))
        // The cutoff is 65 minutes.
        assertTrue(check(ac, report("RECENT", 40.78, -73.88, CloudLayer(OVC, 2500), ageMin = 64))!!.hidden)
        assertNull(check(ac, report("STALE", 40.78, -73.88, CloudLayer(OVC, 2500), ageMin = 66)))
        // A stale report doesn't stand in for a fresh one that's farther away.
        assertEquals("FRESH", check(ac, report("STALE", 40.78, -73.88, CloudLayer(OVC, 2500), ageMin = 66), report("FRESH", 40.9, -73.6, CloudLayer(OVC, 2500)))!!.station)
        assertNull(check(ac, report("FAR", 41.5, -73.88, CloudLayer(OVC, 2500))))
    }

    @Test fun `someone above the clouds sees over them`() {
        assertNull(check(at(40.9, -73.9, 34000.0), overcast, from = at(40.78, -73.97, 6000.0)))
        // Cloud bases are measured from the airport, not sea level.
        val denver = report("KDEN", 40.78, -73.88, CloudLayer(OVC, 2500), elev = 5400)
        assertNull(check(at(40.9, -73.9, 7000.0), denver, from = at(40.78, -73.97, 5300.0)))
        assertTrue(check(at(40.9, -73.9, 9000.0), denver, from = at(40.78, -73.97, 5300.0))!!.hidden)
    }

    @Test fun `reads the server's answer and skips what it doesn't understand`() {
        val r = AdsbClient.parseClouds("""{"stations":[{"id":"KJFK","lat":40.64,"lon":-73.76,"elev_ft":13,"t":1800000000,"layers":[["FEW",900],["OVC",2500],["???",1],["BKN"],7]},
            {"id":"KTEB","lat":40.85,"lon":-74.06,"elev_ft":9,"t":1800000000,"layers":[]},{"id":"BAD","layers":[]},{"lat":1}],"now":1}""")
        assertEquals(listOf("KJFK", "KTEB"), r.map { it.station })
        assertEquals(listOf(CloudLayer(FEW, 900), CloudLayer(OVC, 2500)), r[0].layers)
        assertEquals(1_800_000_000_000L, r[0].timeMs)
        assertTrue(AdsbClient.parseClouds("{}").isEmpty())
    }

    @Test fun `says it in words`() {
        assertEquals("Probably above the clouds. KLGA: overcast at 2,500 ft, 12 min ago", Fmt.clouds(CloudCheck(true, CloudLayer(OVC, 2500), "KLGA", now - 12 * 60_000), now))
        assertTrue(Fmt.clouds(CloudCheck(false, CloudLayer(BKN, 4000), "KLGA", now), now).startsWith("Clouds may hide it at times. KLGA: broken clouds at 4,000 ft"))
    }
}
