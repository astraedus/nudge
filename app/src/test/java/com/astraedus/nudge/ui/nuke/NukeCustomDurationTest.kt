package com.astraedus.nudge.ui.nuke

import com.astraedus.nudge.domain.nuke.NukeTimer
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** L1: the "Custom" hours-and-minutes entry (#198): its bounds, its parsing, its starting text. */
class NukeCustomDurationTest {

    private val maxHours = NukeTimer.MAX_CHOICE_MINUTES / 60

    @Test
    fun `the hours bound is 7 days`() {
        assertEquals(7 * 24, NukeCustomDuration.MAX_HOURS)
        assertEquals("Up to 7 days", EnglishStrings.string(NukeCustomDuration.BOUND_TEXT))
    }

    @Test
    fun `fields keep digits only, and only a few`() {
        assertEquals("12", NukeCustomDuration.sanitizeHours("1x2"))
        assertEquals("168", NukeCustomDuration.sanitizeHours("1680000"))
        assertEquals("", NukeCustomDuration.sanitizeHours("-.,"))
        assertEquals("30", NukeCustomDuration.sanitizeMinutes("3 0"))
        assertEquals("99", NukeCustomDuration.sanitizeMinutes("999"))
    }

    @Test
    fun `the bound edges - nothing, 1 minute, 7 days, 7 days and a minute`() {
        assertNull("blank is nothing to set", NukeCustomDuration.minutesOrNull("", ""))
        assertNull("0 is no lock, which is None, not Custom", NukeCustomDuration.minutesOrNull("0", "0"))
        assertEquals(NukeTimer.MIN_CHOICE_MINUTES, NukeCustomDuration.minutesOrNull("", "1"))
        assertEquals(NukeTimer.MAX_CHOICE_MINUTES, NukeCustomDuration.minutesOrNull("$maxHours", ""))
        assertEquals(NukeTimer.MAX_CHOICE_MINUTES, NukeCustomDuration.minutesOrNull("$maxHours", "0"))
        assertNull("7 days + 1 min", NukeCustomDuration.minutesOrNull("$maxHours", "1"))
        assertNull(NukeCustomDuration.minutesOrNull("${maxHours + 1}", ""))
        assertNull("the largest the fields can hold", NukeCustomDuration.minutesOrNull("999", "99"))
    }

    @Test
    fun `hours and minutes add up, a blank field counting as zero`() {
        assertEquals(12 * 60, NukeCustomDuration.minutesOrNull("12", ""))
        assertEquals(16 * 60, NukeCustomDuration.minutesOrNull("16", "0"))
        assertEquals(24 * 60, NukeCustomDuration.minutesOrNull("24", ""))
        assertEquals(90, NukeCustomDuration.minutesOrNull("1", "30"))
        assertEquals("minutes past 59 just add up", 150, NukeCustomDuration.minutesOrNull("1", "90"))
        assertEquals(45, NukeCustomDuration.minutesOrNull("", "45"))
        assertNull("not a number", NukeCustomDuration.minutesOrNull("1-2", ""))
    }

    @Test
    fun `the fields start on the current choice`() {
        assertEquals("" to "", NukeCustomDuration.fieldsFor(0))
        assertEquals("12" to "", NukeCustomDuration.fieldsFor(12 * 60))
        assertEquals("1" to "30", NukeCustomDuration.fieldsFor(90))
        assertEquals("" to "45", NukeCustomDuration.fieldsFor(45))
        assertEquals("$maxHours" to "", NukeCustomDuration.fieldsFor(NukeTimer.MAX_CHOICE_MINUTES))
    }

    /** Every length the picker can hold opens the entry on itself, and "Set" saves the same length. */
    @Test
    fun `every allowed length round-trips through the fields`() {
        (NukeTimer.MIN_CHOICE_MINUTES..NukeTimer.MAX_CHOICE_MINUTES).forEach { minutes ->
            val (hours, rest) = NukeCustomDuration.fieldsFor(minutes)
            assertEquals(minutes, NukeCustomDuration.minutesOrNull(hours, rest))
        }
    }
}
