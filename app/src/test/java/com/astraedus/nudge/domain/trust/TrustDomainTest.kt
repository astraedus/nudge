package com.astraedus.nudge.domain.trust

import com.astraedus.nudge.domain.hold.HoldProgress
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.nuke.NukeClockReading
import com.astraedus.nudge.testing.TestClock
import com.astraedus.nudge.testing.aBlockRuleData
import com.astraedus.nudge.testing.anActiveRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val TWITTER = "com.twitter.android"
private const val INSTAGRAM = "com.instagram.android"

private const val WALL = TestClock.DEFAULT_START_MS
private const val UP = 5_000_000L

private fun session(
    id: Long = 1,
    plannedMs: Long = HOUR,
    remindEvery: Int = TrustLimits.DEFAULT_REMIND_MINUTES,
    bootCount: Int? = 7
) = TrustSession(
    id = id,
    reason = "Message people about the app",
    packages = listOf(TWITTER, INSTAGRAM),
    startedAtMs = WALL,
    plannedMs = plannedMs,
    remindEveryMinutes = remindEvery,
    openFeatures = false,
    startedElapsedMs = UP,
    bootCount = bootCount
)

private fun at(wall: Long, up: Long, boot: Int? = 7) = TrustNow(wall, NukeClockReading(up, boot))

/** L1: when a session is over, under every way the phone's clocks can move. */
class TrustSessionClockTest {

    @Test
    fun `it runs until its time is up`() {
        val s = session()
        assertTrue(s.isRunning(at(WALL, UP)))
        assertTrue(s.isRunning(at(WALL + HOUR - 1, UP + HOUR - 1)))
        assertFalse(s.isRunning(at(WALL + HOUR, UP + HOUR)))
        assertTrue(s.isOverdue(at(WALL + HOUR, UP + HOUR)))
    }

    @Test
    fun `setting the phone's clock back gives no extra time`() {
        assertFalse(session().isRunning(at(WALL - 24 * HOUR, UP + HOUR)))
    }

    @Test
    fun `setting the phone's clock forward ends nothing early`() {
        assertTrue(session().isRunning(at(WALL + 24 * HOUR, UP + 10 * MIN)))
    }

    @Test
    fun `a reboot does not stretch or cut it`() {
        val long = session(plannedMs = 10 * HOUR)
        assertEquals(8 * HOUR, long.remainingMs(at(WALL + 2 * HOUR, 5 * MIN, boot = 8)))
        assertFalse(long.isRunning(at(WALL + 10 * HOUR, 5 * MIN, boot = 8)))
    }

    @Test
    fun `after a reboot a clock from before the start ends it`() {
        assertFalse(session().isRunning(at(WALL - 24 * HOUR, 5 * MIN, boot = 8)))
    }

    @Test
    fun `a reboot is seen by the boot count even when uptime has passed the old reading`() {
        // Started 1 minute after a boot; found 2 h later with 90 minutes of uptime on a NEW boot. The
        // uptime alone would say 89 minutes, on a boot the session never ran in.
        val s = session(plannedMs = 3 * HOUR).copy(startedElapsedMs = MIN)
        assertEquals(HOUR, s.remainingMs(at(WALL + 2 * HOUR, 90 * MIN, boot = 8)))
    }

    @Test
    fun `without a boot count the later of the two clocks decides`() {
        val s = session(bootCount = null)
        assertFalse(s.isRunning(at(WALL + HOUR, UP + 10 * MIN, boot = null)))
        assertFalse(s.isRunning(at(WALL, UP + HOUR, boot = null)))
        assertTrue(s.isRunning(at(WALL + MIN, UP + MIN, boot = null)))
    }

    @Test
    fun `one found over late ended when its time ran out, not when it was found`() {
        assertEquals(WALL + HOUR, session().overdueEndMs(at(WALL + 9 * HOUR, UP + 9 * HOUR)))
    }

    @Test
    fun `an ended session is neither running nor overdue`() {
        val s = session().copy(endedAtMs = WALL + MIN)
        assertFalse(s.isRunning(at(WALL + 2 * MIN, UP + 2 * MIN)))
        assertFalse(s.isOverdue(at(WALL + 9 * HOUR, UP + 9 * HOUR)))
    }

