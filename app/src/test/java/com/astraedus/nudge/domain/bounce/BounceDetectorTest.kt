package com.astraedus.nudge.domain.bounce

import com.astraedus.nudge.BuildConfig
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for [BounceDetector], the "Bro. wtf." check-in's state machine.
 *
 * Every rule here is a rule about TIME and SEQUENCE (a window that slides, a cooldown, a wall that
 * only counts once the user has left), none of which a device session can pin down without a
 * stopwatch and a lot of patience. So the thresholds are read off [BounceDetector]'s own constants
 * rather than retyped, and time is just a number we move.
 */
class BounceDetectorTest {

    private val window = BounceDetector.WINDOW_MS
    private val cooldown = BounceDetector.COOLDOWN_MS
    private val minApps = BounceDetector.MIN_APPS
    private val minWalls = BounceDetector.MIN_WALLS
    private val minSites = BounceDetector.MIN_SITES

    private var now = 1_000_000L

    private fun detector(excluded: Set<String> = emptySet()) =
        BounceDetector(excludedPackages = excluded)

    /** Distinct, obviously-real app packages, as many as a test needs. */
    private fun app(i: Int) = "com.example.app$i"

    private val instagram = "com.instagram.android"

    /**
     * The owner's own sequence, at exactly the thresholds: wall on Instagram, then enough other
     * apps to reach [minApps] counting Instagram, then back into Instagram for the second wall.
     * Returns whatever the LAST call returned.
     */
    private fun bounceToThreshold(d: BounceDetector, stepMs: Long = 10_000L): BounceAlert? {
        assertNull(d.onWall(instagram, now))
        repeat(minApps - 1) { i ->
            now += stepMs
            assertNull("app ${i + 1} must not fire yet", d.onAppOpened(app(i), now))
        }
        now += stepMs
        assertNull(d.onAppOpened(instagram, now))
        return d.onWall(instagram, now)
    }

    @Test
    fun `the thresholds are the ones the feature was specified with`() {
        // A guard on the spec, not on arithmetic: change these and the copy in the docs, the
        // CHANGELOG and the store notes is wrong.
        assertEquals(5 * 60_000L, window)
        assertEquals(2, minWalls)
        assertEquals(4, minApps)
        assertEquals(3, minSites)
        assertEquals(30 * 60_000L, cooldown)
    }

    // ── no fire ──

    @Test
    fun `a single wall never fires, however many apps follow`() {
        val d = detector()
        assertNull(d.onWall(instagram, now))
        repeat(20) { i ->
            now += 1_000L
            assertNull(d.onAppOpened(app(i), now))
        }
        assertTrue("still tracking, just not firing", d.isArmed)
    }

    @Test
    fun `apps opened before any wall are not tracked at all`() {
        val d = detector()
        repeat(10) { i -> assertNull(d.onAppOpened(app(i), now)) }
        assertFalse(d.isArmed)
        // ...and do not leak into the streak a later wall starts.
        assertNull(d.onWall(instagram, now))
        now += 1_000L
        assertNull(d.onWall(app(0), now))
        assertTrue("two walls, but only two apps since arming", d.isArmed)
    }

    @Test
    fun `two walls with too few distinct apps does not fire`() {
        val d = detector()
        assertNull(d.onWall(instagram, now))
        now += 1_000L
        assertNull(d.onAppOpened(app(1), now))
        now += 1_000L
        assertNull(d.onAppOpened(instagram, now))
        assertNull("2 walls, 2 apps: under the app threshold", d.onWall(instagram, now))
    }

    // ── fire ──

    @Test
    fun `fires at exactly the threshold with real numbers`() {
        val d = detector()
        val alert = bounceToThreshold(d, stepMs = 10_000L)
        assertNotNull(alert)
        assertEquals(minApps, alert!!.count)
        // minApps steps of 10s = 40s from the first wall, rounded UP to a whole minute.
        assertEquals(1, alert.minutes)
        assertFalse("firing ends the streak", d.isArmed)
    }

