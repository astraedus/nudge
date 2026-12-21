package com.astraedus.nudge.ui.screens.stats

import com.astraedus.nudge.domain.usage.UsageArchivePlan
import com.astraedus.nudge.testing.aUsageEvent
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageHistoryCalculatorTest {

    private val zone = ZoneId.of("Australia/Brisbane")
    private val calculator = UsageHistoryCalculator()
    private val today = LocalDate.of(2026, 12, 21)
    private val nowMs = today.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()

    private fun start(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()
    private fun at(date: LocalDate, hour: Int) = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun row(date: LocalDate, pkg: String, ms: Long) = UsageArchivePlan.Row(start(date), pkg, ms)
    private fun shown(date: LocalDate, pkg: String = "a") = aUsageEvent(pkg, timestamp = at(date, 10), wasBlocked = true)
    private fun walked(date: LocalDate, pkg: String = "a") =
        aUsageEvent(pkg, timestamp = at(date, 10) + 1, wasBlocked = true, userChangedMind = true)

    private fun build(range: HistoryRange, rows: List<UsageArchivePlan.Row> = emptyList(), events: List<com.astraedus.nudge.data.db.entity.UsageEvent> = emptyList()) =
        calculator.build(rows, events, range, nowMs, zone)

    @Test
    fun `30 days is thirty daily bars ending today`() {
        val h = build(HistoryRange.MONTH, listOf(row(today, "a", 100L), row(today.minusDays(29), "a", 7L), row(today.minusDays(30), "a", 999L)))

        assertEquals(30, h.buckets.size)
        assertEquals(today, h.buckets.last().start)
        assertEquals(100L, h.buckets.last().screenMs)
        assertEquals(7L, h.buckets.first().screenMs)
        assertEquals(107L, h.screenTotalMs)
    }

    @Test
    fun `6 months is twenty six bars of seven days with today in the last one`() {
        val h = build(HistoryRange.SIX_MONTHS, listOf(row(today, "a", 1L), row(today.minusDays(6), "a", 2L), row(today.minusDays(7), "a", 4L)))

        assertEquals(26, h.buckets.size)
        assertEquals(today.plusDays(1), h.buckets.last().endExclusive)
        assertEquals(today.minusDays(6), h.buckets.last().start)
        assertEquals(3L, h.buckets.last().screenMs)
        assertEquals(4L, h.buckets[24].screenMs)
    }

    @Test
    fun `a year is twelve calendar months ending with this month so far`() {
        val h = build(
            HistoryRange.YEAR,
            listOf(row(LocalDate.of(2026, 12, 1), "a", 1L), row(LocalDate.of(2026, 11, 30), "a", 2L), row(LocalDate.of(2026, 1, 1), "a", 4L), row(LocalDate.of(2025, 12, 31), "a", 99L))
        )

        assertEquals(12, h.buckets.size)
        assertEquals(LocalDate.of(2026, 1, 1), h.buckets.first().start)
        assertEquals(listOf(4L, 2L, 1L), listOf(h.buckets[0].screenMs, h.buckets[10].screenMs, h.buckets[11].screenMs))
        assertEquals(7L, h.screenTotalMs)
    }

    @Test
    fun `block screens and walk-aways are counted per bar by the shared rule`() {
        val d = today.minusDays(2)
        val h = build(HistoryRange.MONTH, events = listOf(shown(d), walked(d), shown(d), shown(today), walked(today.minusDays(40))))

        assertEquals(2, h.buckets[27].attempts)
        assertEquals(1, h.buckets[27].walkAways)
        assertEquals(1, h.buckets[29].attempts)
        assertEquals(3, h.attempts)
        assertEquals(1, h.walkAways)
        assertEquals(1f / 3f, h.walkAwayRate, 0.0001f)
    }

    @Test
    fun `a walk-away whose show row is gone still counts as one block screen`() {
        val h = build(HistoryRange.MONTH, events = listOf(walked(today)))

        assertEquals(1, h.attempts)
        assertEquals(1, h.walkAways)
    }

    @Test
    fun `the daily average divides by days that have data, not by the window`() {
        val h = build(HistoryRange.YEAR, listOf(row(today, "a", 60L), row(today, "b", 60L), row(today.minusDays(1), "a", 30L)))

        assertEquals(2, h.screenDays)
        assertEquals(75L, h.dailyAverageMs)
    }

    @Test
    fun `top apps are ranked by time in the window`() {
        val h = build(
            HistoryRange.MONTH,
            listOf(row(today, "a", 10L), row(today.minusDays(1), "b", 30L), row(today.minusDays(2), "a", 5L), row(today.minusDays(60), "c", 999L))
        )

        assertEquals(listOf(HistoryApp("b", 30L), HistoryApp("a", 15L)), h.topApps)
    }

    @Test
    fun `screen time that starts inside the window is marked partial with its first day`() {
        val first = today.minusDays(5)
        val h = build(HistoryRange.MONTH, listOf(row(first, "a", 1L), row(today, "a", 1L)))

        assertTrue(h.screenIsPartial)
        assertEquals(first, h.screenSince)
    }

    @Test
    fun `screen time older than the window is not partial`() {
        val h = build(HistoryRange.MONTH, listOf(row(today.minusDays(200), "a", 1L), row(today, "a", 1L)))

        assertFalse(h.screenIsPartial)
    }

    @Test
    fun `nothing stored is an empty history, not a crash`() {
        val h = build(HistoryRange.SIX_MONTHS)

        assertEquals(0L, h.screenTotalMs)
        assertEquals(0L, h.dailyAverageMs)
        assertEquals(0f, h.walkAwayRate, 0f)
        assertNull(h.screenSince)
        assertFalse(h.screenIsPartial)
    }

    @Test
    fun `the year query starts at the first of the month eleven months back`() {
        assertEquals(start(LocalDate.of(2026, 1, 1)), calculator.rangeStartMs(nowMs, zone, HistoryRange.YEAR))
    }

    @Test
    fun `a daylight saving change does not move a day into its neighbour`() {
        val sydney = ZoneId.of("Australia/Sydney")
        val day = LocalDate.of(2026, 10, 4) // clocks go forward: a 23-hour day
        val now = LocalDate.of(2026, 10, 10).atTime(12, 0).atZone(sydney).toInstant().toEpochMilli()
        val rows = listOf(
            UsageArchivePlan.Row(day.atStartOfDay(sydney).toInstant().toEpochMilli(), "a", 5L),
            UsageArchivePlan.Row(day.plusDays(1).atStartOfDay(sydney).toInstant().toEpochMilli(), "a", 7L)
        )

        val h = calculator.build(rows, emptyList(), HistoryRange.MONTH, now, sydney)

        assertEquals(5L, h.buckets.single { it.start == day }.screenMs)
        assertEquals(7L, h.buckets.single { it.start == day.plusDays(1) }.screenMs)
    }

    @Test
    fun `axis labels - every seventh day counted back from today`() {
        val labels = UsageHistoryText.axisLabels(build(HistoryRange.MONTH).buckets, HistoryRange.MONTH, Locale.ENGLISH)

        assertEquals(listOf(1, 8, 15, 22, 29), labels.indices.filter { labels[it].isNotEmpty() })
        assertEquals("21", labels.last())
    }

    @Test
    fun `axis labels - a month name where each month starts and one letter per month for the year`() {
        val weeks = build(HistoryRange.SIX_MONTHS).buckets
        val weekLabels = UsageHistoryText.axisLabels(weeks, HistoryRange.SIX_MONTHS, Locale.ENGLISH).filter { it.isNotEmpty() }
        val yearLabels = UsageHistoryText.axisLabels(build(HistoryRange.YEAR).buckets, HistoryRange.YEAR, Locale.ENGLISH)

        assertEquals("Dec", weekLabels.last())
        assertEquals(weekLabels.size, weekLabels.distinct().size)
        assertEquals("JFMAMJJASOND".map { it.toString() }, yearLabels)
    }
}
