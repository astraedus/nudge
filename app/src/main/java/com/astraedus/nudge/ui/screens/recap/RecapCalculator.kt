package com.astraedus.nudge.ui.screens.recap

import com.astraedus.nudge.R
import com.astraedus.nudge.data.db.entity.UsageEvent
import com.astraedus.nudge.ui.screens.stats.InsightsCalculator
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * The numbers behind the year recap, from the same `usage_events` rows the insight screens read.
 *
 * Pure: the caller passes the clock and the zone, as [InsightsCalculator] does, so month and hour
 * bucketing is tested over real midnights and real year ends. Rows are classified by
 * [InsightsCalculator.classify], the one definition of "a block screen was shown" and "the user
 * walked away", so a number here cannot disagree with the Willpower screen about what it counts.
 *
 * Every bucket (app, hour, day, month) keeps `attempts = max(shown, walkAways)`, for the reason
 * given on [InsightsCalculator]: a walk-away row can outlive its show row, and a rate must never
 * pass 100%. The headline total is the sum over apps, so it matches the app card under it.
 *
 * Nothing here reads screen time: Nudge only began saving daily totals in 1.39.0
 * (`daily_app_usage`), so no full year of it exists yet.
 */
class RecapCalculator @Inject constructor() {

    /**
     * Which year a recap opened at [nowMs] is about. In January it is the year that just ended,
     * because that is when people look back; in every other month it is the current year so far.
     */
    fun window(nowMs: Long, zone: ZoneId): RecapWindow {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val year = if (today.monthValue == 1) today.year - 1 else today.year
        val start = LocalDate.of(year, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        return RecapWindow(year = year, startMs = start, endMs = end)
    }

    fun summarize(events: List<UsageEvent>, window: RecapWindow, zone: ZoneId): RecapSummary {
        val perApp = LinkedHashMap<String, Tally>()
        val hourly = List(HOURS) { Tally() }
        val monthly = List(MONTHS) { Tally() }
        val daily = HashMap<LocalDate, Tally>()
        var firstMs: Long? = null

        for (event in events) {
            if (event.timestamp < window.startMs || event.timestamp >= window.endMs) continue
            val kind = InsightsCalculator.classify(event) ?: continue
            val walkAway = kind == InsightsCalculator.EventKind.WALK_AWAY
            val at = Instant.ofEpochMilli(event.timestamp).atZone(zone)

            perApp.getOrPut(event.packageName) { Tally() }.add(walkAway)
            hourly[at.hour].add(walkAway)
            monthly[at.monthValue - 1].add(walkAway)
            daily.getOrPut(at.toLocalDate()) { Tally() }.add(walkAway)
            if (firstMs == null || event.timestamp < firstMs) firstMs = event.timestamp
        }

        val apps = perApp.entries
            .map { (pkg, t) -> RecapApp(pkg, t.attempts, t.walkAways) }
            .filter { it.attempts > 0 }
            .sortedWith(compareByDescending<RecapApp> { it.attempts }.thenBy { it.packageName })
        val attempts = apps.sumOf { it.attempts }
        val walkAways = apps.sumOf { it.walkAways }

        val hours = hourly.mapIndexed { hour, t -> RecapHour(hour, t.attempts, t.walkAways) }
        val weakHour = hours.filter { it.wentThrough > 0 }
            .maxWithOrNull(compareBy<RecapHour> { it.wentThrough }.thenByDescending { it.hour })
        val strongHour = strongHour(hours, weakHour, InsightsCalculator.ratio(walkAways, attempts))

        val months = monthly.mapIndexed { i, t -> RecapMonth(i + 1, t.attempts, t.walkAways) }
        val firstActive = months.indexOfFirst { it.attempts > 0 }
        val lastActive = months.indexOfLast { it.attempts > 0 }
        val activeMonths = if (firstActive < 0) emptyList() else months.subList(firstActive, lastActive + 1)

        val busiest = daily.entries
            .filter { it.value.attempts > 0 }
            .maxWithOrNull(compareBy<Map.Entry<LocalDate, Tally>> { it.value.attempts }.thenBy { it.key })
            ?.let { RecapDay(it.key, it.value.attempts) }

        return RecapSummary(
            year = window.year,
            firstEventMs = firstMs,
            attempts = attempts,
            walkAways = walkAways,
            apps = apps,
            hours = hours,
            weakHour = weakHour,
            strongHour = strongHour,
            busiestDay = busiest,
            activeDays = daily.count { it.value.attempts > 0 },
            months = activeMonths,
            persona = persona(attempts, walkAways, apps, hours)
        )
    }

    /**
     * The hour the user walks away most reliably: the best rate among hours with enough block
     * screens to mean something. The weak hour is never it, so the
     * two cards do not name the same hour (the busiest hour often leads both counts).
     *
     * It must also beat the user's own rate for the year. Without that, someone with two active
     * hours was told their "strong hour" was one where they walk away 11% of the time, against
     * 17% overall (found on the bench phone, 1.37.0 device walk). No such hour: no card.
     */
    private fun strongHour(hours: List<RecapHour>, weakHour: RecapHour?, overallRate: Float): RecapHour? {
        val qualifying = hours.filter {
            it.attempts >= MIN_HOUR_SAMPLE && it.walkAways > 0 && it.rate > overallRate
        }
        val pool = qualifying.filter { it.hour != weakHour?.hour }
        return pool.maxWithOrNull(
            compareBy<RecapHour> { it.rate }.thenBy { it.walkAways }.thenByDescending { it.hour }
        )
    }

    /**
     * One label for the year. Checked in this order, first match wins: a good year is said first,
     * then the most specific pattern. The thresholds are shares of all block screens, so the label
     * describes most of the year and not one bad week.
     */
    internal fun persona(
        attempts: Int,
        walkAways: Int,
        apps: List<RecapApp>,
        hours: List<RecapHour>
    ): RecapPersona {
        if (attempts < MIN_ATTEMPTS) return RecapPersona.NEWCOMER
        if (InsightsCalculator.ratio(walkAways, attempts) >= IRON_WILL_RATE) return RecapPersona.IRON_WILL

        fun share(range: Iterable<Int>): Float =
            InsightsCalculator.ratio(range.sumOf { hours[it].attempts }, attempts)

        return when {
            share(NIGHT_HOURS) >= BAND_SHARE -> RecapPersona.NIGHT_SCROLLER
            share(MORNING_HOURS) >= BAND_SHARE -> RecapPersona.EARLY_REACHER
            share(LUNCH_HOURS) >= BAND_SHARE -> RecapPersona.LUNCH_BREAKER
            InsightsCalculator.ratio(apps.first().attempts, attempts) >= ONE_APP_SHARE -> RecapPersona.ONE_TRACK_MIND
            else -> RecapPersona.ALL_DAY_REGULAR
        }
    }

    private class Tally {
        var shown = 0
        var walkAways = 0

        fun add(walkAway: Boolean) {
            if (walkAway) walkAways++ else shown++
        }

        val attempts: Int get() = maxOf(shown, walkAways)
    }

    companion object {
        /** Below this many block screens the recap has nothing honest to say, and says so. */
        const val MIN_ATTEMPTS = 20

        /** An hour needs this many block screens before its walk-away rate is worth naming. */
        const val MIN_HOUR_SAMPLE = 5

        /** A month needs this many before its rate is compared with another month's. */
        const val MIN_MONTH_SAMPLE = 10

        const val IRON_WILL_RATE = 0.5f
        const val BAND_SHARE = 0.4f
        const val ONE_APP_SHARE = 0.6f

        val NIGHT_HOURS = listOf(22, 23, 0, 1, 2, 3)
        val MORNING_HOURS = listOf(5, 6, 7, 8)
        val LUNCH_HOURS = listOf(11, 12, 13)

        private const val HOURS = 24
        private const val MONTHS = 12
    }
}

/** `[startMs, endMs)`: the whole calendar year, in the user's zone. */
data class RecapWindow(val year: Int, val startMs: Long, val endMs: Long)

data class RecapApp(val packageName: String, val attempts: Int, val walkAways: Int)

data class RecapHour(val hour: Int, val attempts: Int, val walkAways: Int) {
    /** Block screens the user waited out or pushed past. */
    val wentThrough: Int get() = attempts - walkAways
    val rate: Float get() = InsightsCalculator.ratio(walkAways, attempts)
}

data class RecapMonth(val month: Int, val attempts: Int, val walkAways: Int) {
    val rate: Float get() = InsightsCalculator.ratio(walkAways, attempts)
}

data class RecapDay(val date: LocalDate, val attempts: Int)

enum class RecapPersona(val titleRes: Int, val lineRes: Int) {
    IRON_WILL(R.string.recap_persona_iron_will_title, R.string.recap_persona_iron_will_line),
    NIGHT_SCROLLER(R.string.recap_persona_night_scroller_title, R.string.recap_persona_night_scroller_line),
    EARLY_REACHER(R.string.recap_persona_early_reacher_title, R.string.recap_persona_early_reacher_line),
    LUNCH_BREAKER(R.string.recap_persona_lunch_breaker_title, R.string.recap_persona_lunch_breaker_line),
    ONE_TRACK_MIND(R.string.recap_persona_one_track_mind_title, R.string.recap_persona_one_track_mind_line),
    ALL_DAY_REGULAR(R.string.recap_persona_all_day_regular_title, R.string.recap_persona_all_day_regular_line),
    NEWCOMER(R.string.recap_persona_newcomer_title, R.string.recap_persona_newcomer_line)
}

data class RecapSummary(
    val year: Int,
    val firstEventMs: Long? = null,
    val attempts: Int = 0,
    val walkAways: Int = 0,
    /** Most block screens first. */
    val apps: List<RecapApp> = emptyList(),
    /** Always 24 entries once summarized, index = hour of day. */
    val hours: List<RecapHour> = emptyList(),
    val weakHour: RecapHour? = null,
    val strongHour: RecapHour? = null,
    val busiestDay: RecapDay? = null,
    val activeDays: Int = 0,
    /** From the first month with a block screen to the last, gaps included. */
    val months: List<RecapMonth> = emptyList(),
    val persona: RecapPersona = RecapPersona.NEWCOMER
) {
    val wentThrough: Int get() = attempts - walkAways
    val rate: Float get() = InsightsCalculator.ratio(walkAways, attempts)

    /** False: show the short "not enough yet" recap instead of cards built on a handful of rows. */
    val hasEnough: Boolean get() = attempts >= RecapCalculator.MIN_ATTEMPTS

    /**
     * The first and last months that each had enough block screens to compare, or null when there
     * are not two of them. This is the "did it get better" card.
     */
    val trend: Pair<RecapMonth, RecapMonth>? get() {
        val solid = months.filter { it.attempts >= RecapCalculator.MIN_MONTH_SAMPLE }
        return if (solid.size >= 2) solid.first() to solid.last() else null
    }
}