    @Test
    fun `fires on the app that crosses the threshold when the second wall came first`() {
        val d = detector()
        assertNull(d.onWall(instagram, now))
        now += 1_000L
        assertNull(d.onAppOpened(app(1), now))
        now += 1_000L
        assertNull("a different app walled: that is a second wall", d.onWall(app(1), now))
        now += 1_000L
        assertNull(d.onAppOpened(app(2), now))
        now += 1_000L
        val alert = d.onAppOpened(app(3), now)
        assertNotNull("the 4th distinct app crosses the threshold", alert)
        assertEquals(4, alert!!.count)
    }

    @Test
    fun `the minutes are measured from the first wall, rounded up`() {
        val d = detector()
        val alert = bounceToThreshold(d, stepMs = 61_000L) // 4 x 61s = 244s -> 5 minutes
        assertEquals(5, alert!!.minutes)
    }

    // ── what a wall is ──

    @Test
    fun `the same overlay re-launched for an app the user never left is ONE wall`() {
        val d = detector()
        assertNull(d.onWall(instagram, now))
        // Issue #36's re-launch mechanisms: the overlay goes up again with the user still there.
        repeat(5) {
            now += 1_000L
            assertNull(d.onAppOpened(instagram, now))
            assertNull(d.onWall(instagram, now))
        }
        // Then the apps arrive. Without a real second wall it must not fire.
        repeat(minApps) { i ->
            now += 1_000L
            assertNull("re-launches are not bounces (app $i)", d.onAppOpened(app(i), now))
        }
    }

    /**
     * Isolated with a one-app threshold, so the ONLY thing that can make the second wall count is
     * the trip home (no other app is ever opened). The counterfactual runs on the same config.
     */
    @Test
    fun `going home and straight back to the same wall counts as a second wall`() {
        val wallsOnly = BounceDetector.Config(minApps = 1)

        val withHome = BounceDetector(wallsOnly)
        assertNull(withHome.onWall(instagram, now))
        now += 1_000L
        withHome.onWentHome(now)
        assertNotNull("left via Home, came straight back: a new wall", withHome.onWall(instagram, now))

        val withoutHome = BounceDetector(wallsOnly)
        assertNull(withoutHome.onWall(instagram, now))
        now += 1_000L
        assertNull("never left: the same wall again", withoutHome.onWall(instagram, now))
    }

    @Test
    fun `home adds nothing to the app count`() {
        val d = detector()
        assertNull(d.onWall(instagram, now))
        repeat(10) {
            now += 1_000L
            d.onWentHome(now)
        }
        now += 1_000L
        assertNull("2 walls, 1 app", d.onWall(instagram, now))
    }

    // ── what an app is ──

    @Test
    fun `the same app twice counts once`() {
        val d = detector()
        assertNull(d.onWall(instagram, now))
        repeat(10) {
            now += 1_000L
            assertNull(d.onAppOpened(app(1), now))
            assertNull(d.onAppOpened(app(2), now))
        }
        now += 1_000L
        assertNull("3 distinct apps (instagram, app1, app2) is under the threshold", d.onWall(instagram, now))
    }

    @Test
    fun `excluded packages never count, and never count as leaving`() {
        val excluded = BounceDetector.neverCountedPackages(BuildConfig.APPLICATION_ID)
        val d = detector(excluded)
        assertNull(d.onWall(instagram, now))
        excluded.forEach { pkg ->
            now += 1_000L
            assertNull(d.onAppOpened(pkg, now))
        }
        now += 1_000L
        assertNull(
            "a permission dialog over Instagram is not leaving Instagram, so this is the SAME wall",
            d.onWall(instagram, now)
        )
        repeat(minApps - 2) { i ->
            now += 1_000L
            assertNull(d.onAppOpened(app(i), now))
        }
        // instagram + (minApps - 2) others = minApps - 1 real apps, 1 wall: nothing.
        now += 1_000L
        assertNull(d.onAppOpened(instagram, now))
        assertNull("still one app short", d.onWall(instagram, now))
    }

