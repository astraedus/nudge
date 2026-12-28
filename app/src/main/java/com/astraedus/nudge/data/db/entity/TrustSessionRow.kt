package com.astraedus.nudge.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.astraedus.nudge.domain.trust.TrustSession

/**
 * One timed session ("Override" on screen, #261): the running one ([endedAtMs] null, at most one) and
 * every past one, which is what the Receipts screen lists. See
 * [com.astraedus.nudge.domain.trust.TrustSession] for the fields.
 *
 * [photo] is a file name in `TrustPhotos`' private folder, never a path. Not part of a backup.
 */
@Entity(tableName = "trust_sessions")
data class TrustSessionRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val reason: String,
    /** Comma-separated package names, in the order they were picked. */
    val packages: String,
    val startedAtMs: Long,
    val plannedMs: Long,
    val remindEveryMinutes: Int,
    val openFeatures: Boolean,
    val startedElapsedMs: Long,
    val bootCount: Int?,
    val endedAtMs: Long?,
    val usedMs: Long?,
    val closed: Boolean,
    val photo: String?
) {
    fun toSession(): TrustSession = TrustSession(
        id = id,
        reason = reason,
        packages = packages.split(',').filter { it.isNotBlank() },
        startedAtMs = startedAtMs,
        plannedMs = plannedMs,
        remindEveryMinutes = remindEveryMinutes,
        openFeatures = openFeatures,
        startedElapsedMs = startedElapsedMs,
        bootCount = bootCount,
        endedAtMs = endedAtMs,
        usedMs = usedMs,
        closed = closed,
        photo = photo
    )
}

/** One line the user wrote down during or after a session. */
@Entity(tableName = "trust_notes", indices = [Index("sessionId")])
data class TrustNoteRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val atMs: Long,
    val text: String
)
