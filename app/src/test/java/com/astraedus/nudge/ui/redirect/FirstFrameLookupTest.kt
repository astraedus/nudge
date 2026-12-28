package com.astraedus.nudge.ui.redirect

import com.astraedus.nudge.data.repository.InstalledAppsRepository
import com.astraedus.nudge.data.repository.RedirectAppRepository
import com.astraedus.nudge.domain.redirect.RedirectAppPolicy
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The block screen's first frame must not wait on the redirect app's lookup past a small budget.
 *
 * Two Play ANRs (moto g32, Android 13, 1.31.0 and 1.31.2) had the main thread parked in the block
 * screen's `runBlocking` while a worker listed every installed app for the redirect bubble. The slow
 * part is a blocking PackageManager binder call, which cancellation cannot interrupt, so the lookup
 * here is modelled the same way: a thread blocked on a latch, inside `withContext(Dispatchers.IO)`.
 */
class FirstFrameLookupTest {

    private val scope = CoroutineScope(SupervisorJob())
    private val stuck = CountDownLatch(1)

    /** A lookup stuck in an uninterruptible blocking call, as `PackageManagerAppsSource` is. */
    private suspend fun stuckLookup(): String =
        withContext(Dispatchers.IO) {
            stuck.await(10, TimeUnit.SECONDS)
            "late"
        }

    @After
    fun tearDown() {
        stuck.countDown()
        scope.cancel()
    }

    private inline fun elapsedMs(block: () -> Unit): Long {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000_000
    }

    @Test
    fun `a stuck lookup does not hold the first frame past the budget`() {
        val lookup = FirstFrameLookup(scope, Dispatchers.IO) { stuckLookup() }
        var ready: FirstFrameLookup.Ready<String>? = FirstFrameLookup.Ready("unset")
        val waited = elapsedMs { ready = runBlocking { lookup.awaitWithin(100) } }

        assertNull("not ready: the first frame goes out without it", ready)
        assertTrue("the caller waited ${waited}ms for a 100ms budget", waited < 1_000)
    }

    @Test
    fun `the late answer still arrives once the lookup finishes`() {
        val lookup = FirstFrameLookup(scope, Dispatchers.IO) { stuckLookup() }
        assertNull(runBlocking { lookup.awaitWithin(50) })
        stuck.countDown()
        assertEquals("late", runBlocking { withTimeout(5_000) { lookup.await() } })
    }

    @Test
    fun `a fast answer is on the first frame, and a fast null is ready, not missing`() {
        val found = FirstFrameLookup(scope, Dispatchers.IO) { "wikipedia" }
        assertEquals(FirstFrameLookup.Ready("wikipedia"), runBlocking { found.awaitWithin(2_000) })

        val nothingSaved = FirstFrameLookup<String?>(scope, Dispatchers.IO) { null }
        assertEquals(FirstFrameLookup.Ready(null), runBlocking { nothingSaved.awaitWithin(2_000) })
    }

    /**
     * Why the wait is on a Deferred: the obvious fix, a timeout around the CALL, fires on time and
     * still waits the whole blocking call out, because `withContext` returns only when its block does.
     */
    @Test
    fun `a timeout around the blocking call itself does not bound the wait`() {
        Thread { Thread.sleep(800); stuck.countDown() }.start()
        val waited = elapsedMs { runBlocking { withTimeoutOrNull(100) { stuckLookup() } } }
        assertTrue("expected the naive timeout to wait the call out, waited ${waited}ms", waited >= 700)
    }

    @Test
    fun `the bubbles fill in with the late answer`() {
        val controller = RedirectAppController(mockk<RedirectAppRepository>(relaxed = true), scope)
        val apps = listOf(wikipedia, todo)
        val answered = CountDownLatch(1)
        controller.showWhenResolved { apps.also { answered.countDown() } }
        assertTrue(answered.await(5, TimeUnit.SECONDS))
        waitUntil { controller.targets == apps }
        assertEquals(apps, controller.targets)
    }