    @Test
    fun `eight hours is where the timed reminders stop`() {
        assertFalse(session(plannedMs = 8 * HOUR - MIN).isLong)
        assertTrue(session(plannedMs = 8 * HOUR).isLong)
        assertFalse(TrustLimits.isLong(8 * 60 - 1))
        assertTrue(TrustLimits.isLong(8 * 60))
    }
}

/** L1: what the start screen may ask for. */
class TrustRequestTest {

    private fun of(
        reason: String = "Post the launch",
        packages: List<String> = listOf(TWITTER),
        minutes: Int = 60,
        remind: Int = 25
    ) = TrustRequest.of(reason, packages, minutes, remind, openFeatures = false)

    @Test
    fun `it needs a reason and an app`() {
        assertNull(of(reason = "   "))
        assertNull(of(packages = emptyList()))
        assertEquals("Post it", of(reason = "  Post it ")?.reason)
    }

    @Test
    fun `three days is the longest`() {
        assertEquals(3 * 24 * 60, of(minutes = 3 * 24 * 60)?.lengthMinutes)
        assertNull(of(minutes = 3 * 24 * 60 + 1))
        assertNull(of(minutes = 0))
    }

    @Test
    fun `an app picked twice counts once and order is kept`() {
        assertEquals(listOf(TWITTER, INSTAGRAM), of(packages = listOf(TWITTER, INSTAGRAM, TWITTER))?.packages)
    }

    @Test
    fun `starting takes a 30 second hold, and letting go starts it over`() {
        assertEquals(TrustStartMode.HOLD, TrustStart.DEFAULT.mode)
        val hold = HoldProgress(TrustStart.DEFAULT.seconds * 1000L)
        hold.press(0)
        assertFalse(hold.advance(29_999))
        hold.release()
        hold.press(40_000)
        assertFalse(hold.advance(69_999))
        assertTrue(hold.advance(70_000))
        assertFalse("it starts one session, not one per frame", hold.advance(70_016))
    }
}

/** L1: which rules a session switches off. */
class TrustLiftTest {

    private val wait = anActiveRule(mode = BlockMode.DELAY)
    private val hardWithLimit = anActiveRule(mode = BlockMode.HARD_BLOCK, dailyLimitMinutes = 20)
    private val reels = anActiveRule(mode = BlockMode.HARD_BLOCK, inAppFeatures = listOf("REELS"))
    private val reelsLimit = anActiveRule(mode = BlockMode.DELAY, dailyLimitMinutes = 10)
        .copy(limitFeatures = setOf("REELS"), grayscale = true)
    private val all = listOf(wait, hardWithLimit, reels, reelsLimit)

    @Test
    fun `without a session nothing changes`() = assertEquals(all, TrustLift.lift(all, null))

    @Test
    fun `the app opens and its Reels block stays`() {
        assertEquals(
            listOf(reels, reelsLimit.copy(mode = BlockMode.NONE, grayscale = false)),
            TrustLift.lift(all, TrustGrant(openFeatures = false))
        )
    }

    @Test
    fun `opening Reels too lifts everything`() =
        assertEquals(emptyList<Any>(), TrustLift.lift(all, TrustGrant(openFeatures = true)))

    @Test
    fun `the Following steer is about a part of the app, so it stays without the wait or the limit`() {
        val steer = hardWithLimit.copy(followingSteer = true)
        val kept = TrustLift.lift(listOf(steer), TrustGrant(openFeatures = false)).single()
        assertEquals(BlockMode.NONE, kept.mode)
        assertNull(kept.dailyLimitMinutes)
        assertTrue(kept.followingSteer)
    }

    @Test
    fun `time on a website or feature of a session's app goes to no limit it lifts`() {
        val twitter = aBlockRuleData(packageName = TWITTER).copy(webDomains = "x.com")
        val other = aBlockRuleData(packageName = "com.reddit.frontpage").copy(webDomains = "reddit.com")
        val rules = listOf(twitter, other)
        assertEquals(rules, TrustLift.recordedRules(rules, null))
        assertEquals(listOf(twitter.copy(webDomains = null), other), TrustLift.recordedRules(rules, session()))
        assertEquals(listOf(other), TrustLift.recordedRules(rules, session().copy(openFeatures = true)))
    }

