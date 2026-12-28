package com.astraedus.nudge.ui.trust

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.trust.TrustLimits
import com.astraedus.nudge.domain.trust.TrustStart
import com.astraedus.nudge.domain.trust.TrustStartMode
import com.astraedus.nudge.ui.components.AppPicker
import com.astraedus.nudge.ui.components.CustomTimeDialog
import com.astraedus.nudge.ui.components.StrictModeChallengeHost
import com.astraedus.nudge.ui.components.rule.WaitTimeChips
import com.astraedus.nudge.ui.overlay.TrustDoneActivity
import com.astraedus.nudge.ui.screens.nuke.NukeCustomDurationDialog
import com.astraedus.nudge.ui.text.asString

/** Override: starts a timed session, or shows the one that is running (#261). */
@Composable
fun TrustStartScreen(
    viewModel: TrustStartViewModel,
    onNavigateBack: () -> Unit,
    onOpenReceipts: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val running by viewModel.running.collectAsStateWithLifecycle()
    val enabled by viewModel.enabled.collectAsStateWithLifecycle()
    val howToStart by viewModel.howToStart.collectAsStateWithLifecycle()
    val askFirst by viewModel.askFirst.collectAsStateWithLifecycle()
    val challenge by viewModel.challenge.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var waiting by remember { mutableStateOf(false) }

    StrictModeChallengeHost(
        challenge = challenge,
        onVerify = viewModel::verifyChallenge,
        onCancel = viewModel::cancelChallenge
    )

    val wait = howToStart
    if (waiting && wait != null && running == null) {
        TrustStartWait(
            start = wait,
            reason = viewModel.reason,
            askFirst = askFirst,
            onComplete = {
                waiting = false
                viewModel.start()
            },
            onCancel = { waiting = false }
        )
        return
    }

    if (state.showPicker) {
        AppPicker(
            apps = state.pickerApps,
            initiallySelected = state.apps.mapTo(LinkedHashSet()) { it.packageName },
            onDone = viewModel::applyPicked,
            onDismiss = viewModel::dismissPicker
        )
    }

    TrustStartContent(
        state = state,
        reason = viewModel.reason,
        running = running,
        enabled = enabled,
        howToStart = howToStart,
        onNavigateBack = onNavigateBack,
        onOpenReceipts = onOpenReceipts,
        onOpenSettings = onOpenSettings,
        onReasonChange = viewModel::editReason,
        onLengthChange = viewModel::setLength,
        onRemindChange = viewModel::setRemind,
        onOpenFeaturesChange = viewModel::setOpenFeatures,
        onAddApps = viewModel::openPicker,
        onRemoveApp = viewModel::removeApp,
        onHowToStartChange = viewModel::setHowToStart,
        onStart = {
            when (howToStart?.mode) {
                TrustStartMode.DELAY, TrustStartMode.BREATHING -> waiting = true
                TrustStartMode.HOLD, TrustStartMode.INSTANT -> viewModel.start()
                null -> Unit
            }
        },
        onEnd = { id -> context.startActivity(TrustDoneActivity.intent(context, id, fromNudge = true)) }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrustStartContent(
    state: TrustStartState,
    reason: String,
    running: TrustRunningState?,
    /** The switch in Settings, or null while it is being read. */
    enabled: Boolean?,
    /** How it starts, or null while it is being read. */
    howToStart: TrustStart?,
    onNavigateBack: () -> Unit,
    onOpenReceipts: () -> Unit,
    onOpenSettings: () -> Unit,
    onReasonChange: (String) -> Unit,
    onLengthChange: (Int) -> Unit,
    onRemindChange: (Int) -> Unit,
    onOpenFeaturesChange: (Boolean) -> Unit,
    onAddApps: () -> Unit,
    onRemoveApp: (String) -> Unit,
    onHowToStartChange: (TrustStart) -> Unit,
    /** The hold is done, or Start was tapped. */
    onStart: () -> Unit,
    onEnd: (Long) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.trust_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    TextButton(onClick = onOpenReceipts) { Text(stringResource(R.string.receipts_title)) }
                }
            )
        },
        bottomBar = {
            if (running == null) {
                if (enabled == true && howToStart != null) {
                    val ready = state.apps.isNotEmpty() && reason.isNotBlank()
                    val buttonModifier = Modifier.imePadding().navigationBarsPadding().padding(16.dp)
                    if (howToStart.mode == TrustStartMode.HOLD) {
                        HoldToStartButton(howToStart.seconds, ready, onHeld = onStart, modifier = buttonModifier)
                    } else {
                        Button(
                            onClick = onStart,
                            enabled = ready,
                            modifier = buttonModifier.fillMaxWidth().height(BUTTON_HEIGHT)
                        ) { Text(stringResource(R.string.trust_start_now)) }
                    }
                }
            } else {
                Button(
                    onClick = { onEnd(running.sessionId) },
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).height(BUTTON_HEIGHT)
                ) { Text(stringResource(R.string.trust_im_done)) }
            }
        }
    ) { padding ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
        if (running != null) {
            RunningSession(running, modifier)
        } else if (enabled == false) {
            SwitchedOff(onOpenSettings, modifier)
        } else if (enabled == true && howToStart != null && !state.isLoading) {
            StartForm(
                state = state,
                reason = reason,
                howToStart = howToStart,
                onReasonChange = onReasonChange,
                onLengthChange = onLengthChange,
                onRemindChange = onRemindChange,
                onOpenFeaturesChange = onOpenFeaturesChange,
                onAddApps = onAddApps,
                onRemoveApp = onRemoveApp,
                onHowToStartChange = onHowToStartChange,
                onOpenSettings = onOpenSettings,
                modifier = modifier
            )
        }
    }
}

