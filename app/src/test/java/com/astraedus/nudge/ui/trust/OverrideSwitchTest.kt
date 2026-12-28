package com.astraedus.nudge.ui.trust

import android.content.Context
import com.astraedus.nudge.MainDispatcherRule
import com.astraedus.nudge.domain.engine.FirstUnlockState
import com.astraedus.nudge.domain.engine.ScheduleEvaluator
import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.domain.trust.TrustRequest
import com.astraedus.nudge.domain.trust.TrustStart
import com.astraedus.nudge.domain.trust.TrustStartMode
import com.astraedus.nudge.testing.FakeInstalledAppsRepository
import com.astraedus.nudge.testing.FakeNudgePreferences
import com.astraedus.nudge.testing.FakeNukeClock
import com.astraedus.nudge.testing.FakeRuleDatabase
import com.astraedus.nudge.testing.FakeUsageRepository
import com.astraedus.nudge.testing.noTrustSessions
import com.astraedus.nudge.ui.screens.home.HomeChartsBuilder
import com.astraedus.nudge.ui.screens.home.HomeViewModel
import com.astraedus.nudge.ui.screens.settings.OverrideSettingsViewModel
import com.astraedus.nudge.ui.screens.stats.InsightsCalculator
import com.astraedus.nudge.ui.screens.stats.StatsCalculator
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val TWITTER = "com.twitter.android"

/**
 * L1 over the real view models: Override is on by default, and off means off everywhere. Nothing can
 * be started, a running session is over, and Home stops offering it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OverrideSwitchTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(dispatcher)

    private val preferences = FakeNudgePreferences()
    private val sessions = noTrustSessions(dispatcher)

    private val request = TrustRequest.of("Message people", listOf(TWITTER), 60, 25, openFeatures = false)!!

    private fun settings() = OverrideSettingsViewModel(preferences, sessions)

    private fun startScreen() = TrustStartViewModel(
        sessions = sessions,
        installedAppsRepository = FakeInstalledAppsRepository(),
        essentialApps = mockk(relaxed = true),
        evaluateBlock = mockk(relaxed = true) { coEvery { blockedFeaturesIn(any()) } returns emptySet() },
        preferences = preferences,
        resolver = mockk {
            coEvery { resolve(any()) } answers { firstArg<List<String>>().map { TrustApp(it, it, null) } }
        },
        ioDispatcher = dispatcher
    )

    private fun TestScope.home(): HomeViewModel {
        val timeTracker = TimeTracker()
        val vm = HomeViewModel(
            context = mockk<Context>(relaxed = true),
            nudgePreferences = preferences,
            usageRepository = FakeUsageRepository(),
            blockRuleRepository = FakeRuleDatabase().repository,
            screenTimeProvider = mockk(relaxed = true),
            timeTracker = timeTracker,
            homeChartsBuilder = HomeChartsBuilder(StatsCalculator(timeTracker)),
            installedAppsRepository = FakeInstalledAppsRepository(),
            insightsCalculator = InsightsCalculator(),
            essentialApps = mockk(relaxed = true),
            scheduleEvaluator = ScheduleEvaluator(FirstUnlockState.NONE),
            nukeClock = FakeNukeClock(),
            trustSessions = sessions,
            ioDispatcher = dispatcher
        )
        backgroundScope.launch(dispatcher) { vm.trust.collect {} }
        return vm
    }

    private fun TrustStartViewModel.fillIn() {
        applyPicked(setOf(TWITTER))
        editReason("Message people")
    }

    @Test
    fun `it is on until somebody turns it off`() = runTest(dispatcher) {
        assertTrue(preferences.overrideEnabled.first())
        assertEquals(TrustHome.Idle, home().trust.value)
    }

    @Test
    fun `a held button starts a session, with Strict Mode on too`() = runTest(dispatcher) {
        preferences.setStrictModeEnabled(true)
        startScreen().run { fillIn(); start() }
        assertNotNull(sessions.running())
    }

    @Test
    fun `off, a held button starts nothing`() = runTest(dispatcher) {
        val screen = startScreen().apply { fillIn() }
        settings().setEnabled(false)
        screen.start()
        assertNull(sessions.running())
    }

    @Test
    fun `turning it off ends the session that is running`() = runTest(dispatcher) {
        sessions.start(request)
        assertNotNull(sessions.grantFor(TWITTER))
        settings().setEnabled(false)
        assertNull(sessions.running())
        assertNull("the rules are back at once", sessions.grantFor(TWITTER))
    }

    @Test
    fun `off, Home offers nothing but still asks about the session that ended`() = runTest(dispatcher) {
        val home = home()
        settings().setEnabled(false)
        assertEquals(TrustHome.Off, home.trust.value)

        settings().setEnabled(true)
        sessions.start(request)
        assertTrue(home.trust.value is TrustHome.Running)
        settings().setEnabled(false)
        assertTrue(home.trust.value is TrustHome.Unanswered)
    }

    @Test
    fun `it starts with a 30 second hold until somebody changes that`() = runTest(dispatcher) {
        assertEquals(TrustStart(TrustStartMode.HOLD, 30), preferences.overrideStart.first())
        startScreen().setHowToStart(TrustStart(TrustStartMode.DELAY, 45))
        assertEquals(TrustStart(TrustStartMode.DELAY, 45), preferences.overrideStart.first())
    }

    @Test
    fun `without Strict Mode any start can be chosen at once`() = runTest(dispatcher) {
        val screen = startScreen()
        screen.setHowToStart(TrustStart(TrustStartMode.INSTANT, 30))
        assertNull(screen.challenge.value)
        assertEquals(TrustStartMode.INSTANT, preferences.overrideStart.first().mode)
    }

    @Test
    fun `with Strict Mode an easier start needs the code, a harder one does not`() = runTest(dispatcher) {
        preferences.setStrictModeEnabled(true)
        val screen = startScreen()
        val easier = TrustStart(TrustStartMode.HOLD, 5)

        screen.setHowToStart(easier)
        assertEquals("nothing changes before the code", TrustStart.DEFAULT, preferences.overrideStart.first())
        screen.verifyChallenge("wrong")
        assertEquals(TrustStart.DEFAULT, preferences.overrideStart.first())
        screen.cancelChallenge()
        assertNull(screen.challenge.value)
        assertEquals(TrustStart.DEFAULT, preferences.overrideStart.first())

        screen.setHowToStart(easier)
        screen.verifyChallenge(screen.challenge.value!!.target)
        assertEquals(easier, preferences.overrideStart.first())

        val harder = TrustStart(TrustStartMode.DELAY, 60)
        screen.setHowToStart(harder)
        assertNull(screen.challenge.value)
        assertEquals(harder, preferences.overrideStart.first())
    }

    @Test
    fun `with Strict Mode turning Nudge off needs the code, turning it on does not`() = runTest(dispatcher) {
        preferences.setStrictModeEnabled(true)
        val home = home()
        home.turnOff()
        assertTrue(preferences.isGlobalEnabled.first())
        home.verifyChallenge(home.challenge.value!!.target)
        assertFalse(preferences.isGlobalEnabled.first())
        home.turnOn()
        assertTrue(preferences.isGlobalEnabled.first())
    }
}
