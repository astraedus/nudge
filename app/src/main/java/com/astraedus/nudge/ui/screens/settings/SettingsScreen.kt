package com.astraedus.nudge.ui.screens.settings

import android.app.AppOpsManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.ManageSearch
import androidx.compose.material.icons.outlined.Accessibility
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.InvertColors
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import com.astraedus.nudge.BuildConfig
import com.astraedus.nudge.R
import com.astraedus.nudge.data.preferences.NudgePreferences
import com.astraedus.nudge.domain.lock.LockedToggle
import com.astraedus.nudge.domain.lock.SettingsWeakening
import com.astraedus.nudge.domain.lock.StrictModeChallenge
import com.astraedus.nudge.service.AccessibilityConnectionSignal
import com.astraedus.nudge.service.ProtectionStatus
import com.astraedus.nudge.ui.backup.BackupDialogs
import com.astraedus.nudge.ui.backup.BackupViewModel
import com.astraedus.nudge.ui.backup.rememberBackupActions
import com.astraedus.nudge.ui.components.AccessibilityDisclosureDialog
import com.astraedus.nudge.ui.components.ChallengeDialog
import com.astraedus.nudge.ui.hasGrayscalePermission
import com.astraedus.nudge.ui.feedback.FeedbackSheet
import com.astraedus.nudge.ui.whatsnew.WhatsNew
import com.astraedus.nudge.ui.whatsnew.WhatsNewSheet
import com.astraedus.nudge.ui.redirect.RedirectAppSettingsRow
import com.astraedus.nudge.ui.redirect.RedirectAppSettingsViewModel
import com.astraedus.nudge.ui.widget.ProtectionWidgetReceiver
import com.astraedus.nudge.ui.widget.TodayWidgetReceiver
import com.astraedus.nudge.ui.widget.TopBlockedWidgetReceiver
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.launch
import com.astraedus.nudge.util.hasUsageAccess

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToGrayscaleGuide: () -> Unit = {},
    onNavigateToMessagesEditor: () -> Unit = {},
    onNavigateToGuide: () -> Unit = {},
    onNavigateToReceipts: () -> Unit = {},
    backupViewModel: BackupViewModel = hiltViewModel(),
    redirectAppViewModel: RedirectAppSettingsViewModel = hiltViewModel(),
    overrideViewModel: OverrideSettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    // See rememberPermissionStates: these three used to be `remember { mutableStateOf(x) }` —
    // computed once at first composition and never again — which is how a green tick survived a
    // dead accessibility service (an in-place update, or a phone that killed the process overnight).
    val permissionStates = rememberPermissionStates(context)
    val accessibilityEnabled = permissionStates.accessibility
    val overlayEnabled = permissionStates.overlay
    val usageStatsEnabled = permissionStates.usageStats
    val preferences = remember { NudgePreferences(context.applicationContext) }
    val debugLoggingEnabled by preferences.isDebugLoggingEnabled.collectAsStateWithLifecycle(initialValue = false)
    val contentFilterEnabled by preferences.contentFilterEnabled.collectAsStateWithLifecycle(initialValue = false)
    val contentFilterStrictKeywords by preferences.contentFilterStrictKeywords.collectAsStateWithLifecycle(initialValue = false)
    val contentFilterAllowlist by preferences.contentFilterAllowlist.collectAsStateWithLifecycle(initialValue = emptySet())
    val contentFilterBlocklist by preferences.contentFilterBlocklist.collectAsStateWithLifecycle(initialValue = emptySet())
    val strictModeEnabled by preferences.isStrictModeEnabled.collectAsStateWithLifecycle(initialValue = false)
    val strictModeLength by preferences.strictModeChallengeLength.collectAsStateWithLifecycle(
        initialValue = StrictModeChallenge.DEFAULT_LENGTH
    )
    val emergencyPassEnabled by preferences.emergencyPassEnabled.collectAsStateWithLifecycle(initialValue = true)
    val overrideEnabled by overrideViewModel.enabled.collectAsStateWithLifecycle()
    val askBeforeOpening by preferences.askBeforeOpening.collectAsStateWithLifecycle(initialValue = true)
    val coroutineScope = rememberCoroutineScope()
    var versionTapCount by rememberSaveable { mutableIntStateOf(0) }
    var developerOptionsVisible by rememberSaveable { mutableStateOf(false) }
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }
    var showWhatsNew by rememberSaveable { mutableStateOf(false) }
    var showFeedback by rememberSaveable { mutableStateOf(false) }
    // Strict Mode gates every protection-WEAKENING flip on this screen behind the unlock challenge.
    // One pending slot serves them all: the freshly generated target, the dialog prompt, and the
    // action to run once the user types it. Null = no dialog up.
    var pendingUnlock by remember { mutableStateOf<PendingSettingsUnlock?>(null) }

    // Backup and restore: its one entry point. Settings is where people look for data
    // portability -- it used to be findable only through the old Active Rules menu, behind a stat
    // card on Home (docs/BACKLOG.md, v1.12.0 QA).
    val backup = rememberBackupActions(backupViewModel)
    BackupDialogs(backupViewModel)

    pendingUnlock?.let { pending ->
        val copy = unlockDialogCopy(strictModeEnabled, pending.promptRes)
        ChallengeDialog(
            target = pending.target,
            title = copy.titleRes?.let { stringResource(it) },
            prompt = copy.promptRes?.let { stringResource(it) },
            onUnlock = {
                pendingUnlock = null
                pending.onUnlock()
            },
            onCancel = { pendingUnlock = null }
        )
    }

    // Surface a fresh challenge; [apply] runs only once the user types it. The prompt is a string
    // resource, resolved when the dialog draws, so it follows the current language.
    fun requestUnlock(@StringRes promptRes: Int, apply: () -> Unit) {
        pendingUnlock = PendingSettingsUnlock(
            target = StrictModeChallenge.generate(strictModeLength),
            promptRes = promptRes,
            onUnlock = apply
        )
    }

    // Strict Mode difficulty: lowering it surfaces a challenge at the CURRENT (higher) difficulty,
    // since requestUnlock generates at strictModeLength; raising it, or any change while Strict Mode
    // is off, applies immediately (#242).
    fun applyDifficulty(length: Int) {
        val apply = { coroutineScope.launch { preferences.setStrictModeChallengeLength(length) }; Unit }
        if (SettingsWeakening.requiresDifficultyUnlock(strictModeLength, length, strictModeEnabled)) {
            requestUnlock(R.string.settings_unlock_prompt_strict_difficulty, apply)
        } else {
            apply()
        }
    }

    // Route a toggle flip through the Strict Mode policy: weakening flips surface a fresh challenge,
    // strengthening flips (and everything while Strict Mode is off) apply immediately.
    fun applyLockedToggle(toggle: LockedToggle, enable: Boolean, apply: () -> Unit) {
        if (SettingsWeakening.requiresUnlock(toggle, enable, strictModeEnabled)) {
            requestUnlock(unlockPrompt(toggle), apply)
        } else {
            apply()
        }
    }

    if (showAccessibilityDisclosure) {
        AccessibilityDisclosureDialog(
            onConfirm = {
                showAccessibilityDisclosure = false
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
            onDismiss = {
                showAccessibilityDisclosure = false
            }
        )
    }

    if (showWhatsNew) {
        // Every note, not only the unseen ones, and no guide button: its row is on this screen.
        WhatsNewSheet(notes = WhatsNew.releases, onDismiss = { showWhatsNew = false })
    }

    if (showFeedback) FeedbackSheet(onDismiss = { showFeedback = false })

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
        ) {
            // First, above every setting: it is where someone who is lost looks.
            ListItem(
                headlineContent = { Text(stringResource(R.string.guide_title)) },
                leadingContent = {
                    Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = null)
                },
                trailingContent = {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                },
                modifier = Modifier.clickable(onClick = onNavigateToGuide)
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                stringResource(R.string.settings_section_permissions),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.primary
            )

            PermissionItem(
                title = stringResource(R.string.settings_permission_accessibility_title),
                // "Granted but not connected" (see ProtectionStatus) means the switch reads on but
                // the process is dead — turning the permission on again is not the fix, because it
                // is already on; only toggling the service off/on (or a reboot) drops it out of
                // AOSP's crashed-services set and lets it rebind.
                description = if (permissionStates.accessibilityCrashed) {
                    stringResource(R.string.settings_permission_accessibility_crashed)
                } else {
                    stringResource(R.string.settings_permission_accessibility_desc)
                },
                granted = accessibilityEnabled,
                icon = { Icon(Icons.Outlined.Accessibility, contentDescription = null) },
                onClick = {
                    showAccessibilityDisclosure = true
                }
            )

            // Off makes it less likely Nudge can restart its own monitor process when Android
            // kills it in the background — and even granted, this is a "helps", not a guarantee:
            // Android 16 (API 36) narrowed the overlay exemption that background restarts rely on,
            // so a granted permission no longer restarts the service on its own on every OS
            // version (see docs/architecture/service-lifecycle-and-watchdog.md, "Real start paths
            // for the foreground service"). Opening Nudge always restarts it regardless of Android
            // version, which is why the not-granted branch below says so rather than claiming the
            // permission alone is the only fix. The granted branch stays a short neutral line to
            // match the sibling Accessibility row above.
            PermissionItem(
                title = stringResource(R.string.settings_permission_overlay_title),
                description = if (overlayEnabled) {
                    stringResource(R.string.settings_permission_overlay_granted)
                } else {
                    stringResource(R.string.settings_permission_overlay_off)
                },
                granted = overlayEnabled,
                icon = { Icon(Icons.Outlined.Layers, contentDescription = null) },
                onClick = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                }
            )

            PermissionItem(
                title = stringResource(R.string.settings_permission_usage_title),
                description = stringResource(R.string.settings_permission_usage_desc),
                granted = usageStatsEnabled,
                icon = { Icon(Icons.Outlined.QueryStats, contentDescription = null) },
                onClick = {
                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }
            )

            PermissionItem(
                title = stringResource(R.string.settings_permission_grayscale_title),
                description = if (hasGrayscalePermission(context)) {
                    stringResource(R.string.settings_permission_grayscale_granted)
                } else {
                    stringResource(R.string.settings_permission_grayscale_setup)
                },
                granted = hasGrayscalePermission(context),
                icon = { Icon(Icons.Outlined.InvertColors, contentDescription = null) },
                onClick = onNavigateToGrayscaleGuide
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                stringResource(R.string.settings_section_content_filter),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.primary
            )

            // Switching the filter (or its strict matching) OFF weakens protection, so under Strict
            // Mode it takes the unlock challenge; switching ON is free. Switch and row tap share this.
            val onContentFilterChange: (Boolean) -> Unit = { enable ->
                applyLockedToggle(LockedToggle.CONTENT_FILTER, enable) {
                    coroutineScope.launch { preferences.setContentFilterEnabled(enable) }
                }
            }
            val onStrictKeywordsChange: (Boolean) -> Unit = { enable ->
                applyLockedToggle(LockedToggle.CONTENT_FILTER_STRICT_KEYWORDS, enable) {
                    coroutineScope.launch { preferences.setContentFilterStrictKeywords(enable) }
                }
            }

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_content_filter_title)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_content_filter_desc))
                },
                leadingContent = { Icon(Icons.Outlined.Shield, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = contentFilterEnabled,
                        onCheckedChange = onContentFilterChange
                    )
                },
                modifier = Modifier.clickable { onContentFilterChange(!contentFilterEnabled) }
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_strict_keywords_title)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_strict_keywords_desc))
                },
                leadingContent = { Icon(Icons.AutoMirrored.Outlined.ManageSearch, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = contentFilterStrictKeywords,
                        onCheckedChange = onStrictKeywordsChange
                    )
                },
                modifier = Modifier.clickable { onStrictKeywordsChange(!contentFilterStrictKeywords) }
            )

            // The user's own blocks apply whenever the filter is on, so this editor is not tied to
            // the strict-keyword sub-toggle. Adding is strengthening: no challenge.
            if (contentFilterEnabled) {
                ContentFilterBlocklistEditor(
                    entries = contentFilterBlocklist,
                    strictModeEnabled = strictModeEnabled,
                    onAdd = { entry, _ ->
                        coroutineScope.launch { preferences.addContentFilterBlocklistEntry(entry) }
                    },
                    // Removing a block lets more through, so Strict Mode gates it.
                    onRemove = { entry ->
                        val remove: () -> Unit = {
                            coroutineScope.launch { preferences.removeContentFilterBlocklistEntry(entry) }
                        }
                        if (blocklistRemoveNeedsUnlock(entry, contentFilterBlocklist, strictModeEnabled)) {
                            requestUnlock(R.string.settings_filter_blocklist_unlock_prompt, remove)
                        } else {
                            remove()
                        }
                    }
                )
            }

            // The exceptions only ever relax the layers a user can over-extend (strict keyword
            // matching and their own block list), so the editor is only shown while at least one of
            // those is in force. Entries persist while it is hidden.
            if (contentFilterEnabled &&
                (contentFilterStrictKeywords || contentFilterBlocklist.isNotEmpty())
            ) {
                ContentFilterAllowlistEditor(
                    entries = contentFilterAllowlist,
                    strictModeEnabled = strictModeEnabled,
                    onAdd = { entry, needsUnlock ->
                        val add: () -> Unit = {
                            coroutineScope.launch { preferences.addContentFilterAllowlistEntry(entry) }
                        }
                        if (needsUnlock) requestUnlock(R.string.settings_filter_allowlist_unlock_prompt, add) else add()
                    },
                    // Removing an exception only ever blocks more, so it is never gated.
                    onRemove = { entry ->
                        coroutineScope.launch { preferences.removeContentFilterAllowlistEntry(entry) }
                    }
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                stringResource(R.string.settings_section_commitment_lock),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.primary
            )

            // Turning Strict Mode ON is immediate; turning it OFF is gated by the challenge.
            val onStrictModeChange: (Boolean) -> Unit = { wantOn ->
                applyLockedToggle(LockedToggle.STRICT_MODE, wantOn) {
                    coroutineScope.launch { preferences.setStrictModeEnabled(wantOn) }
                }
            }

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_strict_mode_title)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_strict_mode_desc))
                },
                leadingContent = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                trailingContent = {
                    Switch(checked = strictModeEnabled, onCheckedChange = onStrictModeChange)
                },
                modifier = Modifier.clickable { onStrictModeChange(!strictModeEnabled) }
            )

            // Difficulty selector. Under Strict Mode, LOWERING the difficulty weakens the lock (a
            // shorter code to type), so it asks for a code at the current difficulty first; raising
            // it is free (#242, SettingsWeakening.requiresDifficultyUnlock).
            // Scrolls sideways when three chips are wider than the screen (longer languages),
            // instead of squeezing the last one onto two lines.
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StrictModeDifficultyChip(
                    label = stringResource(R.string.settings_strict_mode_difficulty_easy),
                    length = StrictModeChallenge.LENGTH_EASY,
                    selected = strictModeLength == StrictModeChallenge.LENGTH_EASY,
                    onSelect = { applyDifficulty(it) }
                )
                StrictModeDifficultyChip(
                    label = stringResource(R.string.settings_strict_mode_difficulty_medium),
                    length = StrictModeChallenge.LENGTH_MEDIUM,
                    selected = strictModeLength == StrictModeChallenge.LENGTH_MEDIUM,
                    onSelect = { applyDifficulty(it) }
                )
                StrictModeDifficultyChip(
                    label = stringResource(R.string.settings_strict_mode_difficulty_hard),
                    length = StrictModeChallenge.LENGTH_HARD,
                    selected = strictModeLength == StrictModeChallenge.LENGTH_HARD,
                    onSelect = { applyDifficulty(it) }
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                stringResource(R.string.settings_section_escape_hatch),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.primary
            )

            // This toggle is the ONLY thing that decides whether the pass appears on block overlays
            // (v1.10.0 — Strict Mode no longer hides it). It stays live under Strict Mode: turning
            // the pass ON re-opens a one-tap bypass, so that direction takes the unlock challenge;
            // turning it OFF strengthens protection and is always free.
            val onEmergencyPassChange: (Boolean) -> Unit = { enable ->
                applyLockedToggle(LockedToggle.EMERGENCY_PASS, enable) {
                    coroutineScope.launch { preferences.setEmergencyPassEnabled(enable) }
                }
            }

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_emergency_pass_title)) },
                supportingContent = {
                    Text(
                        stringResource(
                            if (strictModeEnabled) {
                                R.string.settings_emergency_pass_desc_strict
                            } else {
                                R.string.settings_emergency_pass_desc
                            }
                        )
                    )
                },
                leadingContent = { Icon(Icons.Outlined.Timer, contentDescription = null) },
                trailingContent = {
                    Switch(checked = emergencyPassEnabled, onCheckedChange = onEmergencyPassChange)
                },
                modifier = Modifier.clickable { onEmergencyPassChange(!emergencyPassEnabled) }
            )

            // Turning it back on takes the code even without Strict Mode (SettingsWeakening).
            overrideEnabled?.let { on ->
                OverrideRow(enabled = on) { enable ->
                    applyLockedToggle(LockedToggle.OVERRIDE, enable) { overrideViewModel.setEnabled(enable) }
                }
                // Only whether a photo is offered, so not a protection setting.
                if (on) ReceiptPhotosRow(preferences) else ReceiptsRow(onNavigateToReceipts)
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                stringResource(R.string.settings_section_check_ins),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.primary
            )

            // Not a protection setting: it neither blocks nor unblocks anything, so Strict Mode
            // does not gate it in either direction.
            BounceCheckInRow(preferences)

            // The whole-phone pause (#123), same reasoning: friction, not a block.
            PhoneNudgeRow(preferences)

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                stringResource(R.string.settings_section_personalize),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.primary
            )

            // Turning it OFF makes every wait easier to get past, so that direction takes the unlock
            // challenge under Strict Mode; turning it on is free.
            val onAskBeforeOpeningChange: (Boolean) -> Unit = { enable ->
                applyLockedToggle(LockedToggle.ASK_BEFORE_OPENING, enable) {
                    coroutineScope.launch { preferences.setAskBeforeOpening(enable) }
                }
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_ask_title)) },
                supportingContent = { Text(stringResource(R.string.settings_ask_desc)) },
                leadingContent = { Icon(Icons.Outlined.TouchApp, contentDescription = null) },
                trailingContent = {
                    Switch(checked = askBeforeOpening, onCheckedChange = onAskBeforeOpeningChange)
                },
                modifier = Modifier.clickable { onAskBeforeOpeningChange(!askBeforeOpening) }
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_edit_messages_title)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_edit_messages_desc))
                },
                leadingContent = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onNavigateToMessagesEditor)
            )

            // Not a protection setting (only a picture behind the block screen), so Strict Mode
            // does not gate it in either direction.
            BlockScreenCameraRow(preferences)

            // The same picker as the block screen's bubble, findable without being blocked first.
            RedirectAppSettingsRow(redirectAppViewModel.controller)

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                stringResource(R.string.settings_section_backup),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.primary
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_backup_save_title)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_backup_save_desc))
                },
                leadingContent = { Icon(Icons.Outlined.Save, contentDescription = null) },
                modifier = Modifier.clickable { backup.saveBackup() }
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_backup_share_title)) },
                supportingContent = { Text(stringResource(R.string.settings_backup_share_desc)) },
                leadingContent = { Icon(Icons.Outlined.Share, contentDescription = null) },
                modifier = Modifier.clickable { backup.shareBackup() }
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_backup_import_title)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_backup_import_desc))
                },
                leadingContent = { Icon(Icons.Outlined.Restore, contentDescription = null) },
                modifier = Modifier.clickable { backup.importBackup() }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                stringResource(R.string.settings_section_about),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.primary
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_about_version_title)) },
                supportingContent = {
                    Text(
                        stringResource(
                            R.string.settings_about_version_value,
                            BuildConfig.VERSION_NAME,
                            BuildConfig.VERSION_CODE
                        )
                    )
                },
                leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null) },
                modifier = Modifier.clickable {
                    if (!developerOptionsVisible) {
                        versionTapCount += 1
                        if (versionTapCount >= 7) {
                            developerOptionsVisible = true
                            Toast.makeText(
                                context,
                                context.getString(R.string.settings_about_developer_options_enabled),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.whats_new_title)) },
                leadingContent = { Icon(Icons.Outlined.NewReleases, contentDescription = null) },
                modifier = Modifier.clickable { showWhatsNew = true }
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_about_send_feedback)) },
                leadingContent = { Icon(Icons.Outlined.Feedback, contentDescription = null) },
                modifier = Modifier.clickable { showFeedback = true }
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_about_source_code_title)) },
                supportingContent = { Text(stringResource(R.string.settings_about_source_code_desc)) },
                leadingContent = { Icon(Icons.Outlined.Code, contentDescription = null) },
                modifier = Modifier.clickable {
                    openExternalLink(context, "https://github.com/astraedus/nudge")
                }
            )

            // A voluntary tip, the same Ko-fi link SoulSync carries. Unlocks nothing.
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_about_tip_title)) },
                supportingContent = { Text(stringResource(R.string.settings_about_tip_desc)) },
                leadingContent = { Icon(Icons.Outlined.LocalCafe, contentDescription = null) },
                modifier = Modifier.clickable { openExternalLink(context, SupportLink.KOFI_URL) }
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_about_license_title)) },
                // The license's SPDX identifier: a name, never translated.
                supportingContent = { Text("GPL-3.0") },
                leadingContent = { Icon(Icons.Outlined.Code, contentDescription = null) }
            )

            if (developerOptionsVisible) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Text(
                    stringResource(R.string.settings_section_developer_options),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.primary
                )

                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_debug_logging_title)) },
                    supportingContent = { Text(stringResource(R.string.settings_debug_logging_desc)) },
                    leadingContent = { Icon(Icons.Outlined.Terminal, contentDescription = null) },
                    trailingContent = {
                        Switch(
                            checked = debugLoggingEnabled,
                            onCheckedChange = { enabled ->
                                coroutineScope.launch {
                                    preferences.setDebugLoggingEnabled(enabled)
                                }
                            }
                        )
                    },
                    modifier = Modifier.clickable {
                        coroutineScope.launch {
                            preferences.setDebugLoggingEnabled(!debugLoggingEnabled)
                        }
                    }
                )

                // A widget cannot be placed on the launcher from adb: there is no `cmd appwidget
                // add`, and `appwidget grantbind` only grants a permission Pixel Launcher already
                // holds. Without this row, every widget QA pass needs a human to drag one out of
                // the picker. `requestPinAppWidget` still raises a system dialog that needs a tap,
                // but a tap is something the device-tester agent can find by text and perform.
                //
                // BuildConfig.DEBUG-guarded, and the guard is on the composable rather than inside
                // the handler, so the row does not exist at all in a release build.
                if (BuildConfig.DEBUG) {
                    // ONE ROW PER WIDGET, deliberately. The first version looped over all three
                    // receivers in a single handler, which looks right and is not: the launcher
                    // services one pin request at a time, so firing three synchronously left only
                    // the last dialog standing and the other two were silently dropped. Device QA
                    // reported "it only ever offers Protection" and had to fall back to dragging
                    // the other two out of the widget picker by hand.
                    //
                    // Three named rows also give an automated tester a text anchor per widget,
                    // which a cycling single row would not.
                    PIN_TARGETS.forEach { target ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    stringResource(
                                        R.string.widget_pin_row_title,
                                        stringResource(target.labelRes)
                                    )
                                )
                            },
                            supportingContent = {
                                Text(stringResource(R.string.widget_pin_row_subtitle))
                            },
                            leadingContent = {
                                Icon(Icons.Outlined.Widgets, contentDescription = null)
                            },
                            modifier = Modifier.clickable {
                                requestPinNudgeWidget(context, target.receiver)
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

/** One debug row per widget: the label to name it by, and the receiver to pin. */
private data class WidgetPinTarget(val labelRes: Int, val receiver: Class<*>)

private val PIN_TARGETS = listOf(
    WidgetPinTarget(R.string.widget_today_label, TodayWidgetReceiver::class.java),
    WidgetPinTarget(R.string.widget_top_blocked_label, TopBlockedWidgetReceiver::class.java),
    WidgetPinTarget(R.string.widget_protection_label, ProtectionWidgetReceiver::class.java)
)

/**
 * Asks the launcher to pin ONE Nudge widget.
 *
 * Debug-only (every call site is `BuildConfig.DEBUG`-guarded) and best-effort: a launcher that does
 * not support pinning simply says so, and nothing user-facing depends on it. It exists so device QA
 * can get a widget onto the home screen without a human dragging it out of the picker.
 *
 * Strictly one widget per call. `requestPinAppWidget` raises a system dialog and the launcher
 * services one such request at a time, so asking for several in a row does not queue them — the
 * extras are dropped, silently.
 */
private fun requestPinNudgeWidget(context: Context, receiver: Class<*>) {
    val manager = context.getSystemService(AppWidgetManager::class.java) ?: return
    if (!manager.isRequestPinAppWidgetSupported) {
        Toast.makeText(
            context,
            context.getString(R.string.settings_widget_pin_unsupported),
            Toast.LENGTH_SHORT
        ).show()
        return
    }
    manager.requestPinAppWidget(ComponentName(context, receiver), null, null)
}

/** A Strict-Mode-gated settings flip waiting on its typed unlock. */
private data class PendingSettingsUnlock(
    val target: String,
    @StringRes val promptRes: Int,
    val onUnlock: () -> Unit
)

/**
 * Dialog copy per lockable toggle. Only the WEAKENING direction is ever gated
 * ([SettingsWeakening]), so each toggle needs exactly one prompt.
 */
@StringRes
private fun unlockPrompt(toggle: LockedToggle): Int = when (toggle) {
    LockedToggle.STRICT_MODE -> R.string.settings_unlock_prompt_strict_mode
    LockedToggle.EMERGENCY_PASS -> R.string.settings_unlock_prompt_emergency_pass
    LockedToggle.CONTENT_FILTER -> R.string.settings_unlock_prompt_content_filter
    LockedToggle.CONTENT_FILTER_STRICT_KEYWORDS -> R.string.settings_unlock_prompt_strict_keywords
    LockedToggle.ASK_BEFORE_OPENING -> R.string.settings_unlock_prompt_ask
    LockedToggle.OVERRIDE -> R.string.settings_unlock_prompt_override
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StrictModeDifficultyChip(
    label: String,
    length: Int,
    selected: Boolean,
    onSelect: (Int) -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = { onSelect(length) },
        label = { Text(stringResource(R.string.settings_strict_mode_difficulty_chip, label, length)) }
    )
}

@Composable
private fun PermissionItem(
    title: String,
    description: String,
    granted: Boolean,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        leadingContent = icon,
        trailingContent = {
            Text(
                if (granted) "✔" else "✖",
                color = if (granted) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.titleLarge
            )
        },
        modifier = Modifier.clickable(onClick = onClick)
    )
}

