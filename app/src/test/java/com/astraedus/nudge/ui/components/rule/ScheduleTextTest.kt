package com.astraedus.nudge.ui.components.rule

import com.astraedus.nudge.data.db.entity.BlockRule
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.testing.aBlockRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When a rule is active, in words (spec 3.2), matching what ScheduleEvaluator enforces. */
class ScheduleTextTest {

    private fun text(days: List<Int>?, start: Int? = null, end: Int? = null) =
        RuleSummary.scheduleText(days, start, end)?.let { EnglishStrings.resolve(it) }

    private fun schedule(rule: BlockRule) = RuleSummary.scheduleText(rule)?.let { EnglishStrings.resolve(it) }

    private fun groupSummary(rule: BlockRule?) = EnglishStrings.resolve(RuleSummary.groupSummaryText(rule))

    @Test
    fun `all the time is left out`() {
        assertNull(text(null))
        assertNull(text(emptyList()))
        assertNull(text((1..7).toList()))
        // Half a window is no window to the engine.
        assertNull(text(null, start = 540))
        assertNull(text(null, end = 1020))
    }

    @Test
    fun `days compress into ranges of three or more`() {
        assertEquals("Mon–Fri", text(listOf(5, 4, 3, 2, 1)))
        assertEquals("Mon–Wed, Sat", text(listOf(1, 2, 3, 6)))
        assertEquals("Mon, Wed, Fri", text(listOf(1, 3, 5)))
        assertEquals("Sat, Sun", text(listOf(6, 7)))
        assertEquals("Tue", text(listOf(2, 2)))
    }

    @Test
    fun `out-of-range days are ignored, as the picker never writes them`() {
        assertEquals("Mon", text(listOf(0, 1, 8)))
    }

    @Test
    fun `times are 24h without a leading zero, overnight kept as written`() {
        assertEquals("Mon–Fri 9:00–17:00", text(listOf(1, 2, 3, 4, 5), 540, 1020))
        assertEquals("Every day 22:00–6:30", text(null, 22 * 60, 6 * 60 + 30))
        assertEquals("Sat, Sun 0:00–12:05", text(listOf(6, 7), 0, 725))
    }

    // ---- several windows (#187) ----

    private val weekdays9to4 = aBlockRule(
        groupId = 1, scheduleDays = "1,2,3,4,5", scheduleStartMinute = 540, scheduleEndMinute = 960
    )

    @Test
    fun `a one-window rule reads exactly as before`() {
        assertEquals("Mon–Fri 9:00–16:00", schedule(weekdays9to4))
        assertEquals(schedule(weekdays9to4), schedule(weekdays9to4.copy(extraScheduleWindows = null)))
        assertEquals(
            "Hard Block Mon–Fri 9:00–16:00",
            groupSummary(weekdays9to4.copy(mode = "HARD_BLOCK"))
        )
    }

    @Test
    fun `windows on the same days share one days label`() {
        assertEquals(
            "Mon–Fri 9:00–16:00, 20:00–22:00",
            schedule(weekdays9to4.copy(extraScheduleWindows = "1,2,3,4,5|1200|1320"))
        )
    }

    @Test
    fun `windows on different days are grouped by days and joined by a semicolon`() {
        assertEquals(
            "Mon–Fri 9:00–16:00; Sat, Sun 10:00–12:00",
            schedule(weekdays9to4.copy(extraScheduleWindows = "6,7|600|720"))
        )
        // A days group collects every window on those days, wherever the editor lists them; groups
        // follow the order their first window appears in (window 1's group first).
        assertEquals(
            "Mon–Fri 9:00–16:00, 20:00–22:00; Every day 23:00–1:00",
            schedule(weekdays9to4.copy(extraScheduleWindows = "|1380|60;1,2,3,4,5|1200|1320"))
        )
    }

    @Test
    fun `a rule line never reads a window group as a rule of its own`() {
        val line = groupSummary(weekdays9to4.copy(mode = "HARD_BLOCK", extraScheduleWindows = "6,7|600|720"))
        assertEquals("Hard Block Mon–Fri 9:00–16:00; Sat, Sun 10:00–12:00", line)
        assertEquals(1, line.split(" · ").size)
    }

    @Test
    fun `extras are not named on a rule they do not count for`() {
        val allTime = aBlockRule(groupId = 1, extraScheduleWindows = "6,7|600|720")
        assertNull(schedule(allTime))
        val firstUnlock = weekdays9to4.copy(firstUnlockMinutes = 30, extraScheduleWindows = "6,7|600|720")
        assertEquals("30min after first unlock on Mon–Fri", schedule(firstUnlock))
    }
}
