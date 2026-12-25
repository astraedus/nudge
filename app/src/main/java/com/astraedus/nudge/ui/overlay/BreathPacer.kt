package com.astraedus.nudge.ui.overlay

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Where the breathing exercise is at a given moment, worked out from the time spent on it and
 * nothing else. The picture, the words and the countdown all read this one answer, so they cannot
 * drift apart.
 *
 * The wait is split into WHOLE breaths of about [TARGET_BREATH_MS], stretched or squeezed to fit, so
 * it always ends on a finished breath out and lasts exactly as long as the rule says. (It used to
 * look at the clock only between half-breaths of 4 s, so a 5 s wait took 8 s.)
 *
 * Pure Kotlin; JVM-tested in `BreathPacerTest`.
 */
internal object BreathPacer {

    /** A calm breath: about four seconds in, four seconds out. */
    const val TARGET_BREATH_MS = 8_000L

    /** @property fullness how full the lungs are: 0 = empty, 1 = full. */
    data class Breath(val inhaling: Boolean, val fullness: Float)

    /** The length of one breath in a wait of [totalMs]. */
    fun breathMs(totalMs: Long): Float {
        val breaths = (totalMs / TARGET_BREATH_MS.toFloat()).roundToInt().coerceAtLeast(1)
        return totalMs.toFloat() / breaths
    }

    fun at(elapsedMs: Long, totalMs: Long): Breath {
        // The end of the last breath out, not the start of a breath the wait has no room for.
        if (totalMs <= 0L || elapsedMs >= totalMs) return Breath(inhaling = false, fullness = 0f)
        val breath = breathMs(totalMs)
        val position = (elapsedMs.coerceAtLeast(0L) % breath) / breath
        return if (position < 0.5f) {
            Breath(inhaling = true, fullness = eased(position * 2f))
        } else {
            Breath(inhaling = false, fullness = 1f - eased(position * 2f - 1f))
        }
    }

    /** Whole seconds left, rounded up: the count starts at the full wait and reaches 0 at the end. */
    fun remainingSeconds(elapsedMs: Long, totalMs: Long): Int =
        ((totalMs - elapsedMs).coerceIn(0L, totalMs.coerceAtLeast(0L)) + 999L).div(1000L).toInt()

    /** Slow at both ends, like a breath. */
    private fun eased(t: Float): Float = ((1.0 - cos(PI * t.coerceIn(0f, 1f))) / 2.0).toFloat()
}
