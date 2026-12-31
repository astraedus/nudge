package com.astraedus.nudge.ui.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The clock behind the DELAY and MIRROR countdown: an even ring, a whole-second number, one end. */
class BlockCountdownTest {

    private val frameMs = 16L

    private fun countdown(seconds: Int = 15, askFirst: Boolean = true) = BlockCountdown(seconds, askFirst)

    @Test
    fun `the ring moves by one frame's worth on every frame, never by a whole second`() {
        val countdown = countdown()
        val step = frameMs / 15_000f
        var before = countdown.fractionLeft
        assertEquals(1f, before, 0f)
        repeat((15_000 / frameMs).toInt()) {
            countdown.advance(frameMs)
            assertEquals("frame $it", step, before - countdown.fractionLeft, 0.0001f)
            before = countdown.fractionLeft
        }
    }

    @Test
    fun `the number still counts whole seconds, each shown for its full second`() {
        val countdown = countdown()
        assertEquals(15, countdown.remainingSeconds)
        countdown.advance(999L)
        assertEquals(15, countdown.remainingSeconds)
        countdown.advance(1L)
        assertEquals(14, countdown.remainingSeconds)
    }

    @Test
    fun `the wait is over at its full length and not a millisecond sooner`() {
        val countdown = countdown()
        countdown.advance(14_999L)
        assertFalse(countdown.finished)
        assertFalse(countdown.asking)
        assertEquals(1, countdown.remainingSeconds)
        countdown.advance(1L)
        assertTrue(countdown.finished)
        assertTrue(countdown.asking)
        assertEquals(0f, countdown.fractionLeft, 0f)
    }

    @Test
    fun `a late frame stops at the end and a backwards one takes nothing back`() {
        val countdown = countdown()
        countdown.advance(5_000L)
        countdown.advance(-3_000L)
        assertEquals(10, countdown.remainingSeconds)
        countdown.advance(60_000L)
        assertEquals(0, countdown.remainingSeconds)
        assertEquals(0f, countdown.fractionLeft, 0f)
    }

    @Test
    fun `without the question a finished wait does not ask, and no wait at all is finished`() {
        val opensByItself = countdown(askFirst = false)
        opensByItself.advance(15_000L)
        assertTrue(opensByItself.finished)
        assertFalse(opensByItself.asking)
        assertTrue(countdown(seconds = 0).finished)
    }
}
