package com.astraedus.nudge.ui.trust

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.trust.TrustStart
import com.astraedus.nudge.domain.trust.TrustStartMode
import com.astraedus.nudge.ui.overlay.BreathingContent
import com.astraedus.nudge.ui.overlay.DelayContent

/**
 * The wait before an Override starts, for the two modes that have one: the block screens' own countdown
 * and breathing, with the reason just written down where their message goes. Leaving the page ends the
 * wait, as letting go ends a hold.
 */
@Composable
internal fun TrustStartWait(
    start: TrustStart,
    reason: String,
    askFirst: Boolean,
    onComplete: () -> Unit,
    onCancel: () -> Unit
) {
    BackHandler(onBack = onCancel)
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onCancel() }

    // Nobody touches the screen during a wait, and the wait can be longer than the screen timeout.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    if (start.mode == TrustStartMode.BREATHING) {
        BreathingContent(
            delaySeconds = start.seconds,
            onComplete = onComplete,
            onCancel = onCancel,
            subtitlePool = listOf(reason),
            askFirst = askFirst
        )
    } else {
        DelayContent(
            delaySeconds = start.seconds,
            onComplete = onComplete,
            onCancel = onCancel,
            titlePool = listOf(stringResource(R.string.overlay_delay_title_1)),
            subtitlePool = listOf(reason),
            askFirst = askFirst
        )
    }
}
