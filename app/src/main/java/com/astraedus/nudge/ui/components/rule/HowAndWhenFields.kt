package com.astraedus.nudge.ui.components.rule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.ui.components.blockModeDescription

/**
 * The How (the mode, and its wait when it has one) and When (all the time, days and times, first
 * unlock) block of a rule that covers many apps. The group editor and the All-apps editor both
 * draw it; each maps its own form onto these values.
 *
 * Minutes are minutes of the day. [afterWaitTime] is drawn between the wait time and "When"; the
 * group editor puts its daily limit there.
 */
@Composable
internal fun HowAndWhenFields(
    mode: BlockMode,
    onModeChange: (BlockMode) -> Unit,
    waitSeconds: Int,
    onWaitSecondsChange: (Int) -> Unit,
    kind: ScheduleKind,
    onKindChange: (ScheduleKind) -> Unit,
    days: Set<Int>,
    onDaysChange: (Set<Int>) -> Unit,
    startMinute: Int,
    onStartMinuteChange: (Int) -> Unit,
    endMinute: Int,
    onEndMinuteChange: (Int) -> Unit,
    firstUnlockMinutes: Int,
    onFirstUnlockMinutesChange: (Int) -> Unit,
    dayStartMinute: Int,
    startsAtNextUnlock: Boolean,
    onDayStartMinuteChange: (Int) -> Unit,
    extraWindows: List<ExtraWindowForm> = emptyList(),
    onExtraWindowChange: (index: Int, window: ExtraWindowForm) -> Unit = { _, _ -> },
    onRemoveExtraWindow: (index: Int) -> Unit = {},
    onAddWindow: () -> Unit = {},
    afterWaitTime: @Composable ColumnScope.() -> Unit = {}
) {
    var showDayStartDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Spacer(Modifier.height(0.dp))
        EditorSubsectionTitle(stringResource(R.string.component_how_title))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BlockModePicker(
                selected = mode,
                onSelect = onModeChange,
                compact = true
            )
            Text(
                blockModeDescription(mode, manyApps = true),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (showsWaitTime(mode)) {
            WaitTimeChips(
                seconds = waitSeconds,
                onSelect = onWaitSecondsChange,
                customDialogTitle = stringResource(R.string.component_custom_wait_title)
            )
        }
        afterWaitTime()

        Spacer(Modifier.height(0.dp))
        EditorSubsectionTitle(stringResource(R.string.component_when_title))
        WhenSection(
            kind = kind,
            onKindChange = onKindChange,
            days = days,
            onDaysChange = onDaysChange,
            startHour = startMinute / 60,
            startMinute = startMinute % 60,
            onStartTimeChange = { h, m -> onStartMinuteChange(h * 60 + m) },
            endHour = endMinute / 60,
            endMinute = endMinute % 60,
            onEndTimeChange = { h, m -> onEndMinuteChange(h * 60 + m) },
            firstUnlockMinutes = firstUnlockMinutes,
            onFirstUnlockMinutesChange = onFirstUnlockMinutesChange,
            dayStartMinute = dayStartMinute,
            onDayStartClick = { showDayStartDialog = true },
            startsAtNextUnlock = startsAtNextUnlock,
            extraWindows = extraWindows,
            onExtraWindowChange = onExtraWindowChange,
            onRemoveExtraWindow = onRemoveExtraWindow,
            onAddWindow = onAddWindow
        )
    }

    if (showDayStartDialog) {
        DayStartDialog(
            minute = dayStartMinute,
            onPick = onDayStartMinuteChange,
            onDismiss = { showDayStartDialog = false }
        )
    }
}

/** Which of the three schedule kinds a form with these two flags is showing. */
internal fun scheduleKindOf(scheduled: Boolean, firstUnlock: Boolean): ScheduleKind = when {
    firstUnlock -> ScheduleKind.FIRST_UNLOCK
    scheduled -> ScheduleKind.DAYS_TIMES
    else -> ScheduleKind.ALL_TIME
}
