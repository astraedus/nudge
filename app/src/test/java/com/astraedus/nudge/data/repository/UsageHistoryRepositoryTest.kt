package com.astraedus.nudge.data.repository

import com.astraedus.nudge.data.db.dao.DailyAppUsageDao
import com.astraedus.nudge.data.db.entity.DailyAppUsage
import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.domain.usage.WeeklyUsage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageHistoryRepositoryTest {

    private val timeTracker = TimeTracker()
    private val today = timeTracker.startOfToday()
    private fun daysAgo(n: Int) = timeTracker.startOfDayDaysBefore(today, n)

    private class FakeDao : DailyAppUsageDao {
        val rows = LinkedHashMap<Pair<Long, String>, DailyAppUsage>()
        override suspend fun insertIfAbsent(rows: List<DailyAppUsage>) {
            rows.forEach { this.rows.putIfAbsent(it.dayStart to it.packageName, it) }
        }
        override suspend fun latestDayStart(): Long? = rows.values.maxOfOrNull { it.dayStart }
        override suspend fun earliestDayStart(): Long? = rows.values.minOfOrNull { it.dayStart }
        override suspend fun since(sinceDayStart: Long) = rows.values.filter { it.dayStart >= sinceDayStart }
    }

    /** A platform that holds [usage] (days ago -> ms for app "a") and counts how often it is read. */
    private inner class Platform(private val usage: Map<Int, Long>) {
        var reads = 0
        val read: (Long) -> WeeklyUsage = { last ->
            reads++
            val starts = (6 downTo 0).map { timeTracker.startOfDayDaysBefore(last, it) }
            WeeklyUsage(starts, starts.map { s -> usage.entries.firstOrNull { daysAgo(it.key) == s }?.let { mapOf("a" to it.value) } ?: emptyMap() })
        }
    }

    @Test
    fun `finished days are stored once and today is never stored`() = runTest {
        val dao = FakeDao()
        val platform = Platform(mapOf(0 to 50L, 1 to 10L, 2 to 20L, 3 to 30L))
        val repo = UsageHistoryRepository(dao, timeTracker, readWeek = platform.read)

        assertEquals(2, repo.archiveFinishedDays())

        // Day 3 is the oldest the platform returned on a first run, so it is left out as a
        // possible fragment; today is still moving.
        assertEquals(setOf(daysAgo(1), daysAgo(2)), dao.rows.values.map { it.dayStart }.toSet())
    }

    @Test
    fun `once yesterday is stored the platform is not read again`() = runTest {
        val dao = FakeDao()
        val platform = Platform(mapOf(1 to 10L, 2 to 20L, 3 to 30L))
        val repo = UsageHistoryRepository(dao, timeTracker, readWeek = platform.read)

        repo.archiveFinishedDays()
        assertEquals(0, repo.archiveFinishedDays())

        assertEquals(1, platform.reads)
    }

    @Test
    fun `a later run adds only the new days and keeps what was stored`() = runTest {
        val dao = FakeDao()
        dao.insertIfAbsent(listOf(DailyAppUsage(daysAgo(3), "a", 30L)))
        // The platform now reports less for day 3 than was stored: the stored value must stand.
        val repo = UsageHistoryRepository(dao, timeTracker, readWeek = Platform(mapOf(1 to 10L, 2 to 20L, 3 to 1L)).read)

        assertEquals(2, repo.archiveFinishedDays())

        assertEquals(30L, dao.rows[daysAgo(3) to "a"]!!.ms)
        assertEquals(3, dao.rows.size)
    }

    @Test
    fun `without usage access nothing is written`() = runTest {
        val dao = FakeDao()

        assertEquals(0, UsageHistoryRepository(dao, timeTracker, readWeek = Platform(emptyMap()).read).archiveFinishedDays())
        assertEquals(0, dao.rows.size)
    }

    @Test
    fun `reading back gives stored days plus the live week including today`() = runTest {
        val dao = FakeDao()
        dao.insertIfAbsent(listOf(DailyAppUsage(daysAgo(40), "a", 400L), DailyAppUsage(daysAgo(1), "a", 9L)))
        val repo = UsageHistoryRepository(dao, timeTracker, readWeek = Platform(mapOf(0 to 50L, 1 to 10L)).read)

        val byDay = repo.since(daysAgo(100)).associate { it.dayStartMs to it.ms }

        assertEquals(mapOf(daysAgo(40) to 400L, daysAgo(1) to 10L, today to 50L), byDay)
    }

    /** #253: days stored by 1.39 still hold the launcher; History must not show it. */
    @Test
    fun `stored days are read back without the home screen`() = runTest {
        val dao = FakeDao()
        dao.insertIfAbsent(listOf(DailyAppUsage(daysAgo(40), "a", 400L), DailyAppUsage(daysAgo(40), "launcher", 900L)))
        val repo = UsageHistoryRepository(dao, timeTracker, { setOf("launcher") }, Platform(emptyMap()).read)

        assertEquals(listOf("a"), repo.since(daysAgo(100)).map { it.packageName })
    }
}
