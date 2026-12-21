package com.astraedus.nudge.domain.text

import com.astraedus.nudge.R

/**
 * How finely [compactDuration] spells a duration. Each surface kept the shape it always had; only
 * the units moved into string resources.
 */
enum class DurationPrecision {
    /** "1h 12m", "3m 20s", "3m", "45s": seconds shown beside minutes (stats, app detail, Home). */
    SECONDS,

    /** "1h 12m", "3m", "45s": seconds only while under a minute (the time-left pill). */
    SECONDS_UNDER_A_MINUTE,

    /** "1h 12m", "25m", "0m": whole minutes, rounded down (the block screens, the charts). */
    MINUTES
}

/**
 * The one spelling of a duration on screen, through the `duration_compact_*` resources so each
 * language writes its own units ("1 Std. 12 Min.", "1 ч 12 мин"). English stays "1h 12m".
 *
 * Every user-visible short duration goes through here. An hour or more always shows its minutes,
 * even "2h 0m". A negative duration reads as zero.
 */
fun compactDuration(ms: Long, precision: DurationPrecision = DurationPrecision.SECONDS): UiText {
    val totalSeconds = ms.coerceAtLeast(0L) / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return when {
        hours > 0 -> text(R.string.duration_compact_hours_minutes, hours, minutes)
        precision == DurationPrecision.MINUTES -> text(R.string.duration_compact_minutes, minutes)
        minutes > 0 && seconds > 0 && precision == DurationPrecision.SECONDS ->
            text(R.string.duration_compact_minutes_seconds, minutes, seconds)
        minutes > 0 -> text(R.string.duration_compact_minutes, minutes)
        else -> text(R.string.duration_compact_seconds, seconds)
    }
}

/** "< 1m": real use too short to show as minutes. */
fun lessThanAMinute(): UiText = text(R.string.stats_less_than_a_minute)
