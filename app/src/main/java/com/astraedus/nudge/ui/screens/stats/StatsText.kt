package com.astraedus.nudge.ui.screens.stats

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.text

/**
 * A duration as short text ("1h 5m", "3m 20s", "45s"), through string resources.
 *
 * Mirrors `TimeTracker.formatDuration` rule for rule (hours with minutes, then minutes with seconds only
 * when non-zero, then bare seconds); `StatsTextTest` pins the two together.
 */
fun compactDuration(ms: Long): UiText {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return when {
        hours > 0 -> text(R.string.duration_compact_hours_minutes, hours, minutes)
        minutes > 0 && seconds > 0 -> text(R.string.duration_compact_minutes_seconds, minutes, seconds)
        minutes > 0 -> text(R.string.duration_compact_minutes, minutes)
        else -> text(R.string.duration_compact_seconds, seconds)
    }
}

/** A day's total: "< 1m" for any real but sub-minute use, otherwise [compactDuration]. */
fun dayTotal(ms: Long): UiText =
    if (ms in 1L until 60_000L) text(R.string.stats_less_than_a_minute) else compactDuration(ms)
