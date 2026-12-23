package com.arkturis.skytag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ContactPingTest {
    private val s = 1000L

    @Test fun pingsForNewContactsOnly() {
        val w = ContactWatch()
        assertFalse(w.look(emptyList(), 25, 0))
        assertFalse(w.look(emptyList(), 25, 1 * s))
        assertFalse(w.look(listOf("a", "b"), 25, 2 * s))   // already there when the app opened
        assertFalse(w.look(listOf("a", "b"), 25, 3 * s))
        assertTrue(w.look(listOf("a", "b", "c", "d"), 25, 4 * s))   // two together, one ping
        assertFalse(w.look(listOf("a", "b", "c", "d"), 25, 5 * s))
    }

    @Test fun leavesAPauseBetweenPings() {
        val w = ContactWatch(); w.look(listOf("a"), 25, 0)
        assertTrue(w.look(listOf("a", "b"), 25, 1 * s))
        assertFalse(w.look(listOf("a", "b", "c"), 25, 3 * s))
        assertTrue(w.look(listOf("a", "b", "c", "d"), 25, 6 * s))
    }

    @Test fun flickeringContactsAreNotNew() {
        val w = ContactWatch(); w.look(listOf("a", "b"), 25, 0)
        for (t in 1L..300L) assertFalse(w.look(if (t % 2 == 0L) listOf("a", "b") else listOf("a"), 25, t * s))
        for (t in 301L..950L) assertFalse(w.look(listOf("a"), 25, t * s))
        assertTrue(w.look(listOf("a", "b"), 25, 951 * s))   // gone over ten minutes
    }

    @Test fun changingRangeOrComingBackStartsAfresh() {
        val w = ContactWatch(); w.look(listOf("a"), 25, 0)
        assertFalse(w.look(listOf("a", "b", "c"), 40, 1 * s))
        assertTrue(w.look(listOf("a", "b", "c", "d"), 40, 2 * s))
        assertFalse(w.look(listOf("e", "f"), 40, 60 * s))
    }

    @Test fun toneStartsAndEndsQuietlyAndNeverClips() {
        for ((long, size) in listOf(false to 48_510, true to 114_660)) {
            val p = ContactPing.samples(long)
            assertEquals(size, p.size)
            assertTrue(abs(p.first().toInt()) < 50 && abs(p.last().toInt()) < 50)
            assertTrue(p.maxOf { abs(it.toInt()) } in 6_000..16_000)
        }
    }
}
