package com.astraedus.nudge.ui.screens.stats

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.text
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * The words of the History screen: what a bar is called when tapped, and the few labels under a
 * chart. Pure, so the label rules are tested without drawing. Month names come from java.time for
 * the locale; word order comes from string resources.
 */
object UsageHistoryText {

    /** "14 Dec", "8 Dec to 14 Dec" or "December 2026", by what one bar of [range] covers. */
    fun bucketLabel(bucket: HistoryBucket, range: HistoryRange, locale: Locale): UiText = when (range) {
        HistoryRange.MONTH -> dayMonth(bucket.start, locale)
        HistoryRange.SIX_MONTHS -> text(
            R.string.history_bucket_span,
            dayMonth(bucket.start, locale),
            dayMonth(bucket.endExclusive.minusDays(1), locale)
        )
        HistoryRange.YEAR -> text(
            R.string.history_month_year,
            bucket.start.month.getDisplayName(TextStyle.FULL_STANDALONE, locale),
            bucket.start.year
        )
    }

    fun dayMonth(date: LocalDate, locale: Locale): UiText = text(
        R.string.recap_date_day_month,
        date.dayOfMonth,
        date.month.getDisplayName(TextStyle.SHORT, locale)
    )

    /**
     * One entry per bar, empty where the bar gets no label.
     *
     * - 30 days: the day of the month under every seventh bar, counted back from today, so the
     *   last label is always today's.
     * - 6 months: the short month name under the first bar that starts in each month. The very
     *   first bar is labelled only when the next month starts far enough along not to collide.
     * - Year: every bar, one letter.
     */
    fun axisLabels(buckets: List<HistoryBucket>, range: HistoryRange, locale: Locale): List<String> = when (range) {
        HistoryRange.MONTH -> buckets.mapIndexed { i, b ->
            if ((buckets.lastIndex - i) % MONTH_LABEL_EVERY == 0) b.start.dayOfMonth.toString() else ""
        }
        HistoryRange.SIX_MONTHS -> {
            val firstChange = buckets.indices.firstOrNull { it > 0 && buckets[it].start.month != buckets[it - 1].start.month }
            buckets.mapIndexed { i, b ->
                val newMonth = i > 0 && b.start.month != buckets[i - 1].start.month
                val leading = i == 0 && (firstChange == null || firstChange >= WEEK_LABEL_GAP)
                if (newMonth || leading) b.start.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale) else ""
            }
        }
        HistoryRange.YEAR -> buckets.map { it.start.month.getDisplayName(TextStyle.NARROW_STANDALONE, locale) }
    }

    private const val MONTH_LABEL_EVERY = 7
    private const val WEEK_LABEL_GAP = 3
}
