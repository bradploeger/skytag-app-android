package com.arkturis.skytag

import com.arkturis.skytag.ui.cardinalsInView
import org.junit.Assert.assertEquals
import org.junit.Test

class ScopeCardinalsTest {
    private fun names(aim: Double) = cardinalsInView(aim).map { it.first }

    @Test fun facingNorthShowsNorthAndBothNeighbours() {
        assertEquals(listOf("N", "NE", "NW"), names(0.0))
        val rel = cardinalsInView(0.0).toMap()
        assertEquals(0.0, rel.getValue("N"), 1e-9)
        assertEquals(45.0, rel.getValue("NE"), 1e-9)       // to the right
        assertEquals(-45.0, rel.getValue("NW"), 1e-9)      // to the left
    }

    @Test fun onlyThe120DegreesAhead() {
        assertEquals(listOf("E", "SE"), names(112.5))      // 22.5° either way: only E and SE
        assertEquals(listOf("N", "NE", "NW"), names(359.0))
        for (aim in 0 until 360) {
            for ((_, rel) in cardinalsInView(aim.toDouble())) assertEquals(true, kotlin.math.abs(rel) <= 60.0)
            val n = cardinalsInView(aim.toDouble()).size
            assertEquals("aim $aim", true, n in 2..3)       // 120° always holds two or three points
        }
    }

    @Test fun edgeOfViewIsIncluded() {
        assertEquals(listOf("N", "NE", "E"), names(30.0))   // E is exactly 60° to the right; NW, 75° left, is not
    }
}
