package com.astraedus.nudge.ui.nuke

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.nuke.NukeTimer

/**
 * The hours-and-minutes entry behind the picker's "Custom" (#198), as pure functions so the bounds
 * have a JVM test. Validation is silent: a length outside [NukeTimer.MIN_CHOICE_MINUTES]..
 * [NukeTimer.MAX_CHOICE_MINUTES] just leaves "Set" disabled, no error text.
 */
object NukeCustomDuration {

    /** The most hours the field can say: 7 days. */
    const val MAX_HOURS: Int = NukeTimer.MAX_CHOICE_MINUTES / 60

    /** The hours field's supporting text (a string resource), the one place the bound is stated. */
    val BOUND_TEXT: Int = R.string.nuke_custom_bound

    private const val HOURS_DIGITS = 3
    private const val MINUTES_DIGITS = 2

    /** Digits only, at most 3 (so parsing never sees a pasted paragraph). */
    fun sanitizeHours(input: String): String = input.filter { it.isDigit() }.take(HOURS_DIGITS)

    /** Digits only, at most 2. */
    fun sanitizeMinutes(input: String): String = input.filter { it.isDigit() }.take(MINUTES_DIGITS)

    /**
     * The length the two fields say, in minutes, or null when it is not a length "Set" may save:
     * zero, or past 7 days. A blank field counts as 0, so "12" hours with no minutes is 12 hours.
     * Minutes past 59 just add up ("1" h "90" min is 2 h 30 min).
     *
     * @param maxMinutes the longest length allowed. A timed session (#261) stops at 3 days.
     */
    fun minutesOrNull(
        hoursText: String,
        minutesText: String,
        maxMinutes: Int = NukeTimer.MAX_CHOICE_MINUTES
    ): Int? {
        val hours = hoursText.trim().ifEmpty { "0" }.toIntOrNull() ?: return null
        val minutes = minutesText.trim().ifEmpty { "0" }.toIntOrNull() ?: return null
        if (hours < 0 || minutes < 0) return null
        val total = hours.toLong() * 60 + minutes
        val bounds = NukeTimer.MIN_CHOICE_MINUTES.toLong()..maxMinutes.toLong()
        return if (total in bounds) total.toInt() else null
    }

    /** The two fields' starting text for the current choice: blank for none and for a zero part. */
    fun fieldsFor(choiceMinutes: Int): Pair<String, String> {
        if (choiceMinutes <= 0) return "" to ""
        val hours = choiceMinutes / 60
        val minutes = choiceMinutes % 60
        return (if (hours > 0) hours.toString() else "") to (if (minutes > 0) minutes.toString() else "")
    }
}
