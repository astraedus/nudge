package com.astraedus.nudge.data.repository

import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.trust.TrustGrant
import com.astraedus.nudge.domain.trust.TrustRequest
import com.astraedus.nudge.testing.FakeNukeClock
import com.astraedus.nudge.testing.FakeTrustSessionDao
import com.astraedus.nudge.testing.TestClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val MIN = 60_000L
private const val HOUR = 60 * MIN

/**
 * L1 over in-memory tables: a session lets its apps through, ends on its own, survives the process,
 * and deleting a receipt deletes everything about it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrustSessionRepositoryTest {

    @get:Rule val folder = TemporaryFolder()

    private val twitter = "com.twitter.android"
    private val dao = FakeTrustSessionDao()
    private val uptime = FakeNukeClock()
    private val wall = TestClock()
    private var used: (Set<String>, Long, Long) -> Long? = { _, start, end -> (end - start) / 2 }

    private fun TestScope.repository() = TrustSessionRepository(
        dao = dao,
        photos = TrustPhotos { folder.root },
        usedMsBetween = { packages, start, end -> used(packages, start, end) },
        clock = uptime,
        timeTracker = TimeTracker(),
        wallClock = wall.asSource(),
        scope = backgroundScope,
        logger = NudgeLog.NoOp
    )

    private fun pass(ms: Long) {
        uptime.advance(ms)
        wall.advanceBy(ms)
    }

    private fun request(minutes: Int = 60, reason: String = "Message people", openFeatures: Boolean = false) =
        TrustRequest.of(reason, listOf(twitter), minutes, 25, openFeatures)!!

    @Test
    fun `its apps are let through until the time is up, with nothing alive to end it`() = runTest {
        val repository = repository()
        repository.start(request())
        runCurrent()

        assertEquals(TrustGrant(openFeatures = false), repository.grantFor(twitter))
        assertNull(repository.grantFor("com.instagram.android"))

        pass(HOUR)
        assertNull(repository.grantFor(twitter))
        assertNull("no code wrote the end down", dao.sessions.single().endedAtMs)
    }

    @Test
    fun `a killed process picks the session up before its first table emission`() = runTest {
        repository().start(request(openFeatures = true))
        // A new repository whose collector has not run yet: runCurrent() is deliberately not called.
        val restarted = repository()
        assertEquals(TrustGrant(openFeatures = true), restarted.grantFor(twitter))
    }

    @Test
    fun `once warm an answer reads no table`() = runTest {
        val repository = repository()
        repository.start(request())
        runCurrent()
        val before = dao.directReads
        repeat(20) { repository.grantFor(twitter); repository.windowsToday(twitter) }
        assertEquals(before, dao.directReads)
    }

    @Test
    fun `settling writes the end at the moment time ran out, with the time used`() = runTest {
        val repository = repository()
        val session = repository.start(request())
        assertNull(repository.settle())

        pass(5 * HOUR)
        val ended = repository.settle()!!
        assertEquals(session.startedAtMs + HOUR, ended.endedAtMs)
        assertEquals(30 * MIN, ended.usedMs)
        assertFalse(ended.closed)
        runCurrent()
        assertEquals(session.id, repository.unanswered.first()?.id)

        repository.close(session.id)
        runCurrent()
        assertNull(repository.unanswered.first())
    }

    @Test
    fun `I'm done ends it now and the rules are back`() = runTest {
        val repository = repository()
        val session = repository.start(request())
        pass(10 * MIN)
        repository.endNow(session.id)
        runCurrent()
        assertNull(repository.grantFor(twitter))
        assertEquals(session.startedAtMs + 10 * MIN, dao.sessions.single().endedAtMs)
        // Ending it again moves nothing.
        pass(10 * MIN)
        repository.endNow(session.id)
        assertEquals(session.startedAtMs + 10 * MIN, dao.sessions.single().endedAtMs)
    }

    @Test
    fun `a usage read that fails still ends the session`() = runTest {
        used = { _, _, _ -> error("binder died") }
        val repository = repository()
        val session = repository.start(request())
        repository.endNow(session.id)
        assertNotNull(dao.sessions.single().endedAtMs)
        assertNull(dao.sessions.single().usedMs)
    }

    @Test
    fun `there is never more than one running`() = runTest {
        val repository = repository()
        repository.start(request())
        repository.start(request(reason = "Something else"))
        assertEquals(1, dao.sessions.count { it.endedAtMs == null })
    }

    @Test
    fun `today's sessions are the time a daily limit leaves out`() = runTest {
        val repository = repository()
        val session = repository.start(request())
        runCurrent()
        assertEquals(Long.MAX_VALUE, repository.windowsToday(twitter).single().endMs)
        assertTrue(repository.windowsToday("com.instagram.android").isEmpty())

        pass(3 * MIN)
        repository.endNow(session.id)
        runCurrent()
        val window = repository.windowsToday(twitter).single()
        assertEquals(session.startedAtMs, window.startMs)
        assertEquals(session.startedAtMs + 3 * MIN, window.endMs)

        pass(30 * HOUR)
        assertTrue("yesterday's session is not today's", repository.windowsToday(twitter).isEmpty())
    }

    @Test
    fun `notes and a photo are kept with it, and deleting the receipt deletes them`() = runTest {
        val repository = repository()
        val session = repository.start(request())
        repository.addNote(session.id, "  Messaged 12 people ")
        repository.addNote(session.id, "   ")
        repository.setPhoto(session.id, byteArrayOf(1, 2, 3))
        repository.endNow(session.id)
        runCurrent()

        val receipt = repository.receipts.first().single()
        assertEquals(listOf("Messaged 12 people"), receipt.notes)
        val file = folder.root.listFiles()!!.single()
        assertEquals(receipt.session.photo, file.name)
        assertArrayEquals(byteArrayOf(1, 2, 3), file.readBytes())

        repository.delete(session.id)
        runCurrent()
        assertTrue(repository.receipts.first().isEmpty())
        assertTrue(dao.notes.isEmpty())
        assertEquals(0, folder.root.listFiles()!!.size)
    }

    @Test
    fun `retaking or removing the photo leaves no old file behind`() = runTest {
        val repository = repository()
        val session = repository.start(request())
        repository.setPhoto(session.id, byteArrayOf(1))
        repository.setPhoto(session.id, byteArrayOf(2))
        assertArrayEquals(byteArrayOf(2), folder.root.listFiles()!!.single().readBytes())
        repository.removePhoto(session.id)
        assertEquals(0, folder.root.listFiles()!!.size)
        assertNull(dao.sessions.single().photo)
    }
}
