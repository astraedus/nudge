package com.astraedus.nudge.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction

/**
 * The `surface_usage` table (#190). Additive writes: a batch ADDS its milliseconds to whatever the
 * day already holds, so a restart mid-day (or a batch put back after a failed write) can never
 * overwrite time already stored.
 *
 * Written as INSERT OR IGNORE then UPDATE rather than an upsert: SQLite's `ON CONFLICT DO UPDATE`
 * needs 3.24, which Android ships from API 30, and minSdk is 26.
 *
 * An abstract class (not an interface) so [addAll] can be a `@Transaction` method with a body, the
 * same shape as [AppGroupDao].
 */
@Dao
abstract class SurfaceUsageDao {

    @Query("INSERT OR IGNORE INTO surface_usage (surface, dayStart, ms) VALUES (:surface, :dayStart, 0)")
    protected abstract suspend fun insertZero(surface: String, dayStart: Long)

    @Query("UPDATE surface_usage SET ms = ms + :ms WHERE surface = :surface AND dayStart = :dayStart")
    protected abstract suspend fun addMs(surface: String, dayStart: Long, ms: Long)

    /** Adds every entry of [batch] in ONE transaction: a crash leaves all of it or none of it. */
    @Transaction
    open suspend fun addAll(batch: List<SurfaceMs>) {
        batch.forEach { entry ->
            insertZero(entry.surface, entry.dayStart)
            addMs(entry.surface, entry.dayStart, entry.ms)
        }
    }

    /** Milliseconds recorded on [surfaces] on the day starting at [dayStart]. */
    @Query("SELECT COALESCE(SUM(ms), 0) FROM surface_usage WHERE dayStart = :dayStart AND surface IN (:surfaces)")
    abstract suspend fun msOn(surfaces: List<String>, dayStart: Long): Long

    @Query("DELETE FROM surface_usage WHERE dayStart < :dayStart")
    abstract suspend fun deleteDaysBefore(dayStart: Long)

    /** One entry of an [addAll] batch. */
    data class SurfaceMs(val surface: String, val dayStart: Long, val ms: Long)
}
