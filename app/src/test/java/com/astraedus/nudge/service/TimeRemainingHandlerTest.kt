package com.astraedus.nudge.service

import com.astraedus.nudge.MainDispatcherRule
import com.astraedus.nudge.domain.health.GlobalEnabledProvider
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.usage.DailyBudget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TimeRemainingHandlerTest {

    private val testDispatcher = StandardTestDispatcher()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private lateinit var overlayManager: FakeOverlay
    private lateinit var budgets: FakeBudgets
    private lateinit var globalEnabledProvider: FakeGlobalEnabledProvider
    private lateinit var counterCache: CounterCacheRefresher
    private lateinit var passthroughManager: PassthroughManager
    private lateinit var testScope: TestScope
    private lateinit var handler: TimeRemainingHandler
    private val timeLimitExceededCalls = mutableListOf<Pair<String, Int>>()

    @Before
    fun setUp() {
        overlayManager = FakeOverlay()
        budgets = FakeBudgets()
        globalEnabledProvider = FakeGlobalEnabledProvider()
        counterCache = CounterCacheRefresher()
        passthroughManager = PassthroughManager()
        testScope = TestScope(testDispatcher)
        timeLimitExceededCalls.clear()

        handler = TimeRemainingHandler(
            timeRemainingOverlayManager = overlayManager,
            budgets = budgets,
            preferences = globalEnabledProvider,
            counterCache = counterCache,
            logger = NudgeLog.NoOp,
            serviceScope = testScope,
            onTimeLimitExceeded = { pkg, limit -> timeLimitExceededCalls.add(pkg to limit) }
        )
    }

    private fun enablePackage(
        packageName: String,
        showTimeRemaining: Boolean = true,
        dailyLimitMinutes: Int? = 60
    ) {
        kotlinx.coroutines.runBlocking {
            counterCache.forceRefresh {
                mapOf(
                    packageName to CounterCacheEntry(
                        showTimeRemaining = showTimeRemaining,
                        dailyLimitMinutes = dailyLimitMinutes
                    )
                )
            }
        }
    }

    // --- showIfNeeded ---

    @Test
    fun `showIfNeeded shows overlay when cache entry has showTimeRemaining and dailyLimit`() {
        enablePackage("com.example.app", showTimeRemaining = true, dailyLimitMinutes = 60)
        globalEnabledProvider.enabled = true

        handler.showIfNeeded("com.example.app")
        testScope.advanceUntilIdle()

        assertTrue(overlayManager.visible)
    }

    @Test
    fun `showIfNeeded does nothing when cache entry missing`() {
        handler.showIfNeeded("com.example.app")
        testScope.advanceUntilIdle()

        assertFalse(overlayManager.visible)
    }

    @Test
    fun `showIfNeeded does nothing when showTimeRemaining is false`() {
        enablePackage("com.example.app", showTimeRemaining = false, dailyLimitMinutes = 60)

        handler.showIfNeeded("com.example.app")
        testScope.advanceUntilIdle()

        assertFalse(overlayManager.visible)
    }

    @Test
    fun `showIfNeeded does nothing when dailyLimitMinutes is null`() {
        enablePackage("com.example.app", showTimeRemaining = true, dailyLimitMinutes = null)

        handler.showIfNeeded("com.example.app")
        testScope.advanceUntilIdle()

        assertFalse(overlayManager.visible)
    }

    @Test
    fun `showIfNeeded does nothing when global is disabled`() {
        enablePackage("com.example.app", showTimeRemaining = true, dailyLimitMinutes = 60)
        globalEnabledProvider.enabled = false

        handler.showIfNeeded("com.example.app")
        testScope.advanceUntilIdle()

        assertFalse(overlayManager.visible)
    }

    // --- maybeUpdate ---

    @Test
    fun `maybeUpdate respects 30s debounce`() {
        enablePackage("com.example.app", showTimeRemaining = true, dailyLimitMinutes = 60)
        budgets.foregroundTimeMs = 10 * 60 * 1000L // 10 min used

        // First call goes through
        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()
        assertEquals(1, overlayManager.updateCount)

        // Second call immediately after -- debounced
        budgets.foregroundTimeMs = 20 * 60 * 1000L
        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()
        assertEquals(1, overlayManager.updateCount) // unchanged
    }

    @Test
    fun `maybeUpdate does nothing when package not in cache`() {
        handler.maybeUpdate("com.example.nonexistent")
        testScope.advanceUntilIdle()

        assertEquals(0, overlayManager.updateCount)
    }

    @Test
    fun `maybeUpdate hides overlay when showTimeRemaining is false`() {
        enablePackage("com.example.app", showTimeRemaining = false, dailyLimitMinutes = 60)

        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()

        assertTrue(overlayManager.updateCalledWithNulls)
    }

    @Test
    fun `maybeUpdate hides overlay when dailyLimitMinutes is null`() {
        enablePackage("com.example.app", showTimeRemaining = true, dailyLimitMinutes = null)

        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()

        assertTrue(overlayManager.updateCalledWithNulls)
    }

    @Test
    fun `maybeUpdate calculates remaining time correctly`() {
        enablePackage("com.example.app", showTimeRemaining = true, dailyLimitMinutes = 60)
        budgets.foregroundTimeMs = 18 * 60 * 1000L // 18 min used -> 42 min remaining

        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()

        val expected = 42L * 60L * 1000L
        assertEquals(expected, overlayManager.lastRemainingMs)
        assertEquals(60, overlayManager.lastLimitMinutes)
    }

    @Test
    fun `maybeUpdate triggers time limit exceeded when usage exceeds limit`() {
        enablePackage("com.example.app", showTimeRemaining = true, dailyLimitMinutes = 30)
        budgets.foregroundTimeMs = 31 * 60 * 1000L // 31 min used, limit 30

        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()

        assertEquals(1, timeLimitExceededCalls.size)
        assertEquals("com.example.app" to 30, timeLimitExceededCalls[0])
        assertFalse(overlayManager.visible)
    }

    // --- maybeUpdate: a PLAIN daily limit (no readout) is still enforced, v1.18.4 ---
    //
    // The bug these rows pin: the readout's condition and the ENFORCEMENT's condition were the same
    // condition. `showTimeRemaining && dailyLimitMinutes != null` gated both, so a rule that only
    // set a budget was re-read by nothing on the clock, and the block landed on the user's next app
    // entry instead of when their budget ran out. Measured on the bench: 150s of continuous
    // foreground time on a 1-minute budget, one evaluation, no block.

    @Test
    fun `maybeUpdate hard-blocks a plain daily limit with no readout`() {
        enablePackage("com.example.app", showTimeRemaining = false, dailyLimitMinutes = 30)
        budgets.foregroundTimeMs = 31 * 60 * 1000L

        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()

        assertEquals(1, timeLimitExceededCalls.size)
        assertEquals("com.example.app" to 30, timeLimitExceededCalls[0])
    }

    /**
     * The counterfactual for the row above: enforcing without a readout must not START drawing one.
     *
     * The whole reason the two conditions were entangled is that this class is named after the
     * overlay. If enforcement pulled the overlay along with it, every user who set a budget would
     * get a floating number they never asked for.
     */
    @Test
    fun `enforcing a plain daily limit draws no readout`() {
        enablePackage("com.example.app", showTimeRemaining = false, dailyLimitMinutes = 30)
        budgets.foregroundTimeMs = 31 * 60 * 1000L

        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()

        assertEquals(1, timeLimitExceededCalls.size)
        assertEquals("the readout must never be drawn for a rule that did not ask for it", 0, overlayManager.updateCount)
        assertFalse(overlayManager.visible)
    }

    @Test
    fun `a plain daily limit with budget left blocks nothing`() {
        enablePackage("com.example.app", showTimeRemaining = false, dailyLimitMinutes = 60)
        budgets.foregroundTimeMs = 18 * 60 * 1000L

        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()

        assertTrue(timeLimitExceededCalls.isEmpty())
        assertEquals(0, overlayManager.updateCount)
    }

    @Test
    fun `no daily limit is never enforced, readout or not`() {
        // The clock can reach this for a package tracked only for a time-based auto-kick. Reading a
        // budget that does not exist must not invent one.
        listOf(true, false).forEach { showTimeRemaining ->
            timeLimitExceededCalls.clear()
            handler.resetDebounce()
            enablePackage("com.example.app", showTimeRemaining, dailyLimitMinutes = null)
            budgets.foregroundTimeMs = 99 * 60 * 1000L

            handler.maybeUpdate("com.example.app")
            testScope.advanceUntilIdle()

            assertTrue(
                "showTimeRemaining=$showTimeRemaining with no limit must enforce nothing",
                timeLimitExceededCalls.isEmpty()
            )
        }
    }

    /**
     * THE GRANT IS NOT THE CLOCK'S TO DROP (#192).
     *
     * A finished delay / hold / breathing grants passthrough, and passthrough suppresses the EVENT
     * path. The clock used to clear it on every tick past the budget, before anything decided
     * whether a block would go up. A spent budget does not always block what is on screen (a
     * browser's own rule blocks only its websites), so on a browser that revoked a finished website
     * delay every 30 seconds on a page nothing blocks. The grant is now dropped by the service's
     * `enforceExhaustedBudget`, right before the block it decides on
     * (`SpentBudgetBrowserContractTest`), so it still cannot outlive the budget.
     */
    @Test
    fun `a spent budget reports to the service and leaves the grant to the block`() {
        enablePackage("com.example.app", showTimeRemaining = false, dailyLimitMinutes = 30)
        budgets.foregroundTimeMs = 31 * 60 * 1000L
        passthroughManager.grant("com.example.app")

        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()

        assertEquals("the tick-path report is not suppressed by an active grant", 1, timeLimitExceededCalls.size)
        assertTrue(
            "the clock decides nothing, so it must not revoke the grant itself",
            passthroughManager.shouldSkipForegroundEvaluation("com.example.app")
        )
    }

    // --- #190: the budget is the one that applies to what is on screen ---

    /**
     * Instagram with a limit narrowed to Reels, on the Home feed: the app HAS a limit (its cache
     * entry says so, which is what keeps the clock running), but none applies to what is on screen.
     * Nothing counts down and nothing is enforced, however much time the whole app has had today.
     */
    @Test
    fun `no budget on screen enforces nothing and draws no readout`() {
        enablePackage("com.instagram.android", showTimeRemaining = true, dailyLimitMinutes = 20)
        budgets.onScreen = { null }

        handler.maybeUpdate("com.instagram.android")
        testScope.advanceUntilIdle()

        assertTrue(timeLimitExceededCalls.isEmpty())
        assertTrue("the readout is cleared, not left showing a stale number", overlayManager.updateCalledWithNulls)
        assertEquals(0, overlayManager.updateCount)
    }

    /** On Reels: the readout and the report carry the narrowed budget, not the app's whole time. */
    @Test
    fun `the budget on screen is what is drawn and what is enforced`() {
        enablePackage("com.instagram.android", showTimeRemaining = true, dailyLimitMinutes = 20)
        budgets.onScreen = { DailyBudget(limitMinutes = 20, remainingMs = 5 * 60_000L, surfaceOnly = true) }

        handler.maybeUpdate("com.instagram.android")
        testScope.advanceUntilIdle()

        assertEquals(5 * 60_000L, overlayManager.lastRemainingMs)
        assertEquals(20, overlayManager.lastLimitMinutes)
        assertTrue(timeLimitExceededCalls.isEmpty())

        handler.resetDebounce()
        budgets.onScreen = { DailyBudget(limitMinutes = 20, remainingMs = 0L, surfaceOnly = true) }
        handler.maybeUpdate("com.instagram.android")
        testScope.advanceUntilIdle()

        assertEquals(listOf("com.instagram.android" to 20), timeLimitExceededCalls)
    }

    @Test
    fun `a package with no limit never asks for a budget`() {
        enablePackage("com.example.app", showTimeRemaining = true, dailyLimitMinutes = null)

        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()

        assertTrue(budgets.asked.isEmpty())
    }

    // --- resetDebounce ---

    @Test
    fun `resetDebounce clears the debounce timer`() {
        enablePackage("com.example.app", showTimeRemaining = true, dailyLimitMinutes = 60)
        budgets.foregroundTimeMs = 10 * 60 * 1000L

        // First call
        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()
        assertEquals(1, overlayManager.updateCount)

        // Debounced
        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()
        assertEquals(1, overlayManager.updateCount)

        // Reset debounce
        handler.resetDebounce()

        // Now goes through
        handler.maybeUpdate("com.example.app")
        testScope.advanceUntilIdle()
        assertEquals(2, overlayManager.updateCount)
    }

    // --- hide ---

    @Test
    fun `hide delegates to overlay manager`() {
        overlayManager.visible = true
        handler.hide()
        assertFalse(overlayManager.visible)
    }

    // --- Test doubles ---

    private class FakeOverlay : TimeRemainingOverlayManagerApi {
        var visible = false
        var lastRemainingMs: Long? = null
        var lastLimitMinutes: Int? = null
        var updateCalledWithNulls = false
        var updateCount = 0

        override fun show() { visible = true }
        override fun hide() { visible = false }
        override fun isVisible(): Boolean = visible
        override fun updateTimeRemaining(remainingMs: Long?, limitMinutes: Int?) {
            if (remainingMs == null || limitMinutes == null || limitMinutes <= 0) {
                updateCalledWithNulls = true
                hide()
                return
            }
            updateCount++
            lastRemainingMs = remainingMs
            lastLimitMinutes = limitMinutes
        }
    }

    /**
     * The budget on screen, as `EvaluateBlockUseCase.budgetOnScreen` answers it: by default a
     * whole-app limit of the entry's minutes spent by [foregroundTimeMs]. [onScreen] replaces that
     * answer outright (null: no limit applies to what is on screen).
     */
    private inner class FakeBudgets : DailyBudgetSource {
        var foregroundTimeMs: Long = 0L
        var onScreen: ((String) -> DailyBudget?)? = null
        val asked = mutableListOf<String>()

        override suspend fun budgetFor(packageName: String): DailyBudget? {
            asked += packageName
            onScreen?.let { return it(packageName) }
            val limit = counterCache.getEntry(packageName)?.dailyLimitMinutes ?: return null
            return DailyBudget(
                limitMinutes = limit,
                remainingMs = (limit * 60_000L - foregroundTimeMs).coerceAtLeast(0L),
                surfaceOnly = false
            )
        }
    }

    private class FakeGlobalEnabledProvider : GlobalEnabledProvider {
        var enabled = true
        override val isGlobalEnabled: Flow<Boolean>
            get() = MutableStateFlow(enabled)
    }
}
