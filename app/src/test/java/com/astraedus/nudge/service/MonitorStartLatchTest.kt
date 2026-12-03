package com.astraedus.nudge.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [MonitorStartLatch]: the rule that keeps `NudgeMonitorService.stop` from crashing the app.
 *
 * Layer L3 (pure lifecycle decision). The crash itself (CI emulator run 46645535390, API 35: the
 * watchdog's `start` at 12:27:00.718, `MainActivity`'s stop at .929 "Bringing down service while
 * still waiting for start foreground", `ForegroundServiceDidNotStartInTimeException` at .996) is a
 * platform punishment no JVM test can raise; `scripts/emulator-smoke.sh SMOKE_CASE=monitor-start-stop`
 * reproduces it on a real Android runtime. This pins the ORDER rule the fix rests on, for every
 * interleaving the emulator would need luck to hit.
 */
class MonitorStartLatchTest {

    private val latch = MonitorStartLatch()

    @Test
    fun `a stop with no start pending goes straight to the platform`() {
        assertTrue("nothing is pending, so stopService is safe", latch.onStopRequested())
        assertFalse(latch.stopRequested)
    }

    @Test
    fun `a stop while a start is pending is deferred, and the start stops itself after foreground`() {
        latch.onStartRequested()

        assertFalse(
            "stopService before onStartCommand reaches startForeground is the crash: the stop " +
                "must be held, not sent",
            latch.onStopRequested()
        )
        assertTrue(
            "the delivered start must stop itself, or the stop the caller asked for is lost and the " +
                "notification stays up over a monitor that should be off",
            latch.onStartDelivered()
        )
        assertEquals(0, latch.pendingStarts)
        assertFalse("the owed stop is paid once", latch.stopRequested)
    }

    @Test
    fun `a start after a pending stop cancels it (the newest request wins)`() {
        latch.onStartRequested()
        assertFalse(latch.onStopRequested())
        latch.onStartRequested() // e.g. onboarding finished: MainActivity syncs true

        assertFalse("the first start must not stop: a newer start was asked for", latch.onStartDelivered())
        assertFalse("nor the second", latch.onStartDelivered())
        assertEquals(0, latch.pendingStarts)
    }

    @Test
    fun `with two starts queued the stop survives until the last one is delivered`() {
        // stopSelf(startId) only stops on the NEWEST start id, so the first delivery's stopSelf is
        // a no-op when a second start is queued; the stop must still be owed to the second.
        latch.onStartRequested()
        latch.onStartRequested()
        assertFalse(latch.onStopRequested())

        assertTrue("first delivery: stop (its stopSelf is a no-op if a newer id exists)", latch.onStartDelivered())
        assertTrue("the stop is still owed while a start is pending", latch.stopRequested)
        assertTrue("last delivery: stop for real", latch.onStartDelivered())
        assertFalse(latch.stopRequested)
        assertTrue("and afterwards stops go straight through again", latch.onStopRequested())
    }

    @Test
    fun `a refused startForeground still clears the pending start`() {
        // onStartCommand calls onStartDelivered before branching on the refusal, so a refused start
        // (the #195 path, stopSelf + START_NOT_STICKY) does not leave every later stop deferred.
        latch.onStartRequested()
        latch.onStartDelivered()
        assertEquals(0, latch.pendingStarts)
        assertTrue("a later stop is sent to the platform", latch.onStopRequested())
    }

    @Test
    fun `a startForegroundService that threw is not pending`() {
        latch.onStartRequested()
        latch.onStartRequestFailed()
        assertEquals(0, latch.pendingStarts)
        assertTrue("nothing is on its way, so the stop must not wait for it", latch.onStopRequested())
    }

    @Test
    fun `a failed start clears a stop that was owed only to it`() {
        latch.onStartRequested()
        assertFalse(latch.onStopRequested())
        latch.onStartRequested()
        latch.onStartRequestFailed()
        assertEquals(1, latch.pendingStarts)
        latch.onStartDelivered()
        latch.onStartRequestFailed() // floor, never negative
        assertEquals(0, latch.pendingStarts)
        assertFalse(latch.stopRequested)
    }

    @Test
    fun `an OS restart with nothing of ours pending neither stops nor goes negative`() {
        // START_STICKY restarts reach onStartCommand with a null intent and no start() call.
        assertFalse(latch.onStartDelivered())
        assertEquals(0, latch.pendingStarts)
        assertTrue(latch.onStopRequested())
    }
}
