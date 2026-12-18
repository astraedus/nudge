package com.astraedus.nudge.domain.lock

import com.astraedus.nudge.domain.engine.ScheduleEvaluator
import com.astraedus.nudge.domain.model.ScheduleWindow
import java.util.BitSet

/**
 * A rule's schedule as the set of minutes of one week it is active in: bit
 * `(dayIso - 1) * 1440 + minuteOfDay`, Monday 00:00 = bit 0.
 *
 * Strict Mode needs "is the new window a SUPERSET of the old one?" for an All apps rule (a shorter
 * window is fewer minutes of blocking), and two schedules can only be compared that way once both
 * are spelled out minute by minute: "Mon-Fri 22:00-06:00" and "every day 23:00-05:00" overlap in a
 * shape no field-by-field comparison gets right.
 *
 * The SAME test as the engine: each minute is asked through [ScheduleEvaluator.isScheduledAt], the
 * union of every window of the rule (#187), so a rule with several windows is the minutes of all of
 * them and Strict Mode can never judge a schedule the engine reads differently (`ScheduleWeekTest`
 * also pins it against the evaluator). For one window: no schedule at all = every minute; null or empty days = every day; start and
 * end both set = `[start, end)`, an overnight window (end < start) covering `start..` and `..end`
 * of the SAME listed day; otherwise all day. Days are the stored CSV, 1 = Monday .. 7 = Sunday.
 *
 * No Android imports -- unit-testable on the JVM.
 */
object ScheduleWeek {

    const val MINUTES_PER_DAY = 24 * 60
    const val MINUTES_PER_WEEK = 7 * MINUTES_PER_DAY

    /**
     * The minutes of the week a rule with this schedule is active in. [extras] are the rule's
     * EFFECTIVE extra windows ([com.astraedus.nudge.domain.model.ScheduleWindows.effective]): the
     * week is the union of window 1 and every one of them.
     */
    fun activeMinutes(
        scheduleDays: String?,
        startMinute: Int?,
        endMinute: Int?,
        extras: List<ScheduleWindow> = emptyList()
    ): BitSet {
        val days = scheduleDays?.split(",")?.mapNotNull { it.trim().toIntOrNull() }
        val week = BitSet(MINUTES_PER_WEEK)
        for (dayIso in 1..7) {
            for (minute in 0 until MINUTES_PER_DAY) {
                if (ScheduleEvaluator.isScheduledAt(days, startMinute, endMinute, extras, dayIso, minute)) {
                    week.set((dayIso - 1) * MINUTES_PER_DAY + minute)
                }
            }
        }
        return week
    }

    /** True when some minute [old] was active in is not active in [new]: the window got shorter. */
    fun isShortened(old: BitSet, new: BitSet): Boolean {
        val lost = old.clone() as BitSet
        lost.andNot(new)
        return !lost.isEmpty
    }
}
