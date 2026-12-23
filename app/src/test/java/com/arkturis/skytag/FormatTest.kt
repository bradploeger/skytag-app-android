package com.arkturis.skytag

import com.arkturis.skytag.ui.Fmt
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun tagAltitude() {
        assertEquals("FL350", Fmt.altShort(35_000))
        assertEquals("FL180", Fmt.altShort(17_980)) // rounds to 18,000, which is FL180
        assertEquals("FL190", Fmt.altShort(18_960))
        assertEquals("4,500", Fmt.altShort(4_470))
        assertEquals("---", Fmt.altShort(null))
    }

    @Test fun tapeLabels() {
        assertEquals("N", Fmt.azLabel(0)); assertEquals("N", Fmt.azLabel(360)); assertEquals("W", Fmt.azLabel(-90))
        assertEquals("010", Fmt.azLabel(10)); assertEquals("350", Fmt.azLabel(-10))
        assertEquals("+20", Fmt.elLabel(20)); assertEquals("0", Fmt.elLabel(0)); assertEquals("−10", Fmt.elLabel(-10))
    }

    @Test fun verticalSpeed() {
        assertEquals("↑ 1,200 ft/min", Fmt.vrate(1200)); assertEquals("↓ 800 ft/min", Fmt.vrate(-800))
        assertEquals("Level", Fmt.vrate(-64)); assertEquals("—", Fmt.vrate(null))
    }

    @Test fun trend() {
        assertEquals(" ↑", Fmt.trendArrow(800)); assertEquals("", Fmt.trendArrow(200)); assertEquals(" ↓", Fmt.trendArrow(-1500))
        assertEquals("4.2 nm", Fmt.distShort(4.2 * 1852)); assertEquals("23 nm", Fmt.distShort(23.4 * 1852))
    }
}