/**
 * The permission ticks this screen draws. See [rememberPermissionStates].
 *
 * [accessibility] is deliberately not "is the setting string on" — see [readAccessibilityState] —
 * and [accessibilityCrashed] carries the one state that string can never distinguish from healthy:
 * granted by the user, dead in reality.
 */
@Immutable
private data class PermissionStates(
    val accessibility: Boolean,
    val accessibilityCrashed: Boolean,
    val overlay: Boolean,
    val usageStats: Boolean
)

private fun readPermissionStates(context: Context): PermissionStates {
    val accessibility = readAccessibilityState(context)
    return PermissionStates(
        accessibility = accessibility.working,
        accessibilityCrashed = accessibility.crashed,
        overlay = Settings.canDrawOverlays(context),
        usageStats = hasUsageAccess(context)
    )
}

/** [readAccessibilityState]'s two-boolean answer, shared by every refresh path below. */
private data class AccessibilityReadout(val working: Boolean, val crashed: Boolean)

/**
 * The accessibility half of [readPermissionStates], on its own because it needs care the other two
 * don't: `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` is INTENT, not liveness (see the class doc
 * on [ProtectionStatus] for the AOSP trace — a killed service is left IN that string forever, which
 * is our 3-star review, "It doesn't work sometimes"). [ProtectionStatus.isAccessibilityServiceWorking]
 * is the "granted AND connected" answer a tick must show, but this screen also needs the OTHER half
 * of that same pair — granted but NOT connected, i.e. crashed — to tell the user the real fix. Both
 * halves come from the same two reads, taken once here, rather than calling
 * [ProtectionStatus.isAccessibilityServiceConnected] a second time to get what `isWorking` already
 * computed once.
 */
