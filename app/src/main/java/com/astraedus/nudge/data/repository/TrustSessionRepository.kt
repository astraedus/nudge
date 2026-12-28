package com.astraedus.nudge.data.repository

import com.astraedus.nudge.data.db.dao.TrustSessionDao
import com.astraedus.nudge.data.db.entity.TrustNoteRow
import com.astraedus.nudge.data.db.entity.TrustSessionRow
import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.nuke.NukeClock
import com.astraedus.nudge.domain.trust.TimeWindow
import com.astraedus.nudge.domain.trust.TrustAccess
import com.astraedus.nudge.domain.trust.TrustGrant
import com.astraedus.nudge.domain.trust.TrustLimits
import com.astraedus.nudge.domain.trust.TrustNow
import com.astraedus.nudge.domain.trust.TrustRequest
import com.astraedus.nudge.domain.trust.TrustSession
import com.astraedus.nudge.util.CrashSafeScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/** A finished session with what was written down in it, as the Receipts screen lists it. */
data class TrustReceipt(val session: TrustSession, val notes: List<String>)

/**
 * Timed sessions ("Override" on screen, #261): starting, ending and looking back at them, and the answer
 * block evaluation asks for ([TrustAccess]).
 *
 * The newest sessions are held in memory ([newest]), like the rule tables in [RuleSnapshotSource], so
 * once warm an evaluation reads no database. Before the first emission [grantFor] reads the table
 * itself, so a session survives the process being killed: "no session" is never guessed.
 *
 * **Whether a session is running is asked of the clock on every read**, not of a stored flag, so the
 * rules come back when the time is up even if nothing was alive to write the end down. [settle]
 * writes it down whenever something next looks.
 */