    @Test
    fun `the default exclusions name Nudge itself by the real application id`() {
        val excluded = BounceDetector.neverCountedPackages(BuildConfig.APPLICATION_ID)
        assertTrue(BuildConfig.APPLICATION_ID in excluded)
        assertTrue("com.google.android.permissioncontroller" in excluded)
        assertTrue("com.android.permissioncontroller" in excluded)
        assertTrue("com.android.systemui" in excluded)
    }

    // ── blocked sites ──

    private val chrome = "com.android.chrome"

    /** Three different blocked sites in the one browser, returning whatever the LAST call did. */
    private fun siteBounce(d: BounceDetector, stepMs: Long = 1_000L): BounceAlert? {
        var alert: BounceAlert? = null
        listOf("example.com", "example.org", "example.net").forEach { site ->
            now += stepMs
            alert = d.onWall(chrome, now, site)
        }
        return alert
    }

    @Test
    fun `three different blocked sites in one browser fire on the third`() {
        val d = detector()
        assertNull(d.onWall(chrome, now, "example.com"))
        now += 20_000L
        assertNull(d.onWall(chrome, now, "example.org"))
        now += 20_000L
        val alert = d.onWall(chrome, now, "example.net")
        assertNotNull("three distinct sites is the site threshold", alert)
        assertEquals(3, alert!!.count)
        assertEquals(BounceAlert.Unit.SITES, alert.unit)
        assertEquals(1, alert.minutes)
        assertFalse("firing ends the streak", d.isArmed)
    }

    @Test
    fun `two different blocked sites do not fire`() {
        val d = detector()
        assertNull(d.onWall(chrome, now, "example.com"))
        now += 1_000L
        assertNull(d.onWall(chrome, now, "example.org"))
        assertTrue("two sites, one app: under both thresholds", d.isArmed)
    }

    @Test
    fun `the same site re-blocked is one site and one wall`() {
        val d = detector()
        assertNull(d.onWall(chrome, now, "example.com"))
        // The overlay comes back for the same site while the user has not left the browser (#36).
        repeat(5) {
            now += 1_000L
            assertNull(d.onWall(chrome, now, "example.com"))
        }
        now += 1_000L
        assertNull("a second distinct site is two, not seven", d.onWall(chrome, now, "example.org"))
        now += 1_000L
        assertNull("the same second site again adds nothing", d.onWall(chrome, now, "example.org"))
        assertTrue(d.isArmed)
    }

    @Test
    fun `a site and its www host are one site`() {
        val d = detector()
        assertNull(d.onWall(chrome, now, "www.example.com"))
        now += 1_000L
        assertNull(d.onWall(chrome, now, "example.com"))
        now += 1_000L
        assertNull("two spellings of one site is one site", d.onWall(chrome, now, "m.example.com"))
        assertTrue(d.isArmed)
    }

    @Test
    fun `site and app counts never add up`() {
        val d = detector()
        assertNull(d.onWall(instagram, now))
        now += 1_000L
        assertNull(d.onWall(chrome, now, "example.com"))
        now += 1_000L
        assertNull(d.onWall(chrome, now, "example.org"))
        // 3 walls, 2 apps (instagram, chrome), 2 sites: nothing fires.
        assertTrue(d.isArmed)
    }

    @Test
    fun `a mixed streak that reaches the app rule still reads as apps`() {
        val d = detector()
        assertNull(d.onWall(instagram, now))
        now += 1_000L
        assertNull(d.onWall(chrome, now, "example.com"))
        now += 1_000L
        assertNull(d.onAppOpened(app(1), now))
        now += 1_000L
        val alert = d.onAppOpened(app(2), now)
        assertNotNull("4 distinct apps and 2 walls: the app rule fires", alert)
        assertEquals(BounceAlert.Unit.APPS, alert!!.unit)
        assertEquals(4, alert.count)
    }

    @Test
    fun `the site rule shares the one cooldown`() {
        val d = detector()
        assertNotNull(siteBounce(d))
        now += 1_000L
        assertNull("one check-in, not one per counter", siteBounce(d))
        assertFalse(d.isArmed)
    }