@Composable
private fun SwitchedOff(onOpenSettings: () -> Unit, modifier: Modifier) {
    Column(modifier) {
        Spacer(Modifier.height(8.dp))
        Hint(stringResource(R.string.trust_switched_off))
        OpenSettingsButton(onOpenSettings)
    }
}

@Composable
private fun OpenSettingsButton(onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(0.dp)) {
        Text(stringResource(R.string.trust_open_settings))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StartForm(
    state: TrustStartState,
    reason: String,
    howToStart: TrustStart,
    onReasonChange: (String) -> Unit,
    onLengthChange: (Int) -> Unit,
    onRemindChange: (Int) -> Unit,
    onOpenFeaturesChange: (Boolean) -> Unit,
    onAddApps: () -> Unit,
    onRemoveApp: (String) -> Unit,
    onHowToStartChange: (TrustStart) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier
) {
    var customLength by rememberSaveable { mutableStateOf(false) }
    var customRemind by rememberSaveable { mutableStateOf(false) }

    Column(modifier) {
        SectionLabel(stringResource(R.string.trust_apps_label), first = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.apps.forEach { app -> AppChip(app, onRemove = { onRemoveApp(app.packageName) }) }
            TextButton(onClick = onAddApps, modifier = Modifier.align(Alignment.CenterVertically)) { Text(stringResource(R.string.trust_add_apps)) }
        }
        if (state.nuked.isNotEmpty()) {
            Hint(stringResource(R.string.trust_nuke_note, joinedNames(state.nuked.map { it.label })))
        }

        SectionLabel(stringResource(R.string.trust_reason_label))
        val reasonLabel = stringResource(R.string.trust_reason_label)
        OutlinedTextField(
            value = reason,
            onValueChange = onReasonChange,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Done
            ),
            maxLines = 3,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = reasonLabel }
        )

        SectionLabel(stringResource(R.string.trust_length_label))
        MinuteChips(
            choices = TrustLimits.LENGTH_CHOICES_MINUTES,
            selected = state.lengthMinutes,
            onSelect = onLengthChange,
            onCustom = { customLength = true }
        )

        SectionLabel(stringResource(R.string.trust_remind_label))
        if (TrustLimits.isLong(state.lengthMinutes)) {
            Hint(stringResource(R.string.trust_remind_long))
        } else {
            MinuteChips(
                choices = TrustLimits.REMIND_CHOICES_MINUTES,
                selected = state.remindMinutes,
                onSelect = onRemindChange,
                onCustom = { customRemind = true }
            )
        }

        if (state.features.isNotEmpty()) {
            val names = TrustCopy.featureNames(state.features).asString()
            Row(
                modifier = Modifier
                    .padding(top = 16.dp)
                    .fillMaxWidth()
                    .toggleable(state.openFeatures, role = Role.Switch, onValueChange = onOpenFeaturesChange)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.trust_features_title, names), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.trust_features_subtitle, names),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(16.dp))
                Switch(checked = state.openFeatures, onCheckedChange = null)
            }
        }

        SectionLabel(stringResource(R.string.trust_start_how_label))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TrustStartMode.entries.forEach { mode ->
                FilterChip(
                    selected = mode == howToStart.mode,
                    onClick = { onHowToStartChange(howToStart.copy(mode = mode)) },
                    label = { Text(stringResource(mode.labelRes)) }
                )
            }
        }
        if (howToStart.mode != TrustStartMode.INSTANT) {
            WaitTimeChips(
                seconds = howToStart.seconds,
                onSelect = { onHowToStartChange(howToStart.copy(seconds = it)) },
                customDialogTitle = stringResource(R.string.component_custom_wait_title)
            )
        }

        Spacer(Modifier.height(24.dp))
        Hint(stringResource(R.string.trust_habit_note))
        OpenSettingsButton(onOpenSettings)
        Spacer(Modifier.height(16.dp))
    }

    if (customLength) {
        NukeCustomDurationDialog(
            choiceMinutes = state.lengthMinutes,
            onSet = {
                customLength = false
                onLengthChange(it)
            },
            onDismiss = { customLength = false },
            titleRes = R.string.trust_length_label,
            boundRes = R.string.trust_length_bound,
            maxMinutes = TrustLimits.MAX_LENGTH_MINUTES
        )
    }
    if (customRemind) {
        CustomTimeDialog(
            title = stringResource(R.string.trust_remind_label),
            unit = stringResource(R.string.component_custom_time_unit_minutes),
            currentValue = state.remindMinutes,
            min = TrustLimits.MIN_REMIND_MINUTES,
            max = TrustLimits.MAX_REMIND_MINUTES,
            onConfirm = {
                customRemind = false
                onRemindChange(it)
            },
            onDismiss = { customRemind = false }
        )
    }
}

