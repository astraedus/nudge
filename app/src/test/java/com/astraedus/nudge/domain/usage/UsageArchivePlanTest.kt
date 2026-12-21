package com.astraedus.nudge.domain.usage

import org.junit.Assert.assertEquals
import org.junit.Test

class UsageArchivePlanTest {

    private val day = 86_400_000L

    /** Seven days starting at day 10; [usage] maps a day number to that day's per-app time. */
    private fun week(usage: Map<Int, Map<String, Long>>): WeeklyUsage {
        val starts = (10..16).map { it * day }
        return WeeklyUsage(starts, (10..16).map { usage[it] ?: emptyMap() })
    }

    private fun days(rows: List<UsageArchivePlan.Row>) = rows.map { (it.dayStartMs / day).toInt() }.distinct()

    @Test
    fun `a first run leaves out the oldest day with usage because it may be a fragment`() {
        val rows = UsageArchivePlan.rows(
            week(mapOf(12 to mapOf("a" to 5L), 13 to mapOf("a" to 7L), 16 to mapOf("a" to 9L, "b" to 1L))),
            latestStoredDayStartMs = null
        )

        assertEquals(listOf(13, 16), days(rows))
        assertEquals(3, rows.size)
    }

    @Test
    fun `days after the newest stored day are all kept when the window joins onto it`() {
        val rows = UsageArchivePlan.rows(
            week(mapOf(13 to mapOf("a" to 1L), 14 to mapOf("a" to 2L), 15 to mapOf("a" to 3L), 16 to mapOf("a" to 4L))),
            latestStoredDayStartMs = 14 * day
        )

        assertEquals(listOf(15, 16), days(rows))
    }

    @Test
    fun `a stored day is never written again`() {
        val rows = UsageArchivePlan.rows(week(mapOf(16 to mapOf("a" to 4L))), latestStoredDayStartMs = 16 * day)

        assertEquals(emptyList<UsageArchivePlan.Row>(), rows)
    }

    @Test
    fun `after a gap longer than the window the oldest day is treated as a fragment again`() {
        val rows = UsageArchivePlan.rows(
            week(mapOf(10 to mapOf("a" to 1L), 11 to mapOf("a" to 2L))),
            latestStoredDayStartMs = 2 * day
        )

        assertEquals(listOf(11), days(rows))
    }

    @Test
    fun `apps with no time and days with no usage produce no rows`() {
        val rows = UsageArchivePlan.rows(
            week(mapOf(15 to mapOf("a" to 0L), 16 to mapOf("a" to 4L, "b" to 0L))),
            latestStoredDayStartMs = 14 * day
        )

        assertEquals(listOf(UsageArchivePlan.Row(16 * day, "a", 4L)), rows)
    }

    @Test
    fun `the live week wins over a stored day and adds today`() {
        val stored = listOf(UsageArchivePlan.Row(15 * day, "a", 3L), UsageArchivePlan.Row(9 * day, "a", 8L))

        val rows = UsageArchivePlan.withLiveWeek(
            stored,
            week(mapOf(15 to mapOf("a" to 4L), 16 to mapOf("b" to 6L))),
            sinceDayStartMs = 0L
        )

        assertEquals(
            setOf(
                UsageArchivePlan.Row(9 * day, "a", 8L),
                UsageArchivePlan.Row(15 * day, "a", 4L),
                UsageArchivePlan.Row(16 * day, "b", 6L)
            ),
            rows.toSet()
        )
    }

    @Test
    fun `an empty live week never erases stored days`() {
        val stored = listOf(UsageArchivePlan.Row(15 * day, "a", 3L))

        assertEquals(stored, UsageArchivePlan.withLiveWeek(stored, week(emptyMap()), sinceDayStartMs = 0L))
    }

    @Test
    fun `rows before the requested start are left out from both sources`() {
        val rows = UsageArchivePlan.withLiveWeek(
            listOf(UsageArchivePlan.Row(9 * day, "a", 8L)),
            week(mapOf(11 to mapOf("a" to 1L), 16 to mapOf("a" to 2L))),
            sinceDayStartMs = 12 * day
        )

        assertEquals(listOf(UsageArchivePlan.Row(16 * day, "a", 2L)), rows)
    }
}
