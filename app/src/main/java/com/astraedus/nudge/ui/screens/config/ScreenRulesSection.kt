package com.astraedus.nudge.ui.screens.config

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.screens.ScreenKey
import com.astraedus.nudge.domain.screens.SeenScreen

/**
 * "Block one screen" (#189): one quiet row in the app editor, for the people who want part of an
 * app gone and the rest of it left alone. Nothing else on the screen changes until one is added.
 */
@Composable
internal fun BlockOneScreenRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.config_screen_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium
            )
            Text(
                stringResource(R.string.config_screen_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScreenPickerSheet(
    appName: String,
    packageName: String,
    seen: List<SeenScreen>,
    added: Set<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        ScreenPickerContent(
            appName = appName,
            seen = seen,
            added = added,
            onOpenApp = { openApp(context, packageName) },
            onPick = onPick
        )
    }
}

/**
 * The sheet's body: the steps, the button that opens the app, and the screens Nudge saw while the
 * user was there, newest first. The one they want is the one they just left, so it is on top.
 */
@Composable
internal fun ScreenPickerContent(
    appName: String,
    seen: List<SeenScreen>,
    added: Set<String>,
    onOpenApp: () -> Unit,
    onPick: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            stringResource(R.string.config_screen_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            stringResource(R.string.config_screen_steps, appName),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(onClick = onOpenApp, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.config_screen_open_app, appName))
        }

        Text(
            stringResource(R.string.config_screen_seen_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium
        )
        if (seen.isEmpty()) {
            Text(
                stringResource(R.string.config_screen_seen_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column {
            seen.forEach { screen ->
                SeenScreenRow(screen.className, ScreenKey.of(screen.className) in added) { onPick(screen.className) }
            }
        }
        // With one screen seen, blocking it may well be blocking the app: an app that swaps its
        // pages inside one activity looks exactly like this from the outside.
        if (seen.size == 1) {
            Text(
                stringResource(R.string.config_screen_only_one, appName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** The readable name, with the app's own name for the screen under it: that one tells twins apart. */
@Composable
private fun SeenScreenRow(className: String, isAdded: Boolean, onPick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(ScreenKey.nameOf(className), style = MaterialTheme.typography.bodyLarge)
            Text(
                className.substringAfterLast('.'),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TextButton(onClick = onPick, enabled = !isAdded) {
            Text(stringResource(if (isAdded) R.string.config_screen_added else R.string.common_add))
        }
    }
}

/** An app with no launcher entry cannot be opened from here; the user can still open it themselves. */
private fun openApp(context: Context, packageName: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName)
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ?: return
    runCatching { context.startActivity(intent) }
}
