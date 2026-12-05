package com.astraedus.nudge.service

import com.astraedus.nudge.domain.events.ForegroundGeneration
import com.astraedus.nudge.domain.events.ForegroundSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference

/**
 * [OffMainForegroundRead] on REAL threads (K021): a single-thread executor named `fake-main` stands
 * in for the main looper, and the window read blocks on a latch the way a slow system_server reply
 * blocks `rootInActiveWindow`. Layer L3 (pure lifecycle decision): the field failure (Play ANR
 * e54cdce48146, the main thread parked in the read while `NudgeMonitorService.onStartCommand`
 * waited behind it) is a platform punishment only an Android runtime raises, so
 * `scripts/emulator-smoke.sh SMOKE_CASE=window-read-stall` is its end-to-end proof; this pins the
 * two rules the fix rests on, deterministically:
 *
 * 1. While the read is stalled, work posted to main still runs (the stand-in for `onStartCommand`).
 *    [the old shape blocks main] is the counterfactual: the same probe, with the read put back on
 *    main, does NOT run, so the probe can see the bug.
 * 2. A window event handled during the read drops it; an unrelated event does not.
 */
class OffMainForegroundReadTest {

    private val mainExecutor: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "fake-main") }
    private val readExecutor: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "fake-io") }
    private val callerExecutor: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "caller") }
    private val main: ExecutorCoroutineDispatcher = mainExecutor.asCoroutineDispatcher()
    private val io: ExecutorCoroutineDispatcher = readExecutor.asCoroutineDispatcher()
    private val caller: ExecutorCoroutineDispatcher = callerExecutor.asCoroutineDispatcher()

    private val generation = ForegroundGeneration()
    private val readStarted = CountDownLatch(1)
    private val releaseRead = CountDownLatch(1)
    private val readThread = AtomicReference<String>()
    private val actedOn = AtomicReference<String?>(null)
    private val actThread = AtomicReference<String>()

    /** The thread's own name: coroutine debug mode appends " @coroutine#N" while one runs on it. */
    private fun threadName(): String = Thread.currentThread().name.substringBefore(" @coroutine")

    private fun stalledRead(answer: String?): () -> String? = {
        readThread.set(threadName())
        readStarted.countDown()
        check(releaseRead.await(10, TimeUnit.SECONDS)) { "the test never released the read" }
        answer
    }

    private fun act(pkg: String) {
        actThread.set(threadName())
        actedOn.set(pkg)
    }

    @After
    fun tearDown() {
        releaseRead.countDown()
        listOf(main, io, caller).forEach { it.close() }
    }

    private fun startRead(reader: OffMainForegroundRead) =
        CoroutineScope(caller).async { reader.thenOnMain(::act) }

    private fun awaitReadStarted() =
        assertTrue("the read never started", readStarted.await(5, TimeUnit.SECONDS))

    /** A task on fake-main, as the platform's `onStartCommand` would be; did it run in [ms]? */
    private fun mainAnswersWithin(ms: Long): Boolean = try {
        mainExecutor.submit {}.get(ms, TimeUnit.MILLISECONDS)
        true
    } catch (_: TimeoutException) {
        false
    }

    @Test
    fun `main stays free while the window read is stalled, and the action runs on main`() {
        val reader = OffMainForegroundRead(io, main, generation, stalledRead("com.example.app"))
        val outcome = startRead(reader)
        awaitReadStarted()

        assertEquals("the read must run off main", "fake-io", readThread.get())
        assertTrue(
            "work posted to main must run while system_server is slow: on the phone that work was " +
                "NudgeMonitorService.onStartCommand, owed a startForeground within the deadline",
            mainAnswersWithin(1_000)
        )
        assertEquals("nothing is acted on before the read returns", null, actedOn.get())

        releaseRead.countDown()
        val result = runBlocking { withTimeout(5_000) { outcome.await() } }
        assertEquals(OffMainForegroundRead.Outcome.Acted("com.example.app"), result)
        assertEquals("com.example.app", actedOn.get())
        assertEquals("the evaluation must still run on main", "fake-main", actThread.get())
    }

    @Test
    fun `the old shape blocks main, so the probe above can see the bug`() {
        // The counterfactual: main's code read the window ON main. Same probe, same stall.
        val reader = OffMainForegroundRead(main, main, generation, stalledRead("com.example.app"))
        val outcome = startRead(reader)
        awaitReadStarted()

        assertEquals("fake-main", readThread.get())
        assertFalse(
            "with the read on main, work posted to main must wait for the stalled read",
            mainAnswersWithin(300)
        )
        releaseRead.countDown()
        runBlocking { withTimeout(5_000) { outcome.await() } }
    }

    @Test
    fun `a window event during the read drops it, and nothing is evaluated`() {
        val reader = OffMainForegroundRead(io, main, generation, stalledRead("com.example.old"))
        val outcome = startRead(reader)
        awaitReadStarted()

        // The event path, on main, while the read is in flight: the user switched apps.
        mainExecutor.submit { generation.onSignal(ForegroundSignal.AppWindow("com.example.new")) }
            .get(1, TimeUnit.SECONDS)
        releaseRead.countDown()

        val result = runBlocking { withTimeout(5_000) { outcome.await() } }
        assertEquals(OffMainForegroundRead.Outcome.Superseded("com.example.old"), result)
        assertEquals(
            "a package that may no longer be in front must never be re-evaluated",
            null,
            actedOn.get()
        )
    }

    @Test
    fun `a content change during the read does not drop it`() {
        val reader = OffMainForegroundRead(io, main, generation, stalledRead("com.example.app"))
        val outcome = startRead(reader)
        awaitReadStarted()

        mainExecutor.submit { generation.onSignal(ForegroundSignal.NotForeground("com.example.app")) }
            .get(1, TimeUnit.SECONDS)
        releaseRead.countDown()

        val result = runBlocking { withTimeout(5_000) { outcome.await() } }
        assertEquals(OffMainForegroundRead.Outcome.Acted("com.example.app"), result)
    }

    @Test
    fun `an unreadable window is not acted on`() {
        val reader = OffMainForegroundRead(io, main, generation) { null }
        val result = runBlocking { withTimeout(5_000) { CoroutineScope(caller).async { reader.thenOnMain(::act) }.await() } }
        assertEquals(OffMainForegroundRead.Outcome.Unreadable, result)
        if (actedOn.get() != null) fail("null means not verified: nothing may be evaluated")
    }
}
