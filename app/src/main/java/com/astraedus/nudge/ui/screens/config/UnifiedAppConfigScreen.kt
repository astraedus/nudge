package com.astraedus.nudge.ui.screens.config

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.ui.components.blockModeDescription
import com.astraedus.nudge.domain.model.FeatureMode
import com.astraedus.nudge.ui.components.DurationInput
import com.astraedus.nudge.ui.components.MinutesField
import com.astraedus.nudge.ui.components.StrictModeChallengeHost
import com.astraedus.nudge.ui.components.UsageReminderSection
import androidx.compose.ui.graphics.vector.ImageVector
import com.astraedus.nudge.ui.components.TonalIcon
import com.astraedus.nudge.ui.components.rule.AllAppsIcon
import com.astraedus.nudge.ui.components.rule.BlockModePicker
import com.astraedus.nudge.ui.components.rule.FirstUnlockFields
import com.astraedus.nudge.ui.components.rule.DailyLimitChips
import com.astraedus.nudge.ui.components.rule.DayStartDialog
import com.astraedus.nudge.ui.components.rule.InfoButton
import com.astraedus.nudge.ui.components.rule.MirrorCameraNote
import com.astraedus.nudge.ui.components.rule.rememberMirrorCameraAccess
import com.astraedus.nudge.ui.components.rule.shouldRequestCameraFor
import com.astraedus.nudge.ui.components.rule.ScheduleSection
import com.astraedus.nudge.ui.components.rule.WaitTimeChips
import com.astraedus.nudge.ui.hasGrayscalePermission
import com.astraedus.nudge.ui.text.asString
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UnifiedAppConfigScreen(
    viewModel: UnifiedAppConfigViewModel,
    onNavigateBack: () -> Unit,
    /** Opens a group that covers this app, from "Also covered by". */
    onOpenGroup: (Long) -> Unit,
    /** Opens an All apps rule that covers this app, from "Also covered by". */
    onOpenAllAppsRule: (Long) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val coveredBy by viewModel.coveredBy.collectAsStateWithLifecycle()
    val coveredByAllApps by viewModel.coveredByAllApps.collectAsStateWithLifecycle()
    val challenge by viewModel.challenge.collectAsStateWithLifecycle()
    val seenScreens by viewModel.seenScreens.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showDayStartDialog by remember { mutableStateOf(false) }
    val grayscaleNeedsSetup = stringResource(R.string.config_grayscale_needs_setup)

    LaunchedEffect(state.isSaved) {
        if (state.isSaved) onNavigateBack()
    }

    StrictModeChallengeHost(
        challenge = challenge,
        onVerify = viewModel::verifyChallenge,
        onCancel = viewModel::cancelChallenge
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(state.appName.ifEmpty { state.packageName })
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    TextButton(onClick = viewModel::save) {
                        Text(stringResource(R.string.common_save))
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Spacer(Modifier.height(8.dp))

            // ═══ MASTER TOGGLE ═══
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.allapps_enabled),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium
                )
                Switch(
                    checked = state.enabled,
                    onCheckedChange = viewModel::setEnabled
                )
            }

            if (coveredBy.isNotEmpty() || coveredByAllApps.isNotEmpty()) {
                AlsoCoveredBy(
                    groups = coveredBy,
                    allApps = coveredByAllApps,
                    onOpenGroup = onOpenGroup,
                    onOpenAllAppsRule = onOpenAllAppsRule
                )
            }

            HorizontalDivider()

            // ═══ ALWAYS ACTIVE ═══
            SectionHeader(stringResource(R.string.config_section_always_active))

            // Daily Time Limit
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            stringResource(R.string.config_daily_limit_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        // What the limit counts and blocks depends on the rest of the screen (#190).
                        InfoButton(state.dailyLimitInfo.asString())
                    }
                    Switch(
                        checked = state.dailyLimitEnabled,
                        onCheckedChange = viewModel::setDailyLimitEnabled
                    )
                }

                if (state.dailyLimitEnabled) {
                    DailyLimitChips(
                        minutes = state.dailyLimitMinutes,
                        onSelect = viewModel::setDailyLimitMinutes,
                        customDialogTitle = stringResource(R.string.config_daily_limit_custom_title)
                    )

                    // Show time remaining sub-toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                stringResource(R.string.config_show_time_remaining),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            InfoButton(stringResource(R.string.config_show_time_remaining_info))
                        }
                        Switch(
                            checked = state.showTimeRemaining,
                            onCheckedChange = viewModel::setShowTimeRemaining
                        )
                    }
                }
            }

            // Interaction counter
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        stringResource(R.string.config_interaction_counter),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    InfoButton(stringResource(R.string.config_interaction_counter_info))
                }
                Switch(
                    checked = state.showCounter,
                    onCheckedChange = viewModel::setShowCounter
                )
            }

            // Grayscale
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            stringResource(R.string.config_grayscale),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        InfoButton(stringResource(R.string.config_grayscale_info))
                    }
                    Text(
                        // Honest about the limitation rather than promising a setting that
                        // silently does nothing: grayscale rides inside a BlockDecision.Block, so
                        // with the app itself unblocked only a feature override can trigger it.
                        // See BlockMode.NONE.
                        if (state.blocksWholeApp) {
                            stringResource(R.string.config_grayscale_hint)
                        } else {
                            stringResource(R.string.config_grayscale_hint_features_only)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.grayscale,
                    onCheckedChange = { enabled ->
                        if (enabled && !hasGrayscalePermission(context)) {
                            scope.launch {
                                snackbarHostState.showSnackbar(grayscaleNeedsSetup)
                            }
                        } else {
                            viewModel.setGrayscale(enabled)
                        }
                    }
                )
            }

            // Web domain blocking
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            stringResource(R.string.config_block_on_web_too),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        InfoButton(stringResource(R.string.config_block_on_web_too_info))
                    }
                    Switch(
                        checked = state.webDomainEnabled,
                        onCheckedChange = viewModel::setWebDomainEnabled
                    )
                }

                if (state.webDomainEnabled) {
                    OutlinedTextField(
                        value = state.webDomains,
                        onValueChange = viewModel::setWebDomains,
                        label = { Text(stringResource(R.string.config_web_domains_label)) },
                        placeholder = { Text(stringResource(R.string.config_web_domains_placeholder)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = false,
                        maxLines = 3,
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        stringResource(R.string.config_web_subdomains_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Websites enforce independently of the app-level mode (issue #21). While the
                    // app itself is blocked they simply follow its mode; when it is not, there is
                    // no app-level mode to follow, so the website mode is chosen here instead of
                    // silently enforcing nothing (which is what used to happen).
                    if (state.blocksWholeApp) {
                        Text(
                            stringResource(R.string.config_web_same_mode),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            stringResource(R.string.config_web_block_mode_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        BlockModePicker(
                            selected = state.webBlockMode,
                            onSelect = viewModel::setWebBlockMode
                        )
                        Text(
                            stringResource(R.string.config_web_opens_normally, state.appName) + " " +
                                blockModeDescription(state.webBlockMode, manyApps = false),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            HorizontalDivider()

            // ═══ DEFAULT BEHAVIOR ═══
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SectionHeader(stringResource(R.string.config_section_default_behavior))
                InfoButton(stringResource(R.string.config_default_behavior_info))
            }

            // Whether the app itself is gated at all. Off => the app-level rule is BlockMode.NONE,
            // so the app opens freely and only the feature overrides below apply. This is the
            // switch that makes "block only Shorts, leave YouTube alone" expressible.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.config_block_whole_app), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (state.blocksWholeApp) {
                            stringResource(R.string.config_block_whole_app_on, state.appName)
                        } else if (state.hasFeatureRules) {
                            stringResource(R.string.config_block_whole_app_off_features, state.appName)
                        } else {
                            stringResource(R.string.config_block_whole_app_off_limit, state.appName)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.blocksWholeApp,
                    onCheckedChange = { viewModel.setBlocksWholeApp(it) }
                )
            }

            // Block mode picker: only meaningful when the app itself is blocked.
            if (state.blocksWholeApp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BlockModePicker(
                        selected = state.defaultMode,
                        onSelect = viewModel::setDefaultMode,
                        compact = true
                    )

                    Text(
                        blockModeDescription(state.defaultMode, manyApps = false),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Delay duration (if applicable). One `delaySeconds` is stored per rule and it feeds
            // whichever delay is live — the app's, or (with whole-app blocking off) the website
            // one — so the control has to stay reachable in the web-only case too, else a web
            // DELAY would be permanently stuck at whatever was last saved.
            if (state.showDelayDuration) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(state.delayDurationLabelRes),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    WaitTimeChips(
                        seconds = state.defaultDelaySeconds,
                        onSelect = viewModel::setDefaultDelaySeconds,
                        customDialogTitle = stringResource(state.customDelayDurationTitleRes)
                    )
                }
            }

            // Keep the pass on short trips (#110), per app, opt-in. Only where opening the app
            // earns a pass (Delay, Hold, Breathing): a hard block has nothing to keep. Label only,
            // the details live behind the info button.
            if (state.showKeepPassOnShortTrips) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            stringResource(R.string.config_keep_pass_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        InfoButton(stringResource(R.string.config_keep_pass_info))
                    }
                    Switch(
                        checked = state.keepPassOnShortTrips,
                        onCheckedChange = viewModel::setKeepPassOnShortTrips
                    )
                }
            }

            // Auto-kick
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            stringResource(R.string.config_auto_kick_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        InfoButton(
                            stringResource(R.string.config_auto_kick_info) +
                            // The two triggers differ on the web: the timer measures browser time on
                            // the blocked site, while scrolls/taps arrive carrying the browser's
                            // package, not the site's, so they cannot be attributed to it.
                            if (state.webDomainEnabled) {
                                "\n\n" + stringResource(R.string.config_auto_kick_info_websites)
                            } else {
                                ""
                            }
                        )
                    }
                    Switch(
                        checked = state.defaultAutoKickEnabled,
                        onCheckedChange = viewModel::setDefaultAutoKickEnabled
                    )
                }

                if (state.defaultAutoKickEnabled) {
                    Column(
                        modifier = Modifier.padding(start = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            stringResource(R.string.config_auto_kick_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(R.string.config_auto_kick_after_n),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Switch(
                                checked = state.defaultAutoKickByInteractions,
                                onCheckedChange = viewModel::setDefaultAutoKickByInteractions
                            )
                        }

                        if (state.defaultAutoKickByInteractions) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    pluralStringResource(
                                        R.plurals.config_auto_kick_after_interactions,
                                        state.defaultAutoKickAfter,
                                        state.defaultAutoKickAfter
                                    ),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Slider(
                                    value = state.defaultAutoKickAfter.toFloat(),
                                    onValueChange = { viewModel.setDefaultAutoKickAfter(it.toInt()) },
                                    valueRange = 5f..100f,
                                    steps = 18,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("5", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("100", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        MinutesField(
                            value = state.defaultAutoKickAfterMinutesText,
                            onValueChange = viewModel::setDefaultAutoKickAfterMinutesText,
                            labelText = stringResource(R.string.config_auto_kick_time_label),
                            supportingText = stringResource(R.string.config_auto_kick_time_support)
                        )

                        MinutesField(
                            value = state.defaultAutoKickCooldownMinutesText,
                            onValueChange = viewModel::setDefaultAutoKickCooldownMinutesText,
                            labelText = stringResource(R.string.config_cooldown),
                            supportingText = stringResource(R.string.config_cooldown_support)
                        )
                    }
                }
            }

            // Usage reminder (#77): next to auto-kick, on the same clock, and never instead of it.
            UsageReminderSection(
                enabled = state.reminderEnabled,
                minutesText = state.remindAfterMinutesText,
                // The kick this rule will SAVE with, so the hint matches what the engine will do.
                kickMinutes = if (state.defaultAutoKickEnabled) {
                    DurationInput.resolveMinutes(
                        state.defaultAutoKickAfterMinutesText,
                        state.originalAutoKickAfterMinutes
                    )
                } else null,
                websitesConfigured = state.webDomainEnabled,
                onEnabledChange = viewModel::setReminderEnabled,
                onMinutesTextChange = viewModel::setRemindAfterMinutesText,
                info = { InfoButton(it) }
            )

            // ═══ FEATURE OVERRIDES ═══
            if (state.supportsFeatures) {
                HorizontalDivider()

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SectionHeader(stringResource(R.string.config_section_feature_rules))
                    InfoButton(stringResource(R.string.config_feature_rules_info))
                }

                state.availableFeatures.forEach { feature ->
                    FeatureOverrideCard(
                        featureName = feature.label.asString(),
                        override = state.featureOverrides[feature.key] ?: FeatureOverride(),
                        onUpdate = { viewModel.setFeatureOverride(feature.key, it) }
                    )
                }

                // Tab Vanish -- covers the in-app tab (e.g. Instagram's Reels tab) while a rule
                // covering that feature resolves to a hard block, so the icon disappears rather
                // than merely refusing to open. Visibility asks the registry (supportsTabVanish),
                // never a hardcoded package check.
                if (state.supportsTabVanish) {
                    val vanishLabel = state.vanishableFeatureLabel?.asString() ?: stringResource(R.string.config_hide_tab_default_name)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.config_hide_tab_title, vanishLabel), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.config_hide_tab_body, vanishLabel),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.tabVanish,
                            onCheckedChange = viewModel::setTabVanish
                        )
                    }
                }

                // Following steer -- experimental, default off. Opens Instagram's Following feed
                // instead of Home. Visibility asks the registry (supportsFollowingSteer).
                if (state.supportsFollowingSteer) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.config_following_title),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                stringResource(R.string.config_following_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.followingSteer,
                            onCheckedChange = viewModel::setFollowingSteer
                        )
                    }
                }
            }

            // ═══ ONE SCREEN (#189) ═══
            if (state.supportsScreens) {
                HorizontalDivider()

                state.screenFeatures.forEach { screen ->
                    FeatureOverrideCard(
                        featureName = screen.label.asString(),
                        override = state.featureOverrides[screen.key] ?: FeatureOverride(),
                        onUpdate = { viewModel.setFeatureOverride(screen.key, it) },
                        showAutoKick = false,
                        onRemove = { viewModel.removeScreen(screen.key) }
                    )
                }
                if (state.screenFeatures.isNotEmpty() && state.blocksWholeApp) {
                    Text(
                        stringResource(R.string.config_screen_whole_app_note, state.appName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BlockOneScreenRow(onClick = viewModel::openScreenPicker)
            }

            HorizontalDivider()

            // ═══ SCHEDULED OVERRIDE ═══
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SectionHeader(stringResource(R.string.config_section_scheduled_override))
                InfoButton(stringResource(R.string.config_scheduled_override_info))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.config_enable_schedule),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium
                )
                Switch(
                    checked = state.scheduledOverrideEnabled,
                    onCheckedChange = viewModel::setScheduledOverrideEnabled
                )
            }

            if (state.scheduledOverrideEnabled) {
                val scheduleKinds = listOf(
                    stringResource(R.string.config_schedule_kind_days_times) to false,
                    stringResource(R.string.config_schedule_kind_first_unlock) to true
                )
                // Both halves share the taller one's height: a long label ("Nach dem ersten
                // Entsperren") wraps to two lines, and without this its half outgrew the other.
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)
                ) {
                    scheduleKinds.forEachIndexed { index, (label, isFirstUnlock) ->
                        SegmentedButton(
                            selected = state.scheduledOverrideFirstUnlock == isFirstUnlock,
                            onClick = { viewModel.setScheduledOverrideFirstUnlock(isFirstUnlock) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = scheduleKinds.size
                            ),
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            Text(label, textAlign = TextAlign.Center)
                        }
                    }
                }

                if (!state.scheduledOverrideFirstUnlock) {
                    ScheduleSection(
                        days = state.scheduleDays,
                        onDaysChange = viewModel::setScheduleDays,
                        startHour = state.scheduleStartHour,
                        startMinute = state.scheduleStartMinute,
                        onStartTimeChange = viewModel::setScheduleStartTime,
                        endHour = state.scheduleEndHour,
                        endMinute = state.scheduleEndMinute,
                        onEndTimeChange = viewModel::setScheduleEndTime,
                        mode = state.scheduledMode,
                        onModeChange = viewModel::setScheduledMode,
                        waitSeconds = state.scheduledDelaySeconds,
                        onWaitSecondsChange = viewModel::setScheduledDelaySeconds
                    ) {
                        ScheduledFeatureOverridesSection(
                            state = state,
                            onUpdate = viewModel::setScheduledFeatureOverride
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        BlockModePicker(
                            selected = state.scheduledMode,
                            onSelect = viewModel::setScheduledMode
                        )
                        if (state.scheduledMode != BlockMode.HARD_BLOCK) {
                            WaitTimeChips(
                                seconds = state.scheduledDelaySeconds,
                                onSelect = viewModel::setScheduledDelaySeconds,
                                customDialogTitle = stringResource(state.customDelayDurationTitleRes)
                            )
                        }
                        // The same layout the group and All apps editors use, labels to the
                        // left: one first-unlock row for all three editors (review should-fix 3).
                        FirstUnlockFields(
                            days = state.scheduleDays,
                            onDaysChange = viewModel::setScheduleDays,
                            firstUnlockMinutes = state.firstUnlockMinutes,
                            onFirstUnlockMinutesChange = viewModel::setFirstUnlockMinutes,
                            dayStartMinute = state.dayStartMinute,
                            onDayStartClick = { showDayStartDialog = true },
                            startsAtNextUnlock = state.startsAtNextUnlock
                        )
                        ScheduledFeatureOverridesSection(
                            state = state,
                            onUpdate = viewModel::setScheduledFeatureOverride
                        )
                    }
                }
            }

            if (showDayStartDialog) {
                DayStartDialog(
                    minute = state.dayStartMinute,
                    onPick = viewModel::setDayStartMinute,
                    onDismiss = { showDayStartDialog = false }
                )
            }

            // ═══ DANGER ZONE ═══
            if (state.hasExistingRules) {
                HorizontalDivider()
                OutlinedButton(
                    onClick = viewModel::showDeleteConfirmation,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.config_remove_all_rules))
                }
            }

            Spacer(Modifier.height(32.dp))
        }
    }

    if (state.showScreenPicker) {
        ScreenPickerSheet(
            appName = state.appName.ifEmpty { state.packageName },
            packageName = state.packageName,
            seen = seenScreens,
            added = state.featureOverrides.keys,
            onPick = viewModel::addScreen,
            onDismiss = viewModel::closeScreenPicker
        )
    }

    // Delete confirmation dialog
    if (state.showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = viewModel::dismissDeleteConfirmation,
            title = { Text(stringResource(R.string.config_remove_all_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.config_remove_all_text,
                        state.appName.ifEmpty { state.packageName }
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.dismissDeleteConfirmation()
                        viewModel.deleteAllRules()
                    }
                ) {
                    Text(stringResource(R.string.common_remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDeleteConfirmation) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

/**
 * Feature overrides inside a scheduled override, shared by the days-and-times branch and the
 * first-unlock branch.
 */
@Composable
private fun ScheduledFeatureOverridesSection(
    state: UnifiedAppConfigState,
    onUpdate: (String, FeatureOverride) -> Unit
) {
    if (!state.hasFeatureRules) return
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(R.string.config_feature_overrides_during_schedule),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Medium
    )
    state.availableFeatures.forEach { feature ->
        FeatureOverrideCard(
            featureName = feature.label.asString(),
            override = state.scheduledFeatureOverrides[feature.key] ?: FeatureOverride(),
            onUpdate = { onUpdate(feature.key, it) }
        )
    }
    state.screenFeatures.forEach { screen ->
        FeatureOverrideCard(
            featureName = screen.label.asString(),
            override = state.scheduledFeatureOverrides[screen.key] ?: FeatureOverride(),
            onUpdate = { onUpdate(screen.key, it) },
            showAutoKick = false
        )
    }
}

// ═══ Reusable composables ═══

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Medium
    )
}

/**
 * One in-app feature's own rule, or one screen's (#189).
 *
 * @param showAutoKick off for a screen: a kick counts taps in the whole app, not on that screen.
 * @param onRemove set for a screen, which the user added and can take away again.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FeatureOverrideCard(
    featureName: String,
    override: FeatureOverride,
    onUpdate: (FeatureOverride) -> Unit,
    showAutoKick: Boolean = true,
    onRemove: (() -> Unit)? = null
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    featureName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                if (onRemove != null) {
                    IconButton(onClick = onRemove) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.config_screen_remove, featureName)
                        )
                    }
                }
            }

            // Mode selector. Picking Mirror asks for the camera, as the app-level picker does.
            val camera = rememberMirrorCameraAccess()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FeatureMode.entries.forEach { mode ->
                    FilterChip(
                        selected = override.mode == mode,
                        onClick = {
                            onUpdate(override.copy(mode = mode))
                            val blockMode = mode.toBlockMode()
                            if (blockMode != null && shouldRequestCameraFor(blockMode, camera.granted)) {
                                camera.requestIfNeeded()
                            }
                        },
                        label = {
                            Text(
                                stringResource(featureModeLabelRes(mode)),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    )
                }
            }
            if (override.mode == FeatureMode.MIRROR) MirrorCameraNote(camera)

            // Expanded settings for every mode that spends a duration.
            if (override.mode.usesDuration) {
                // Delay duration chips
                WaitTimeChips(
                    seconds = override.delaySeconds,
                    onSelect = { onUpdate(override.copy(delaySeconds = it)) }
                )

                // Auto-kick toggle
                if (showAutoKick) Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.config_auto_kick_title), style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = override.autoKickEnabled,
                        onCheckedChange = { onUpdate(override.copy(autoKickEnabled = it)) }
                    )
                }

                if (showAutoKick && override.autoKickEnabled) {
                    Text(
                        pluralStringResource(
                            R.plurals.config_auto_kick_after_scrolls,
                            override.autoKickAfter,
                            override.autoKickAfter
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Slider(
                        value = override.autoKickAfter.toFloat(),
                        onValueChange = { onUpdate(override.copy(autoKickAfter = it.toInt())) },
                        valueRange = 5f..100f,
                        steps = 18,
                        modifier = Modifier.fillMaxWidth()
                    )
                    MinutesField(
                        value = override.autoKickCooldownMinutesText,
                        onValueChange = { onUpdate(override.copy(autoKickCooldownMinutesText = it)) },
                        labelText = stringResource(R.string.config_cooldown)
                    )
                }
            }
        }
    }
}

/**
 * The words on an in-app FEATURE override chip. Separate from [blockModeLabel] only because
 * [FeatureMode] carries [FeatureMode.INHERIT], which is not a block mode at all; the rest read the
 * same as the app-level picker on purpose.
 */
private fun featureModeLabelRes(mode: FeatureMode): Int = when (mode) {
    FeatureMode.INHERIT -> R.string.config_feature_mode_inherit
    FeatureMode.BLOCK -> R.string.config_feature_mode_block
    FeatureMode.DELAY -> R.string.block_mode_delay
    FeatureMode.HOLD -> R.string.block_mode_hold
    FeatureMode.BREATHING -> R.string.block_mode_breathing
    FeatureMode.MIRROR -> R.string.block_mode_mirror
}

/**
 * "Also covered by" (spec 3.7): the groups that block this app as well, so "why is it blocked when
 * its own switch is off?" answers itself. Read-only; each row opens that group.
 */
@Composable
private fun AlsoCoveredBy(
    groups: List<CoveringGroup>,
    allApps: List<CoveringAllApps>,
    onOpenGroup: (Long) -> Unit,
    onOpenAllAppsRule: (Long) -> Unit
) {
    Column {
        Text(
            stringResource(R.string.config_also_covered_by),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        groups.forEach { group ->
            // The same 40dp tonal folder a group row has on Manage Apps: one look per group.
            CoveringRow(Icons.Default.Folder, group.label.asString()) { onOpenGroup(group.groupId) }
        }
        allApps.forEach { rule ->
            CoveringRow(AllAppsIcon, rule.label.asString()) { onOpenAllAppsRule(rule.ruleId) }
        }
    }
}

@Composable
private fun CoveringRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        TonalIcon(icon)
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

