package com.astraedus.nudge.domain.nudge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PhoneNudge]: session boundaries, the threshold schedule, deferral and the escalation.
 *
 * Every rule is about TIME and SEQUENCE, so time is a number the test moves and the scheduled delay
 * is captured instead of posted.
 */
class PhoneNudgeTest {

    private var now = 1_000_000L
    private val pauses = mutableListOf<PhoneNudge.Pause>()
    private var scheduledMs: Long? = null

    private fun nudge(config: PhoneNudge.Config = PhoneNudge.Config(enabled = true)) = PhoneNudge(
        clock = { now },
        onPause = { pauses += it },
        schedule = { scheduledMs = it },
        cancelSchedule = { scheduledMs = null }
    ).also { it.setConfig(config) }

    private fun minutes(value: Int) {
        now += value * 60_000L
    }

    private fun fire(canInterrupt: Boolean = true) = phoneNudge.onTimerFired(canInterrupt)

    private lateinit var phoneNudge: PhoneNudge

    private fun ready(config: PhoneNudge.Config = PhoneNudge.Config(enabled = true)): PhoneNudge {
        phoneNudge = nudge(config)
        phoneNudge.onUnlocked()
        return phoneNudge
    }

    @Test
    fun `no pause before the threshold, and the timer re-arms for the rest`() {
        ready()
        minutes(19)
        fire()

        assertTrue(pauses.isEmpty())
        assertEquals(1 * 60_000L, scheduledMs)
    }

    @Test
    fun `a pause at the threshold shows the real elapsed minutes`() {
        ready()
        minutes(20)
        fire()

        assertEquals(listOf(PhoneNudge.Pause(minutes = 20, seconds = 5)), pauses)
        assertEquals("next one is twenty minutes away", 20 * 60_000L, scheduledMs)
    }

    @Test
    fun `a late fire shows the real minutes, not the threshold`() {
        ready()
        minutes(23)
        fire()

        assertEquals(23, pauses.single().minutes)
    }

    @Test
    fun `the pause grows each threshold and caps at thirty seconds`() {
        ready()
        val seen = mutableListOf<PhoneNudge.Pause>()
        repeat(5) {
            minutes(20)
            fire()
            seen += pauses.last()
        }

        assertEquals(
            listOf(
                PhoneNudge.Pause(20, 5),
                PhoneNudge.Pause(40, 10),
                PhoneNudge.Pause(60, 20),
                PhoneNudge.Pause(80, 30),
                PhoneNudge.Pause(100, 30)
            ),
            seen
        )
    }

    // ── deferral ──

    @Test
    fun `a call defers the pause without counting it`() {
        ready()
        minutes(20)
        fire(canInterrupt = false)

        assertTrue("nothing shown", pauses.isEmpty())
        assertEquals("retry in thirty seconds", PhoneNudge.DEFER_MS, scheduledMs)
        minutes(1)
        fire(canInterrupt = true)
        assertEquals(1, pauses.size)
        assertEquals(21, pauses.single().minutes)
    }

    @Test
    fun `a deferred pause does not advance the escalation`() {
        ready()
        minutes(20)
        fire(canInterrupt = false)
        minutes(1)
        fire(canInterrupt = true)

        assertEquals(5, pauses.single().seconds)
        assertEquals("next due is anchored to the shown pause", 20 * 60_000L, scheduledMs)
    }

    // ── session boundaries ──

    @Test
    fun `a blank inside the grace window continues the session`() {
        ready()
        minutes(10)
        phoneNudge.onScreenOff()
        minutes(1)
        phoneNudge.onUnlocked()

        assertTrue(phoneNudge.isActive)
        minutes(10)
        fire()
        assertEquals(1, pauses.size)
        assertEquals(20, pauses.single().minutes)
    }

    /** A long blank must never resume a sitting, however the session reached it (#136 review). */
    @Test
    fun `a sitting ends after the grace however it got there`() {
        ready()
        minutes(19)
        phoneNudge.onScreenOff()
        minutes(60)
        phoneNudge.onUnlocked()
        minutes(1)
        fire()
        assertTrue("the old 19 minutes must not carry over", pauses.isEmpty())
    }