@Singleton
class TrustSessionRepository internal constructor(
    private val dao: TrustSessionDao,
    private val photos: TrustPhotos,
    private val usedMsBetween: (packages: Set<String>, startMs: Long, endMs: Long) -> Long?,
    private val clock: NukeClock,
    private val timeTracker: TimeTracker,
    private val wallClock: () -> Long,
    scope: CoroutineScope,
    logger: NudgeLog
) : TrustAccess {

    @Inject
    constructor(
        dao: TrustSessionDao,
        photos: TrustPhotos,
        usageRepository: UsageRepository,
        clock: NukeClock,
        timeTracker: TimeTracker,
        logger: NudgeLog
    ) : this(
        dao = dao,
        photos = photos,
        usedMsBetween = usageRepository::getForegroundMsBetween,
        clock = clock,
        timeTracker = timeTracker,
        wallClock = System::currentTimeMillis,
        scope = CrashSafeScope.create("trust-sessions", Dispatchers.Default) { logger.tagged(LOG_TAG) },
        logger = logger
    )

    private val log = logger.tagged(LOG_TAG)

    /** The newest sessions, newest first; null until the table has been read once. */
    private val newest: StateFlow<List<TrustSession>?> = dao.observeNewest(KEPT_IN_MEMORY)
        .map { rows -> rows.map { it.toSession() } }
        .retryWhen { cause, attempt ->
            log.w("session read failed (attempt ${attempt + 1}); retrying", cause)
            delay((1_000L shl attempt.coerceAtMost(5).toInt()).coerceAtMost(30_000L))
            true
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    fun now(): TrustNow = TrustNow(wallClock(), clock.now())

    /** The session that has not been ended, or null. Its time may be up: ask it with [now]. */
    val open: Flow<TrustSession?> = newest.filterNotNull()
        .map { sessions -> sessions.firstOrNull { it.endedAtMs == null } }
        .distinctUntilChanged()

    /** The newest session if it is over and its "Done?" screen has not been answered. */
    val unanswered: Flow<TrustSession?> = newest.filterNotNull()
        .map { sessions -> sessions.firstOrNull()?.takeIf { it.endedAtMs != null && !it.closed } }
        .distinctUntilChanged()

    private suspend fun sessions(): List<TrustSession> =
        newest.value ?: dao.newest(KEPT_IN_MEMORY).map { it.toSession() }

    suspend fun running(): TrustSession? {
        val sessions = sessions()
        if (sessions.none { it.endedAtMs == null }) return null
        val at = now()
        return sessions.firstOrNull { it.isRunning(at) }
    }

    override suspend fun grantFor(packageName: String): TrustGrant? =
        running()?.takeIf { it.covers(packageName) }?.let { TrustGrant(it.openFeatures) }

    override suspend fun windowsToday(packageName: String): List<TimeWindow> {
        val covering = sessions().filter { it.covers(packageName) }
        if (covering.isEmpty()) return emptyList()
        val at = now()
        val dayStart = timeTracker.startOfDay(at.wallMs)
        return covering.map { session ->
            val end = when {
                session.endedAtMs != null -> session.endedAtMs
                session.isRunning(at) -> Long.MAX_VALUE
                else -> session.overdueEndMs(at)
            }
            TimeWindow(session.startedAtMs, end)
        }.filter { it.endMs > dayStart }
    }

    suspend fun start(request: TrustRequest): TrustSession {
        settle()
        val at = now()
        val row = TrustSessionRow(
            reason = request.reason,
            packages = request.packages.joinToString(","),
            startedAtMs = at.wallMs,
            plannedMs = request.lengthMinutes * 60_000L,
            remindEveryMinutes = request.remindEveryMinutes,
            openFeatures = request.openFeatures,
            startedElapsedMs = at.clock.elapsedMs,
            bootCount = at.clock.bootCount,
            endedAtMs = null,
            usedMs = null,
            closed = false,
            photo = null
        )
        val id = dao.start(row)
        log.i("session started id=$id apps=${request.packages.size} minutes=${request.lengthMinutes}")
        return row.copy(id = id).toSession()
    }

    /** Writes down the end of a session whose time ran out. Returns it, or null when there is none. */
    suspend fun settle(): TrustSession? {
        val at = now()
        val overdue = dao.newest(1).firstOrNull()?.toSession()?.takeIf { it.isOverdue(at) } ?: return null
        end(overdue, overdue.overdueEndMs(at))
        return dao.byId(overdue.id)?.toSession()
    }

    /** "I'm done": the running session ends now. */
    suspend fun endNow(id: Long) {
        val session = dao.byId(id)?.toSession()?.takeIf { it.endedAtMs == null } ?: return
        val at = now()
        end(session, if (session.isOverdue(at)) session.overdueEndMs(at) else maxOf(at.wallMs, session.startedAtMs))
    }

    private suspend fun end(session: TrustSession, endMs: Long) {
        val used = runCatching { usedMsBetween(session.packages.toSet(), session.startedAtMs, endMs) }
            .onFailure { log.w("time used in session ${session.id} could not be read", it) }
            .getOrNull()
        dao.end(session.id, endMs, used)
        log.i("session ended id=${session.id} usedMs=$used")
    }

    /** The newest session, running or over: what the start screen opens on. */
    suspend fun last(): TrustSession? = dao.newest(1).firstOrNull()?.toSession()

    suspend fun byId(id: Long): TrustSession? = dao.byId(id)?.toSession()

    /** The "Done?" screen was answered (saved or skipped): nothing offers it again. */
    suspend fun close(id: Long) = dao.close(id)

    suspend fun addNote(id: Long, text: String) {
        val clean = text.trim().take(TrustLimits.MAX_NOTE_CHARS)
        if (clean.isNotEmpty()) dao.insertNote(TrustNoteRow(sessionId = id, atMs = wallClock(), text = clean))
    }

    /** One session as it changes, among the ones held in memory. */
    fun observe(id: Long): Flow<TrustSession?> = newest.filterNotNull()
        .map { sessions -> sessions.firstOrNull { it.id == id } }
        .distinctUntilChanged()

    fun notes(id: Long): Flow<List<String>> = dao.observeNotes(id).map { rows -> rows.map { it.text } }

    /** Every finished session, newest first. */
    val receipts: Flow<List<TrustReceipt>> =
        combine(dao.observeEnded(), dao.observeAllNotes()) { rows, notes ->
            val bySession = notes.groupBy { it.sessionId }
            rows.map { row -> TrustReceipt(row.toSession(), bySession[row.id].orEmpty().map { it.text }) }
        }

    /** Keeps [jpeg] as the session's photo, replacing any earlier one. */
    suspend fun setPhoto(id: Long, jpeg: ByteArray) {
        val old = dao.byId(id) ?: return
        val name = photos.save(id, jpeg)
        dao.setPhoto(id, name)
        old.photo?.let { photos.delete(it) }
    }

    suspend fun removePhoto(id: Long) {
        val name = dao.byId(id)?.photo ?: return
        dao.setPhoto(id, null)
        photos.delete(name)
    }

    /** Deletes a receipt for good, its notes and photo with it. */
    suspend fun delete(id: Long) {
        val name = dao.byId(id)?.photo
        dao.delete(id)
        name?.let { photos.delete(it) }
    }

    private companion object {
        const val LOG_TAG = "TrustSessions"

        /** More sessions than anyone runs in a day, which is as far back as evaluation looks. */
        const val KEPT_IN_MEMORY = 50
    }
}
