package com.astraedus.nudge.ui.overlay

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The wait of a DELAY-family block: [totalSeconds] counted down to zero, one frame at a time.
 *
 * The number and the ring both read this one clock, so they cannot drift apart: [remainingSeconds]
 * changes once a second, [fractionLeft] on every frame.
 *
 * One object so that a body which can change its picture mid-wait (MIRROR, falling back from the
 * camera to the plain delay body) keeps ONE clock: the fallback neither restarts the wait nor runs
 * a second countdown that could complete twice.
 */
@Stable
class BlockCountdown internal constructor(val totalSeconds: Int, val askFirst: Boolean) {
    private val totalMs = totalSeconds * 1000L

    /** Time spent looking at the block so far; it stops at the full wait. */
    private var elapsedMs by mutableLongStateOf(0L)

    /** Whole seconds left, rounded up. Derived, so a reader recomposes once a second, not per frame. */
    val remainingSeconds: Int by derivedStateOf { BreathPacer.remainingSeconds(elapsedMs, totalMs) }

    /**
     * How much of the wait is left: 1 at the start, 0 at the end. It moves every frame, so read it
     * while drawing (the ring's `progress` lambda), not while composing.
     */
    val fractionLeft: Float get() = 1f - breathingProgress(elapsedMs, totalMs)

    /** True from the moment the wait has reached zero. */
    val finished: Boolean get() = remainingSeconds <= 0

    /** True once the wait is over and the screen is asking instead of opening the app (#213). */
    val asking: Boolean get() = askFirst && finished

    /** Count [visibleMs] more of the wait. Time never runs backwards, and never past the end. */
    internal fun advance(visibleMs: Long) {
        elapsedMs = (elapsedMs + visibleMs.coerceAtLeast(0L)).coerceAtMost(totalMs.coerceAtLeast(0L))
    }
}

/**
 * Remember the countdown for this block and run it. At zero it calls [onComplete] exactly once, or,
 * with [askFirst] ("Ask before opening", the default), calls nothing: [BlockCountdown.asking] turns
 * true and the app opens from the body's [ContinueButton].
 *
 * Unkeyed by design: BlockOverlayActivity composes the block body under a per-delivery key, so a
 * new block already gets fresh state (issue #15). Keying here on the seconds would look like a fix
 * but miss the common case: two apps both on the default 15s delay would still share it.
 *
 * The countdown ticks ONLY while the overlay is actually on screen (issue #8). A plain
 * LaunchedEffect(Unit) with a `delay()` in it kept counting after the user tabbed out, so
 * the timer reached zero invisibly and granted passthrough while they were on the launcher, and
 * returning to the app then opened it with no delay at all. The count lives OUTSIDE the block
 * below, so a pause resumes where it left off instead of restarting, and each visible stretch is
 * measured from its own first frame, so time spent away is never added.
 *
 * repeatOnLifecycle cancels the block below RESUMED and starts a NEW one from the top on re-entry,
 * so once the count has reached zero a pause/resume cycle would fall straight through the loop and
 * fire onComplete a second time. The guard makes completion exactly-once: onComplete grants
 * passthrough, and this path must never be able to grant it twice.
 */
@Composable
fun rememberBlockCountdown(delaySeconds: Int, askFirst: Boolean, onComplete: () -> Unit): BlockCountdown {
    val countdown = remember { BlockCountdown(delaySeconds, askFirst) }
    val completed = remember { AtomicBoolean(false) }
    val currentOnComplete by rememberUpdatedState(onComplete)
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastFrame = withFrameMillis { it }
            while (!countdown.finished) {
                // The frame clock, not an animation: monotonic, so changing the phone's time cannot
                // shorten the wait, and it keeps time with "Remove animations" on too.
                val frame = withFrameMillis { it }
                countdown.advance(frame - lastFrame)
                lastFrame = frame
                // "X left today" is deliberately NOT ticked down here: while this overlay is up the
                // blocked app is paused, so UsageStatsManager accrues nothing against the budget.
                // Draining the display would show the user spending time they are not spending.
            }
            if (!askFirst && completed.compareAndSet(false, true)) currentOnComplete()
        }
    }
    return countdown
}
