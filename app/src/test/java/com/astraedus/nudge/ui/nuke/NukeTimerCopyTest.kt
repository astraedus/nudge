package com.astraedus.nudge.ui.nuke

import com.astraedus.nudge.domain.nuke.NukeTimer
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** L1: every line the Nuke timer (#184) shows. */
class NukeTimerCopyTest {

    /** The copy functions return UiText; every expectation below is still the English the user reads. */
    private object T {
        fun timeLeft(ms: Long) = EnglishStrings.resolve(NukeTimerCopy.timeLeft(ms))
        fun statusLine(ms: Long?) = NukeTimerCopy.statusLine(ms)?.let(EnglishStrings::resolve)
        fun refusal(ms: Long) = EnglishStrings.resolve(NukeTimerCopy.refusal(ms))
        fun choiceLabel(minutes: Int) = EnglishStrings.resolve(NukeTimerCopy.choiceLabel(minutes))
    }

    private val minute = 60_000L

    @Test
    fun `time left rounds up, so it never says 0 while time is left`() {
        assertEquals("1 min", T.timeLeft(1))
        assertEquals("1 min", T.timeLeft(minute))
        assertEquals("2 min", T.timeLeft(minute + 1))
        assertEquals("24 min", T.timeLeft(23 * minute + 30_000))
        assertEquals("1 h", T.timeLeft(60 * minute))
        assertEquals("1 h 5 min", T.timeLeft(65 * minute))
        assertEquals("2 h", T.timeLeft(120 * minute))
    }

    /** #198: a long lock reads in hours, and in days past 24 hours, rounded up to the hour. */
    @Test
    fun `time left for a long lock reads in hours, then days`() {
        val hour = 60 * minute
        val day = 24 * hour
        assertEquals("11 h 40 min", T.timeLeft(11 * hour + 40 * minute))
        assertEquals("16 h", T.timeLeft(16 * hour))
        assertEquals("24 h", T.timeLeft(day))
        assertEquals("rounds up to the hour past a day", "1 day 1 h", T.timeLeft(day + 1))
        assertEquals("1 day 1 h", T.timeLeft(day + hour))
        assertEquals("2 days", T.timeLeft(2 * day))
        assertEquals("2 days 3 h", T.timeLeft(2 * day + 2 * hour + 40 * minute))
        assertEquals("never says 3 days while a minute is left over", "3 days", T.timeLeft(2 * day + 23 * hour + 1))
        assertEquals("7 days", T.timeLeft(7 * day))
    }

    @Test
    fun `the status line and the refusal read in days for a long lock`() {
        val hour = 60 * minute
        val day = 24 * hour
        assertEquals("Code locked \u00b7 11 h 40 min left", T.statusLine(11 * hour + 40 * minute))
        assertEquals("Code locked \u00b7 2 days 3 h left", T.statusLine(2 * day + 3 * hour))
        assertEquals("Your code is locked for 1 day 3 h more. Scan again after that.", T.refusal(day + 3 * hour))
        assertEquals("Your code is locked for 2 more days. Scan again after that.", T.refusal(2 * day))
        assertEquals("Your code is locked for 7 more days. Scan again after that.", T.refusal(7 * day))
        assertEquals("Your code is locked for 24 more hours. Scan again after that.", T.refusal(day))
        assertEquals("Your code is locked for 11 h 40 min more. Scan again after that.", T.refusal(11 * hour + 40 * minute))
    }

    @Test
    fun `a custom choice has its own exact label`() {
        val labels = mapOf(
            NukeTimer.MIN_CHOICE_MINUTES to "1 min",
            17 to "17 min",
            90 to "1 h 30 min",
            12 * 60 to "12 hours",
            16 * 60 to "16 hours",
            24 * 60 to "24 hours",
            24 * 60 + 5 to "1 day 5 min",
            36 * 60 to "1 day 12 h",
            25 * 60 + 5 to "1 day 1 h 5 min",
            2 * 24 * 60 to "2 days",
            NukeTimer.MAX_CHOICE_MINUTES to "7 days"
        )
        labels.forEach { (minutes, label) -> assertEquals("$minutes min", label, T.choiceLabel(minutes)) }
    }

    @Test
    fun `the refusal says the code is locked, for how long, and what to do`() {
        assertEquals(
            "Your code is locked for 15 more min. Scan again after that.",
            T.refusal(15 * minute)
        )
        assertEquals("Your code is locked for 1 more hour. Scan again after that.", T.refusal(60 * minute))
        assertEquals("Your code is locked for 2 more hours. Scan again after that.", T.refusal(120 * minute))
        assertEquals("Your code is locked for 1 h 5 min more. Scan again after that.", T.refusal(65 * minute))
        assertEquals("rounds up", "Your code is locked for 1 more min. Scan again after that.", T.refusal(1))
    }

    @Test
    fun `the status line counts down while the code is locked, and is gone once it runs out`() {
        assertNull(T.statusLine(null))
        assertEquals("Code locked \u00b7 15 min left", T.statusLine(15 * minute))
        assertEquals("Code locked \u00b7 1 h 5 min left", T.statusLine(65 * minute))
        // Round 1: no "Timer done". A run-out lock leaves the plain ON card.
        assertNull(T.statusLine(0))
        assertNull(T.statusLine(-1))
    }

    @Test
    fun `no line calls it a timer, since it locks the code and never ends Nuke`() {
        val lines = listOf(
            EnglishStrings.string(NukeTimerCopy.PICKER_LABEL),
            T.refusal(15 * minute),
            T.statusLine(15 * minute),
            EnglishStrings.string(NukeTimerCopy.CUSTOM_LABEL),
            EnglishStrings.string(NukeCustomDuration.BOUND_TEXT),
            T.statusLine(3 * 24 * 60 * minute),
            T.refusal(3 * 24 * 60 * minute)
        ) + NukeTimer.CHOICES_MINUTES.map(T::choiceLabel)
        lines.forEach { line -> assertFalse(line, line.orEmpty().contains("timer", ignoreCase = true)) }
        assertEquals("Lock code for", EnglishStrings.string(NukeTimerCopy.PICKER_LABEL))
    }

    @Test
    fun `every picker choice has its own plain label`() {
        assertEquals(
            listOf("None", "15 min", "30 min", "45 min", "1 hour", "2 hours"),
            NukeTimer.CHOICES_MINUTES.map(T::choiceLabel)
        )
    }
}