private fun readAccessibilityState(context: Context): AccessibilityReadout {
    val granted = ProtectionStatus.isAccessibilityServiceGranted(context)
    val connected = ProtectionStatus.isAccessibilityServiceConnected(context)
    return AccessibilityReadout(working = granted && connected, crashed = granted && !connected)
}

/**
 * Keeps the three permission ticks honest after they leave this screen's control — the defect this
 * fixes: `remember { mutableStateOf(x) }` reads `x` once at first composition and never again, so a
 * grant revoked behind the app's back (an in-place update silently disables the accessibility
 * service; an OEM battery-optimizer kills the process and it lands in AOSP's crashed set) left a
 * green tick over a dead permission with no way for the user to tell (docs/BACKLOG.md).
 *
 * Three refresh paths, because the three permissions don't share a way to be watched, and because
 * the accessibility one has TWO halves that change at different moments:
 * - Accessibility has [ProtectionStatus.ACCESSIBILITY_SERVICES_URI], a `Settings.Secure` key that a
 *   `ContentObserver` can watch LIVE — it fires the instant the user (or a force-stop) flips it,
 *   including while they're sitting in the system Settings screen in a split window right next to
 *   this one. It will NEVER fire for a crash, because AOSP leaves a crashed service IN that string —
 *   which is exactly why this observer still reads both halves of [readAccessibilityState] on every
 *   fire rather than trusting the string alone.
 * - The bind that FOLLOWS that string being written is asynchronous, so the observer above fires
 *   while the service is granted-but-not-yet-connected, indistinguishable from crashed. Nothing
 *   read again afterwards, so re-enabling the service without leaving this screen (a split window,
 *   `adb shell settings put`, a quick-settings tile) LATCHED the ✖ and the "turn it off and back
 *   on" copy over a service that had been bound for twenty seconds. [AccessibilityConnectionSignal]
 *   fires from the service's own `onServiceConnected`/`onDestroy`, which is the bind completing:
 *   the earliest correct moment to look again, with no interval to tune.
 * - Overlay and usage-stats grants are `AppOpsManager` modes with no equivalent watchable key, so
 *   they can only be re-checked on `ON_RESUME` — which is also exactly the moment the user lands
 *   back here after visiting either system settings page this screen sends them to.
 *
 * Accessibility is re-read on resume too, so a stale value from before the screen was backgrounded
 * is never trusted over a fresh one.
 */
@Composable
private fun rememberPermissionStates(context: Context): PermissionStates {
    var state by remember { mutableStateOf(readPermissionStates(context)) }

    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                val accessibility = readAccessibilityState(context)
                state = state.copy(
                    accessibility = accessibility.working,
                    accessibilityCrashed = accessibility.crashed
                )
            }
        }
        context.contentResolver.registerContentObserver(
            ProtectionStatus.ACCESSIBILITY_SERVICES_URI,
            /* notifyForDescendants = */ false,
            observer
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }

    // Collecting a StateFlow delivers its current value first, so a bind that happened between the
    // initial read above and this effect starting is picked up too rather than missed.
    LaunchedEffect(context) {
        AccessibilityConnectionSignal.generation.collect {
            val accessibility = readAccessibilityState(context)
            state = state.copy(
                accessibility = accessibility.working,
                accessibilityCrashed = accessibility.crashed
            )
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(context, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                state = readPermissionStates(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return state
}


// hasGrayscalePermission is now in com.astraedus.nudge.ui.PermissionUtils
