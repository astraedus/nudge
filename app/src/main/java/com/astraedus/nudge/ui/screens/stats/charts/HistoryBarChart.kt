package com.astraedus.nudge.ui.screens.stats.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The History screen's bar chart: 12 to 30 bars, an optional second series drawn inside each bar
 * (walk-aways inside block screens), sparse axis labels, and a controlled selection.
 *
 * It owns no selection state, for the reason `WeeklyBarChart` does not: the readout above the
 * chart and the highlighted bar must be one state, kept by the screen's view model. Layout and
 * hit-testing both go through [ChartGeometry], so a tap lands on the bar that is drawn.
 *
 * @param values one bar each; the tallest fills the height.
 * @param inner the part of each bar drawn in [innerColor] from the bottom, or null for none.
 * @param axisLabels one per bar, empty for a bar that gets no label.
 * @param centerLabels true when every bar has a one-letter label: each sits centred under its bar.
 */
@Composable
fun HistoryBarChart(
    values: List<Float>,
    axisLabels: List<String>,
    description: String,
    modifier: Modifier = Modifier,
    inner: List<Float>? = null,
    selectedIndex: Int? = null,
    onSelect: ((Int) -> Unit)? = null,
    barColor: Color = MaterialTheme.colorScheme.primary,
    innerColor: Color = MaterialTheme.colorScheme.tertiary,
    centerLabels: Boolean = false,
    chartHeight: Dp = 120.dp
) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val count = values.size
    val max = (values.maxOrNull() ?: 0f).coerceAtLeast(1f)
    val active = selectedIndex?.takeIf { it in values.indices }
    val currentOnSelect by rememberUpdatedState(onSelect)
    val spacing = if (count > DENSE_FROM) DENSE_SPACING else WIDE_SPACING

    Column(modifier.fillMaxWidth().semantics { contentDescription = description }) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .then(
                    if (onSelect == null) {
                        Modifier
                    } else {
                        Modifier.pointerInput(count) {
                            detectTapGestures { tap ->
                                val index = ChartGeometry.barIndexAt(tap.x, size.width.toFloat(), count, spacing.toPx())
                                if (index in 0 until count) currentOnSelect?.invoke(index)
                            }
                        }
                    }
                )
        ) {
            val spacingPx = spacing.toPx()
            val barWidth = ChartGeometry.barWidth(size.width, count, spacingPx)
            val radius = CornerRadius((barWidth / 2f).coerceAtMost(4.dp.toPx()))
            val floor = 2.dp.toPx()
            values.forEachIndexed { i, value ->
                val left = ChartGeometry.barLeft(i, size.width, count, spacingPx)
                val dim = active != null && active != i
                val alpha = if (dim) DIM_ALPHA else 1f
                if (value <= 0f) {
                    // An empty bucket still has a place on the axis: a short stub, not a gap.
                    drawRoundRect(track, Offset(left, size.height - floor), Size(barWidth, floor), radius)
                    return@forEachIndexed
                }
                val height = (size.height * (value / max)).coerceAtLeast(floor)
                drawRoundRect(
                    barColor.copy(alpha = alpha),
                    Offset(left, size.height - height),
                    Size(barWidth, height),
                    radius
                )
                val innerValue = inner?.getOrNull(i) ?: 0f
                if (innerValue > 0f) {
                    val innerHeight = (size.height * (innerValue / max)).coerceIn(floor, height)
                    drawRoundRect(
                        innerColor.copy(alpha = alpha),
                        Offset(left, size.height - innerHeight),
                        Size(barWidth, innerHeight),
                        radius
                    )
                }
            }
        }

        // Labels are placed by the same geometry as the bars. With 26 or 30 bars a label is wider
        // than its bar, so it starts at its bar's left edge and runs over the next ones; the
        // caller leaves enough empty labels between two for that.
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp).height(16.dp)) {
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.toPx() }
            val spacingPx = with(density) { spacing.toPx() }
            axisLabels.forEachIndexed { i, label ->
                if (label.isEmpty() || i >= count) return@forEachIndexed
                val left = with(density) { ChartGeometry.barLeft(i, widthPx, count, spacingPx).toDp() }
                val barWidth = with(density) { ChartGeometry.barWidth(widthPx, count, spacingPx).toDp() }
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = if (centerLabels) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.offset(x = left).then(if (centerLabels) Modifier.width(barWidth) else Modifier)
                )
            }
        }
    }
}

private const val DENSE_FROM = 14
private const val DIM_ALPHA = 0.4f
private val DENSE_SPACING = 3.dp
private val WIDE_SPACING = 6.dp
