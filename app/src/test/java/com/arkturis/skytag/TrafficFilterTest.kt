package com.arkturis.skytag

import com.arkturis.skytag.geo.Enu
import com.arkturis.skytag.geo.TrafficFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficFilterTest {
    @Test fun ownAircraftOnlyWhileFlying() {
        val alongside = Enu(100.0, 50.0, 20.0)
        assertTrue(TrafficFilter.isOwnAircraft(alongside, 230.0))     // cruising
        assertFalse(TrafficFilter.isOwnAircraft(alongside, 8.0))      // taxiing or standing at the terminal
        assertFalse(TrafficFilter.isOwnAircraft(alongside, null))     // no GPS speed
        assertFalse(TrafficFilter.isOwnAircraft(Enu(2000.0, 0.0, 0.0), 230.0))   // another aircraft a mile away
        assertFalse(TrafficFilter.isOwnAircraft(Enu(100.0, 0.0, 600.0), 230.0))  // 2,000 ft above
    }

    @Test fun elevationCutoff() {
        // Newark approach: 1,500 ft up, 7 nm away ≈ 2.0° above the horizon.
        val approach = Enu(0.0, 7 * 1852.0, 1500 * 0.3048)
        assertTrue(TrafficFilter.belowCutoff(approach, 3.0))
        assertFalse(TrafficFilter.belowCutoff(approach, 1.0))
        assertFalse(TrafficFilter.belowCutoff(approach, 0.0))   // off
        // 3,000 ft up, 3 nm away ≈ 9° up: stays visible.
        assertFalse(TrafficFilter.belowCutoff(Enu(0.0, 3 * 1852.0, 3000 * 0.3048), 8.0))
    }
}
