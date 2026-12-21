package com.astraedus.nudge.ui.screens.recap

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.astraedus.nudge.data.repository.InstalledAppsRepository
import com.astraedus.nudge.data.repository.UsageRepository
import com.astraedus.nudge.di.IoDispatcher
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.ui.screens.stats.InsightsCalculator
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

/** A top app as the cards name it: the label the user knows, not the package. */
@Immutable
data class RecapAppRow(val label: UiText, val attempts: Int, val walkAways: Int)

@Immutable
data class RecapUiState(
    val isLoading: Boolean = true,
    val summary: RecapSummary = RecapSummary(year = 0),
    val topApps: List<RecapAppRow> = emptyList()
)

/**
 * Loads the year once. The recap is a look back, not a live dashboard: a block screen that fires
 * while it is open does not need to move a number on it, so this reads the rows a single time
 * instead of holding a Room subscription over a table with a year of history in it.
 */
@HiltViewModel
class RecapViewModel @Inject constructor(
    private val usageRepository: UsageRepository,
    private val installedAppsRepository: InstalledAppsRepository,
    private val calculator: RecapCalculator,
    private val insights: InsightsCalculator,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {

    private val _uiState = MutableStateFlow(RecapUiState())
    val uiState: StateFlow<RecapUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch { _uiState.value = load(System.currentTimeMillis(), ZoneId.systemDefault()) }
    }

    internal suspend fun load(nowMs: Long, zone: ZoneId): RecapUiState {
        val window = calculator.window(nowMs, zone)
        val events = usageRepository.getEventsSince(window.startMs).first()
        // A year of rows on a heavy phone is tens of thousands: bucket them off the main thread.
        val summary = withContext(ioDispatcher) { calculator.summarize(events, window, zone) }
        val topApps = summary.apps.take(TOP_APPS).map { app ->
            RecapAppRow(
                label = insights.appDisplayLabel(
                    app.packageName,
                    installedAppsRepository.resolveAppName(app.packageName)
                ),
                attempts = app.attempts,
                walkAways = app.walkAways
            )
        }
        return RecapUiState(isLoading = false, summary = summary, topApps = topApps)
    }

    companion object {
        const val TOP_APPS = 3
    }
}