    /**
     * An alarm or a notification wakes the lock screen and it goes dark again, with no unlock. The
     * gap runs from the first screen-off, so the wake must not restart the grace window.
     */
    @Test
    fun `a locked glance does not extend the grace`() {
        ready()
        minutes(19)
        phoneNudge.onScreenOff()
        minutes(60)
        phoneNudge.onScreenOff()
        minutes(1)
        phoneNudge.onUnlocked()
        minutes(1)
        fire()
        assertTrue("yesterday's sitting must not resume", pauses.isEmpty())
    }

    @Test
    fun `a blank inside the grace resumes the same sitting`() {
        ready()
        minutes(19)
        phoneNudge.onScreenOff()
        minutes(1)
        phoneNudge.onUnlocked()
        minutes(1)
        fire()
        assertEquals(1, pauses.size)
        assertEquals(20, pauses.single().minutes)
    }

    @Test
    fun `a blank longer than the grace starts a fresh session`() {
        ready()
        minutes(5)
        phoneNudge.onScreenOff()
        minutes(3)
        phoneNudge.onUnlocked()

        assertTrue(phoneNudge.isActive)
        minutes(10)
        fire()
        assertTrue("the old five minutes must not carry over", pauses.isEmpty())
        minutes(10)
        fire()
        assertEquals(PhoneNudge.Pause(20, 5), pauses.single())
    }

    @Test
    fun `the next unlock after a long blank starts a fresh session`() {
        ready()
        minutes(5)
        phoneNudge.onScreenOff()
        minutes(5)
        phoneNudge.onUnlocked()
        phoneNudge.onUnlocked()

        assertTrue(phoneNudge.isActive)
        minutes(20)
        fire()
        assertEquals(PhoneNudge.Pause(20, 5), pauses.single())
    }

    @Test
    fun `switched off, the session is not tracked and nothing fires`() {
        phoneNudge = nudge(PhoneNudge.Config(enabled = false))
        phoneNudge.onUnlocked()
        minutes(40)
        fire()

        assertFalse(phoneNudge.isActive)
        assertTrue(pauses.isEmpty())
        assertEquals(null, scheduledMs)
    }

    @Test
    fun `turning it off mid-session clears the session`() {
        ready()
        minutes(10)
        phoneNudge.setConfig(PhoneNudge.Config(enabled = false))

        assertFalse(phoneNudge.isActive)
        assertEquals(null, scheduledMs)
    }

    @Test
    fun `reset forgets the session and the escalation`() {
        ready()
        minutes(20)
        fire()
        phoneNudge.reset()

        assertFalse(phoneNudge.isActive)
        minutes(20)
        phoneNudge.onUnlocked()
        minutes(20)
        fire()
        assertEquals(PhoneNudge.Pause(20, 5), pauses.last())
    }

    // ── screen saver (#253) ──

    /**
     * #253, Pixel 10 Pro / Android 17, "screen saver while charging" on: the screen saver started
     * from an awake screen, so no screen-off came, the clock ran all night, every timer deferred
     * (locked) and the morning unlock showed "426 minutes". The screen saver is the user stopping.
     */
    @Test
    fun `a night of screen saver is not time on the phone`() {
        ready(PhoneNudge.Config(enabled = true, thresholdMinutes = 20))
        minutes(3)
        phoneNudge.onDreamingStarted()
        assertEquals("the clock stops with the screen saver", null, scheduledMs)

        minutes(426)
        phoneNudge.onDreamingStopped(awakeAndUnlocked = false)
        phoneNudge.onUnlocked()
        minutes(1)
        fire()

        assertTrue("no pause for the night: ${pauses}", pauses.isEmpty())
        assertEquals("a fresh sitting: a full threshold from the unlock", 19 * 60_000L, scheduledMs)
    }

