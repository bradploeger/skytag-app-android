package com.arkturis.skytag

import com.arkturis.skytag.data.AdsbClient
import com.arkturis.skytag.data.Airport
import com.arkturis.skytag.data.Names
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AirportTest {
    @Test fun codesAreFoundHoweverTheyWereFiled() {
        assertEquals(Airport("LGA", "New York"), Names.airport("KLGA"))
        assertEquals(Airport("LGA", "New York"), Names.airport("LGA"))
        assertEquals(Airport("LHR", "London"), Names.airport("EGLL"))
        assertEquals(Airport("HNL", "Honolulu"), Names.airport("PHNL"))
        assertEquals(Airport("1N7", "Blairstown"), Names.airport("1N7"))
        assertEquals(Airport("ZZZZ", null), Names.airport("zzzz"))
    }

    @Test fun airportsComeFromTheFeedWhenItHasThem() {
        val got = AdsbClient.parse(
            """{"ac":[{"hex":"a1","lat":40.0,"lon":-74.0,"seen_pos":1,"dep":"KLGA","arr":"KATL"},{"hex":"a2","lat":40.0,"lon":-74.0,"seen_pos":1}]}""", 0L,
        ).associateBy { it.hex }
        assertEquals("KLGA" to "KATL", got["a1"]!!.departure to got["a1"]!!.arrival)
        assertNull(got["a2"]!!.departure)
    }
}