    @Test
    fun `a pick or removal made while waiting is not overwritten by the late answer`() {
        val repository = mockk<RedirectAppRepository>()
        coEvery { repository.save(any(), any()) } answers { firstArg() }
        coEvery { repository.current(any()) } returns listOf(wikipedia)
        val controller = RedirectAppController(repository, scope)
        val answered = CountDownLatch(1)
        controller.showWhenResolved {
            withContext(Dispatchers.IO) { stuck.await(10, TimeUnit.SECONDS) }
            listOf(todo).also { answered.countDown() }
        }
        controller.toggle(wikipedia.packageName)
        waitUntil { controller.targets == listOf(wikipedia) }
        stuck.countDown()
        assertTrue(answered.await(5, TimeUnit.SECONDS))
        Thread.sleep(100)
        assertEquals(
            "the user picked here; the late answer must not replace it",
            listOf(wikipedia),
            controller.targets
        )
    }

    /**
     * Two quick ticks launch two saves. Each save writes the NEWEST selection behind one lock, so
     * however they interleave the last write holds both apps, in the order they were ticked.
     */
    @Test
    fun `two quick ticks end with both apps saved, in order`() {
        val saves = CopyOnWriteArrayList<List<String>>()
        val repository = mockk<RedirectAppRepository>()
        coEvery { repository.save(any(), any()) } answers {
            Thread.sleep(50) // a slow DataStore write, so the second tick lands mid-save
            firstArg<List<String>>().also { saves += it }
        }
        coEvery { repository.current(any()) } returns emptyList()
        val controller = RedirectAppController(repository, CoroutineScope(SupervisorJob() + Dispatchers.IO))

        controller.toggle(wikipedia.packageName)
        controller.toggle(todo.packageName)

        assertEquals(listOf(wikipedia.packageName, todo.packageName), controller.selected)
        waitUntil { saves.size == 2 }
        assertEquals(listOf(wikipedia.packageName, todo.packageName), saves.last())
    }

    /**
     * One thread, as in the app (the scope is the main thread's), so the tap's save starts first. On
     * a pool the reopen could take the lock before it and read the list from before the tap. The save
     * suspends, so without the lock the reopen would run in the middle of it.
     */
    @Test
    fun `a reopened picker ticks what the last tap saved`() {
        var stored = emptyList<String>()
        val repository = mockk<RedirectAppRepository>()
        coEvery { repository.save(any(), any()) } coAnswers {
            delay(50)
            firstArg<List<String>>().also { stored = it }
        }
        coEvery { repository.current(any()) } returns emptyList()
        coEvery { repository.selection() } answers { stored }
        coEvery { repository.candidates(any()) } returns listOf(wikipedia, todo)
        val controller = RedirectAppController(repository, CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1)))

        controller.toggle(wikipedia.packageName)
        controller.dismissPicker()
        controller.openPicker()

        waitUntil { controller.candidates != null }
        assertEquals(listOf(wikipedia.packageName), controller.selected)
    }

    @Test
    fun `a tick past the cap changes nothing and saves nothing`() {
        val repository = mockk<RedirectAppRepository>()
        val saves = java.util.concurrent.atomic.AtomicInteger()
        coEvery { repository.save(any(), any()) } answers { saves.incrementAndGet(); firstArg() }
        coEvery { repository.current(any()) } returns emptyList()
        val controller = RedirectAppController(repository, scope)
        val full = (1..RedirectAppPolicy.MAX_APPS).map { "org.example.app$it" }
        full.forEach(controller::toggle)
        // `selected` updates at once but each save runs on the scope: wait for all four saves to land,
        // or the count below races them (CI run 46885405036 saw 2 of 4).
        waitUntil { controller.selected == full && saves.get() == RedirectAppPolicy.MAX_APPS }

        controller.toggle("org.example.one.too.many")

        assertEquals(full, controller.selected)
        coVerify(exactly = RedirectAppPolicy.MAX_APPS) { repository.save(any(), any()) }
    }

    private val wikipedia = InstalledAppsRepository.AppInfo("org.wikipedia", "Wikipedia", null)
    private val todo = InstalledAppsRepository.AppInfo("org.tasks", "Tasks", null)

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(10)
    }
}
