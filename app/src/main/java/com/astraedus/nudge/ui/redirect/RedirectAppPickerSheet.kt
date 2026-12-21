package com.astraedus.nudge.ui.redirect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.R
import com.astraedus.nudge.data.repository.InstalledAppsRepository
import com.astraedus.nudge.domain.redirect.RedirectAppPolicy
import com.astraedus.nudge.ui.components.AppListItem
import kotlinx.coroutines.launch

/** Material 3's disabled-content alpha. */
private const val DISABLED_ROW_ALPHA = 0.38f

/** The picker for [controller], shown while it says so. One wiring for both surfaces. */
@Composable
fun RedirectAppPickerHost(controller: RedirectAppController) {
    if (!controller.pickerOpen) return
    RedirectAppPickerSheet(
        candidates = controller.candidates,
        selected = controller.selected,
        onToggle = controller::toggle,
        onDismiss = controller::dismissPicker
    )
}

/**
 * Pick the redirect apps, up to [RedirectAppPolicy.MAX_APPS], in order (#197). Used from the block
 * overlay and from Settings.
 *
 * A checkbox per row, the same multi-select the rule editor's app picker uses. A tap saves at once
 * (the bubbles behind the scrim update with it), so there is nothing to lose by closing the sheet
 * any way at all; "Done" is only the obvious way out. An app is added at the end of the list, so
 * the bubbles keep the order the apps were picked in. At the cap the unticked rows are disabled.
 *
 * A Material 3 [ModalBottomSheet], which is the reason it is safe on the overlay: the sheet is a
 * separate DIALOG window with its own back dispatcher. While it is up, the back gesture (predictive
 * back included) closes the sheet and nothing else; the overlay's always-enabled walk-away callback
 * never sees it, and nothing here calls `finish()`. The overlay stays exactly where it was, still
 * blocking, still flagged active. See `docs/architecture/block-overlay-lifecycle.md`,
 * "The redirect apps".
 *
 * @param candidates the rows, already filtered by `RedirectAppPolicy` (no Nudge, no blocked app,
 *   nothing on the Nuke list). Null while loading.
 * @param selected the ticked apps, in the order picked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RedirectAppPickerSheet(
    candidates: List<InstalledAppsRepository.AppInfo>?,
    selected: List<String>,
    onToggle: (packageName: String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    // Animate the sheet away, THEN report: removing it from composition mid-animation snaps it.
    fun closeThen(action: () -> Unit) {
        scope.launch { sheetState.hide() }.invokeOnCompletion { action() }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        RedirectAppPickerBody(
            candidates = candidates,
            selected = selected,
            onToggle = onToggle,
            onDone = { closeThen(onDismiss) }
        )
    }
}

/** The sheet's contents, apart from the sheet window, so the screenshot gallery can render it. */
@Composable
internal fun RedirectAppPickerBody(
    candidates: List<InstalledAppsRepository.AppInfo>?,
    selected: List<String>,
    onToggle: (packageName: String) -> Unit,
    onDone: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val rows = remember(candidates, query) {
        candidates?.let { apps ->
            RedirectAppPolicy.pickerRows(apps, excluded = emptySet(), query = query) {
                RedirectAppPolicy.Candidate(it.packageName, it.appName)
            }
        }
    }
    val full = selected.size >= RedirectAppPolicy.MAX_APPS

    Column(modifier = Modifier.fillMaxWidth().imePadding()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.redirect_picker_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.redirect_picker_subtitle, RedirectAppPolicy.MAX_APPS),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { onDone() }) { Text(stringResource(R.string.common_done)) }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            placeholder = { Text(stringResource(R.string.redirect_picker_search_placeholder)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true
        )

        when {
            rows == null -> Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxWidth().padding(32.dp)
            ) { CircularProgressIndicator() }

            rows.isEmpty() -> Text(
                text = if (query.isBlank()) {
                    stringResource(R.string.redirect_picker_empty)
                } else {
                    stringResource(R.string.redirect_picker_no_match, query)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
            )

            else -> LazyColumn(verticalArrangement = Arrangement.Top) {
                items(rows, key = { it.packageName }) { app ->
                    val checked = app.packageName in selected
                    val enabled = checked || !full
                    AppListItem(
                        appName = app.appName,
                        icon = app.icon,
                        // Material's disabled alpha on the whole row, so the cap reads as "full",
                        // not as rows that silently ignore a tap.
                        modifier = Modifier.toggleable(
                            value = checked,
                            enabled = enabled,
                            role = Role.Checkbox,
                            onValueChange = { onToggle(app.packageName) }
                        ).alpha(if (enabled) 1f else DISABLED_ROW_ALPHA),
                        trailingContent = {
                            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
                        }
                    )
                }
                item {
                    Text(
                        text = stringResource(R.string.redirect_picker_footer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
                    )
                }
            }
        }
    }
}
