package com.astraedus.nudge.domain.autokick

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.text

/**
 * The words of one usage reminder ([#77](https://github.com/astraedus/nudge/issues/77)).
 *
 * The voice is the overlay's (`NudgeMessages`): a friend tapping your shoulder, never a scold. It
 * states a fact the user asked to be told, then asks one open question, and it never says
 * "too long", "wasted" or "again". Pure, so the exact copy is pinned by a JVM test (resolved to the
 * English in res/values through `EnglishStrings`); the notifier resolves it in the phone's language.
 *
 * @param appLabel the user-visible app name ("Instagram"); falls back to the package name upstream.
 * @param minutes the reminder threshold the user configured, which is what they asked to hear back.
 *   It is the configured N rather than the measured elapsed time on purpose: the clock ticks every
 *   30s, so the measurement can read 20.4 minutes, and "20 min" is the number the user chose.
 */
data class UseReminder(val appLabel: String, val minutes: Int) {

    /** "You've been on Instagram for 20 min". */
    val title: UiText get() = text(R.string.reminder_title, appLabel, formatDuration(minutes))

    val body: UiText get() = BODY

    companion object {
        val BODY: UiText = text(R.string.reminder_body)

        /** "20 min", "1 hr", "1 hr 30 min". Abbreviations, so no plural forms in English. */
        fun formatDuration(minutes: Int): UiText {
            val safe = minutes.coerceAtLeast(1)
            val hours = safe / 60
            val rest = safe % 60
            return when {
                hours == 0 -> text(R.string.duration_min, rest)
                rest == 0 -> text(R.string.reminder_duration_hours, hours)
                else -> text(R.string.reminder_duration_hours_minutes, hours, rest)
            }
        }
    }
}
