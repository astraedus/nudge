package com.astraedus.nudge.domain.engine

import com.astraedus.nudge.data.repository.toRuleData
import com.astraedus.nudge.domain.groups.GroupMembershipResolver
import com.astraedus.nudge.domain.model.BlockRuleData
import com.astraedus.nudge.domain.model.ScheduleWindow
import com.astraedus.nudge.testing.aBlockRule
import com.astraedus.nudge.testing.aBlockRuleData
import com.astraedus.nudge.testing.anActiveRule
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L1, #187: a rule with several days-and-times windows is on when ANY window is on, and every
 * question the engine asks (on now, window end, next start, next boundary) reads that union.
 * Every instant is UTC; November 2026: the 2nd and 9th are Mondays, the 7th a Saturday.
 */
class ScheduleWindowsEngineTest {

    private val evaluator = ScheduleEvaluator(FirstUnlockState.NONE)
    private val boundaries = ScheduleBoundaries(evaluator)

    private fun ms(d: Int, h: Int, mi: Int): Long =
        LocalDateTime.of(2026, 11, d, h, mi).atZone(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun at(d: Int, h: Int, mi: Int): Calendar =
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = ms(d, h, mi) }

    private fun rule(days: List<Int>?, start: Int, end: Int, vararg extras: ScheduleWindow): BlockRuleData =
        aBlockRuleData(scheduleDays = days, scheduleStartMinute = start, scheduleEndMinute = end, extraScheduleWindows = extras.toList())

    private val weekdays = (1..5).toList()

    // ---- any-of ----

    @Test
    fun `a rule is on in any of its windows and off between them`() {
        val r = rule(null, 9 * 60, 10 * 60, ScheduleWindow(null, 20 * 60, 22 * 60))
        assertTrue(evaluator.isActiveAt(r, at(4, 9, 30)))
        assertFalse(evaluator.isActiveAt(r, at(4, 19, 0)))
        assertTrue(evaluator.isActiveAt(r, at(4, 20, 0)))
        assertTrue(evaluator.isActiveAt(r, at(4, 21, 59)))
        assertFalse(evaluator.isActiveAt(r, at(4, 22, 0)))
    }

    /**
     * Window A Mon-Fri 22:00-06:00 + window B Sat 10:00-12:00. Each window keeps today's overnight
     * semantics: A covers the early hours of each LISTED day (Mon-Fri 00:00-06:00) and its evening,
     * never the morning after Friday (`ScheduleWeekTest` pins that for one window). So Saturday 05:00
     * is off, exactly as it is today for rule A alone.
     */
    @Test
    fun `any-of across days keeps each window's own day semantics`() {
        val r = rule(weekdays, 22 * 60, 6 * 60, ScheduleWindow(listOf(6), 10 * 60, 12 * 60))
        assertTrue("Fri 23:00, A", evaluator.isActiveAt(r, at(6, 23, 0)))
        assertTrue("Mon 05:00, A's tail on its own listed day", evaluator.isActiveAt(r, at(9, 5, 0)))
        assertFalse("Sat 05:00, not a day of A", evaluator.isActiveAt(r, at(7, 5, 0)))
        assertTrue("Sat 11:00, B", evaluator.isActiveAt(r, at(7, 11, 0)))
        assertFalse("Sat 23:00, neither", evaluator.isActiveAt(r, at(7, 23, 0)))
        // Same answer as rule A alone wherever B is off: the union adds, never changes, A.
        val aAlone = rule(weekdays, 22 * 60, 6 * 60)
        assertEquals(evaluator.isActiveAt(aAlone, at(7, 5, 0)), evaluator.isActiveAt(r, at(7, 5, 0)))
    }

    @Test
    fun `an overnight extra window on a day no other window has`() {
        // Window 1 weekdays 9-16; window 2 Sunday 23:00-01:00 (Sunday's own 00:00-01:00 and 23:00-24:00).
        val r = rule(weekdays, 9 * 60, 16 * 60, ScheduleWindow(listOf(7), 23 * 60, 1 * 60))
        assertTrue("Sun 23:30", evaluator.isActiveAt(r, at(8, 23, 30)))
        assertTrue("Sun 00:30", evaluator.isActiveAt(r, at(8, 0, 30)))
        assertFalse("Mon 00:30 is not Sunday's", evaluator.isActiveAt(r, at(9, 0, 30)))
        assertTrue("Mon 10:00, window 1", evaluator.isActiveAt(r, at(9, 10, 0)))
        assertFalse("Sat 10:00, neither", evaluator.isActiveAt(r, at(7, 10, 0)))
    }

    @Test
    fun `the resolved rule reads the same union as the rule data`() {
        val r = anActiveRule(scheduleStartMinute = 9 * 60, scheduleEndMinute = 10 * 60, extraScheduleWindows = listOf(ScheduleWindow(null, 20 * 60, 22 * 60)))
        assertTrue(evaluator.isActiveAt(r, at(4, 21, 0)))
        assertEquals(ms(4, 22, 0), evaluator.windowEndAt(r, at(4, 21, 0)))
    }

