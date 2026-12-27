package com.astraedus.nudge.data.repository

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.domain.trust.TimeWindow
import com.astraedus.nudge.testing.FakeUsageEventDao
import com.astraedus.nudge.testing.SourceScan
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The app in front counts towards today's time on EVERY read, whichever millisecond it lands on.
 *
 * On the bench Pixel (2026-12-28) a 2-minute limit let someone sit in the app for 163 s. The
 * repository took "now" and [ScreenTimeProvider] took it again; when the clock had moved on in
 * between, the range ended in the past, so the sitting still open was dropped and only the earlier
 * 1 s was counted. Here the provider's clock is always a little later than the caller's, which is
 * that case made certain.
 *
 * Layer: L1 with a stand-in for the binder read.
 */
class UsageUntilNowTest {

    private val app = "com.example.app"
    private val openedMs = System.currentTimeMillis() - SITTING_MS

    /** The start of the day must be before the app was opened, also when this runs at midnight. */
    private val timeTracker = mockk<TimeTracker> { every { startOfToday() } returns openedMs - 60_000L }

    private fun repository() = UsageRepository(mockk<Context>(), FakeUsageEventDao(), timeTracker, provider())

    private fun provider(): ScreenTimeProvider {
        var pending = true
        val events = mockk<UsageEvents>()
        every { events.hasNextEvent() } answers { pending }
        every { events.getNextEvent(any()) } answers { pending = false; true }
        val usm = mockk<UsageStatsManager>()
        every { usm.queryEvents(any(), any()) } answers { pending = true; events }
        val context = mockk<Context>()
        every { context.getSystemService(Context.USAGE_STATS_SERVICE) } returns usm
        return ScreenTimeProvider(context, timeTracker, clock = { System.currentTimeMillis() + LATER_MS })
    }

    @Before
    fun oneAppOpenedAndStillInFront() {
        mockkConstructor(UsageEvents.Event::class)
        every { anyConstructed<UsageEvents.Event>().eventType } returns UsageEvents.Event.ACTIVITY_RESUMED
        every { anyConstructed<UsageEvents.Event>().packageName } returns app
        every { anyConstructed<UsageEvents.Event>().className } returns "Main"
        every { anyConstructed<UsageEvents.Event>().timeStamp } returns openedMs
    }

    @After
    fun tearDown() = unmockkConstructor(UsageEvents.Event::class)

    @Test
    fun `today's time counts the app in front when the clock moves on during the read`() {
        val usedMs = repository().getDailyForegroundTimeMs(app)
        assertTrue("expected the open sitting, got $usedMs ms", usedMs >= SITTING_MS)
    }

    @Test
    fun `so does the daily limit's time on a day with a timed session`() {
        val session = TimeWindow(openedMs, openedMs + 30_000L)
        val usedMs = repository().getDailyForegroundTimeMsOutside(app, listOf(session))
        assertTrue("expected the open sitting less the session, got $usedMs ms", usedMs >= SITTING_MS - 30_000L)
        assertTrue("the session was counted: $usedMs ms", usedMs < SITTING_MS)
    }

    @Test
    fun `today's hourly chart includes the app in front`() {
        val hours = provider().getHourlyScreenTime(timeTracker.startOfToday(), ScreenTimeProvider.UNTIL_NOW)
        assertTrue("expected the open sitting, got ${hours.sum()} ms", hours.sum() >= SITTING_MS)
    }

    /** The rule [ScreenTimeProvider.UNTIL_NOW] exists beside: no end is known for the app, so none is guessed. */
    @Test
    fun `a range that ended earlier still credits no time to an app without an end`() {
        val endedMs = openedMs + 30_000L
        assertEquals(null, provider().readPerAppSessionStats(timeTracker.startOfToday(), endedMs)[app])
    }

    /** The mistake compiles and passes every other test, so the source is checked for it. */
    @Test
    fun `no caller hands the usage reads its own clock as the end`() {
        val reads = Regex(
            "(readPerAppSessionStats|getPerAppSessionStats|readSpans|getHourlyScreenTime|getPerAppHourlyScreenTime)" +
                "\\([^{)]*,\\s*(System\\.currentTimeMillis|now\\b|nowMs\\b)"
        )
        val sources = SourceScan.kotlinSources()
        assertTrue("no sources found to check", sources.isNotEmpty())
        val offenders = sources.filter { reads.containsMatchIn(it.readText()) }.map { it.name }
        assertEquals("pass ScreenTimeProvider.UNTIL_NOW instead", emptyList<String>(), offenders)
    }

    private companion object {
        const val SITTING_MS = 121_000L
        const val LATER_MS = 5L
    }
}
