package com.astraedus.nudge.ui.overlay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.R
import com.astraedus.nudge.ui.testtags.UiTags
import com.astraedus.nudge.ui.components.qaTag
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The way IN once a wait is over and the user is asked instead of being let straight through
 * (#213). Outlined and only as wide as its words, so the filled [LeaveButton] beneath it stays the
 * easiest thing to hit.
 *
 * [onOpen] grants the app's pass, so it can fire once only, however fast the button is tapped.
 */
@Composable
internal fun OpenAppButton(appLabel: String?, onOpen: () -> Unit) {
    val opened = remember { AtomicBoolean(false) }
    OutlinedButton(
        onClick = { if (opened.compareAndSet(false, true)) onOpen() },
        modifier = Modifier
            .widthIn(max = 320.dp)
            .heightIn(min = 48.dp)
            .qaTag(UiTags.OPEN_APP),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurfaceVariant)
    ) {
        // No label (the app went away mid-block): the verb alone still says what it does.
        Text(
            text = stringResource(R.string.overlay_allowed_app_open, appLabel.orEmpty()).trim(),
            style = MaterialTheme.typography.titleMedium
        )
    }
}
