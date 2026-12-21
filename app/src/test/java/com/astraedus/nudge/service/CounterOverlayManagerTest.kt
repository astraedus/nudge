package com.astraedus.nudge.service

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.astraedus.nudge.domain.text.compactDuration
import com.astraedus.nudge.domain.text.DurationPrecision

class CounterOverlayManagerTest {

    /** The time-left pill's spelling, which TimeRemainingOverlayManager draws. */
    private fun pill(ms: Long) = compactDuration(ms, DurationPrecision.SECONDS_UNDER_A_MINUTE)

    @Test
    fun `the time-left pill formats 0 as 0s`() {
        assertEquals("0s", EnglishStrings.resolve(pill(0L)))
    }

    @Test
    fun `the time-left pill formats seconds only`() {
        assertEquals("45s", EnglishStrings.resolve(pill(45_000L)))
    }

    @Test
    fun `the time-left pill formats minutes only`() {
        assertEquals("42m", EnglishStrings.resolve(pill(42L * 60 * 1000)))
    }

    @Test
    fun `the time-left pill formats hours and minutes`() {
        assertEquals("1h 12m", EnglishStrings.resolve(pill((1L * 60 + 12) * 60 * 1000)))
    }

    @Test
    fun `the time-left pill formats exactly 1 hour as 1h 0m`() {
        assertEquals("1h 0m", EnglishStrings.resolve(pill(3_600_000L)))
    }

    @Test
    fun `the time-left pill handles negative values`() {
        assertEquals("0s", EnglishStrings.resolve(pill(-1000L)))
    }

    @Test
    fun `the time-left pill rounds down sub-minute to minutes`() {
        // 2 minutes and 30 seconds -> should show 2m (no seconds when minutes > 0)
        assertEquals("2m", EnglishStrings.resolve(pill(150_000L)))
    }

    /**
     * The counter carries its caption as a key; the overlay turns it into words. Every key the
     * pipeline can produce (the two generic words and every feature's countNoun) must read exactly
     * as the key did when the key itself was drawn, or the English overlay changed.
     */
    @Test
    fun `every counter caption key reads as the same English word`() {
        val keys = listOf("taps", "scrolls") +
            com.astraedus.nudge.domain.apps.InAppFeature.entries.mapNotNull { it.countNoun }
        keys.forEach { key ->
            val label = CounterOverlayManager.counterLabel(key)
            assertTrue("$key must be a string resource, got $label", label is UiText.Res)
            assertEquals(key, EnglishStrings.resolve(label))
        }
    }

    @Test
    fun `an unknown caption key is shown as it is`() {
        assertEquals("loops", EnglishStrings.resolve(CounterOverlayManager.counterLabel("loops")))
    }

    @Test
    fun `the daily line and the time-remaining pill`() {
        assertEquals("today: 12", EnglishStrings.string(R.string.service_counter_today, 12))
        assertEquals(
            "1h 12m left",
            EnglishStrings.string(
                R.string.service_time_remaining_left,
                pill((1L * 60 + 12) * 60 * 1000)
            )
        )
    }
}
