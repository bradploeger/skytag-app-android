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

    @Test fun straightLineWithoutForecast() {
        val line = one(""","type":"adsb_icao"""").pathAhead(75_000L, 0.0, 0.0)
        assertEquals(31, line.size) // 5 min at 360 kt = 30 nm east
        assertEquals(40.0, line.last().lat, 0.01)
        assertEquals(30.0 / 60 / Math.cos(Math.toRadians(40.0)), line.last().lon + 74.0, 0.01)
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
