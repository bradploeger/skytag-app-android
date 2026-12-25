package com.arkturis.skytag

import com.arkturis.skytag.data.AdsbClient
import com.arkturis.skytag.geo.Ceiling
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
        // Below the overcast only the scattered layer is in the way: it may hide it, but it's not above the deck.
        assertFalse(check(at(40.9, -73.9, 2000.0), overcast)!!.hidden)
        assertNull(check(at(40.9, -73.9, 2000.0), report("KLGA", 40.78, -73.88, CloudLayer(OVC, 2500))))
        // Just into the base of a lone overcast: too close to say.
        assertNull(check(at(40.9, -73.9, 2600.0), report("KLGA", 40.78, -73.88, CloudLayer(OVC, 2500))))
        // With the scattered layer below, that low look runs sideways through miles of it, so clouds may hide it.
        assertFalse(check(at(40.9, -73.9, 2600.0), overcast)!!.hidden)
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

    @Test fun `a layer's cover is the chance it blocks the view, and shallow looks cross more of it`() {
        val up = at(40.781, -73.97, 34000.0)      // nearly straight up
        val low = at(40.78, -73.6, 6000.0)        // 17 nm away, low in the sky
        fun r(vararg l: CloudLayer) = report("A", 40.78, -73.88, *l)
        assertNull(check(up, r(CloudLayer(FEW, 3000))))
        assertNull(check(up, r(CloudLayer(SCT, 3000))))
        assertFalse(check(up, r(CloudLayer(BKN, 3000)))!!.hidden)
        assertTrue(check(up, r(CloudLayer(OVC, 3000)))!!.hidden)
        // Looking low through the same scattered or broken layer meets cloud after cloud.
        assertNotNull(check(low, r(CloudLayer(SCT, 3000))))
        assertTrue(check(low, r(CloudLayer(BKN, 3000)))!!.hidden)
        // Several thin chances add up: two scattered layers overhead may hide it where one doesn't.
        assertNotNull(check(up, r(CloudLayer(SCT, 3000), CloudLayer(SCT, 8000))))
        // The layer named is the one that blocks most.
        assertEquals(CloudLayer(OVC, 8000), check(up, r(CloudLayer(FEW, 3000), CloudLayer(OVC, 8000)))!!.layer)
    }

    // Three airports around the user: north, south-west and south-east.
    private fun north(vararg l: CloudLayer) = report("N", 40.88, -73.97, *l)
    private fun sw(vararg l: CloudLayer) = report("SW", 40.66, -74.12, *l)
    private fun se(vararg l: CloudLayer) = report("SE", 40.66, -73.82, *l)

    @Test fun `the sky between airports is a mix of them, not just the nearest`() {
        val up = at(40.781, -73.97, 34000.0)
        val oc = CloudLayer(OVC, 2500)
        // North is nearest. Taken alone it would say overcast overhead; mixed with two clear airports it's a part-covered sky.
        assertTrue(check(up, north(oc)).let { it != null && it.hidden })
        assertFalse(check(up, north(oc), sw(), se())?.hidden ?: false)
        assertTrue(check(up, north(oc), sw(oc), se(oc))!!.hidden)
        // A low look south runs through the southern airports' deck, and one north through the northern one.
        val south = at(40.62, -73.97, 7000.0)
        val northAc = at(40.95, -73.97, 7000.0)
        assertTrue(check(south, north(), sw(oc), se(oc))!!.hidden)
        assertNull(check(northAc, north(), sw(oc), se(oc)))
        assertEquals("N", check(northAc, north(oc), sw(), se())!!.station)
    }

    @Test fun `airports are joined into triangles, and far-apart ones aren't`() {
        val c = Ceiling(listOf(north(), sw(), se(), report("E", 40.85, -73.70)), 40.78, -73.9)
        assertEquals(2, c.triangles.size / 3)
        val shares = c.sharesAt(40.75, -73.97)
        assertEquals(3, shares.size)
        assertEquals(1.0, shares.sumOf { it.weight }, 1e-9)
        assertTrue(shares.all { it.weight in 0.0..1.0 })
        // At an airport it's all that airport.
        assertEquals(1.0, c.sharesAt(40.88, -73.97).first { it.report.station == "N" }.weight, 1e-6)
        // A triangle with a side over 50 nm says too little about its middle: the nearest airport within 25 nm stands in.
        val wide = Ceiling(listOf(report("A", 40.0, -74.0), report("B", 40.0, -72.9), report("C", 40.9, -73.45)), 40.3, -73.45)
        assertEquals(0, wide.triangles.size)
        assertEquals("A", wide.sharesAt(40.05, -73.95).single().report.station)
        assertTrue(wide.sharesAt(40.3, -73.45).isEmpty())
    }

    @Test fun `says it in words`() {
        assertEquals("Probably above the clouds. KLGA: overcast at 2,500 ft, 12 min ago", Fmt.clouds(CloudCheck(true, CloudLayer(OVC, 2500), "KLGA", now - 12 * 60_000), now))
        assertTrue(Fmt.clouds(CloudCheck(false, CloudLayer(BKN, 4000), "KLGA", now), now).startsWith("Clouds may hide it at times. KLGA: broken clouds at 4,000 ft"))
    }
}
