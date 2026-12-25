package com.astraedus.nudge.ui.overlay

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.ui.text.asString

/**
 * The BREATHING block screen (#213): the whole screen fills with colour on the breath in and empties
 * on the breath out ([BreathingBloom]), with the words and the time left in the middle. The app it
 * is about sits at the top and every way out at the bottom.
 *
 * The end of the exercise does not open the app: it asks. The ring's words turn into the question
 * and [OpenAppButton] takes the place of the line under it, so nothing else on the screen moves
 * under a finger that is already on its way to a button. [onComplete] runs when that is tapped.
 *
 * [clock] is the time spent on the exercise so far. Production always uses the default; a screenshot
 * test passes a fixed one to draw a chosen moment.
 */
@Composable
fun BreathingContent(
    delaySeconds: Int,
    onComplete: () -> Unit,
    onCancel: () -> Unit,
    ruleName: String? = null,
    untilText: String? = null,
    appLabel: String? = null,
    dailyTimeRemainingMs: Long? = null,
    dailyLimitMinutes: Int? = null,
    dailyLimitSurface: String? = null,
    todayUsage: UiText? = null,
    subtitlePool: List<String> = NudgeMessages.delaySubtitleIds.resolved(),
    canUseEmergencyPass: Boolean = false,
    emergencyLocked: Boolean = false,
    nextPassMs: Long = 0L,
    onUseEmergencyPass: () -> Unit = {},
    clock: @Composable (totalMs: Long) -> LongState = { rememberBreathingClock(it) },
    redirect: @Composable () -> Unit = {}
) {
    // Unkeyed by design: BlockOverlayActivity composes this subtree under a per-delivery key, so a
    // re-delivered block already gets fresh state (issue #15).
    val subtitle = remember { subtitlePool.random() }
    val totalMs = delaySeconds * 1000L
    val elapsed = clock(totalMs)

    // The clock moves every frame. The words and the number change a few times a breath, so they
    // read it through derived state; the drawing reads it while drawing. Neither recomposes per frame.
    val moment by remember(totalMs) {
        derivedStateOf {
            when {
                isBreathingComplete(elapsed.longValue, totalMs) -> BreathingMoment.CHOOSE
                BreathPacer.at(elapsed.longValue, totalMs).inhaling -> BreathingMoment.IN
                else -> BreathingMoment.OUT
            }
        }
    }
    val done = moment == BreathingMoment.CHOOSE
    val remainingSeconds by remember(totalMs) {
        derivedStateOf { BreathPacer.remainingSeconds(elapsed.longValue, totalMs) }
    }

    // Where the ring landed, so the colour opens from behind the words wherever the layout put them.
    var canvasOrigin by remember { mutableStateOf(Offset.Zero) }
    var ringMiddle by remember { mutableStateOf(Offset.Zero) }
    var ringRadius by remember { mutableFloatStateOf(0f) }

    // Centred while it fits, scrollable only when it does not: see overlayContentScroll.
    val scroll = rememberScrollState()
    Surface(
        modifier = Modifier.fillMaxSize(),
        // Clear only while CameraBackdrop draws the camera under it; the theme background otherwise.
        color = overlaySurfaceColor()
    ) {
        BreathingBloom(
            fullness = { BreathPacer.at(elapsed.longValue, totalMs).fullness },
            center = { ringMiddle - canvasOrigin },
            restRadius = { ringRadius },
            overCamera = LocalCameraBackdrop.current,
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { canvasOrigin = it.positionInRoot() }
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                // targetSdk 36 enforces edge-to-edge with no opt-out, so the window now spans
                // under the status and navigation bars. The Surface and the colour above stay
                // full-bleed (the block must cover every pixel of the app behind it); only the
                // CONTENT is inset.
                .safeDrawingPadding()
        ) {
            val ringSize = minOf(RING_SIZE, maxWidth - 64.dp, maxHeight * 0.45f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .overlayContentScroll(scroll)
                    // At least the window's height, so the app stays at the top and the exits at
                    // the bottom; taller content simply scrolls.
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 32.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (appLabel != null) {
                        Text(
                            text = appLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        TodayUsageText(todayUsage)
                        if (dailyTimeRemainingMs != null && dailyLimitMinutes != null && dailyLimitMinutes > 0) {
                            Text(
                                text = OverlayBlockInfo.leftTodayText(dailyTimeRemainingMs, dailyLimitSurface).asString(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = timeRemainingColor(dailyTimeRemainingMs, dailyLimitMinutes)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(ringSize)
                            .onGloballyPositioned {
                                ringRadius = it.size.width / 2f
                                ringMiddle = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f)
                            }
                    ) {
                        BreathingProgressRing(
                            progress = { breathingProgress(elapsed.longValue, totalMs) },
                            modifier = Modifier.fillMaxSize()
                        )
                        Column(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Crossfade(targetState = moment, animationSpec = tween(500), label = "breath") { now ->
                                Text(
                                    text = stringResource(
                                        when (now) {
                                            BreathingMoment.IN -> R.string.overlay_breathe_in
                                            BreathingMoment.OUT -> R.string.overlay_breathe_out
                                            BreathingMoment.CHOOSE -> R.string.overlay_mirror_still_want_it
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        // The question is new information: a screen reader says it.
                                        .then(
                                            if (now == BreathingMoment.CHOOSE) {
                                                Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                            } else {
                                                Modifier
                                            }
                                        ),
                                    style = MaterialTheme.typography.headlineLarge,
                                    fontWeight = FontWeight.Light,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    textAlign = TextAlign.Center
                                )
                            }
                            if (!done) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.overlay_breathing_remaining, remainingSeconds),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    // One slot, sized for the button from the start, for the line and then the way in.
                    Box(modifier = Modifier.heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
                        if (done) {
                            OpenAppButton(appLabel = appLabel, onOpen = onComplete)
                        } else {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // The way out: big, centred, under the exercise.
                    LeaveButton(onClick = onCancel)

                    Spacer(Modifier.height(16.dp))

                    // The redirect app: one tap leaves for somewhere better, through the same walk-away.
                    redirect()

                    EmergencyPassAction(
                        canUse = canUseEmergencyPass,
                        locked = emergencyLocked,
                        nextPassMs = nextPassMs,
                        onUse = onUseEmergencyPass
                    )

                    RuleFooter(ruleName = ruleName, until = untilText)
                }
            }
        }
    }
}

private val RING_SIZE = 272.dp

/** What the words in the ring are saying: the breath, then the question. */
private enum class BreathingMoment { IN, OUT, CHOOSE }

/**
 * The exercise's clock: milliseconds the user has actually spent looking at it, moving every frame
 * until it covers [totalMs], where it stops.
 */
@Composable
private fun rememberBreathingClock(totalMs: Long): LongState {
    // Held outside the lifecycle block so it survives a pause, and accumulated per visible segment
    // rather than measured from a single start timestamp: otherwise time spent away from the
    // overlay would still count down (#8).
    val elapsedMs = remember { mutableLongStateOf(0L) }

    // Runs ONLY while the overlay is on screen (issue #8). "X left today" is deliberately NOT ticked
    // down here: while this overlay is up the blocked app is paused, so UsageStatsManager accrues
    // nothing against the budget, and draining it would show time the user is not spending.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, totalMs) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var segmentStart = System.currentTimeMillis()
            while (true) {
                val now = System.currentTimeMillis()
                elapsedMs.longValue = advanceBreathingElapsed(elapsedMs.longValue, segmentStart, now)
                segmentStart = now
                if (isBreathingComplete(elapsedMs.longValue, totalMs)) break
                // The next frame, not an animation: it keeps time with "Remove animations" on too.
                withFrameMillis { }
            }
        }
    }
    return elapsedMs
}

/**
 * Fold the wall-clock duration of the segment that just ended into the accumulated visible time.
 * Clamped at zero so a backwards clock jump (NTP correction, timezone change) can never rewind
 * progress and strand the user on the exercise.
 */
internal fun advanceBreathingElapsed(elapsedMs: Long, segmentStartMs: Long, nowMs: Long): Long =
    elapsedMs + (nowMs - segmentStartMs).coerceAtLeast(0L)

/** Fraction of the exercise completed, clamped to 0f..1f. A zero-length exercise reads as done. */
internal fun breathingProgress(elapsedMs: Long, totalMs: Long): Float =
    if (totalMs <= 0L) 1f else (elapsedMs.toFloat() / totalMs).coerceIn(0f, 1f)

/** True once the accumulated visible time has covered the configured exercise length. */
internal fun isBreathingComplete(elapsedMs: Long, totalMs: Long): Boolean = elapsedMs >= totalMs
