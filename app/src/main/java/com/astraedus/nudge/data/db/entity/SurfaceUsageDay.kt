package com.astraedus.nudge.data.db.entity

import androidx.room.Entity

/**
 * Time on one surface on one day (#190): what a daily limit on in-app features or on websites is
 * spent against. Keyed on (`surface`, `dayStart`): `surface` is a
 * [com.astraedus.nudge.domain.usage.SurfaceKey] (`feature:REELS@com.instagram.android`,
 * `web:youtube.com`), `dayStart` the local midnight starting the day.
 *
 * Written in batches by `SurfaceTimeRecorder`, never once per event. Rows older than
 * [com.astraedus.nudge.data.repository.SurfaceTimeRecorder.KEEP_DAYS] are pruned on write. Not part
 * of a backup (`docs/architecture/export-import.md`).
 */
@Entity(tableName = "surface_usage", primaryKeys = ["surface", "dayStart"])
data class SurfaceUsageDay(
    val surface: String,
    val dayStart: Long,
    val ms: Long
)
