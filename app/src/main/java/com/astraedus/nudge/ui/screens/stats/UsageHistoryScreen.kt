package com.astraedus.nudge.ui.screens.stats

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.DurationPrecision
import com.astraedus.nudge.domain.text.compactDuration
import com.astraedus.nudge.ui.components.ProportionalBar
import com.astraedus.nudge.ui.screens.stats.charts.HistoryBarChart
import com.astraedus.nudge.ui.text.asString
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Usage Stats → History: screen time, block screens and walk-aways over 30 days, 6 months or a
 * year. One range toggle and one selected bar drive both charts, so the two cards always describe
 * the same stretch of time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsageHistoryScreen(
    viewModel: UsageHistoryViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToAppDetail: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    UsageHistoryContent(
        state = state,
        onNavigateBack = onNavigateBack,
        onSelectRange = viewModel::selectRange,
        onSelectBucket = viewModel::selectBucket,
        onNavigateToAppDetail = onNavigateToAppDetail
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsageHistoryContent(
    state: UsageHistoryUiState,
    onNavigateBack: () -> Unit,
    onSelectRange: (HistoryRange) -> Unit,
    onSelectBucket: (Int) -> Unit,
    onNavigateToAppDetail: (String) -> Unit
) {
    val history = state.history
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
    val selected = state.selectedBucket?.let { history.buckets.getOrNull(it) }
    val axis = remember(history, locale) { UsageHistoryText.axisLabels(history.buckets, history.range, locale) }
    // What the numbers describe: the tapped bar, or a hint that bars can be tapped.
    val scope = selected?.let { UsageHistoryText.bucketLabel(it, history.range, locale).asString() }
        ?: stringResource(R.string.history_tap_a_bar)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val options = HistoryRange.entries
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp)
                ) {
                    options.forEachIndexed { index, range ->
                        SegmentedButton(
                            selected = range == history.range,
                            onClick = { onSelectRange(range) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size)
                        ) { Text(stringResource(range.labelRes)) }
                    }
                }
            }

            if (state.isLoading) return@LazyColumn

            item {
                val title = stringResource(R.string.stats_section_screen_time)
                InsightSection(title = title, subtitle = scope) {
                    if (history.screenTotalMs == 0L) {
                        InsightEmptyState(stringResource(R.string.history_screen_empty))
                    } else {
                        val shownMs = selected?.screenMs ?: history.screenTotalMs
                        val headline = compactDuration(shownMs, DurationPrecision.SECONDS_UNDER_A_MINUTE).asString()
                        Text(
                            headline,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (selected == null) {
                            Text(
                                stringResource(
                                    R.string.history_daily_average,
                                    compactDuration(history.dailyAverageMs, DurationPrecision.SECONDS_UNDER_A_MINUTE).asString()
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        HistoryBarChart(
                            values = history.buckets.map { it.screenMs.toFloat() },
                            axisLabels = axis,
                            description = stringResource(R.string.history_chart_description, title, headline),
                            selectedIndex = state.selectedBucket,
                            onSelect = onSelectBucket,
                            centerLabels = history.range == HistoryRange.YEAR,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                        val since = history.screenSince
                        if (history.screenIsPartial && since != null) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                stringResource(
                                    R.string.history_screen_since,
                                    UsageHistoryText.dayMonth(since, locale).asString()
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                val title = stringResource(R.string.history_blocks_title)
                InsightSection(title = title, subtitle = scope) {
                    if (history.attempts == 0) {
                        InsightEmptyState(stringResource(R.string.chart_no_blocks_period))
                    } else {
                        val attempts = selected?.attempts ?: history.attempts
                        val walkAways = selected?.walkAways ?: history.walkAways
                        val percent = (InsightsCalculator.ratio(walkAways, attempts) * 100f).roundToInt()
                        val blockedColor = MaterialTheme.colorScheme.primary
                        val walkedColor = MaterialTheme.colorScheme.tertiary
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(24.dp)
                        ) {
                            HistoryStat(stringResource(R.string.chart_legend_blocked), "%,d".format(locale, attempts), blockedColor)
                            HistoryStat(
                                stringResource(R.string.chart_legend_walked_away),
                                "%,d".format(locale, walkAways),
                                walkedColor
                            )
                            HistoryStat(
                                stringResource(R.string.history_walk_away_rate),
                                stringResource(R.string.insights_percent, percent),
                                null
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        HistoryBarChart(
                            values = history.buckets.map { it.attempts.toFloat() },
                            inner = history.buckets.map { it.walkAways.toFloat() },
                            axisLabels = axis,
                            description = stringResource(
                                R.string.history_chart_description,
                                title,
                                stringResource(R.string.insights_percent, percent)
                            ),
                            selectedIndex = state.selectedBucket,
                            onSelect = onSelectBucket,
                            barColor = blockedColor,
                            innerColor = walkedColor,
                            centerLabels = history.range == HistoryRange.YEAR,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }
            }

            if (state.apps.isNotEmpty()) {
                item {
                    InsightSection(
                        title = stringResource(R.string.history_apps_title),
                        subtitle = stringResource(history.range.labelRes)
                    ) {
                        val top = state.apps.first().ms.coerceAtLeast(1L)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            state.apps.forEach { app ->
                                HistoryAppRowItem(app, top, onClick = { onNavigateToAppDetail(app.packageName) })
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

/** One number with its name under it; the dot ties it to its colour in the chart below. */
@Composable
private fun HistoryStat(label: String, value: String, dot: Color?) {
    Column {
        Text(
            value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (dot != null) Box(Modifier.size(8.dp).background(dot, CircleShape))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HistoryAppRowItem(app: HistoryAppRow, topMs: Long, onClick: () -> Unit) {
    val label = app.label.asString()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.stats_entry_open, label), role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val icon = app.icon
        if (icon != null) {
            val bitmap = remember(icon) { icon.toBitmap(64, 64).asImageBitmap() }
            Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.size(32.dp))
        } else {
            Spacer(Modifier.size(32.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    compactDuration(app.ms, DurationPrecision.SECONDS_UNDER_A_MINUTE).asString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ProportionalBar(fraction = app.ms.toFloat() / topMs, modifier = Modifier.fillMaxWidth())
        }
    }
}
