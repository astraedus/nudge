package com.astraedus.nudge.domain.trust

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustStartTest {

    private fun easier(from: TrustStart, to: TrustStart) = TrustStart.isWeakening(from, to)

    @Test
    fun `fewer seconds is easier, more is not`() {
        val hold = TrustStart(TrustStartMode.HOLD, 30)
        assertTrue(easier(hold, hold.copy(seconds = 29)))
        assertFalse(easier(hold, hold))
        assertFalse(easier(hold, hold.copy(seconds = 31)))
    }

    @Test
    fun `hold and delay count alike, breathing is easier, instant easiest`() {
        fun of(mode: TrustStartMode) = TrustStart(mode, 30)
        assertFalse(easier(of(TrustStartMode.HOLD), of(TrustStartMode.DELAY)))
        assertFalse(easier(of(TrustStartMode.DELAY), of(TrustStartMode.HOLD)))
        assertTrue(easier(of(TrustStartMode.HOLD), of(TrustStartMode.BREATHING)))
        assertTrue(easier(of(TrustStartMode.BREATHING), of(TrustStartMode.INSTANT)))
        assertFalse(easier(of(TrustStartMode.INSTANT), of(TrustStartMode.HOLD)))
    }

    @Test
    fun `a longer wait does not buy a softer mode`() {
        assertTrue(easier(TrustStart(TrustStartMode.HOLD, 30), TrustStart(TrustStartMode.BREATHING, 300)))
    }

    @Test
    fun `the seconds kept behind instant do not count as a wait`() {
        assertFalse(easier(TrustStart(TrustStartMode.INSTANT, 300), TrustStart(TrustStartMode.HOLD, 5)))
    }

    @Test
    fun `stored values come back, and unreadable ones fall back to the default`() {
        assertEquals(TrustStart(TrustStartMode.BREATHING, 45), TrustStart.of("BREATHING", 45))
        assertEquals(TrustStart.DEFAULT, TrustStart.of(null, null))
        assertEquals(TrustStart.DEFAULT, TrustStart.of("SOMETHING", 0))
        assertEquals(TrustStart.DEFAULT, TrustStart.of("HOLD", 301))
    }
}
