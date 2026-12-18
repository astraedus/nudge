package com.astraedus.nudge.ui.components.rule

import androidx.compose.runtime.Immutable
import com.astraedus.nudge.domain.model.ScheduleWindow
import com.astraedus.nudge.domain.model.ScheduleWindows

/**
 * One extra "Days and times" window as the group and All apps editors show it (#187): window 2
 * onwards. Window 1 stays in each form's own schedule fields, exactly as before.
 *
 * Days are ISO day numbers (1 = Monday ... 7 = Sunday); an empty set is "no day picked", which
 * holds Save back, the same as window 1. Minutes are minutes of the day.
 *
 * Pure, so the editors' round trip and every list edit are JVM-tested.
 */
@Immutable
data class ExtraWindowForm(
    val days: Set<Int>,
    val startMinute: Int,
    val endMinute: Int
) {
    private fun toWindow() = ScheduleWindow(days.sorted(), startMinute, endMinute)

    companion object {
        private val ALL_DAYS = (1..7).toSet()

        /**
         * The windows a saved rule opens with: the ones that count ([ScheduleWindows.effective]),
         * so a stale column on a rule of another kind never shows. "Every day" opens as all seven
         * chips, the way window 1 reads a rule with no days.
         */
        fun listFrom(column: String?, firstUnlockMinutes: Int?, startMinute: Int?, endMinute: Int?): List<ExtraWindowForm> =
            ScheduleWindows.effective(column, firstUnlockMinutes, startMinute, endMinute).map {
                ExtraWindowForm(it.days?.toSet() ?: ALL_DAYS, it.startMinute, it.endMinute)
            }

        /** The column a save writes for [windows]: null for none, through the one codec and cap. */
        fun column(windows: List<ExtraWindowForm>): String? = ScheduleWindows.encode(windows.map { it.toWindow() })
    }
}

/** Whether "Add another time" shows: fewer than [ScheduleWindows.MAX_WINDOWS] windows on screen. */
fun List<ExtraWindowForm>.canAddWindow(): Boolean = size < ScheduleWindows.MAX_EXTRA

/**
 * These windows with one more at the end, the one "Add another time" makes: window 1's days
 * ([firstDays]), starting where the last window on screen ends, two hours long, wrapping past
 * midnight ([ScheduleWindows.nextDefault]). At the cap, unchanged.
 */
fun List<ExtraWindowForm>.plusNext(firstDays: Set<Int>, firstStartMinute: Int, firstEndMinute: Int): List<ExtraWindowForm> {
    if (!canAddWindow()) return this
    val lastEnd = lastOrNull()?.endMinute ?: firstEndMinute
    val lastStart = lastOrNull()?.startMinute ?: firstStartMinute
    val next = ScheduleWindows.nextDefault(firstDays.sorted(), ScheduleWindow(null, lastStart, lastEnd))
    return this + ExtraWindowForm(firstDays, next.startMinute, next.endMinute)
}

/** These windows with the one at [index] replaced by [window]; an index off the list changes nothing. */
fun List<ExtraWindowForm>.replacing(index: Int, window: ExtraWindowForm): List<ExtraWindowForm> =
    if (index in indices) toMutableList().also { it[index] = window } else this

/** These windows without the one at [index]; an index off the list changes nothing. */
fun List<ExtraWindowForm>.removing(index: Int): List<ExtraWindowForm> =
    if (index in indices) filterIndexed { i, _ -> i != index } else this

/** Every window has a day picked: a window with none would never be on, so Save waits. */
fun List<ExtraWindowForm>.allHaveDays(): Boolean = all { it.days.isNotEmpty() }
