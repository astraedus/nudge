package com.astraedus.nudge.ui.screens.recap

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.text
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The cards of one recap, in order, and every sentence on them. Pure, so the words and the "which
 * cards does this person get" rules are tested without drawing anything; `RecapScreen` only lays
 * these out and animates them.
 *
 * Copy rules: plain words, the user's own numbers, nothing invented. The "not so good" cards say
 * what happened and stop: no scolding, and no advice the app has no way to know is right.
 */
sealed interface RecapPage {
    data class Intro(val year: Int, val since: UiText?) : RecapPage
    data class Total(val attempts: Int, val activeDays: Int) : RecapPage
    data class WalkAways(val walkAways: Int, val rate: Float) : RecapPage
    data class TopApp(val top: RecapAppRow, val others: List<RecapAppRow>) : RecapPage
    data class WeakHour(val hour: RecapHour, val hours: List<RecapHour>) : RecapPage
    data class StrongHour(val hour: RecapHour, val hours: List<RecapHour>) : RecapPage
    data class RoughDay(val date: UiText, val attempts: Int) : RecapPage
    data class Months(val months: List<RecapMonth>, val trend: UiText?) : RecapPage
    data class Type(val year: Int, val persona: RecapPersona) : RecapPage

    /** Shown instead of the number cards when there are too few block screens to say anything. */
    data class NotEnough(val attempts: Int) : RecapPage
    data class End(val year: Int, val canShare: Boolean) : RecapPage
}

object RecapPages {

    fun build(state: RecapUiState, zone: ZoneId, locale: Locale = Locale.getDefault()): List<RecapPage> {
        val s = state.summary
        val intro = RecapPage.Intro(s.year, sinceLabel(s, zone, locale))
        if (!s.hasEnough) {
            return listOf(intro, RecapPage.NotEnough(s.attempts), RecapPage.End(s.year, canShare = false))
        }
        return buildList {
            add(intro)
            add(RecapPage.Total(s.attempts, s.activeDays))
            add(RecapPage.WalkAways(s.walkAways, s.rate))
            state.topApps.firstOrNull()?.let { add(RecapPage.TopApp(it, state.topApps.drop(1))) }
            s.weakHour?.let { add(RecapPage.WeakHour(it, s.hours)) }
            s.strongHour?.let { add(RecapPage.StrongHour(it, s.hours)) }
            s.busiestDay?.let {
                add(RecapPage.RoughDay(weekdayDayMonth(it.date, locale), it.attempts))
            }
            if (s.months.size >= 2) add(RecapPage.Months(s.months, trendLine(s, locale)))
            add(RecapPage.Type(s.year, s.persona))
            add(RecapPage.End(s.year, canShare = true))
        }
    }

    /**
     * "Since 14 August", or null for someone whose first block screen was in January: for them the
     * recap already is the whole year and the line would only add a date.
     */
    internal fun sinceLabel(s: RecapSummary, zone: ZoneId, locale: Locale): UiText? {
        val first = s.firstEventMs ?: return null
        val date = Instant.ofEpochMilli(first).atZone(zone).toLocalDate()
        if (date.monthValue == 1) return null
        return text(R.string.recap_since, text(R.string.recap_date_day_month, date.dayOfMonth, monthName(date.monthValue, locale)))
    }

    /** "Friday 14 August": the names come from java.time for [locale], the word order from a resource. */
    private fun weekdayDayMonth(date: LocalDate, locale: Locale): UiText = text(
        R.string.recap_date_weekday_day_month,
        date.dayOfWeek.getDisplayName(TextStyle.FULL, locale),
        date.dayOfMonth,
        monthName(date.monthValue, locale)
    )

    internal fun trendLine(s: RecapSummary, locale: Locale): UiText? {
        val (first, last) = s.trend ?: return null
        val from = percent(first.rate)
        val to = percent(last.rate)
        val verdict = when {
            to - from >= TREND_STEP -> text(R.string.recap_trend_stronger)
            from - to >= TREND_STEP -> text(R.string.recap_trend_slip)
            else -> text(R.string.recap_trend_steady)
        }
        return text(
            R.string.recap_trend_line,
            from, monthName(first.month, locale), to, monthName(last.month, locale), verdict
        )
    }

    fun percent(rate: Float): Int = (rate * 100f).roundToInt()

    fun monthName(month: Int, locale: Locale): String =
        Month.of(month).getDisplayName(TextStyle.FULL, locale)

    fun monthInitial(month: Int, locale: Locale): String =
        Month.of(month).getDisplayName(TextStyle.NARROW, locale)

    /** "11 pm" or "23:00", following the phone's clock setting. */
    fun hourLabel(hour: Int, is24Hour: Boolean): UiText {
        if (is24Hour) return text(R.string.recap_hour_24, hour)
        val h = if (hour % 12 == 0) 12 else hour % 12
        return text(if (hour < 12) R.string.recap_hour_am else R.string.recap_hour_pm, h)
    }

    fun count(n: Int): String = "%,d".format(n)

    /** A change this small between two months is noise, not a trend worth a verdict. */
    private const val TREND_STEP = 5
}
