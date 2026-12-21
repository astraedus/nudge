package com.astraedus.nudge.ui.screens.stats

import androidx.annotation.StringRes
import com.astraedus.nudge.R
import com.astraedus.nudge.data.db.entity.UsageEvent
import com.astraedus.nudge.domain.usage.UsageArchivePlan
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * Usage Stats → History: screen time, block screens and walk-aways over a month, six months or a
 * year, cut into the buckets the charts draw.
 *
 * Pure: the clock and the zone are passed in. Block screens and walk-aways are counted by
 * [InsightsCalculator.classify] with `attempts = max(shown, walkAways)` per bucket, the same rule
 * the insight pages and the recap use, so a total here cannot disagree with theirs.
 *
 * Screen time and block history have different reach. Block history goes back as far as the app
 * has been installed. Screen time starts on the day this history began to be kept (1.39.0, plus
 * the few days the platform still held), and [UsageHistory.screenSince] says when that was so the
 * screen can say so instead of drawing a year of empty bars with no reason given.
 */
class UsageHistoryCalculator @Inject constructor() {

    /** The first day of the window [range] covers when today is [today]. */
    fun rangeStart(today: LocalDate, range: HistoryRange): LocalDate = when (range) {
        HistoryRange.MONTH -> today.minusDays((MONTH_DAYS - 1).toLong())
        HistoryRange.SIX_MONTHS -> today.minusDays((SIX_MONTH_WEEKS * DAYS_PER_WEEK - 1).toLong())
        HistoryRange.YEAR -> today.withDayOfMonth(1).minusMonths((YEAR_MONTHS - 1).toLong())
    }

    /** Epoch millis of [rangeStart]'s local midnight: what the queries are bounded by. */
    fun rangeStartMs(nowMs: Long, zone: ZoneId, range: HistoryRange): Long =
        rangeStart(today(nowMs, zone), range).atStartOfDay(zone).toInstant().toEpochMilli()

    fun build(
        screenRows: List<UsageArchivePlan.Row>,
        events: List<UsageEvent>,
        range: HistoryRange,
        nowMs: Long,
        zone: ZoneId
    ): UsageHistory {
        val today = today(nowMs, zone)
        val starts = bucketStarts(today, range)
        val first = starts.first()
        val endExclusive = today.plusDays(1)

        val screenMs = LongArray(starts.size)
        val shown = IntArray(starts.size)
        val walked = IntArray(starts.size)
        val perApp = HashMap<String, Long>()
        val screenDays = HashSet<LocalDate>()
        var screenSince: LocalDate? = null

        for (row in screenRows) {
            if (row.ms <= 0L) continue
            val day = dayOf(row.dayStartMs, zone)
            if (screenSince == null || day < screenSince) screenSince = day
            if (day < first || day >= endExclusive) continue
            screenMs[bucketIndex(starts, day)] += row.ms
            perApp[row.packageName] = (perApp[row.packageName] ?: 0L) + row.ms
            screenDays += day
        }

        for (event in events) {
            val kind = InsightsCalculator.classify(event) ?: continue
            val day = Instant.ofEpochMilli(event.timestamp).atZone(zone).toLocalDate()
            if (day < first || day >= endExclusive) continue
            val index = bucketIndex(starts, day)
            if (kind == InsightsCalculator.EventKind.WALK_AWAY) walked[index]++ else shown[index]++
        }

        val buckets = starts.mapIndexed { i, start ->
            val end = starts.getOrNull(i + 1) ?: endExclusive
            HistoryBucket(
                start = start,
                endExclusive = end,
                screenMs = screenMs[i],
                attempts = maxOf(shown[i], walked[i]),
                walkAways = walked[i]
            )
        }
        return UsageHistory(
            range = range,
            buckets = buckets,
            screenDays = screenDays.size,
            topApps = perApp.entries
                .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
                .take(TOP_APPS)
                .map { HistoryApp(it.key, it.value) },
            screenSince = screenSince
        )
    }

    private fun bucketStarts(today: LocalDate, range: HistoryRange): List<LocalDate> {
        val first = rangeStart(today, range)
        return when (range) {
            HistoryRange.MONTH -> List(MONTH_DAYS) { first.plusDays(it.toLong()) }
            HistoryRange.SIX_MONTHS -> List(SIX_MONTH_WEEKS) { first.plusDays((it * DAYS_PER_WEEK).toLong()) }
            HistoryRange.YEAR -> List(YEAR_MONTHS) { first.plusMonths(it.toLong()) }
        }
    }

    /** The last bucket whose start is on or before [day]. [day] is never before the first start. */
    private fun bucketIndex(starts: List<LocalDate>, day: LocalDate): Int {
        val found = starts.binarySearch(day)
        return if (found >= 0) found else -found - 2
    }

    private fun today(nowMs: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()

    /**
     * The calendar day a stored row belongs to. A row is keyed by the local midnight of the zone
     * it was written in; read from another zone that instant can fall late on the previous day,
     * so the day is taken at the row's noon.
     */
    private fun dayOf(dayStartMs: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(dayStartMs + HALF_DAY_MS).atZone(zone).toLocalDate()

    companion object {
        const val MONTH_DAYS = 30
        const val SIX_MONTH_WEEKS = 26
        const val YEAR_MONTHS = 12
        const val TOP_APPS = 8
        private const val DAYS_PER_WEEK = 7
        private const val HALF_DAY_MS = 12L * 60L * 60L * 1000L
    }
}

/** The three windows of the History screen, and what one bar of each stands for. */
enum class HistoryRange(@StringRes val labelRes: Int) {
    /** 30 bars, one per day. */
    MONTH(R.string.history_range_month),

    /** 26 bars, one per 7 days, the last ending today. */
    SIX_MONTHS(R.string.history_range_six_months),

    /** 12 bars, one per calendar month, the last being this month so far. */
    YEAR(R.string.history_range_year)
}

data class HistoryBucket(
    val start: LocalDate,
    val endExclusive: LocalDate,
    val screenMs: Long = 0L,
    val attempts: Int = 0,
    val walkAways: Int = 0
)

data class HistoryApp(val packageName: String, val ms: Long)

data class UsageHistory(
    val range: HistoryRange = HistoryRange.MONTH,
    val buckets: List<HistoryBucket> = emptyList(),
    /** Days in the window that have any screen time: the divisor of [dailyAverageMs]. */
    val screenDays: Int = 0,
    /** Most screen time first. */
    val topApps: List<HistoryApp> = emptyList(),
    /** The oldest day screen time exists for at all, in or out of this window. */
    val screenSince: LocalDate? = null
) {
    val screenTotalMs: Long get() = buckets.sumOf { it.screenMs }
    val attempts: Int get() = buckets.sumOf { it.attempts }
    val walkAways: Int get() = buckets.sumOf { it.walkAways }

    /** Per day that has data, not per day of the window: a new install is not averaged over a year. */
    val dailyAverageMs: Long get() = if (screenDays > 0) screenTotalMs / screenDays else 0L
    val walkAwayRate: Float get() = InsightsCalculator.ratio(walkAways, attempts)

    /** True when screen time does not reach back to the start of the window. */
    val screenIsPartial: Boolean
        get() = screenSince != null && buckets.isNotEmpty() && screenSince > buckets.first().start
}