    @Test
    fun `a short screen saver inside the grace resumes the sitting without counting it`() {
        ready()
        minutes(10)
        phoneNudge.onDreamingStarted()
        minutes(1)
        phoneNudge.onDreamingStopped(awakeAndUnlocked = true)

        minutes(9)
        fire()
        assertTrue("the screen saver's minute is not counted", pauses.isEmpty())
        assertEquals(1 * 60_000L, scheduledMs)
        minutes(1)
        fire()
        assertEquals(listOf(PhoneNudge.Pause(minutes = 20, seconds = 5)), pauses)
    }

    @Test
    fun `a long screen saver ending onto an unlocked screen starts a fresh sitting`() {
        ready()
        minutes(15)
        phoneNudge.onDreamingStarted()
        minutes(30)
        phoneNudge.onDreamingStopped(awakeAndUnlocked = true)

        assertTrue(phoneNudge.isActive)
        minutes(10)
        fire()
        assertTrue("the old fifteen minutes must not carry over", pauses.isEmpty())
    }

    @Test
    fun `a screen saver ending onto the lock screen waits for the unlock`() {
        ready()
        minutes(10)
        phoneNudge.onDreamingStarted()
        minutes(1)
        phoneNudge.onDreamingStopped(awakeAndUnlocked = false)
        assertEquals("the lock screen is not phone time", null, scheduledMs)

        phoneNudge.onUnlocked()
        minutes(10)
        fire()
        assertEquals(listOf(PhoneNudge.Pause(minutes = 20, seconds = 5)), pauses)
    }

    /**
     * A screen-on with the keyguard down, or the screen saver's own window reaching the app-window
     * fallback, while the screen saver shows: that is the screen saver, not the user. Covers the
     * order the bench Pixel 3 / Android 12 reports (screen-off first, then the screen saver).
     */
    @Test
    fun `a screen-on while the screen saver shows does not restart the clock`() {
        ready()
        minutes(3)
        phoneNudge.onScreenOff()
        phoneNudge.onDreamingStarted()
        phoneNudge.onScreenOn()
        assertEquals("still stopped", null, scheduledMs)

        minutes(426)
        phoneNudge.onUnlocked()
        minutes(1)
        fire()
        assertTrue("no pause for the night: ${pauses}", pauses.isEmpty())
    }

    @Test
    fun `an unlock ends a screen saver whose end was missed`() {
        ready()
        minutes(5)
        phoneNudge.onDreamingStarted()
        minutes(1)
        phoneNudge.onUnlocked()
        minutes(1)
        phoneNudge.onScreenOff()
        phoneNudge.onScreenOn()

        assertEquals("screen-on resumes again once the user is back", 14 * 60_000L, scheduledMs)
    }

    // ── anchoring ──

    @Test
    fun `lowering the threshold after a pause does not fire a catch-up burst`() {
        ready(PhoneNudge.Config(enabled = true, thresholdMinutes = 60))
        minutes(60)
        fire()
        assertEquals(1, pauses.size)

        minutes(10)
        phoneNudge.setConfig(PhoneNudge.Config(enabled = true, thresholdMinutes = 10))
        assertEquals("one immediate pause, not six", 0L, scheduledMs)
        fire()
        assertEquals(2, pauses.size)
        assertEquals(70, pauses.last().minutes)

        minutes(1)
        fire()
        assertEquals("the next one is ten minutes after the shown pause", 2, pauses.size)
    }

    // ── copy and bounds ──

    @Test
    fun `the escalation doubles and caps`() {
        assertEquals(5, PhoneNudge.pauseSeconds(1, 5))
        assertEquals(10, PhoneNudge.pauseSeconds(2, 5))
        assertEquals(20, PhoneNudge.pauseSeconds(3, 5))
        assertEquals(30, PhoneNudge.pauseSeconds(4, 5))
        assertEquals(30, PhoneNudge.pauseSeconds(9, 5))
        assertEquals(10, PhoneNudge.pauseSeconds(1, 10))
        assertEquals(30, PhoneNudge.pauseSeconds(3, 20))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a threshold outside the supported range is rejected`() {
        PhoneNudge.Config(enabled = true, thresholdMinutes = 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a pause outside the supported range is rejected`() {
        PhoneNudge.Config(enabled = true, firstPauseSeconds = 60)
    }
}
