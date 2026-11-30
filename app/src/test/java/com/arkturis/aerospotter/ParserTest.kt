package com.arkturis.aerospotter

import com.arkturis.aerospotter.data.AdsbClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserTest {
    private val sample = """
    {"now":1764470000000,"total":4,"ac":[
      {"hex":"a1b2c3","type":"adsb_icao","flight":"DAL123  ","r":"N123DL","t":"A321","desc":"AIRBUS A-321",
       "ownOp":"DELTA AIR LINES INC","year":"2018","alt_baro":35000,"alt_geom":35550,"gs":452.1,"track":271.4,
       "baro_rate":-64,"squawk":"3421","emergency":"none","category":"A3","lat":40.71,"lon":-73.9,"seen_pos":1.5,"seen":0.4},
      {"hex":"~2c0f1e","type":"tisb_trackfile","alt_baro":"ground","gs":12,"lat":40.64,"lon":-73.78,"seen_pos":3,"flight":null},
      {"hex":"ae1234","dbFlags":1,"alt_baro":12000,"lat":40.8,"lon":-74.1,"seen_pos":90},
      {"hex":"nopos","alt_baro":5000}
    ]}
    """.trimIndent()

    @Test fun parsesFeed() {
        val list = AdsbClient.parse(sample, receivedAtMs = 100_000L)
        assertEquals(2, list.size) // stale and position-less entries dropped
        val d = list[0]
        assertEquals("DAL123", d.callsign)
        assertEquals("N123DL", d.registration)
        assertEquals("AIRBUS A-321", d.typeDescription)
        assertEquals(35000, d.altBaroFt)
        assertEquals(35550, d.altGeomFt)
        assertNull(d.emergency)
        assertEquals(98_500L, d.positionTimeMs)
        val g = list[1]
        assertEquals("2c0f1e", g.hex)
        assertTrue(g.onGround)
        assertNull(g.altBaroFt)
        assertNull(g.callsign)
        assertNull(g.displayAltFt)
    }
}
