package com.astraedus.nudge.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.astraedus.nudge.data.db.entity.TrustNoteRow
import com.astraedus.nudge.data.db.entity.TrustSessionRow
import kotlinx.coroutines.flow.Flow

/** The `trust_sessions` and `trust_notes` tables: timed sessions and what was written down in them. */
@Dao
abstract class TrustSessionDao {

    @Insert
    protected abstract suspend fun insertRow(row: TrustSessionRow): Long

    @Query("UPDATE trust_sessions SET endedAtMs = :atMs, closed = 1 WHERE endedAtMs IS NULL")
    protected abstract suspend fun endAnyRunning(atMs: Long)

    /** Starts [row] as THE running session: there is never more than one. */
    @Transaction
    open suspend fun start(row: TrustSessionRow): Long {
        endAnyRunning(row.startedAtMs)
        return insertRow(row)
    }

    /** The newest sessions, running one included, newest first. */
    @Query("SELECT * FROM trust_sessions ORDER BY id DESC LIMIT :limit")
    abstract fun observeNewest(limit: Int): Flow<List<TrustSessionRow>>

    @Query("SELECT * FROM trust_sessions ORDER BY id DESC LIMIT :limit")
    abstract suspend fun newest(limit: Int): List<TrustSessionRow>

    @Query("SELECT * FROM trust_sessions WHERE endedAtMs IS NOT NULL ORDER BY id DESC")
    abstract fun observeEnded(): Flow<List<TrustSessionRow>>

    @Query("SELECT * FROM trust_sessions WHERE id = :id")
    abstract suspend fun byId(id: Long): TrustSessionRow?

    /** Only a session that has not ended yet, so two callers ending it cannot move the end. */
    @Query("UPDATE trust_sessions SET endedAtMs = :atMs, usedMs = :usedMs WHERE id = :id AND endedAtMs IS NULL")
    abstract suspend fun end(id: Long, atMs: Long, usedMs: Long?)

    @Query("UPDATE trust_sessions SET closed = 1 WHERE id = :id")
    abstract suspend fun close(id: Long)

    @Query("UPDATE trust_sessions SET photo = :photo WHERE id = :id")
    abstract suspend fun setPhoto(id: Long, photo: String?)

    @Insert
    abstract suspend fun insertNote(note: TrustNoteRow)

    @Query("SELECT * FROM trust_notes WHERE sessionId = :sessionId ORDER BY id")
    abstract fun observeNotes(sessionId: Long): Flow<List<TrustNoteRow>>

    @Query("SELECT * FROM trust_notes ORDER BY id")
    abstract fun observeAllNotes(): Flow<List<TrustNoteRow>>

    @Query("DELETE FROM trust_sessions WHERE id = :id")
    protected abstract suspend fun deleteSession(id: Long)

    @Query("DELETE FROM trust_notes WHERE sessionId = :id")
    protected abstract suspend fun deleteNotesOf(id: Long)

    @Transaction
    open suspend fun delete(id: Long) {
        deleteNotesOf(id)
        deleteSession(id)
    }
}
