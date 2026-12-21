package com.astraedus.nudge.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.astraedus.nudge.data.db.entity.DailyAppUsage

/** The `daily_app_usage` table: finished days of per-app screen time, written once each. */
@Dao
interface DailyAppUsageDao {

    /**
     * IGNORE, not REPLACE: the first write of a day is made while the platform still holds that
     * whole day. A later read of the same day can only be the same or (once the platform has
     * started dropping events) smaller, so it must never overwrite what is stored.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(rows: List<DailyAppUsage>)

    /** The start of the newest stored day, or null when nothing is stored yet. */
    @Query("SELECT MAX(dayStart) FROM daily_app_usage")
    suspend fun latestDayStart(): Long?

    /** The start of the oldest stored day, or null when nothing is stored yet. */
    @Query("SELECT MIN(dayStart) FROM daily_app_usage")
    suspend fun earliestDayStart(): Long?

    @Query("SELECT * FROM daily_app_usage WHERE dayStart >= :sinceDayStart")
    suspend fun since(sinceDayStart: Long): List<DailyAppUsage>
}
