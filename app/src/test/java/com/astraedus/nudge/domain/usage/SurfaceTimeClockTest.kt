package com.astraedus.nudge.domain.usage

import com.astraedus.nudge.domain.usage.SurfaceTimeClock.SurfaceDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L1: how time on one surface is counted (#190). The clock is pure, so every case drives it with
 * explicit times; days here are fixed 24-hour blocks starting at [day0] (the recorder passes the
 * calendar's midnights, `TimeTrackerTest` owns those).
 */
class SurfaceTimeClockTest {

    private val dayMs = 24 * 60 * 60_000L
    private val day0 = 100 * dayMs
    private val sec = 1_000L
    private val ig = "com.instagram.android"
    private val chrome = "com.android.chrome"
    private val reels = SurfaceKey.feature("REELS", ig)
    private val explore = SurfaceKey.feature("EXPLORE", ig)
    private val site = SurfaceKey.web("youtube.com")!!

    private fun clock(maxUnconfirmedMs: Long = SurfaceTimeClock.DEFAULT_MAX_UNCONFIRMED_MS) = SurfaceTimeClock(
        dayStartOf = { it - Math.floorMod(it, dayMs) },
        nextDayStartOf = { it + dayMs },
        maxUnconfirmedMs = maxUnconfirmedMs
    )

    private fun at(seconds: Long) = day0 + seconds * sec

    @Test
    fun `time counts while the feature is on screen and stops when it goes`() {
        val c = clock()
        assertTrue(c.observe(reels, ig, at(10)))
        c.observe(reels, ig, at(40))
        assertTrue("leaving the feature changes what counts", c.observe(null, ig, at(60)))
        c.observe(null, ig, at(500)) // Home feed: nothing counts

        assertEquals(mapOf(SurfaceDay(reels, day0) to 50 * sec), c.drain(at(500)))
        assertNull(c.currentSurface)
    }

    @Test
    fun `switching features closes one span at the instant the other opens`() {
        val c = clock()
        c.observe(reels, ig, at(0))
        assertTrue(c.observe(explore, ig, at(30)))
        c.stop(at(50))

        assertEquals(
            mapOf(SurfaceDay(reels, day0) to 30 * sec, SurfaceDay(explore, day0) to 20 * sec),
            c.drain(at(100))
        )
    }

    @Test
    fun `seeing the same surface again changes nothing and loses nothing`() {
        val c = clock()
        c.observe(reels, ig, at(0))
        assertFalse(c.observe(reels, ig, at(20)))
        assertFalse(c.observe(reels, ig, at(40)))
        c.stop(at(45))
        assertEquals(45 * sec, c.drain(at(45)).values.sum())
    }

    @Test
    fun `a null from another app does not stop the count`() {
        // A content change from the keyboard or the status bar says nothing about Reels.
        val c = clock()
        c.observe(reels, ig, at(0))
        assertFalse(c.observe(null, "com.android.systemui", at(10)))
        assertEquals(reels, c.currentSurface)
        c.stop(at(30))
        assertEquals(30 * sec, c.drain(at(30)).values.sum())
    }

    @Test
    fun `switching to another app stops the count, coming back to the same app does not`() {
        val c = clock()
        c.observe(site, chrome, at(0))
        c.leaveUnlessIn(chrome, at(20))
        assertEquals(site, c.currentSurface)
        c.leaveUnlessIn(ig, at(30))
        assertNull(c.currentSurface)
        assertEquals(30 * sec, c.drain(at(600)).values.sum())
    }

    @Test
    fun `screen off stops the count`() {
        val c = clock()
        c.observe(reels, ig, at(0))
        c.stop(at(25)) // the service's screen-off / Home path
        assertNull(c.currentOwner)
        assertEquals(mapOf(SurfaceDay(reels, day0) to 25 * sec), c.drain(at(3_600)))
    }

    @Test
    fun `an unconfirmed span is capped, so a lost leave event costs at most the cap`() {
        val c = clock()
        c.observe(reels, ig, at(0))
        // No confirmation and no leave for ten minutes: only the cap is counted.
        assertEquals(75 * sec, c.drain(at(600)).values.sum())
    }

    @Test
    fun `the foreground tick confirms the span, so time keeps counting past the cap`() {
        val c = clock()
        c.observe(reels, ig, at(0))
        for (t in 30L..600L step 30) c.confirm(ig, at(t))
        assertEquals(600 * sec, c.drain(at(600)).values.sum())
    }

    @Test
    fun `a tick for another app confirms nothing`() {
        val c = clock()
        c.observe(reels, ig, at(0))
        for (t in 30L..600L step 30) c.confirm(chrome, at(t))
        assertEquals(75 * sec, c.drain(at(600)).values.sum())
    }

    @Test
    fun `a span across midnight is split between the two days`() {
        val c = clock()
        val beforeMidnight = day0 + dayMs - 10 * 60 * sec
        c.observe(reels, ig, beforeMidnight)
        var t = beforeMidnight
        while (t < beforeMidnight + 30 * 60 * sec) {
            t += 30 * sec
            c.confirm(ig, t)
        }
        c.stop(t)

        assertEquals(
            mapOf(
                SurfaceDay(reels, day0) to 10 * 60 * sec,
                SurfaceDay(reels, day0 + dayMs) to 20 * 60 * sec
            ),
            c.drain(t)
        )
    }

    @Test
    fun `a clock that steps back credits nothing for the step`() {
        val c = clock()
        c.observe(reels, ig, at(100))
        c.observe(reels, ig, at(40)) // the wall clock was set back
        c.stop(at(60))
        assertEquals(0L, c.drain(at(60)).values.sum())
    }

    @Test
    fun `a drained batch put back after a failed write is written with the next one`() {
        val c = clock()
        c.observe(reels, ig, at(0))
        val first = c.drain(at(20))
        c.restore(first)
        c.stop(at(30))
        assertEquals(mapOf(SurfaceDay(reels, day0) to 30 * sec), c.drain(at(30)))
        assertTrue("a drain empties the clock", c.drain(at(40)).isEmpty())
    }

    @Test
    fun `unwritten time includes the open span and only the asked surfaces on the asked day`() {
        val c = clock()
        c.observe(explore, ig, at(0))
        c.observe(reels, ig, at(10)) // 10s of Explore pending
        c.confirm(ig, at(40))

        assertEquals(30 * sec, c.unwrittenMs(setOf(reels), day0, at(40)))
        assertEquals(40 * sec, c.unwrittenMs(setOf(reels, explore), day0, at(40)))
        assertEquals(0L, c.unwrittenMs(setOf(site), day0, at(40)))
        assertEquals(0L, c.unwrittenMs(setOf(reels), day0 + dayMs, at(40)))
        // Reading credits nothing: a drain afterwards still sees every millisecond once.
        assertEquals(40 * sec, c.drain(at(40)).values.sum())
    }
}
