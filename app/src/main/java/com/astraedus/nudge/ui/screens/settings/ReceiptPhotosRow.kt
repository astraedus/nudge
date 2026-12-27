package com.astraedus.nudge.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.astraedus.nudge.R
import com.astraedus.nudge.data.preferences.NudgePreferences
import kotlinx.coroutines.launch

/** Whether the end of a timed session offers a photo (#261). The camera is asked for when one is taken. */
@Composable
internal fun ReceiptPhotosRow(preferences: NudgePreferences) {
    val scope = rememberCoroutineScope()
    val enabled by preferences.receiptPhotos.collectAsStateWithLifecycle(initialValue = true)
    val onToggle: (Boolean) -> Unit = { scope.launch { preferences.setReceiptPhotos(it) } }
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_receipt_photos_title)) },
        supportingContent = { Text(stringResource(R.string.settings_receipt_photos_subtitle)) },
        leadingContent = { Icon(Icons.AutoMirrored.Outlined.ReceiptLong, contentDescription = null) },
        trailingContent = { Switch(checked = enabled, onCheckedChange = onToggle) },
        modifier = Modifier.clickable { onToggle(!enabled) }
    )
}
