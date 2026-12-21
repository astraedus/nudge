package com.astraedus.nudge.ui.screens.recap

import com.astraedus.nudge.MainDispatcherRule
import com.astraedus.nudge.testing.FakeInstalledAppsRepository
import com.astraedus.nudge.testing.FakeUsageEventDao
import com.astraedus.nudge.testing.FakeUsageRepository
import com.astraedus.nudge.testing.aUsageEvent
import com.astraedus.nudge.ui.screens.stats.InsightsCalculator
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/** The wiring the calculator tests cannot see: which rows the recap asks the table for. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecapViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(dispatcher)

    private val zone = ZoneId.of("Australia/Brisbane")
    private val events = FakeUsageEventDao()

    private fun at(year: Int, month: Int, day: Int, hour: Int): Long =
        LocalDateTime.of(year, month, day, hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun viewModel() = RecapViewModel(
        usageRepository = FakeUsageRepository(events = events),
        installedAppsRepository = FakeInstalledAppsRepository(),
        calculator = RecapCalculator(),
        insights = InsightsCalculator(),
        ioDispatcher = dispatcher
    )

    @Test
    fun `opened in january it reads last year and leaves this years rows out`() = runTest(dispatcher) {
        events.insertAll(
            (1..3).map { aUsageEvent("app.a", timestamp = at(2026, 11, it, 9), wasBlocked = true, blockMode = "DELAY") } +
                aUsageEvent("app.b", timestamp = at(2027, 1, 2, 9), wasBlocked = true, blockMode = "DELAY") +
                aUsageEvent("app.c", timestamp = at(2025, 12, 30, 9), wasBlocked = true, blockMode = "DELAY")
        )

        val state = viewModel().load(nowMs = at(2027, 1, 5, 10), zone = zone)

        assertFalse(state.isLoading)
        assertEquals(2026, state.summary.year)
        assertEquals(3, state.summary.attempts)
        assertEquals(listOf(3), state.topApps.map { it.attempts })
    }

    @Test
    fun `only the top three apps get a row and they keep their order`() = runTest(dispatcher) {
        val counts = listOf("app.a" to 5, "app.b" to 4, "app.c" to 3, "app.d" to 2)
        events.insertAll(counts.flatMap { (pkg, n) ->
            (1..n).map { aUsageEvent(pkg, timestamp = at(2026, 6, it, 9), wasBlocked = true, blockMode = "DELAY") }
        })

        val state = viewModel().load(nowMs = at(2026, 12, 21, 10), zone = zone)

        assertEquals(listOf(5, 4, 3), state.topApps.map { it.attempts })
        assertEquals(14, state.summary.attempts)
    }

    @Test
    fun `an empty history loads as an empty recap, not a spinner`() = runTest(dispatcher) {
        val state = viewModel().load(nowMs = at(2026, 12, 21, 10), zone = zone)
        assertFalse(state.isLoading)
        assertEquals(0, state.summary.attempts)
        assertFalse(state.summary.hasEnough)
    }
}
