package com.astraedus.nudge.ui.nuke

import com.astraedus.nudge.domain.nuke.NukeTimer

/**
 * Every string the Nuke timer (#184) shows, as pure functions so the copy has a JVM test.
 *
 * The words say what the timer DOES: it locks the code, so the code can't end Nuke yet. Nuke itself
 * does not turn off when it runs out ("Timer" alone read that way on the device, round 1).
 *
 * A custom length (#198) runs up to [NukeTimer.MAX_CHOICE_MINUTES] (7 days), so every line reads
 * days past 24 hours: "Code locked · 2 days 3 h left". All arithmetic is Long.
 */
object NukeTimerCopy {

    /** The picker row's label in the off card, and the title of the custom entry. */
    const val PICKER_LABEL = "Lock code for"

    /** The picker's last item, which opens the hours-and-minutes entry (#198). */
    const val CUSTOM_LABEL = "Custom"

    /**
     * "24 min", "1 h 5 min", "11 h 40 min", and past a day "1 day", "2 days 3 h". Rounded UP, so it
     * never says "0 min" while time is left; past a day it rounds up to the hour.
     */
    fun timeLeft(ms: Long): String {
        val minutes = roundedUpMinutes(ms)
        if (minutes > MINUTES_PER_DAY) {
            val (days, hours) = daysAndHours(minutes)
            return if (hours == 0L) days(days) else "${days(days)} $hours h"
        }
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours == 0L -> "$rest min"
            rest == 0L -> "$hours h"
            else -> "$hours h $rest min"
        }
    }

    /** What a correct scan gets while the code is locked. */
    fun refusal(waitMs: Long): String = "Your code is locked for ${moreTime(waitMs)}. Scan again after that."

    /**
     * The status card's line under "Nuke is on" while the code is locked. Null with no timer AND once
     * it has run out: from then on the card is the plain ON card.
     */
    fun statusLine(leftMs: Long?): String? =
        if (leftMs == null || leftMs <= 0) null else "Code locked · ${timeLeft(leftMs)} left"

    /**
     * The picker's label for a length: a preset in [NukeTimer.CHOICES_MINUTES] or a custom one
     * (#198). Exact, never rounded: "None", "45 min", "1 hour", "12 hours", "1 h 30 min", and past a
     * day "2 days", "1 day 12 h", "1 day 1 h 5 min".
     */
    fun choiceLabel(minutes: Int): String {
        if (minutes <= 0) return "None"
        val total = minutes.toLong()
        if (total > MINUTES_PER_DAY) {
            val days = total / MINUTES_PER_DAY
            val hours = total % MINUTES_PER_DAY / 60
            val rest = total % 60
            return buildList {
                add(days(days))
                if (hours > 0) add("$hours h")
                if (rest > 0) add("$rest min")
            }.joinToString(" ")
        }
        val hours = total / 60
        val rest = total % 60
        return when {
            hours == 0L -> "$rest min"
            rest == 0L -> if (hours == 1L) "1 hour" else "$hours hours"
            else -> "$hours h $rest min"
        }
    }

    /**
     * "15 more min", "1 more hour", "2 more hours", "1 h 5 min more", and past a day "1 more day",
     * "2 more days", "1 day 3 h more". Rounded up like [timeLeft].
     */
    private fun moreTime(ms: Long): String {
        val minutes = roundedUpMinutes(ms)
        if (minutes > MINUTES_PER_DAY) {
            val (days, hours) = daysAndHours(minutes)
            return when {
                hours > 0 -> "${days(days)} $hours h more"
                days == 1L -> "1 more day"
                else -> "$days more days"
            }
        }
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours == 0L -> "$rest more min"
            rest == 0L -> if (hours == 1L) "1 more hour" else "$hours more hours"
            else -> "$hours h $rest min more"
        }
    }

    private const val MINUTES_PER_DAY = 24L * 60

    private fun days(days: Long): String = if (days == 1L) "1 day" else "$days days"

    /** Whole minutes, rounded up, at least 1. */
    private fun roundedUpMinutes(ms: Long): Long = ((ms.coerceAtLeast(0) + 59_999) / 60_000).coerceAtLeast(1)

    /** [minutes] rounded UP to the hour, as whole days and the hours left over. */
    private fun daysAndHours(minutes: Long): Pair<Long, Long> {
        val hours = (minutes + 59) / 60
        return hours / 24 to hours % 24
    }
}
