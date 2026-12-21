package com.astraedus.nudge.data.db.entity

import androidx.room.Entity

/**
 * One app's screen time on one finished day: the long-range history behind Usage Stats → History.
 *
 * Android keeps the detailed usage log Nudge reads for about a week, so a month or a year of
 * screen time exists only if Nudge writes each day down before the platform forgets it. One row
 * per app per day is roughly ten thousand small rows a year.
 *
 * [dayStart] is the local midnight the day began at, the same value
 * [com.astraedus.nudge.domain.usage.WeeklyUsage] addresses a day by. Rows are written once, for a
 * day that has ended, and never updated: see
 * [com.astraedus.nudge.domain.usage.UsageArchivePlan].
 */
@Entity(tableName = "daily_app_usage", primaryKeys = ["dayStart", "packageName"])
data class DailyAppUsage(
    val dayStart: Long,
    val packageName: String,
    val ms: Long
)
