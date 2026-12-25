package com.astraedus.nudge.ui.overlay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.R
import com.astraedus.nudge.ui.components.qaTag
import com.astraedus.nudge.ui.testtags.UiTags
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The "yes" at the end of a wait, when "Ask before opening" is on (the default): the app opens from
 * this tap and never by itself (#213). The "no" is the [LeaveButton] under it. Outlined and only as
 * wide as its word, so leaving stays the easiest thing to hit.
 *
 * [onContinue] grants the app's pass, so it can fire once only, however fast the button is tapped.
 */
@Composable
internal fun ContinueButton(onContinue: () -> Unit) {
    val tapped = remember { AtomicBoolean(false) }
    OutlinedButton(
        onClick = { if (tapped.compareAndSet(false, true)) onContinue() },
        modifier = Modifier
            .widthIn(min = 160.dp, max = 320.dp)
            .heightIn(min = 48.dp)
            .qaTag(UiTags.CONTINUE),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurfaceVariant)
    ) {
        Text(text = stringResource(R.string.overlay_continue), style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * The place between a wait's picture and the [LeaveButton]: [waiting] (a line of text) during the
 * wait, then [ContinueButton] while the screen is [asking].
 *
 * The slot has the button's height from the start and keeps the line's own height after it is gone,
 * so nothing below it moves under a finger that is already on its way to "I changed my mind".
 */
@Composable
internal fun ContinueSlot(asking: Boolean, onContinue: () -> Unit, waiting: @Composable () -> Unit) {
    Box(modifier = Modifier.heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
        Box(modifier = if (asking) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier) { waiting() }
        if (asking) ContinueButton(onContinue)
    }
}

/** The question a finished wait puts where its words or number were. A screen reader says it. */
@Composable
internal fun StillWantItText(style: TextStyle, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.overlay_mirror_still_want_it),
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = style,
        fontWeight = FontWeight.Light,
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center
    )
}
