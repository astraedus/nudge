package com.astraedus.nudge.domain.events

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ForegroundGeneration]: which window events make an off-main read of the active window stale
 * (K021). Layer L1: a truth table over the closed [ForegroundSignal] set.
 */
class ForegroundGenerationTest {

    private val pkg = "com.example.app"

    @Test
    fun `signals that can mean a different window is in front supersede a read`() {
        listOf(
            ForegroundSignal.AppWindow(pkg),
            ForegroundSignal.Home("com.example.launcher"),
            ForegroundSignal.OwnUi("dev.example.own"),
            ForegroundSignal.SystemSurface("com.android.systemui")
        ).forEach { signal ->
            val generation = ForegroundGeneration()
            val captured = generation.current()
            generation.onSignal(signal)
            assertFalse("$signal must supersede a read in flight", generation.isCurrent(captured))
        }
    }

    @Test
    fun `signals that say nothing about what is in front do not drop a read`() {
        // A content change on a busy app is NotForeground: dropping on it would drop the first-unlock
        // re-check on every scroll, and the window the read saw is still the one in front.
        listOf(
            ForegroundSignal.NotForeground(pkg),
            ForegroundSignal.Transient("com.example.keyboard"),
            ForegroundSignal.AwarenessOverlay("dev.example.own"),
            ForegroundSignal.PipOnly("com.example.video")
        ).forEach { signal ->
            val generation = ForegroundGeneration()
            val captured = generation.current()
            generation.onSignal(signal)
            assertTrue("$signal must not supersede a read", generation.isCurrent(captured))
        }
    }

    @Test
    fun `each moving signal counts, and a capture is current until one arrives`() {
        val generation = ForegroundGeneration()
        val first = generation.current()
        assertTrue(generation.isCurrent(first))
        generation.onSignal(ForegroundSignal.AppWindow(pkg))
        generation.onSignal(ForegroundSignal.Home("com.example.launcher"))
        assertEquals(first + 2, generation.current())
        val second = generation.current()
        assertTrue(generation.isCurrent(second))
        assertFalse(generation.isCurrent(first))
    }
}
