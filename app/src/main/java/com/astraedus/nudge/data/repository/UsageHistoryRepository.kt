package com.astraedus.nudge.data.repository

import com.astraedus.nudge.data.db.dao.DailyAppUsageDao
import com.astraedus.nudge.data.db.entity.DailyAppUsage
import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.domain.usage.UsageArchivePlan
import com.astraedus.nudge.domain.usage.WeeklyUsage
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Long-range screen time: writes each finished day down before the platform forgets it, and reads
 * the stored days back with the live week laid over them.
 *
 * The platform read is [ScreenTimeProvider.getWeeklyUsage], the app's one screen-time series, so
 * a stored day is the very column the week chart drew for that day. Nothing here interprets a
 * usage event.
 */
@Singleton
class UsageHistoryRepository internal constructor(
    private val dao: DailyAppUsageDao,
    private val timeTracker: TimeTracker,
    /** Left out of the stored days on the way out: days saved before #253 still hold the launcher. */
    private val notApps: () -> Set<String> = { emptySet() },
    /** The 7-day window ending on the day that starts at the given millis. */
    private val readWeek: (lastDayStartMs: Long) -> WeeklyUsage
) {

    @Inject
    constructor(dao: DailyAppUsageDao, screenTimeProvider: ScreenTimeProvider, timeTracker: TimeTracker) :
        this(dao, timeTracker, screenTimeProvider.notApps, { screenTimeProvider.getWeeklyUsage(lastDayStartMs = it) })

    /**
     * Stores any finished day not stored yet. Cheap when there is nothing to do: one `MAX` query,
     * and the platform is read only when yesterday is missing, which is once a day. Without usage
     * access the week reads empty and nothing is written.
     *
     * @return how many rows were written.
     */
    suspend fun archiveFinishedDays(): Int {
        val yesterday = timeTracker.startOfDayDaysBefore(timeTracker.startOfToday(), 1)
        val latest = dao.latestDayStart()
        if (latest != null && latest >= yesterday) return 0

        val week = readWeek(yesterday)
        val rows = UsageArchivePlan.rows(week, latest)
            .map { DailyAppUsage(dayStart = it.dayStartMs, packageName = it.packageName, ms = it.ms) }
        if (rows.isNotEmpty()) dao.insertIfAbsent(rows)
        return rows.size
    }

    /** Per-app screen time for every day from [sinceDayStartMs] to today: stored days, live week on top. */
    suspend fun since(sinceDayStartMs: Long): List<UsageArchivePlan.Row> {
        val left = notApps()
        val stored = dao.since(sinceDayStartMs)
            .filter { it.packageName !in left }
            .map { UsageArchivePlan.Row(it.dayStart, it.packageName, it.ms) }
        return UsageArchivePlan.withLiveWeek(stored, readWeek(timeTracker.startOfToday()), sinceDayStartMs)
    }
}
