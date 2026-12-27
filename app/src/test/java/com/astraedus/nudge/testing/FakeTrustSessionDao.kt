package com.astraedus.nudge.testing

import com.astraedus.nudge.data.db.dao.TrustSessionDao
import com.astraedus.nudge.data.db.entity.TrustNoteRow
import com.astraedus.nudge.data.db.entity.TrustSessionRow
import com.astraedus.nudge.data.repository.TrustPhotos
import com.astraedus.nudge.data.repository.TrustSessionRepository
import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.domain.logging.NudgeLog
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** [TrustSessionDao] over in-memory tables. `start` and `delete` are the production ones. */
class FakeTrustSessionDao : TrustSessionDao() {
    private val rows = MutableStateFlow<List<TrustSessionRow>>(emptyList())
    private val noteRows = MutableStateFlow<List<TrustNoteRow>>(emptyList())
    private var lastId = 0L
    private var lastNoteId = 0L

    val sessions: List<TrustSessionRow> get() = rows.value
    val notes: List<TrustNoteRow> get() = noteRows.value

    /** How many times the newest sessions were read directly rather than observed. */
    var directReads = 0
        private set

    private fun update(id: Long, change: (TrustSessionRow) -> TrustSessionRow) {
        rows.value = rows.value.map { if (it.id == id) change(it) else it }
    }

    override suspend fun insertRow(row: TrustSessionRow): Long {
        lastId++
        rows.value = rows.value + row.copy(id = lastId)
        return lastId
    }

    override suspend fun endAnyRunning(atMs: Long) {
        rows.value = rows.value.map { if (it.endedAtMs == null) it.copy(endedAtMs = atMs, closed = true) else it }
    }

    private fun List<TrustSessionRow>.top(limit: Int) = sortedByDescending { it.id }.take(limit)

    override fun observeNewest(limit: Int): Flow<List<TrustSessionRow>> = rows.map { it.top(limit) }

    override suspend fun newest(limit: Int): List<TrustSessionRow> {
        directReads++
        return rows.value.top(limit)
    }

    override fun observeEnded(): Flow<List<TrustSessionRow>> =
        rows.map { all -> all.filter { it.endedAtMs != null }.sortedByDescending { it.id } }

    override suspend fun byId(id: Long): TrustSessionRow? = rows.value.firstOrNull { it.id == id }

    override suspend fun end(id: Long, atMs: Long, usedMs: Long?) =
        update(id) { if (it.endedAtMs == null) it.copy(endedAtMs = atMs, usedMs = usedMs) else it }

    override suspend fun close(id: Long) = update(id) { it.copy(closed = true) }

    override suspend fun setPhoto(id: Long, photo: String?) = update(id) { it.copy(photo = photo) }

    override suspend fun insertNote(note: TrustNoteRow) {
        lastNoteId++
        noteRows.value = noteRows.value + note.copy(id = lastNoteId)
    }

    override fun observeNotes(sessionId: Long): Flow<List<TrustNoteRow>> =
        noteRows.map { all -> all.filter { it.sessionId == sessionId } }

    override fun observeAllNotes(): Flow<List<TrustNoteRow>> = noteRows

    override suspend fun deleteSession(id: Long) {
        rows.value = rows.value.filterNot { it.id == id }
    }

    override suspend fun deleteNotesOf(id: Long) {
        noteRows.value = noteRows.value.filterNot { it.sessionId == id }
    }
}

/** The real repository over an empty [FakeTrustSessionDao], for a screen that only has to hold one. */
fun noTrustSessions(dispatcher: CoroutineDispatcher): TrustSessionRepository = TrustSessionRepository(
    dao = FakeTrustSessionDao(),
    photos = TrustPhotos { File("unused") },
    usedMsBetween = { _, _, _ -> null },
    clock = FakeNukeClock(),
    timeTracker = TimeTracker(),
    wallClock = TestClock().asSource(),
    scope = CoroutineScope(dispatcher),
    logger = NudgeLog.NoOp
)
