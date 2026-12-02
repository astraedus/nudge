package com.astraedus.nudge.ui.overlay

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign

/**
 * The countdown screens' "You've used Instagram for 1h 12m today" line (#202), under the app name,
 * in the same style as the "X left today" line beside it. [line] is
 * [OverlayBlockInfo.todayUsageLine]'s answer; null draws nothing, so a missing reading takes no room.
 */
@Composable
internal fun TodayUsageText(
    line: String?,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    if (line == null) return
    Text(
        text = line,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        textAlign = TextAlign.Center
    )
}