@Composable
private fun RunningSession(running: TrustRunningState, modifier: Modifier) {
    Column(modifier) {
        Spacer(Modifier.height(8.dp))
        ReasonHeader(running.reason, running.leftMs)
        Spacer(Modifier.height(20.dp))
        SectionLabel(stringResource(R.string.trust_apps_open), first = true)
        running.apps.forEach { app ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                TrustAppIcon(app, 28.dp)
                Spacer(Modifier.width(12.dp))
                Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (running.notes.isNotEmpty()) {
            SectionLabel(stringResource(R.string.trust_so_far))
            NoteBullets(running.notes)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppChip(app: TrustApp, onRemove: () -> Unit) {
    val remove = stringResource(R.string.trust_remove_app, app.label)
    InputChip(
        selected = true,
        onClick = onRemove,
        label = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        avatar = { TrustAppIcon(app, 24.dp) },
        trailingIcon = { Icon(Icons.Default.Close, contentDescription = remove, modifier = Modifier.size(16.dp)) }
    )
}

/** The presets and a "Custom" chip, which carries the length once it is not a preset. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MinuteChips(choices: List<Int>, selected: Int, onSelect: (Int) -> Unit, onCustom: () -> Unit) {
    val isCustom = selected !in choices
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { minutes ->
            FilterChip(
                selected = minutes == selected,
                onClick = { onSelect(minutes) },
                label = { Text(TrustCopy.lengthLabel(minutes).asString()) }
            )
        }
        FilterChip(
            selected = isCustom,
            onClick = onCustom,
            label = { Text(if (isCustom) TrustCopy.lengthLabel(selected).asString() else stringResource(R.string.common_custom)) }
        )
    }
}

@Composable
internal fun SectionLabel(text: String, first: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(PaddingValues(top = if (first) 8.dp else 20.dp, bottom = 8.dp))
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private val TrustStartMode.labelRes: Int
    get() = when (this) {
        TrustStartMode.HOLD -> R.string.block_mode_hold
        TrustStartMode.DELAY -> R.string.block_mode_delay
        TrustStartMode.BREATHING -> R.string.block_mode_breathing
        TrustStartMode.INSTANT -> R.string.trust_start_instant
    }

internal val BUTTON_HEIGHT = 52.dp
