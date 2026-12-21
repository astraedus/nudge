package com.astraedus.nudge.ui.screens.stats

import android.graphics.drawable.Drawable
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.astraedus.nudge.data.db.entity.UsageEvent
import com.astraedus.nudge.data.repository.InstalledAppsRepository
import com.astraedus.nudge.data.repository.UsageHistoryRepository
import com.astraedus.nudge.data.repository.UsageRepository
import com.astraedus.nudge.di.IoDispatcher
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.usage.UsageArchivePlan
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class HistoryAppRow(val packageName: String, val label: UiText, val icon: Drawable?, val ms: Long)

@Immutable
data class UsageHistoryUiState(
    val isLoading: Boolean = true,
    val history: UsageHistory = UsageHistory(),
    val apps: List<HistoryAppRow> = emptyList(),
    /** The bar the readouts describe, or null for the whole window. */
    val selectedBucket: Int? = null
)

/**
 * Backs Usage Stats → History. Reads the widest window (a year) once; the range toggle re-cuts
 * what is in memory, as the insight screens do, so flipping it never touches Room or the platform.
 */
@HiltViewModel
class UsageHistoryViewModel internal constructor(
    private val historyRepository: UsageHistoryRepository,
    private val usageRepository: UsageRepository,
    private val installedAppsRepository: InstalledAppsRepository,
    private val calculator: UsageHistoryCalculator,
    private val insights: InsightsCalculator,
    private val ioDispatcher: CoroutineDispatcher,
    clock: () -> Long,
    private val zone: ZoneId
) : ViewModel() {

    /** Hilt's constructor: the real wall clock and zone. Tests use the primary one. */
    @Inject
    constructor(
        historyRepository: UsageHistoryRepository,
        usageRepository: UsageRepository,
        installedAppsRepository: InstalledAppsRepository,
        calculator: UsageHistoryCalculator,
        insights: InsightsCalculator,
        @IoDispatcher ioDispatcher: CoroutineDispatcher
    ) : this(
        historyRepository, usageRepository, installedAppsRepository, calculator, insights, ioDispatcher,
        System::currentTimeMillis, ZoneId.systemDefault()
    )

    private val _uiState = MutableStateFlow(UsageHistoryUiState())
    val uiState: StateFlow<UsageHistoryUiState> = _uiState.asStateFlow()

    private val nowMs: Long = clock()
    private var screenRows: List<UsageArchivePlan.Row> = emptyList()
    private var events: List<UsageEvent> = emptyList()

    init {
        viewModelScope.launch {
            val sinceMs = calculator.rangeStartMs(nowMs, zone, HistoryRange.YEAR)
            withContext(ioDispatcher) {
                // Opening the screen is also a chance to store finished days: on the first open
                // after the update this is what fills in the days the platform still holds.
                runCatching { historyRepository.archiveFinishedDays() }
                screenRows = historyRepository.since(sinceMs)
            }
            events = usageRepository.getEventsSince(sinceMs).first()
            show(_uiState.value.history.range)
        }
    }

    fun selectRange(range: HistoryRange) {
        if (range == _uiState.value.history.range && !_uiState.value.isLoading) return
        viewModelScope.launch { show(range) }
    }

    /** Tapping the selected bar again goes back to the whole window. */
    fun selectBucket(index: Int) {
        _uiState.value = _uiState.value.let { it.copy(selectedBucket = if (it.selectedBucket == index) null else index) }
    }

    private suspend fun show(range: HistoryRange) {
        val history = withContext(ioDispatcher) { calculator.build(screenRows, events, range, nowMs, zone) }
        val apps = history.topApps.map { app ->
            HistoryAppRow(
                packageName = app.packageName,
                label = insights.appDisplayLabel(app.packageName, installedAppsRepository.resolveAppName(app.packageName)),
                icon = installedAppsRepository.resolveIcon(app.packageName),
                ms = app.ms
            )
        }
        _uiState.value = UsageHistoryUiState(isLoading = false, history = history, apps = apps, selectedBucket = null)
    }
}
