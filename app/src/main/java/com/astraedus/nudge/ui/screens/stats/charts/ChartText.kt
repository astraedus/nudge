package com.astraedus.nudge.ui.screens.stats.charts

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.text
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import com.astraedus.nudge.domain.text.compactDuration
import com.astraedus.nudge.domain.text.DurationPrecision
import com.astraedus.nudge.domain.text.lessThanAMinute

/**
 * A duration as the charts show it: "1h 5m", "12m", then "< 1m" for anything real under a minute.
 *
 * [zeroAsLessThanMinute] picks what an exact zero reads as: the day-bar readout has always said
 * "< 1m", the hourly heatmap "0m".
 */
internal fun chartDuration(ms: Long, zeroAsLessThanMinute: Boolean): UiText = when {
    ms in 1L until 60_000L || (ms <= 0L && zeroAsLessThanMinute) -> lessThanAMinute()
    else -> compactDuration(ms, DurationPrecision.MINUTES)
}

/**
 * A clock hour (0-23) on the heatmap axes and in the insight sentences. The resource gets both
 * forms: %1$d the 12-hour number and %2$d the 0-23 hour. English draws "12am", "9am", "12pm",
 * "6pm" from %1$d; a language that reads 24-hour time writes "21 Uhr" or "21:00" from %2$d.
 */
internal fun axisHour(hour: Int): UiText {
    val twelveHour = if (hour % 12 == 0) 12 else hour % 12
    return text(if (hour < 12) R.string.insights_hour_am else R.string.insights_hour_pm, twelveHour, hour)
}

/** Monday-first short weekday names, the row order of the week-by-hour grid. */
internal fun defaultRowLabels(): List<String> =
    DayOfWeek.values().map { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
