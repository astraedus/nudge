package com.astraedus.nudge.ui.screens.stats

import com.astraedus.nudge.MainDispatcherRule
import com.astraedus.nudge.data.db.dao.DailyAppUsageDao
import com.astraedus.nudge.data.db.entity.DailyAppUsage
import com.astraedus.nudge.data.repository.UsageHistoryRepository
import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.domain.usage.WeeklyUsage
import com.astraedus.nudge.testing.FakeInstalledAppsRepository
import com.astraedus.nudge.testing.FakeUsageEventDao
import com.astraedus.nudge.testing.FakeUsageRepository
import com.astraedus.nudge.testing.aUsageEvent
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** The wiring the calculator tests cannot see: one load, ranges re-cut in memory, one selection. */
@OptIn(ExperimentalCoroutinesApi::class)
class UsageHistoryViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(dispatcher)

    private val timeTracker = TimeTracker()
    private val today = timeTracker.startOfToday()
    private val events = FakeUsageEventDao()
    private var platformReads = 0
    private var storeReads = 0

    private val dao = object : DailyAppUsageDao {
        val rows = ArrayList<DailyAppUsage>()
        override suspend fun insertIfAbsent(rows: List<DailyAppUsage>) { this.rows += rows }
        override suspend fun latestDayStart(): Long? = rows.maxOfOrNull { it.dayStart }
        override suspend fun earliestDayStart(): Long? = rows.minOfOrNull { it.dayStart }
        override suspend fun since(sinceDayStart: Long): List<DailyAppUsage> {
            storeReads++
            return rows.filter { it.dayStart >= sinceDayStart }
        }
    }

    /** The platform holds 40 minutes of "a" today and 20 yesterday. */
    private fun viewModel() = UsageHistoryViewModel(
        historyRepository = UsageHistoryRepository(dao, timeTracker) { last ->
            platformReads++
            val starts = (6 downTo 0).map { timeTracker.startOfDayDaysBefore(last, it) }
            val yesterday = timeTracker.startOfDayDaysBefore(today, 1)
            WeeklyUsage(
                starts,
                starts.map { s ->
                    when (s) {
                        today -> mapOf("a" to 40 * 60_000L)
                        yesterday -> mapOf("a" to 20 * 60_000L)
                        else -> emptyMap()
                    }
                }
            )
        },
        usageRepository = FakeUsageRepository(events = events),
        installedAppsRepository = FakeInstalledAppsRepository(),
        calculator = UsageHistoryCalculator(),
        insights = InsightsCalculator(),
        ioDispatcher = dispatcher,
        clock = { today + 15 * 3_600_000L },
        zone = ZoneId.systemDefault()
    )

    @Test
    fun `opening shows today and yesterday from the live week and the block history`() = runTest(dispatcher) {
        dao.rows += DailyAppUsage(timeTracker.startOfDayDaysBefore(today, 10), "b", 5 * 60_000L)
        events.insertAll(listOf(aUsageEvent("a", timestamp = today + 3_600_000L, wasBlocked = true)))

        val state = viewModel().uiState.first { !it.isLoading }

        assertEquals(HistoryRange.MONTH, state.history.range)
        assertEquals(65 * 60_000L, state.history.screenTotalMs)
        assertEquals(1, state.history.attempts)
        assertEquals(listOf("a", "b"), state.apps.map { it.packageName })
    }

    @Test
    fun `changing the range re-cuts what is loaded and reads nothing again`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.uiState.first { !it.isLoading }
        val platformBefore = platformReads
        val storeBefore = storeReads

        vm.selectRange(HistoryRange.YEAR)
        val state = vm.uiState.first { it.history.range == HistoryRange.YEAR }

        assertEquals(12, state.history.buckets.size)
        assertEquals(60 * 60_000L, state.history.screenTotalMs)
        assertEquals(platformBefore, platformReads)
        assertEquals(storeBefore, storeReads)
    }

    @Test
    fun `tapping a bar selects it, tapping it again clears it, and a new range clears it`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.uiState.first { !it.isLoading }

        vm.selectBucket(29)
        assertEquals(29, vm.uiState.value.selectedBucket)
        vm.selectBucket(29)
        assertNull(vm.uiState.value.selectedBucket)

        vm.selectBucket(3)
        vm.selectRange(HistoryRange.SIX_MONTHS)
        assertNull(vm.uiState.first { it.history.range == HistoryRange.SIX_MONTHS }.selectedBucket)
    }
}
