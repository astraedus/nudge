package com.astraedus.nudge.ui.nuke

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.nuke.NukeTimer
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.plural
import com.astraedus.nudge.domain.text.text

/**
 * Every string the Nuke timer (#184) shows, as pure functions so the copy has a JVM test. Each
 * returns a [UiText] naming a whole-phrase resource (word order and plurals differ per language), and
 * the screen resolves it.
 *
 * The words say what the timer DOES: it locks the code, so the code can't end Nuke yet. Nuke itself
 * does not turn off when it runs out ("Timer" alone read that way on the device, round 1).
 *
 * A custom length (#198) runs up to [NukeTimer.MAX_CHOICE_MINUTES] (7 days), so every line reads
 * days past 24 hours: "Code locked · 2 days 3 h left". All arithmetic is Long.
 */
object NukeTimerCopy {

    /** The picker row's label in the off card, and the title of the custom entry. */
    val PICKER_LABEL: Int = R.string.nuke_timer_picker_label

    /** The picker's last item, which opens the hours-and-minutes entry (#198). */
    val CUSTOM_LABEL: Int = R.string.common_custom

    /**
     * "24 min", "1 h 5 min", "11 h 40 min", and past a day "1 day", "2 days 3 h". Rounded UP, so it
     * never says "0 min" while time is left; past a day it rounds up to the hour.
     */
    fun timeLeft(ms: Long): UiText {
        val minutes = roundedUpMinutes(ms)
        if (minutes > MINUTES_PER_DAY) {
            val (days, hours) = daysAndHours(minutes)
            return if (hours == 0L) {
                plural(R.plurals.duration_days, days.toInt())
            } else {
                plural(R.plurals.nuke_duration_days_hours, days.toInt(), days.toInt(), hours.toInt())
            }
        }
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours == 0L -> text(R.string.duration_min, rest.toInt())
            rest == 0L -> text(R.string.nuke_duration_hours_short, hours.toInt())
            else -> text(R.string.nuke_duration_hours_minutes, hours.toInt(), rest.toInt())
        }
    }

    /** What a correct scan gets while the code is locked. */
    fun refusal(waitMs: Long): UiText = text(R.string.nuke_code_locked_refusal, moreTime(waitMs))

    /**
     * The status card's line under "Nuke is on" while the code is locked. Null with no timer AND once
     * it has run out: from then on the card is the plain ON card.
     */
    fun statusLine(leftMs: Long?): UiText? =
        if (leftMs == null || leftMs <= 0) null else text(R.string.nuke_code_locked_status, timeLeft(leftMs))

    /**
     * The picker's label for a length: a preset in [NukeTimer.CHOICES_MINUTES] or a custom one
     * (#198). Exact, never rounded: "None", "45 min", "1 hour", "12 hours", "1 h 30 min", and past a
     * day "2 days", "1 day 12 h", "1 day 1 h 5 min".
     */
    fun choiceLabel(minutes: Int): UiText {
        if (minutes <= 0) return text(R.string.nuke_timer_none)
        val total = minutes.toLong()
        if (total > MINUTES_PER_DAY) {
            val days = (total / MINUTES_PER_DAY).toInt()
            val hours = (total % MINUTES_PER_DAY / 60).toInt()
            val rest = (total % 60).toInt()
            return when {
                hours > 0 && rest > 0 -> plural(R.plurals.nuke_choice_days_hours_minutes, days, days, hours, rest)
                hours > 0 -> plural(R.plurals.nuke_duration_days_hours, days, days, hours)
                rest > 0 -> plural(R.plurals.nuke_choice_days_minutes, days, days, rest)
                else -> plural(R.plurals.duration_days, days)
            }
        }
        val hours = (total / 60).toInt()
        val rest = (total % 60).toInt()
        return when {
            hours == 0 -> text(R.string.duration_min, rest)
            rest == 0 -> plural(R.plurals.duration_hours, hours)
            else -> text(R.string.nuke_duration_hours_minutes, hours, rest)
        }
    }

    /**
     * "15 more min", "1 more hour", "2 more hours", "1 h 5 min more", and past a day "1 more day",
     * "2 more days", "1 day 3 h more". Rounded up like [timeLeft].
     */
    private fun moreTime(ms: Long): UiText {
        val minutes = roundedUpMinutes(ms)
        if (minutes > MINUTES_PER_DAY) {
            val (days, hours) = daysAndHours(minutes)
            return if (hours > 0) {
                plural(R.plurals.nuke_more_days_hours, days.toInt(), days.toInt(), hours.toInt())
            } else {
                plural(R.plurals.nuke_more_days, days.toInt())
            }
        }
        val hours = (minutes / 60).toInt()
        val rest = (minutes % 60).toInt()
        return when {
            hours == 0 -> text(R.string.nuke_more_minutes, rest)
            rest == 0 -> plural(R.plurals.nuke_more_hours, hours)
            else -> text(R.string.nuke_more_hours_minutes, hours, rest)
        }
    }

    private const val MINUTES_PER_DAY = 24L * 60

    /** Whole minutes, rounded up, at least 1. */
    private fun roundedUpMinutes(ms: Long): Long = ((ms.coerceAtLeast(0) + 59_999) / 60_000).coerceAtLeast(1)

    /** [minutes] rounded UP to the hour, as whole days and the hours left over. */
    private fun daysAndHours(minutes: Long): Pair<Long, Long> {
        val hours = (minutes + 59) / 60
        return hours / 24 to hours % 24
    }
}