    @Test
    fun `the parts a rule acts on are what the switch would open`() {
        assertEquals(setOf("REELS"), TrustLift.featuresIn(all))
        assertEquals(emptySet<String>(), TrustLift.featuresIn(listOf(wait, hardWithLimit)))
        assertEquals(emptySet<String>(), TrustLift.featuresIn(listOf(reels.copy(enabled = false))))
        assertEquals(emptySet<String>(), TrustLift.featuresIn(listOf(reels.copy(mode = BlockMode.NONE))))
    }
}

/** L1: when "You're here to ..." shows. */
class TrustReminderTest {

    private val clock = TestClock()
    private val reminder = TrustReminder(clock.asSource())

    @Test
    fun `it counts only time in the session's apps`() {
        reminder.setSession(session())
        assertNull(reminder.dueInMs())

        reminder.onFront(TWITTER)
        clock.advanceBy(10 * MIN)
        assertEquals(15 * MIN, reminder.dueInMs())

        reminder.onFront("com.android.settings")
        clock.advanceBy(3 * HOUR)
        assertNull(reminder.dueInMs())

        reminder.onFront(INSTAGRAM)
        clock.advanceBy(5 * MIN)
        assertEquals(10 * MIN, reminder.dueInMs())
        clock.advanceBy(11 * MIN)
        assertEquals(0L, reminder.dueInMs())
    }

    @Test
    fun `moving between two of the apps keeps the count`() {
        reminder.setSession(session())
        reminder.onFront(TWITTER)
        clock.advanceBy(10 * MIN)
        reminder.onFront(INSTAGRAM)
        assertEquals(15 * MIN, reminder.dueInMs())
    }

    @Test
    fun `showing it starts the count again, and so does a new session`() {
        reminder.setSession(session())
        reminder.onFront(TWITTER)
        clock.advanceBy(25 * MIN)
        reminder.onShown()
        assertEquals(25 * MIN, reminder.dueInMs())

        clock.advanceBy(10 * MIN)
        reminder.setSession(session(id = 2, remindEvery = 10))
        reminder.onFront(TWITTER)
        assertEquals(10 * MIN, reminder.dueInMs())
    }

    @Test
    fun `the same session again keeps the count`() {
        reminder.setSession(session())
        reminder.onFront(TWITTER)
        clock.advanceBy(10 * MIN)
        reminder.setSession(session().copy(photo = "1.jpg"))
        assertEquals(15 * MIN, reminder.dueInMs())
    }

    @Test
    fun `a Nudge screen on top stops the count without leaving the app`() {
        reminder.setSession(session())
        reminder.onFront(TWITTER)
        clock.advanceBy(10 * MIN)
        reminder.onCovered()
        clock.advanceBy(HOUR)
        assertNull(reminder.dueInMs())
        reminder.onFront(TWITTER)
        assertEquals(15 * MIN, reminder.dueInMs())
    }

    @Test
    fun `a long session has no timer and says when one of its apps is opened`() {
        reminder.setSession(session(plannedMs = 3 * 24 * HOUR))
        assertTrue(reminder.onFront(TWITTER))
        assertNull(reminder.dueInMs())
        assertFalse("still in it", reminder.onFront(TWITTER))
        assertFalse("not one of its apps", reminder.onFront("com.android.settings"))
        assertTrue("another of its apps", reminder.onFront(INSTAGRAM))
    }

    @Test
    fun `a short look elsewhere is not opening the app again, a longer one is`() {
        reminder.setSession(session(plannedMs = 3 * 24 * HOUR))
        reminder.onFront(TWITTER)
        reminder.onFront("com.android.documentsui")
        clock.advanceBy(TrustReminder.AWAY_MS - 1)
        assertFalse(reminder.onFront(TWITTER))

        reminder.onFront(null)
        clock.advanceBy(TrustReminder.AWAY_MS)
        assertTrue(reminder.onFront(TWITTER))
    }

    @Test
    fun `closing a Nudge screen over the app is not opening it, however long it was up`() {
        reminder.setSession(session(plannedMs = 3 * 24 * HOUR))
        reminder.onFront(TWITTER)
        reminder.onCovered()
        clock.advanceBy(HOUR)
        assertFalse(reminder.onFront(TWITTER))
    }

    @Test
    fun `a short session never says it on opening, and neither does no session`() {
        assertFalse(reminder.onFront(TWITTER))
        reminder.onFront(null)
        reminder.setSession(session())
        assertFalse(reminder.onFront(TWITTER))
    }
}
