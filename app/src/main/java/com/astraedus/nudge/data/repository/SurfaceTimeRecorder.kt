package com.astraedus.nudge.data.repository

import com.astraedus.nudge.data.db.dao.SurfaceUsageDao
import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.domain.usage.SurfaceTime
import com.astraedus.nudge.domain.usage.SurfaceTimeClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Records time on surfaces (in-app features, websites) and answers how much of it today (#190).
 *
 * The accessibility service calls the synchronous methods from its event and tick paths
 * ([observe], [confirm], [leaveUnlessIn], [stop]); each is a few map operations under a lock, never
 * a database call. Time builds up in memory in a [SurfaceTimeClock] and is written in batches:
 * at most every [FLUSH_INTERVAL_MS] while something is counting, and at once when the user leaves
 * (an app change, Home, screen off) or the service is torn down ([flushSoon]). So there is never one
 * database write per event, and a crash or a kill loses at most the last batch (about 30 seconds),
 * which only ever gives the user MORE time, never less.
 *
 * Reads ([todayMs]) are the stored rows for today plus what is counted but not written yet, taken
 * under the same mutex as a write, so a read can never see a batch that has left memory but not yet
 * reached the table. Room runs the queries off the main thread.
 *
 * Rows older than [KEEP_DAYS] are pruned on the first write of each day.
 */
@Singleton
class SurfaceTimeRecorder internal constructor(
    private val dao: SurfaceUsageDao,
    private val timeTracker: TimeTracker,
    private val now: () -> Long,
    private val writeScope: CoroutineScope
) : SurfaceTime {

    @Inject
    constructor(dao: SurfaceUsageDao, timeTracker: TimeTracker) : this(
        dao = dao,
        timeTracker = timeTracker,
        now = System::currentTimeMillis,
        writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    )

    private val lock = Any()
    private val writeMutex = Mutex()
    private val clock = SurfaceTimeClock(
        dayStartOf = timeTracker::startOfDay,
        nextDayStartOf = { timeTracker.startOfDayDaysBefore(it, -1) }
    )
    private var lastFlushMs = 0L
    private var lastPrunedDay = Long.MIN_VALUE

    /**
     * [key] is on screen in [owner] (null: nothing recorded is). See [SurfaceTimeClock.observe].
     *
     * @return whether the surface counting changed, so the caller can refresh what depends on it.
     */
    fun observe(key: String?, owner: String): Boolean {
        var changed = false
        val due = synchronized(lock) {
            val t = now()
            changed = clock.observe(key, owner, t)
            isFlushDue(t)
        }
        if (due) flushSoon()
        return changed
    }

    /** The foreground tick: [owner] is still in front. See [SurfaceTimeClock.confirm]. */
    fun confirm(owner: String) {
        val due = synchronized(lock) {
            val t = now()
            clock.confirm(owner, t)
            isFlushDue(t)
        }
        if (due) flushSoon()
    }

    /** [packageName] came to the front: stop counting unless it is the app being counted. */
    fun leaveUnlessIn(packageName: String) {
        val stopped = synchronized(lock) {
            val was = clock.currentSurface
            clock.leaveUnlessIn(packageName, now())
            was != null && clock.currentSurface == null
        }
        if (stopped) flushSoon()
    }

    /** Nothing recorded is on screen any more (Home, screen off, teardown); writes what was counted. */
    fun stop() {
        val wasCounting = synchronized(lock) {
            val was = clock.currentSurface != null
            clock.stop(now())
            was
        }
        if (wasCounting) flushSoon()
    }

    /** The surface counting now if it is in [owner], else null. What is on screen, as far as limits care. */
    fun currentSurfaceIn(owner: String): String? = synchronized(lock) {
        clock.currentSurface?.takeIf { clock.currentOwner == owner }
    }

    /** Writes what has been counted, off the caller's thread. */
    fun flushSoon() {
        writeScope.launch { runCatching { flush() } }
    }

    /**
     * Writes everything counted so far as ONE transaction. A failed write puts the batch back so the
     * next write carries it; the failure is rethrown to the caller.
     */
    suspend fun flush() {
        writeMutex.withLock {
            val t = now()
            val batch = synchronized(lock) {
                lastFlushMs = t
                clock.drain(t)
            }
            if (batch.isNotEmpty()) {
                try {
                    dao.addAll(batch.map { (day, ms) -> SurfaceUsageDao.SurfaceMs(day.surface, day.dayStart, ms) })
                } catch (e: Throwable) {
                    synchronized(lock) { clock.restore(batch) }
                    throw e
                }
            }
            val today = timeTracker.startOfDay(t)
            if (today != lastPrunedDay) {
                dao.deleteDaysBefore(timeTracker.startOfDayDaysBefore(today, KEEP_DAYS))
                lastPrunedDay = today
            }
        }
    }

    override suspend fun todayMs(surfaces: Set<String>): Long {
        if (surfaces.isEmpty()) return 0L
        return writeMutex.withLock {
            val t = now()
            val today = timeTracker.startOfDay(t)
            val stored = dao.msOn(surfaces.toList(), today)
            stored + synchronized(lock) { clock.unwrittenMs(surfaces, today, t) }
        }
    }

    private fun isFlushDue(t: Long): Boolean = t - lastFlushMs >= FLUSH_INTERVAL_MS

    companion object {
        /** Longest time counted surface time stays only in memory while the user is on it. */
        const val FLUSH_INTERVAL_MS = 30_000L

        /** Days of rows kept. A day's limit reads only today; the margin costs a few rows a day. */
        const val KEEP_DAYS = 35
    }
}
