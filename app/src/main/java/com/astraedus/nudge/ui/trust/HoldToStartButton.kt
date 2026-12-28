package com.astraedus.nudge.ui.trust

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.hold.HoldProgress
import com.astraedus.nudge.domain.trust.TrustLimits
import kotlin.math.ceil

/**
 * Starts an Override: the button is held down for [TrustLimits.HOLD_TO_START_MS] without letting go.
 * Letting go starts it over, and [onHeld] runs once, when the hold is complete.
 *
 * The rules of the gesture are [HoldProgress], the same machine the HOLD block mode runs on. The block
 * screen's own target ([com.astraedus.nudge.ui.overlay.HoldTarget]) is not reused: it is a full-screen
 * dial that also asks "Still want it?". As there, a screen reader's click starts the same hold for the
 * same time, because TalkBack never delivers a held finger; a second click lets go.
 */
@Composable
fun HoldToStartButton(enabled: Boolean, onHeld: () -> Unit, modifier: Modifier = Modifier) {
    val holdMs = TrustLimits.HOLD_TO_START_MS
    val progress = remember { HoldProgress(holdMs) }
    var fingerDown by remember { mutableStateOf(false) }
    var accessibilityHold by remember { mutableStateOf(false) }
    var fraction by remember { mutableFloatStateOf(0f) }
    val holding = enabled && (fingerDown || accessibilityHold)

    val haptics = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnHeld by rememberUpdatedState(onHeld)

    // A finger that does not move is not "activity" to Android, so a 30 second screen timeout would
    // turn the screen off just before the hold is done.
    val view = LocalView.current
    DisposableEffect(view, holding) {
        view.keepScreenOn = holding
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(holding, lifecycleOwner) {
        if (!holding || progress.isCompleted) return@LaunchedEffect
        try {
            // Only while on screen; coming back starts the hold over.
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                progress.press(SystemClock.elapsedRealtime())
                while (true) {
                    withFrameMillis { }
                    val now = SystemClock.elapsedRealtime()
                    fraction = progress.fraction(now)
                    if (progress.advance(now)) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnHeld()
                        break
                    }
                }
            }
        } finally {
            if (!progress.isCompleted) {
                progress.release()
                fraction = 0f
            }
        }
    }

    val seconds = (holdMs / 1000).toInt()
    val openLabel = pluralStringResource(R.plurals.overlay_hold_open_action, seconds, seconds)
    HoldButtonFace(
        text = if (holding) {
            stringResource(R.string.trust_hold_keep, ceil(seconds * (1f - fraction)).toInt())
        } else {
            pluralStringResource(R.plurals.trust_hold_start, seconds, seconds)
        },
        fraction = { fraction },
        enabled = enabled,
        modifier = modifier
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (enabled) {
                    onClick(label = openLabel) {
                        accessibilityHold = !accessibilityHold
                        true
                    }
                } else {
                    disabled()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) {
                    accessibilityHold = false
                    return@pointerInput
                }
                detectTapGestures(
                    onPress = {
                        fingerDown = true
                        try {
                            tryAwaitRelease()
                        } finally {
                            fingerDown = false
                        }
                    }
                )
            }
    )
}

/** The button's look on its own, so the gallery can draw it part way through a hold. */
@Composable
internal fun HoldButtonFace(text: String, fraction: () -> Float, enabled: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val container = if (enabled) scheme.primary else scheme.onSurface.copy(alpha = 0.12f)
    val content = if (enabled) scheme.onPrimary else scheme.onSurface.copy(alpha = 0.38f)
    // Away from the text's own colour, so the text only gets easier to read as the fill passes under it.
    val fill = lerp(scheme.primary, if (scheme.onPrimary.luminance() > 0.5f) Color.Black else Color.White, 0.35f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = HOLD_BUTTON_HEIGHT)
            .clip(CircleShape)
            .background(container)
            .drawBehind { drawRect(fill, size = Size(size.width * fraction(), size.height)) }
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            color = content,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
        )
    }
}

/** Taller than an ordinary button: a finger that rolls off its edge starts the hold over. */
private val HOLD_BUTTON_HEIGHT = 64.dp