    @Test
    fun `a site streak lapses with the window like an app streak`() {
        val d = detector()
        assertNull(d.onWall(chrome, now, "example.com"))
        now += window + 1
        assertNull("lapsed: the site is ignored", d.onWall(chrome, now, "example.org"))
        assertTrue("that is a fresh first wall", d.isArmed)
    }

    /**
     * The counterfactual matters: with `minApps = 1` the SECOND wall fires, so if a re-launch of the
     * same site counted as a wall this test would see an alert instead of nothing.
     */
    @Test
    fun `a re-blocked site is one wall, not one per re-launch`() {
        val d = BounceDetector(BounceDetector.Config(minApps = 1, minSites = 64))
        assertNull(d.onWall(chrome, now, "example.com"))
        repeat(5) {
            now += 1_000L
            assertNull("the same site again is the same wall", d.onWall(chrome, now, "example.com"))
        }
        d.onWentHome(now)
        now += 1_000L
        assertNotNull("left the browser and came back: a new wall", d.onWall(chrome, now, "example.com"))
    }

    /**
     * Identity is the site when there is one. An app-level block of the browser straight after a
     * site block in it is a different identity, so it counts, and with `minApps = 1` that fires.
     */
    @Test
    fun `an app wall right after a site wall in the same browser is a new wall`() {
        val d = BounceDetector(BounceDetector.Config(minApps = 1, minSites = 64))
        assertNull(d.onWall(chrome, now, "example.com"))
        now += 1_000L
        assertNotNull("the browser itself was blocked: a second wall", d.onWall(chrome, now))
    }

    @Test
    fun `the site set is bounded and the alert count never exceeds it`() {
        val d = BounceDetector(BounceDetector.Config(minSites = 10, maxTrackedSites = 10))
        var alert: BounceAlert? = null
        repeat(100) { i ->
            now += 1_000L
            alert = d.onWall(chrome, now, "site$i.example") ?: alert
        }
        assertNotNull(alert)
        assertEquals(10, alert!!.count)
    }

    // ── the window ──

    @Test
    fun `a streak lapses when the window passes with no new wall, and holds no state after`() {
        val d = detector()
        assertNull(d.onWall(instagram, now))
        repeat(minApps - 1) { i ->
            now += 1_000L
            assertNull(d.onAppOpened(app(i), now))
        }
        now += window + 1
        assertNull("lapsed: the app is ignored", d.onAppOpened(app(99), now))
        assertFalse("disarmed", d.isArmed)
        // A wall now is the FIRST wall of a new streak, so it cannot fire on the old apps.
        assertNull(d.onWall(instagram, now))
        assertTrue(d.isArmed)
    }

    @Test
    fun `a wall exactly at the window edge is still inside it`() {
        val d = detector()
        assertNull(d.onWall(instagram, now))
        repeat(minApps - 1) { i -> assertNull(d.onAppOpened(app(i), now)) }
        now += window
        assertNull(d.onAppOpened(instagram, now))
        assertNotNull("age == window is inside", d.onWall(instagram, now))
    }

    @Test
    fun `the window slides from the most recent wall`() {
        val d = detector()
        assertNull(d.onWall(instagram, now))
        // A wall every 4 minutes keeps the streak alive well past 5 minutes from the first.
        now += 4 * 60_000L
        assertNull(d.onAppOpened(app(1), now))
        assertNull(d.onWall(app(1), now))
        now += 4 * 60_000L
        assertNull(d.onAppOpened(app(2), now))
        // 8 minutes after the first wall, 4 after the last: still armed.
        assertTrue(d.isArmed)
        now += 1_000L
        val alert = d.onAppOpened(app(3), now)
        assertNotNull(alert)
        assertEquals(4, alert!!.count)
        assertEquals("measured from the first wall", 9, alert.minutes)
    }

    @Test
    fun `a backwards clock lapses the streak rather than pinning it open`() {
        val d = detector()
        assertNull(d.onWall(instagram, now))
        assertNull(d.onAppOpened(app(1), now - 1))
        assertFalse(d.isArmed)
    }

