package com.astraedus.nudge.service

import com.astraedus.nudge.domain.events.ForegroundSignal
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.nuke.NukeClockReading
import com.astraedus.nudge.domain.trust.TrustNow
import com.astraedus.nudge.domain.trust.TrustReminder
import com.astraedus.nudge.domain.trust.TrustSession
import com.astraedus.nudge.testing.TestClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L3 for a timed session's clock (#261): the real controller and reminder, fed the signals the
 * service feeds them, over the scheduler the schedule boundary tests use.
 */
class TrustSessionControllerTest {

    private val clock = TestClock()
    private val scheduler = FakeBoundaryScheduler(clock)
    private var canInterrupt = true
    private val nuked = mutableSetOf<String>()
    private val shown = mutableListOf<Long>()
    private val timeUp = mutableListOf<Long>()

    private val controller = TrustSessionController(
        scheduler = scheduler,
        clock = clock.asSource(),
        now = { TrustNow(clock.now, NukeClockReading(clock.now, BOOT)) },
        isNuked = { it in nuked },
        canInterrupt = { canInterrupt },
        showReminder = { shown += it.id },
        onTimeUp = { timeUp += it.id },
        log = NudgeLog.NoOp
    )

    private fun session(plannedMs: Long = HOUR) = TrustSession(
        id = 1,
        reason = "Message people",
        packages = listOf(TWITTER),
        startedAtMs = clock.now,
        plannedMs = plannedMs,
        remindEveryMinutes = 25,
        openFeatures = false,
        startedElapsedMs = clock.now,
        bootCount = BOOT
    )

    private fun open(packageName: String) = controller.onSignal(ForegroundSignal.AppWindow(packageName))
    private fun home() = controller.onSignal(ForegroundSignal.Home("com.launcher"))
    private fun ownUi() = controller.onSignal(ForegroundSignal.OwnUi("dev.astraedus.nudge"))

    @Test
    fun `an hour in the app is two reminders and then the end`() {
        controller.setSession(session())
        assertEquals("only the end is ahead at home", HOUR, scheduler.pendingDelayMs)
        open(TWITTER)
        assertEquals(25 * MIN, scheduler.pendingDelayMs)
        scheduler.elapse()
        scheduler.elapse()
        assertEquals(listOf(1L, 1L), shown)
        assertEquals("the end comes before a third", 10 * MIN, scheduler.pendingDelayMs)
        scheduler.elapse()
        assertEquals(listOf(1L), timeUp)
        assertEquals(2, shown.size)
    }

    @Test
    fun `a long session that ran out with the screen off only says that it is over`() {
        controller.setSession(session(plannedMs = 24 * HOUR))
        open(TWITTER)
        shown.clear()
        controller.onScreenOff()
        clock.advanceBy(25 * HOUR)
        controller.onScreenOn()
        scheduler.elapse()
        assertEquals(emptyList<Long>(), shown)
        assertEquals(listOf(1L), timeUp)
    }

    @Test
    fun `time elsewhere is not counted and shows nothing`() {
        controller.setSession(session(plannedMs = 3 * HOUR))
        open(TWITTER)
        clock.advanceBy(20 * MIN)
        open("com.android.settings")
        assertEquals("nothing but the end", 3 * HOUR - 20 * MIN, scheduler.pendingDelayMs)
        clock.advanceBy(HOUR)
        open(TWITTER)
        assertEquals(5 * MIN, scheduler.pendingDelayMs)
        assertTrue(shown.isEmpty())
    }

    @Test
    fun `no timer runs with the screen off, and an end that passed is caught up on unlock`() {
        controller.setSession(session())
        open(TWITTER)
        controller.onScreenOff()
        assertNull(scheduler.pendingDelayMs)
        assertFalse(controller.inSessionApp)
        clock.advanceBy(2 * HOUR)
        controller.onScreenOn()
        assertEquals(0L, scheduler.pendingDelayMs)
        scheduler.elapse()
        assertEquals(listOf(1L), timeUp)
        assertTrue(shown.isEmpty())
    }

    @Test
    fun `a call holds the reminder back until it is over`() {
        controller.setSession(session())
        open(TWITTER)
        canInterrupt = false
        scheduler.elapse()
        assertTrue(shown.isEmpty())
        assertEquals(TrustSessionController.RETRY_MS, scheduler.pendingDelayMs)
        canInterrupt = true
        scheduler.elapse()
        assertEquals(listOf(1L), shown)
    }

    @Test
    fun `a call never holds back the end`() {
        val session = session()
        controller.setSession(session)
        open(TWITTER)
        canInterrupt = false
        repeat(200) { if (timeUp.isEmpty()) scheduler.elapse() }
        assertEquals(listOf(1L), timeUp)
        assertEquals(session.startedAtMs + HOUR, clock.now)
        assertTrue(shown.isEmpty())
    }

    @Test
    fun `a long session shows the reason on opening an app, not right after the start`() {
        controller.setSession(session(plannedMs = 48 * HOUR))
        open(TWITTER)
        assertTrue("the reason was only just typed", shown.isEmpty())
        home()
        clock.advanceBy(HOUR)
        open(TWITTER)
        assertEquals(listOf(1L), shown)

        // The reminder itself is a Nudge screen; closing it must not show another.
        ownUi()
        clock.advanceBy(10 * MIN)
        open(TWITTER)
        assertEquals(1, shown.size)

        home()
        clock.advanceBy(TrustReminder.AWAY_MS)
        open(TWITTER)
        assertEquals(2, shown.size)
        assertEquals("never on a timer", 48 * HOUR - HOUR - 12 * MIN, scheduler.pendingDelayMs)
    }

    @Test
    fun `a nuked app is not one to remind about`() {
        nuked += TWITTER
        controller.setSession(session(plannedMs = 48 * HOUR))
        clock.advanceBy(HOUR)
        open(TWITTER)
        assertTrue(shown.isEmpty())
    }

    @Test
    fun `a session found running after a restart picks up the app in front quietly`() {
        val started = session(plannedMs = 48 * HOUR)
        clock.advanceBy(HOUR)
        controller.setSession(started)
        controller.onFrontRead(TWITTER)
        assertTrue(controller.inSessionApp)
        assertTrue(shown.isEmpty())
    }

    @Test
    fun `ending it leaves nothing armed`() {
        controller.setSession(session())
        open(TWITTER)
        controller.setSession(null)
        assertNull(scheduler.pendingDelayMs)
        assertFalse(controller.inSessionApp)
        open("com.android.settings")
        assertNull(scheduler.pendingDelayMs)
    }

    private companion object {
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
        const val BOOT = 3
        const val TWITTER = "com.twitter.android"
    }
}
