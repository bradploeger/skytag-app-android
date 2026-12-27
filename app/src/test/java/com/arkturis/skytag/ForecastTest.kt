package com.arkturis.skytag

import com.arkturis.skytag.data.AdsbClient
import com.arkturis.skytag.data.Names
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastTest {
    private fun one(extra: String) = AdsbClient.parse(
        """{"ac":[{"hex":"a1b2c3","flight":"DAL123","t":"B738","alt_baro":10000,"gs":360,"track":90,"baro_rate":0,
            "lat":40.0,"lon":-74.0,"seen_pos":25$extra}]}""", receivedAtMs = 100_000L,
    ).single()

    @Test fun forecastPositionIsCurrent() {
        val a = one(""","type":"forecast","path":[[60,40.1,-74.0,11000,0.5],[400,40.5,-74.0,11000,2.0]]""")
        assertEquals(100_000L, a.positionTimeMs) // not moved ahead by seen_pos
        assertEquals(75_000L, a.reportTimeMs)
        val p = a.positionAt(130_000L, 0.0, 0.0) // 30 s later: halfway to the first point, not east along the track
        assertEquals(40.05, p.lat, 1e-9); assertEquals(-74.0, p.lon, 1e-9)
        assertEquals(10_500 * 0.3048, p.hM, 1e-6)
    }

    @Test fun fiveMinutesAhead() {
        val a = one(""","type":"forecast","path":[[60,40.1,-74.0,11000,0.5],[400,40.44,-74.0,11000,2.0]]""")
        val line = a.pathAhead(100_000L, 0.0, 0.0)
        assertEquals(31, line.size) // now, then every 10 s for 5 minutes
        assertEquals(40.0, line.first().lat, 1e-9)
        assertEquals(40.1, line[6].lat, 1e-9) // the 1-minute mark
        assertEquals(40.34, line.last().lat, 1e-9)
    }

    @Test fun lineEndsAtLanding() {
        val a = one(""","type":"forecast","forecast":{"arrive_s":90},"path":[[60,40.1,-74.0,5000,1],[120,40.2,-74.0,0,1],[180,40.2,-74.0,0,1]]""")
        val line = a.pathAhead(100_000L, 0.0, 0.0)
        assertEquals(40.15, line.last().lat, 1e-9)
        assertEquals(10, line.size)
        val soon = one(""","type":"forecast","forecast":{"arrive_s":-20},"path":[[4,40.1,-74.0,0,1]]""")
        assertTrue(soon.path.isEmpty())
    }

    @Test fun deadReckonedWithoutForecast() {
        // Without FAA route data there is no forecast line, but the aircraft is moved on along its track and speed.
        val a = one(""","type":"observed"""")
        assertTrue(a.pathAhead(75_000L, 0.0, 0.0).isEmpty())
        assertTrue(a.deadReckoned)
        val p = a.positionAt(100_000L, 0.0, 0.0) // received now, reported 25 s ago, 360 kt due east
        assertEquals(40.0, p.lat, 1e-9)
        val eastM = (p.lon + 74.0) * Math.PI / 180 * 6_371_008.8 * Math.cos(Math.toRadians(40.0))
        assertEquals(360 * 1852.0 / 3600 * 25, eastM, 1.0)  // 2.5 nm
        assertEquals(10_000 * 0.3048, p.hM, 1e-6)
    }

    @Test fun deadReckoningStopsAtTwoMinutes() {
        val a = one(""","type":"observed"""")
        assertEquals(a.positionAt(195_000L, 0.0, 0.0).lon, a.positionAt(400_000L, 0.0, 0.0).lon, 1e-12)
    }

    @Test fun extrapolatedAsLongAsTheForecasterListsIt() {
        // The forecaster queries every 5 minutes at quiet hours and says to keep observed aircraft 315 s.
        val body = """{"observed_max_s":315,"ac":[{"hex":"o1","type":"observed","alt_baro":3000,"gs":100,"track":90,"lat":40.0,"lon":-74.0,"seen_pos":200},
            {"hex":"o2","type":"observed","alt_baro":3000,"gs":100,"track":90,"lat":40.0,"lon":-74.0,"seen_pos":320}]}"""
        val a = AdsbClient.parse(body, 100_000L).single()            // o2 is past it
        assertEquals("o1", a.hex)
        assertEquals(315.0, a.extrapolateMaxS, 1e-9)
        val east = { ms: Long -> a.positionAt(ms, 0.0, 0.0).lon }
        assertTrue(east(200_000L) > east(100_000L))                     // still moving 300 s after the report
        assertEquals(east(215_000L), east(400_000L), 1e-12)              // held at 315 s
        // Without it, the old 2 minutes; a silly value is limited to 15 minutes.
        assertEquals(120.0, one(""","type":"observed"""").extrapolateMaxS, 1e-9)
        val big = AdsbClient.parse("""{"observed_max_s":99999,"ac":[{"hex":"b1","type":"observed","lat":40.0,"lon":-74.0,"seen_pos":5}]}""", 0L).single()
        assertEquals(900.0, big.extrapolateMaxS, 1e-9)
    }

    @Test fun groundExtrapolatedSpeedlessStayPut() {
        val g = AdsbClient.parse("""{"ac":[{"hex":"g1","type":"observed","alt_baro":"ground","gs":15,"track":90,"lat":40.0,"lon":-74.0,"seen_pos":10}]}""", 100_000L).single()
        assertTrue(g.deadReckoned)                                        // taxiing: moved along too, at ground level
        assertTrue(g.positionAt(110_000L, 0.0, 0.0).lon > -74.0)
        val s = AdsbClient.parse("""{"ac":[{"hex":"s1","type":"observed","alt_baro":3000,"lat":40.0,"lon":-74.0,"seen_pos":10}]}""", 100_000L).single()
        assertEquals(-74.0, s.positionAt(110_000L, 0.0, 0.0).lon, 1e-12)
    }

    @Test fun climbCarriedOnForTheWholeAge() {
        val a = AdsbClient.parse("""{"ac":[{"hex":"c1","type":"observed","alt_baro":3000,"gs":120,"track":0,"baro_rate":1200,"lat":40.0,"lon":-74.0,"seen_pos":60}]}""", 100_000L).single()
        assertEquals((3000 + 1200) * 0.3048, a.positionAt(100_000L, 0.0, 0.0).hM, 1e-6)  // 60 s of 1,200 fpm
        val d = AdsbClient.parse("""{"ac":[{"hex":"d1","type":"observed","alt_baro":200,"gs":120,"track":0,"baro_rate":-1500,"lat":40.0,"lon":-74.0,"seen_pos":30}]}""", 100_000L).single()
        assertEquals(0.0, d.positionAt(100_000L, 0.0, 0.0).hM, 1e-6)                        // not reckoned below sea level
    }

    @Test fun observedOnlyWhileRecent() {
        val fresh = """{"hex":"a1","type":"observed","lat":40.0,"lon":-74.0,"seen_pos":110}"""
        val old = """{"hex":"a2","type":"observed","lat":40.0,"lon":-74.0,"seen_pos":130}"""
        val routed = """{"hex":"a3","type":"forecast","lat":40.0,"lon":-74.0,"seen_pos":700,"path":[[60,40.1,-74.0,11000]]}"""
        val got = AdsbClient.parse("""{"ac":[$fresh,$old,$routed]}""", 100_000L).map { it.hex }.toSet()
        assertEquals(setOf("a1", "a3"), got) // a forecast is kept however old its last report
    }

    @Test fun names() {
        assertEquals("Boeing 737-800 Narrow Body Jet", Names.type(one("")))
        assertEquals("Delta Air Lines Flight 123", Names.flight("DAL123"))
        assertEquals("United Airlines Flight 12", Names.flight("UAL0012"))
        assertEquals("British Airways 15K", Names.flight("BAW15K"))
        assertEquals("NetJets 857", Names.flight("EJA857"))
        assertNull(Names.flight("N52CM")); assertNull(Names.flight("ZZZ9")); assertNull(Names.flight(null))
    }
}
