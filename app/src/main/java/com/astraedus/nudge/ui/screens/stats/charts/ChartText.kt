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

/** A clock hour on the 12-hour axis the heatmaps use ("12am", "9am", "12pm", "6pm"). */
internal fun axisHour(hour: Int): UiText = when {
    hour == 0 -> text(R.string.insights_hour_am, 12)
    hour in 1..11 -> text(R.string.insights_hour_am, hour)
    hour == 12 -> text(R.string.insights_hour_pm, 12)
    else -> text(R.string.insights_hour_pm, hour - 12)
}

/** Monday-first short weekday names, the row order of the week-by-hour grid. */
internal fun defaultRowLabels(): List<String> =
    DayOfWeek.values().map { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
