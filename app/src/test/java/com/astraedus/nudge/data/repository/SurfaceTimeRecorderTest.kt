package com.astraedus.nudge.data.repository

import com.astraedus.nudge.data.db.dao.SurfaceUsageDao
import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.domain.usage.SurfaceKey
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * L1 over the real [SurfaceTimeRecorder] and an in-memory [SurfaceUsageDao] that behaves like the
 * table (additive rows keyed on surface + day): batching, what survives a restart, a failed write,
 * and pruning (#190). The clock is injected; days are the real [TimeTracker]'s local midnights.
 */
class SurfaceTimeRecorderTest {

    private val ig = "com.instagram.android"
    private val reels = SurfaceKey.feature("REELS", ig)
    private val sec = 1_000L
    private val timeTracker = TimeTracker()

    /** Noon, so a few minutes either way stays on the same day in any time zone. */
    private val today = timeTracker.startOfDay(1_780_000_000_000L)
    private val noon = today + 12 * 3_600 * sec
    private var t = noon

    /** The `surface_usage` table in memory: the same additive writes as the Room DAO. */
    private class InMemorySurfaceUsageDao : SurfaceUsageDao() {
        val rows = HashMap<Pair<String, Long>, Long>()
        var batches = 0
        var failNextWrite = false
        var prunedBefore: Long? = null

        override suspend fun insertZero(surface: String, dayStart: Long) {
            rows.putIfAbsent(surface to dayStart, 0L)
        }

        override suspend fun addMs(surface: String, dayStart: Long, ms: Long) {
            rows[surface to dayStart] = rows.getValue(surface to dayStart) + ms
        }

        override suspend fun addAll(batch: List<SurfaceMs>) {
            if (failNextWrite) {
                failNextWrite = false
                throw IllegalStateException("disk full")
            }
            batches++
            super.addAll(batch)
        }

        override suspend fun msOn(surfaces: List<String>, dayStart: Long): Long =
            rows.filterKeys { (s, d) -> d == dayStart && s in surfaces }.values.sum()

        override suspend fun deleteDaysBefore(dayStart: Long) {
            prunedBefore = dayStart
            rows.keys.removeAll { (_, d) -> d < dayStart }
        }
    }

    private val dao = InMemorySurfaceUsageDao()

    private fun TestScope.recorder() = SurfaceTimeRecorder(dao, timeTracker, { t }, this)

    @Test
    fun `events do not write, a flush writes one batch, and reads see unwritten time`() = runTest {
        val rec = recorder()
        rec.observe(reels, ig)
        advanceUntilIdle() // a new process's first event is due: it writes the nothing counted so far
        assertEquals(0, dao.batches)
        repeat(5) {
            t += 5 * sec
            rec.observe(reels, ig)
            advanceUntilIdle()
        }
        assertEquals("25s of events: no write yet", 0, dao.batches)
        assertEquals(25 * sec, rec.todayMs(setOf(reels)))

        rec.flush()
        assertEquals(1, dao.batches)
        assertEquals(25 * sec, dao.rows[reels to today])
        assertEquals("written once, read once", 25 * sec, rec.todayMs(setOf(reels)))
    }

    @Test
    fun `a batch is written every thirty seconds while counting, and at once on leaving`() = runTest {
        val rec = recorder()
        rec.observe(reels, ig)
        advanceUntilIdle()
        val afterFirst = dao.batches // the first observation is due (nothing written yet this run)
        for (i in 1..6) {
            t += 10 * sec
            rec.confirm(ig)
            advanceUntilIdle()
        }
        assertEquals("one write per 30s, not per tick", afterFirst + 2, dao.batches)

        t += 5 * sec
        rec.leaveUnlessIn("com.android.chrome")
        advanceUntilIdle()
        assertEquals(afterFirst + 3, dao.batches)
        assertEquals(65 * sec, dao.rows[reels to today])
    }

    @Test
    fun `a restart mid-day keeps the time already written and adds to it`() = runTest {
        val before = recorder()
        before.observe(reels, ig)
        t += 40 * sec
        before.stop()
        advanceUntilIdle()

        val after = recorder() // a new process: an empty clock over the same table
        assertEquals(40 * sec, after.todayMs(setOf(reels)))
        after.observe(reels, ig)
        t += 20 * sec
        after.stop()
        advanceUntilIdle()
        assertEquals(60 * sec, after.todayMs(setOf(reels)))
        assertEquals(60 * sec, dao.rows[reels to today])
    }

    @Test
    fun `a failed write keeps the time and the next write carries it`() = runTest {
        val rec = recorder()
        rec.observe(reels, ig)
        t += 30 * sec
        dao.failNextWrite = true
        try {
            rec.flush()
            fail("the failure reaches the caller")
        } catch (_: IllegalStateException) {
        }
        assertEquals("nothing is lost from a read", 30 * sec, rec.todayMs(setOf(reels)))

        t += 10 * sec
        rec.flush()
        assertEquals(40 * sec, dao.rows[reels to today])
        assertEquals(40 * sec, rec.todayMs(setOf(reels)))
    }

    @Test
    fun `rows older than the kept days are pruned on the day's first write`() = runTest {
        val old = timeTracker.startOfDayDaysBefore(today, SurfaceTimeRecorder.KEEP_DAYS + 1)
        val kept = timeTracker.startOfDayDaysBefore(today, SurfaceTimeRecorder.KEEP_DAYS)
        dao.rows[reels to old] = 5 * sec
        dao.rows[reels to kept] = 6 * sec

        recorder().flush()

        assertEquals(kept, dao.prunedBefore)
        assertTrue((reels to old) !in dao.rows)
        assertEquals(6 * sec, dao.rows[reels to kept])
    }

    @Test
    fun `today's read is today's rows only`() = runTest {
        dao.rows[reels to timeTracker.startOfDayDaysBefore(today, 1)] = 99 * sec
        val rec = recorder()
        assertEquals(0L, rec.todayMs(setOf(reels)))
        assertEquals("an empty set reads nothing", 0L, rec.todayMs(emptySet()))
    }

    @Test
    fun `the surface on screen is reported only for its own app`() = runTest {
        val rec = recorder()
        assertTrue(rec.observe(reels, ig))
        assertEquals(reels, rec.currentSurfaceIn(ig))
        assertEquals(null, rec.currentSurfaceIn("com.android.chrome"))
        rec.stop()
        assertEquals(null, rec.currentSurfaceIn(ig))
        advanceUntilIdle()
    }
}
