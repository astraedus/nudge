package com.astraedus.nudge.domain.model

import com.astraedus.nudge.data.repository.toRuleData
import com.astraedus.nudge.domain.engine.FirstUnlockState
import com.astraedus.nudge.domain.engine.ScheduleEvaluator
import com.astraedus.nudge.testing.aBlockRule
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L1: [ScheduleWindows], the only reader and writer of `BlockRule.extraScheduleWindows` (#187), and
 * the row mapping that decodes it once (`BlockRule.toRuleData`).
 */
class ScheduleWindowsTest {

    private val weekdays = ScheduleWindow(listOf(1, 2, 3, 4, 5), 540, 960)
    private val weekend = ScheduleWindow(listOf(6, 7), 600, 720)

    // ---- codec ----

    @Test
    fun `encode and decode round-trip`() {
        val column = ScheduleWindows.encode(listOf(weekdays, weekend))
        assertEquals("1,2,3,4,5|540|960;6,7|600|720", column)
        assertEquals(listOf(weekdays, weekend), ScheduleWindows.decode(column))
    }

    @Test
    fun `no windows is a null column, and null or blank decodes to none`() {
        assertNull(ScheduleWindows.encode(emptyList()))
        assertEquals(emptyList<ScheduleWindow>(), ScheduleWindows.decode(null))
        assertEquals(emptyList<ScheduleWindow>(), ScheduleWindows.decode(""))
        assertEquals(emptyList<ScheduleWindow>(), ScheduleWindows.decode("  "))
    }

    @Test
    fun `every day is an empty days part, read back as null`() {
        val everyDay = ScheduleWindow(null, 1200, 1320)
        assertEquals("|1200|1320", ScheduleWindows.encode(listOf(everyDay)))
        assertEquals(listOf(everyDay), ScheduleWindows.decode("|1200|1320"))
        assertEquals(listOf(everyDay), ScheduleWindows.decode(ScheduleWindows.encode(listOf(ScheduleWindow(emptyList(), 1200, 1320)))))
    }

    @Test
    fun `days are written sorted and once`() {
        assertEquals("6,7|600|720", ScheduleWindows.encode(listOf(ScheduleWindow(listOf(7, 6, 7), 600, 720))))
        assertEquals(listOf(weekend), ScheduleWindows.decode("7, 6 ,6|600|720"))
    }

    @Test
    fun `a malformed entry is dropped on its own and the rest survive`() {
        val good = "6,7|600|720"
        for (bad in listOf(
            "1,2|540",            // too few fields
            "1|540|960|1",        // too many
            "x|540|960",          // a day that is not a number
            "8|540|960",          // a day out of range
            "0|540|960",
            "1|-1|960",           // a minute out of range
            "1|540|1440",
            "1|nine|960",
            "garbage"
        )) {
            assertEquals(bad, listOf(weekend), ScheduleWindows.decode("$bad;$good"))
            assertEquals(bad, listOf(weekend), ScheduleWindows.decode("$good;$bad"))
        }
    }

    @Test
    fun `decoding clamps to three extra windows, four in all`() {
        assertEquals(4, ScheduleWindows.MAX_WINDOWS)
        val five = List(5) { ScheduleWindow(listOf(it + 1), 60 * it, 60 * it + 30) }
        val column = five.joinToString(";") { "${it.days!!.single()}|${it.startMinute}|${it.endMinute}" }
        assertEquals(five.take(3), ScheduleWindows.decode(column))
        // A dropped entry does not use up a place.
        assertEquals(five.take(3), ScheduleWindows.decode("bad;$column"))
        assertEquals(ScheduleWindows.encode(five.take(3)), ScheduleWindows.encode(five))
    }

    @Test
    fun `encode drops a window it could not read back`() {
        assertEquals("6,7|600|720", ScheduleWindows.encode(listOf(ScheduleWindow(listOf(9), 0, 60), weekend)))
    }

    // ---- when extras count ----

    @Test
    fun `extras count only on a days-and-times rule`() {
        val extras = listOf(weekend)
        assertEquals(extras, ScheduleWindows.effective(extras, firstUnlockMinutes = null, startMinute = 540, endMinute = 960))
        // First-unlock: the "When" is the unlock, not a time.
        assertEquals(emptyList<ScheduleWindow>(), ScheduleWindows.effective(extras, 30, 540, 960))
        // All the time, and days only: window 1 has no times to add to.
        assertEquals(emptyList<ScheduleWindow>(), ScheduleWindows.effective(extras, null, null, null))
        assertEquals(emptyList<ScheduleWindow>(), ScheduleWindows.effective(extras, null, 540, null))
        assertEquals(emptyList<ScheduleWindow>(), ScheduleWindows.effective("6,7|600|720", null, null, 960))
    }

    // ---- the next window "Add another time" makes ----

    @Test
    fun `a new window takes window 1's days and starts where the last one ends, two hours long`() {
        assertEquals(ScheduleWindow(listOf(1, 2, 3, 4, 5), 960, 1080), ScheduleWindows.nextDefault(listOf(1, 2, 3, 4, 5), weekdays))
        assertEquals(ScheduleWindow(listOf(1), 720, 840), ScheduleWindows.nextDefault(listOf(1), weekend))
    }

    @Test
    fun `a new window wraps past midnight`() {
        assertEquals(ScheduleWindow(null, 1380, 60), ScheduleWindows.nextDefault(null, ScheduleWindow(null, 1200, 1380)))
        assertEquals(ScheduleWindow(null, 0, 120), ScheduleWindows.nextDefault(null, ScheduleWindow(null, 1320, 0)))
    }

    // ---- the row mapping (parse once, effective only) ----

    @Test
    fun `the row mapping decodes extras once, only for a days-and-times rule`() {
        val row = aBlockRule(scheduleDays = "1,2,3,4,5", scheduleStartMinute = 540, scheduleEndMinute = 960, extraScheduleWindows = "6,7|600|720")
        assertEquals(listOf(weekend), row.toRuleData().extraScheduleWindows)
        assertEquals(emptyList<ScheduleWindow>(), row.copy(firstUnlockMinutes = 30).toRuleData().extraScheduleWindows)
        assertEquals(emptyList<ScheduleWindow>(), row.copy(scheduleStartMinute = null, scheduleEndMinute = null).toRuleData().extraScheduleWindows)
        assertEquals(emptyList<ScheduleWindow>(), row.copy(extraScheduleWindows = "not a window").toRuleData().extraScheduleWindows)
    }

    /** An upgraded row (DB 17 -> 18 leaves the column NULL) is the same rule it was, minute by minute. */
    @Test
    fun `an upgraded row with no extras behaves exactly as before`() {
        val evaluator = ScheduleEvaluator(FirstUnlockState.NONE)
        val rows = listOf(
            aBlockRule(),
            aBlockRule(scheduleDays = "6,7"),
            aBlockRule(scheduleStartMinute = 1320, scheduleEndMinute = 360),
            aBlockRule(scheduleDays = "1,3,5", scheduleStartMinute = 540, scheduleEndMinute = 1020),
            aBlockRule(scheduleDays = "2", firstUnlockMinutes = 30)
        )
        for (row in rows) {
            val upgraded = row.copy(extraScheduleWindows = null).toRuleData()
            assertTrue(upgraded.extraScheduleWindows.isEmpty())
            val now = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(2024, Calendar.JANUARY, 1, 0, 0, 0) // a Monday
            }
            repeat(7 * 24 * 4) {
                val single = ScheduleEvaluator.isScheduledAt(
                    upgraded.scheduleDays, upgraded.scheduleStartMinute, upgraded.scheduleEndMinute,
                    dayIso = ScheduleEvaluator.calendarDayToIso(now.get(Calendar.DAY_OF_WEEK)),
                    minuteOfDay = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
                )
                if (row.firstUnlockMinutes == null) {
                    assertEquals("$row at ${now.time}", single, evaluator.isActiveAt(upgraded, now))
                }
                now.add(Calendar.MINUTE, 15)
            }
        }
    }
}
