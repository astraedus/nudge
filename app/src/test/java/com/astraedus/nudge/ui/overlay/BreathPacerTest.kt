package com.astraedus.nudge.ui.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The breathing exercise's shape in time (#213): whole breaths that end exactly when the wait does. */
class BreathPacerTest {

    @Test
    fun `every wait is whole breaths of a calm length`() {
        (4..300).forEach { seconds ->
            val total = seconds * 1000L
            val breath = BreathPacer.breathMs(total)
            val count = total / breath
            assertEquals("$seconds s is a whole number of breaths", Math.round(count).toFloat(), count, 0.001f)
            assertTrue("$seconds s: a breath of $breath ms", breath in 4_000f..12_000f)
        }
        assertEquals(7_500f, BreathPacer.breathMs(15_000L), 0.01f)
        assertEquals(5_000f, BreathPacer.breathMs(5_000L), 0.01f)
    }

    @Test
    fun `a breath fills, then empties`() {
        val total = 16_000L
        assertEquals(0f, BreathPacer.at(0L, total).fullness, 0.001f)
        assertEquals(0.5f, BreathPacer.at(2_000L, total).fullness, 0.001f)
        assertTrue(BreathPacer.at(3_999L, total).inhaling)
        assertEquals(1f, BreathPacer.at(4_000L, total).fullness, 0.001f)
        assertFalse(BreathPacer.at(4_000L, total).inhaling)
        assertEquals(0.5f, BreathPacer.at(6_000L, total).fullness, 0.001f)
        assertTrue("the second breath starts", BreathPacer.at(8_000L, total).inhaling)
    }

    @Test
    fun `the picture never jumps between frames`() {
        listOf(3_000L, 5_000L, 15_000L, 30_000L, 60_000L).forEach { total ->
            var last = BreathPacer.at(0L, total).fullness
            for (t in 0L..total step 16L) {
                val now = BreathPacer.at(t, total).fullness
                assertTrue("jump at $t of $total: $last to $now", Math.abs(now - last) < 0.05f)
                last = now
            }
        }
    }

    @Test
    fun `it ends breathed out, and stays there`() {
        val end = BreathPacer.Breath(inhaling = false, fullness = 0f)
        assertEquals(end, BreathPacer.at(15_000L, 15_000L))
        assertEquals(end, BreathPacer.at(99_000L, 15_000L))
        assertEquals(end, BreathPacer.at(0L, 0L))
        assertFalse(BreathPacer.at(14_999L, 15_000L).inhaling)
    }

    @Test
    fun `the count starts at the full wait and goes down one second at a time`() {
        assertEquals(15, BreathPacer.remainingSeconds(0L, 15_000L))
        assertEquals(15, BreathPacer.remainingSeconds(1L, 15_000L))
        assertEquals(14, BreathPacer.remainingSeconds(1_000L, 15_000L))
        assertEquals(1, BreathPacer.remainingSeconds(14_999L, 15_000L))
        assertEquals(0, BreathPacer.remainingSeconds(15_000L, 15_000L))
        assertEquals(0, BreathPacer.remainingSeconds(20_000L, 15_000L))
    }
}
