package com.astraedus.nudge.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.astraedus.nudge.R
import com.astraedus.nudge.data.preferences.NudgePreferences
import com.astraedus.nudge.data.repository.TrustSessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Settings > Escape Hatch > Override. Off, no session can be started and a running one ends now.
 * Whether a flip needs the code is [com.astraedus.nudge.domain.lock.SettingsWeakening]'s answer, asked
 * by the screen before it calls [setEnabled].
 */
@HiltViewModel
class OverrideSettingsViewModel @Inject constructor(
    private val preferences: NudgePreferences,
    private val sessions: TrustSessionRepository
) : ViewModel() {

    /** Null until it has been read, so the switch is never drawn in a state it is not in. */
    val enabled: StateFlow<Boolean?> =
        preferences.overrideEnabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setOverrideEnabled(enabled)
            if (!enabled) sessions.running()?.let { sessions.endNow(it.id) }
        }
    }
}

/** What the code dialog says. A null title is the dialog's own, "Strict Mode locked". */
internal data class UnlockDialogCopy(@StringRes val titleRes: Int?, @StringRes val promptRes: Int?)

/**
 * Turning Override back on takes the code with Strict Mode off too, and "Strict Mode locked" would then
 * be untrue: the title says what the code is for instead.
 */
internal fun unlockDialogCopy(strictModeEnabled: Boolean, @StringRes promptRes: Int) =
    if (strictModeEnabled) UnlockDialogCopy(null, promptRes) else UnlockDialogCopy(promptRes, null)

@Composable
internal fun OverrideRow(enabled: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.trust_title)) },
        supportingContent = { Text(stringResource(R.string.settings_override_desc)) },
        leadingContent = { Icon(Icons.Outlined.LockOpen, contentDescription = null) },
        trailingContent = { Switch(checked = enabled, onCheckedChange = onChange) },
        modifier = Modifier.clickable { onChange(!enabled) }
    )
}

/** The way to old receipts while Override is off and its own page has left Home. */
@Composable
internal fun ReceiptsRow(onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.receipts_title)) },
        leadingContent = { Icon(Icons.AutoMirrored.Outlined.ReceiptLong, contentDescription = null) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick)
    )
}
