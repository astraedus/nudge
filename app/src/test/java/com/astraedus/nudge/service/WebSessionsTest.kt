package com.astraedus.nudge.service

import com.astraedus.nudge.data.repository.SurfaceTimeRecorder
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.usage.SurfaceKey
import com.astraedus.nudge.domain.usage.UsageProvider
import com.astraedus.nudge.domain.web.WebSessionKey
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [WebSessions] run for real: the real [InteractionTracker], [CounterCacheRefresher],
 * [AutoKickExecutor] and clock, with only usage, time and the edges of the service faked.
 *
 * These are the behaviours `WebDomainEnforcementContractTest` could only assert by reading the
 * service's source text while this code lived inside it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WebSessionsTest {

    private val browser = "com.example.browser"
    private val domain = "videos.example"
    private val key = requireNotNull(WebSessionKey.forDomain(domain))
    private val tick = 30_000L

    private val tracker = InteractionTracker()
    private val counterCache = CounterCacheRefresher()
    private val usage = FakeUsage()
    private val passthrough = mockk<PassthroughManager>(relaxed = true)
    private val emergencyPass = mockk<EmergencyPassManager>()
    private val surfaceTime = mockk<SurfaceTimeRecorder>(relaxed = true)

    private var globallyEnabled = true
    private val observed = mutableListOf<Pair<String?, String>>()
    private val kicked = mutableListOf<String>()
    private var wentHome = 0

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.sessions(): WebSessions {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { emergencyPass.isPassActive(any()) } returns false
        return WebSessions(
            scope = backgroundScope,
            tickIntervalMs = tick,
            log = NudgeLog.NoOp,
            logger = NudgeLog.NoOp,
            counterCache = counterCache,
            interactionTracker = tracker,
            usage = usage,
            surfaceTime = surfaceTime,
            emergencyPass = emergencyPass,
            passthrough = passthrough,
            autoKickExecutor = AutoKickExecutor(
                interactionTracker = tracker,
                counterOverlayManager = mockk(relaxed = true),
                counterCache = counterCache,
                logger = NudgeLog.NoOp,
                onKicked = { kicked += it },
                goHome = { wentHome++ }
            ),
            isGloballyEnabled = { globallyEnabled },
            observeSurface = { surface, owner -> observed += surface to owner },
            dailyBudgetOnScreen = { null },
            enforceExhaustedBudget = { error("no daily limit in these tests") }
        )
    }

    private fun autoKickAfter(minutes: Int, cooldownSeconds: Int = 0) = runBlocking {
        counterCache.forceRefresh {
            mapOf(
                key to CounterCacheEntry(
                    autoKickAfterMinutes = minutes,
                    autoKickCooldownSeconds = cooldownSeconds
                )
            )
        }
    }

    private fun minutes(n: Long) = n * 60_000L

    @Test
    fun `a site no rule clocks is counted as a surface but starts no session`() = runTest {
        val web = sessions()

        web.onWebDomainForeground(browser, domain)

        assertEquals(listOf<Pair<String?, String>>(SurfaceKey.web(domain) to browser), observed)
        assertNull("no session, so no browser on the web clock", web.browserPackage)
    }

    @Test
    fun `a clocked site starts a session in the browser it is open in`() = runTest {
        autoKickAfter(minutes = 30)
        val web = sessions()

        web.onWebDomainForeground(browser, domain)

        assertEquals(browser, web.browserPackage)
    }

    @Test
    fun `leaving for a site no rule clocks ends the session`() = runTest {
        autoKickAfter(minutes = 30)
        val web = sessions()
        web.onWebDomainForeground(browser, domain)

        web.onWebDomainForeground(browser, "elsewhere.example")

        assertNull(web.browserPackage)
    }

    @Test
    fun `the session is kicked once its minutes are spent, and the kick revokes the pass`() = runTest {
        autoKickAfter(minutes = 30)
        val web = sessions()
        usage.foregroundMs = minutes(100)
        web.onWebDomainForeground(browser, domain)

        advanceTimeBy(tick * 2 + 1)
        assertTrue("minutes spent before the visit are not this session's", kicked.isEmpty())

        usage.foregroundMs = minutes(131)
        advanceTimeBy(tick * 2 + 1)

        assertEquals("the kick is keyed by the site, never the browser", listOf(key), kicked)
        assertEquals(1, wentHome)
        verify(exactly = 1) { passthrough.clearWebGrant() }
        assertNull("the session ends with the kick", web.browserPackage)

        advanceTimeBy(tick * 4)
        assertEquals("and the clock with it: no second kick", 1, wentHome)
    }

    @Test
    fun `a kick with a cooldown puts the site, not the browser, in cooldown`() = runTest {
        autoKickAfter(minutes = 30, cooldownSeconds = 600)
        val web = sessions()
        usage.foregroundMs = 0
        web.onWebDomainForeground(browser, domain)
        advanceTimeBy(tick * 2 + 1)

        usage.foregroundMs = minutes(31)
        advanceTimeBy(tick * 2 + 1)

        assertEquals(1, wentHome)
        assertTrue(tracker.isInCooldown(key))
        assertFalse("a cooldown on the browser would lock every website", tracker.isInCooldown(browser))
    }

    @Test
    fun `nothing is kicked while Nudge is switched off`() = runTest {
        autoKickAfter(minutes = 30)
        val web = sessions()
        usage.foregroundMs = 0
        web.onWebDomainForeground(browser, domain)
        advanceTimeBy(tick * 2 + 1)

        globallyEnabled = false
        usage.foregroundMs = minutes(60)
        advanceTimeBy(tick * 4)

        assertEquals(0, wentHome)
        web.end("test over")
    }

    @Test
    fun `nothing is kicked while the emergency pass is running in the browser`() = runTest {
        autoKickAfter(minutes = 30)
        val web = sessions()
        usage.foregroundMs = 0
        web.onWebDomainForeground(browser, domain)
        advanceTimeBy(tick * 2 + 1)

        every { emergencyPass.isPassActive(browser) } returns true
        usage.foregroundMs = minutes(60)
        advanceTimeBy(tick * 4)

        assertEquals(0, wentHome)
        web.end("test over")
    }

    @Test
    // That the clock itself stops is ForegroundClockTest's subject; a tick on a clock left running
    // returns at the session-key check, so it cannot be told apart from here.
    fun `a session that has ended is never kicked`() = runTest {
        autoKickAfter(minutes = 30)
        val web = sessions()
        usage.foregroundMs = 0
        web.onWebDomainForeground(browser, domain)
        advanceTimeBy(tick * 2 + 1)

        web.end("left_the_browser")
        usage.foregroundMs = minutes(60)
        advanceTimeBy(tick * 4)

        assertNull(web.browserPackage)
        assertEquals(0, wentHome)
    }

    @Test
    fun `ending when there is no session does nothing`() = runTest {
        val web = sessions()

        web.end("service_destroyed")

        assertNull(web.browserPackage)
    }

    private class FakeUsage : UsageProvider {
        var foregroundMs = 0L
        override fun getDailyForegroundTimeMs(packageName: String): Long = foregroundMs
    }
}
