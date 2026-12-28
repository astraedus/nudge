package com.astraedus.nudge.ui.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.R
import com.astraedus.nudge.ui.text.asString
import com.astraedus.nudge.ui.trust.TrustCopy
import com.astraedus.nudge.ui.trust.TrustHome
import kotlinx.coroutines.launch

/**
 * Nudge's power button, at the top of Home. It says whether blocking is on, in a word: a power symbol
 * alone does not. On, a press opens [PowerSheet]; off, a press turns blocking back on.
 */
@Composable
internal fun PowerButton(on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val description = stringResource(if (on) R.string.widget_protection_on else R.string.widget_protection_off)
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (on) scheme.primary else scheme.surface,
        contentColor = if (on) scheme.onPrimary else scheme.onSurfaceVariant,
        border = if (on) null else BorderStroke(1.dp, scheme.outline),
        modifier = modifier.semantics {
            role = Role.Button
            contentDescription = description
        }
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp).clearAndSetSemantics {},
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(if (on) R.string.home_power_on else R.string.home_power_off),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

/**
 * What the power button opens: a break that ends by itself (Override), or off until it is turned back
 * on. Neither happens here. Override has its own page, and [onTurnOff] goes through the Nuke and Strict
 * Mode locks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PowerSheet(
    trust: TrustHome,
    onOverride: () -> Unit,
    onTurnOff: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // The sheet is gone before the next thing appears, so a code dialog never opens under it.
    // One choice per sheet: a second tap while it slides away is ignored.
    var closing by remember { mutableStateOf(false) }
    fun close(then: () -> Unit) {
        if (closing) return
        closing = true
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            onDismiss()
            then()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        PowerSheetBody(trust = trust, onOverride = { close(onOverride) }, onTurnOff = { close(onTurnOff) })
    }
}

/** The sheet's contents from plain data (the gallery renders this). */
@Composable
internal fun PowerSheetBody(trust: TrustHome, onOverride: () -> Unit, onTurnOff: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            stringResource(R.string.home_power_sheet_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
        )
        // Gone while it is switched off in Settings, like everywhere else.
        if (trust != TrustHome.Off) {
            PowerChoice(
                icon = Icons.Outlined.LockOpen,
                title = stringResource(R.string.trust_title),
                subtitle = if (trust is TrustHome.Running) {
                    TrustCopy.left(trust.leftMs).asString()
                } else {
                    stringResource(R.string.home_trust_subtitle)
                },
                onClick = onOverride
            )
        }
        PowerChoice(
            icon = Icons.Outlined.PowerSettingsNew,
            title = stringResource(R.string.home_power_turn_off_title),
            subtitle = stringResource(R.string.home_power_turn_off_subtitle),
            onClick = onTurnOff
        )
    }
}

@Composable
private fun PowerChoice(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