    @Test
    fun `RuleEvaluator carries the extra windows onto the resolved rule`() {
        val data = rule(null, 9 * 60, 10 * 60, ScheduleWindow(null, 20 * 60, 22 * 60)).copy(packageName = "com.x")
        val resolved = RuleEvaluator().resolveRulesForPackage(
            "com.x", listOf(data), GroupMembershipResolver(emptyList()),
            CoverageFacts(essential = false, launchable = true, category = null, browser = false)
        )
        assertEquals(data.extraScheduleWindows, resolved.single().extraScheduleWindows)
    }

    // ---- extras ignored for ALL_TIME and FIRST_UNLOCK ----

    @Test
    fun `extras are ignored for an all-the-time rule and a first-unlock rule`() {
        val stale = "|1200|1320"
        // All the time with a stale column: still on at every minute, and has no end or start.
        val allTime = aBlockRule(extraScheduleWindows = stale).toRuleData()
        assertTrue(evaluator.isActiveAt(allTime, at(4, 3, 0)))
        assertNull(evaluator.windowEndAt(allTime, at(4, 21, 0)))
        assertNull(evaluator.nextStartAt(allTime, at(4, 19, 0)))
        // Days only (Sat): the column adds no evening on Wednesday.
        val daysOnly = aBlockRule(scheduleDays = "6", extraScheduleWindows = stale).toRuleData()
        assertFalse(evaluator.isActiveAt(daysOnly, at(4, 21, 0)))
        // First-unlock with no unlock today: off, the column does not switch it on at 21:00.
        val firstUnlock = aBlockRule(scheduleStartMinute = 540, scheduleEndMinute = 600, firstUnlockMinutes = 30, extraScheduleWindows = stale).toRuleData()
        assertFalse(evaluator.isActiveAt(firstUnlock, at(4, 21, 0)))
        assertNull(evaluator.nextStartAt(firstUnlock, at(4, 19, 0)))
        // Even handed a raw list (not via the mapping), a rule without window-1 times ignores it.
        val raw = aBlockRuleData(scheduleDays = listOf(6), extraScheduleWindows = listOf(ScheduleWindow(null, 1200, 1320)))
        assertFalse(evaluator.isActiveAt(raw, at(4, 21, 0)))
    }

    // ---- window end: the contiguous stretch ----

    @Test
    fun `back-to-back windows end at the end of the stretch`() {
        val r = rule(null, 9 * 60, 12 * 60, ScheduleWindow(null, 12 * 60, 16 * 60))
        assertEquals(ms(4, 16, 0), evaluator.windowEndAt(r, at(4, 10, 0)))
        assertEquals(ms(4, 16, 0), evaluator.windowEndAt(r, at(4, 13, 0)))
    }

    @Test
    fun `overlapping windows end at the end of the stretch`() {
        val r = rule(null, 9 * 60, 13 * 60, ScheduleWindow(null, 11 * 60, 16 * 60))
        assertEquals(ms(4, 16, 0), evaluator.windowEndAt(r, at(4, 10, 0)))
        // The other order: window 2 is the earlier one.
        val swapped = rule(null, 11 * 60, 16 * 60, ScheduleWindow(null, 9 * 60, 13 * 60))
        assertEquals(ms(4, 16, 0), evaluator.windowEndAt(swapped, at(4, 10, 0)))
    }

    @Test
    fun `a stretch that crosses midnight through two windows ends in the morning`() {
        // Every day 20:00-24:00 then 0:00-7:00 as two windows.
        val r = rule(null, 20 * 60, 0, ScheduleWindow(null, 0, 7 * 60))
        assertEquals(ms(5, 7, 0), evaluator.windowEndAt(r, at(4, 21, 0)))
    }

    // ---- next start and the boundary timer ----

    @Test
    fun `the next boundary is window 2's start, then its end`() {
        val r = rule(null, 9 * 60, 10 * 60, ScheduleWindow(null, 20 * 60, 22 * 60))
        assertEquals(ms(4, 20, 0), evaluator.nextStartAt(r, at(4, 19, 0)))
        assertEquals(ms(4, 20, 0), boundaries.next(listOf(r), at(4, 19, 0)))
        assertEquals(ms(4, 22, 0), boundaries.next(listOf(r), at(4, 20, 30)))
        // After window 2, tomorrow's window 1.
        assertEquals(ms(5, 9, 0), boundaries.next(listOf(r), at(4, 22, 30)))
    }

    /** Counterfactual: window 1 alone has no boundary until the next morning. */
    @Test
    fun `without the second window the next boundary would be tomorrow`() {
        assertEquals(ms(5, 9, 0), boundaries.next(listOf(rule(null, 9 * 60, 10 * 60)), at(4, 19, 0)))
    }

    @Test
    fun `next start skips a window the rule is already inside`() {
        // In window 2 at 20:30, the next START is tomorrow's window 1.
        val r = rule(null, 9 * 60, 10 * 60, ScheduleWindow(null, 20 * 60, 22 * 60))
        assertEquals(ms(5, 9, 0), evaluator.nextStartAt(r, at(4, 20, 30)))
    }
}
