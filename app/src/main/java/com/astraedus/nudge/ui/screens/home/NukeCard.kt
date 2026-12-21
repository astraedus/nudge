package com.astraedus.nudge.ui.screens.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.plural
import com.astraedus.nudge.domain.text.text
import com.astraedus.nudge.ui.text.asString

/**
 * The dashboard's Nuke tile. Always visible, always full width, next to the two stat tiles.
 *
 * Copy and colour swap on the three states a Nuke can be in: never set up, off (and armable or
 * not), and on. Only the ON state uses `errorContainer` -- it is meant to read as more serious
 * than the rest of the dashboard, since apps on this list have no daily pass and no delay.
 */
@Composable
fun NukeCard(
    summary: NukeSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (titleText, subtitleText) = nukeCardCopy(summary)
    val title = titleText.asString()
    val subtitle = subtitleText.asString()
    val contentDescriptionText = stringResource(R.string.home_nuke_description, title, subtitle)
    val onErrorState = summary.active

    val containerColor = if (onErrorState) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (onErrorState) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick, onClickLabel = title)
            .semantics { contentDescription = contentDescriptionText },
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.PowerSettingsNew,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = if (onErrorState) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    color = contentColor
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.8f)
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = contentColor.copy(alpha = 0.6f)
            )
        }
    }
}

/** The tile's title and subtitle for [summary]: pure, so every state's words are JVM-tested. */
internal fun nukeCardCopy(summary: NukeSummary): Pair<UiText, UiText> = when {
    summary.needsSetup -> text(R.string.home_nuke_title_setup) to text(R.string.home_nuke_subtitle_setup)
    summary.active ->
        text(R.string.home_nuke_title_on, plural(R.plurals.home_nuke_apps, summary.appCount, summary.appCount)) to
            text(R.string.home_nuke_subtitle_on)
    summary.appCount == 0 || !summary.hasKey ->
        text(R.string.home_nuke_title_off) to text(R.string.home_nuke_subtitle_off_setup)
    else ->
        text(R.string.home_nuke_title_off) to
            text(R.string.home_nuke_subtitle_off_ready, plural(R.plurals.home_nuke_apps, summary.appCount, summary.appCount))
}