    // ── the cooldown ──

    @Test
    fun `after firing, a second bounce inside the cooldown is silent and tracks nothing`() {
        val d = detector()
        assertNotNull(bounceToThreshold(d))
        now += 1_000L
        assertNull(bounceToThreshold(d))
        assertFalse("nothing is tracked while cooling down", d.isArmed)
    }

    @Test
    fun `after the cooldown the detector starts fresh and can fire again`() {
        val d = detector()
        assertNotNull(bounceToThreshold(d))
        val firedAt = now
        now = firedAt + cooldown
        val again = bounceToThreshold(d)
        assertNotNull("the cooldown has passed: a fresh streak may fire", again)
        assertEquals(minApps, again!!.count)
    }

    @Test
    fun `reset clears a streak and a cooldown`() {
        val d = detector()
        assertNotNull(bounceToThreshold(d))
        d.reset()
        now += 1_000L
        assertNotNull("no cooldown after a reset", bounceToThreshold(d))

        d.reset()
        assertNull(d.onWall(instagram, now))
        d.reset()
        assertFalse(d.isArmed)
    }

    // ── bounds ──

    @Test
    fun `the tracked set is bounded and N never exceeds the bound`() {
        val d = BounceDetector(BounceDetector.Config(maxTrackedApps = 5))
        assertNull(d.onWall(instagram, now))
        // One wall only, so nothing fires while 100 apps go by; the set stops growing at 5.
        repeat(100) { i -> d.onAppOpened(app(i), now) }
        now += 1_000L
        d.onAppOpened(app(200), now)
        val alert = d.onWall(app(200), now)
        assertNotNull(alert)
        assertEquals(5, alert!!.count)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a config that can never fire is rejected`() {
        BounceDetector.Config(minApps = 10, maxTrackedApps = 5)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a site config that can never fire is rejected`() {
        BounceDetector.Config(minSites = 10, maxTrackedSites = 5)
    }

    // ── copy ──

    @Test
    fun `the copy carries the real numbers and the owner's title`() {
        val alert = BounceAlert(count = 6, minutes = 4)
        assertEquals("Bro. wtf.", EnglishStrings.resolve(alert.title))
        assertEquals("You've bounced through 6 apps in 4 minutes. Wanna take a break?", EnglishStrings.resolve(alert.body))
    }

    @Test
    fun `one minute is singular`() {
        assertEquals(
            "You've bounced through 4 apps in 1 minute. Wanna take a break?",
            EnglishStrings.resolve(BounceAlert(count = 4, minutes = 1).body)
        )
    }

    @Test
    fun `one app is singular, independently of the minutes`() {
        // The two counts are separate plurals: each picks its own form.
        assertEquals(
            "You've bounced through 1 app in 3 minutes. Wanna take a break?",
            EnglishStrings.resolve(BounceAlert(count = 1, minutes = 3).body)
        )
    }

    @Test
    fun `the site copy says sites, and a single site is singular`() {
        assertEquals(
            "You've bounced through 3 sites in 2 minutes. Wanna take a break?",
            EnglishStrings.resolve(BounceAlert(count = 3, minutes = 2, unit = BounceAlert.Unit.SITES).body)
        )
        assertEquals(
            "You've bounced through 1 site in 1 minute. Wanna take a break?",
            EnglishStrings.resolve(BounceAlert(count = 1, minutes = 1, unit = BounceAlert.Unit.SITES).body)
        )
    }

    @Test
    fun `minutes round up and never read zero`() {
        assertEquals(1, BounceAlert.minutesFor(0L))
        assertEquals(1, BounceAlert.minutesFor(1L))
        assertEquals(1, BounceAlert.minutesFor(60_000L))
        assertEquals(2, BounceAlert.minutesFor(60_001L))
        assertEquals(5, BounceAlert.minutesFor(5 * 60_000L))
        assertEquals(1, BounceAlert.minutesFor(-5L))
    }
}
