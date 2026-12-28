package com.astraedus.nudge.domain.nudge

/**
 * The whole-phone "you've been here a while" pause (issue #123, review #136).
 *
 * One SESSION runs from the first unlock until the screen goes off for longer than [GRACE_MS]. Every
 * unlocked screen-on minute counts, across every app, because the failure this exists for is
 * drifting between apps that no per-app rule ever sees. A screen saver is the screen going off for
 * this purpose ([onDreamingStarted]): the platform counts a screen saver as interactive, so it sends
 * no screen-off when one starts, and the clock used to run through a night on the charger (#253).
 *
 * A pause is due one [Config.thresholdMinutes] after the LAST pause (not on a fixed grid), which is
 * what stops a lowered threshold firing a catch-up burst. [onTimerFired] is given the interruption
 * decision from [PhoneNudgePolicy]: when it says no, the pause is deferred (retried) and does not
 * count as shown.
 *
 * The pause doubles from [Config.firstPauseSeconds] to [MAX_PAUSE_SECONDS]. In memory only; a
 * process death forgets the session, the right direction for a nudge.
 *
 * Pure Kotlin, no Android. The caller serialises access (the service calls it on the main thread);
 * [clock] is monotonic elapsed time in production.
 */
class PhoneNudge(
    private val clock: () -> Long,
    private val onPause: (Pause) -> Unit,
    private val schedule: (delayMs: Long) -> Unit,
    private val cancelSchedule: () -> Unit
) {

    /** User settings. Bounds are the UI's ranges, validated here so an import cannot bypass them. */
    data class Config(
        val enabled: Boolean = false,
        val thresholdMinutes: Int = DEFAULT_THRESHOLD_MINUTES,
        val firstPauseSeconds: Int = DEFAULT_FIRST_PAUSE_SECONDS
    ) {
        init {
            require(thresholdMinutes in MIN_THRESHOLD_MINUTES..MAX_THRESHOLD_MINUTES) {
                "thresholdMinutes must be in $MIN_THRESHOLD_MINUTES..$MAX_THRESHOLD_MINUTES"
            }
            require(firstPauseSeconds in MIN_PAUSE_SECONDS..MAX_PAUSE_SECONDS) {
                "firstPauseSeconds must be in $MIN_PAUSE_SECONDS..$MAX_PAUSE_SECONDS"
            }
        }
    }

    /** What the pause screen shows. [minutes] is the real session time, [seconds] how long it holds. */
    data class Pause(val minutes: Int, val seconds: Int)

    @Volatile
    private var config = Config()

    private var sessionStartMs: Long? = null
    private var segmentStartMs: Long? = null
    private var accumulatedMs: Long = 0L
    private var offAtMs: Long? = null
    private var pausesShown: Int = 0
    private var lastPauseAtMs: Long = 0L

    /**
     * A screen saver is showing. A device fact, not session state, so [reset] keeps it. While it is
     * true only [onUnlocked] (the keyguard dismissed) and [onDreamingStopped] can start the clock.
     */
    private var dreaming: Boolean = false

    /** True while a session is being tracked. For tests and logs. */
    val isActive: Boolean @Synchronized get() = sessionStartMs != null

    @Synchronized
    fun setConfig(value: Config) {
        config = value
        if (!value.enabled) {
            clearLocked()
        } else if (sessionStartMs != null && segmentStartMs != null) {
            // Re-arm against the current threshold, so changing it takes effect in this session.
            cancelSchedule()
            armLocked()
        }
    }

    /**
     * The device was unlocked (the keyguard was dismissed). Starts a session, or resumes one after a
     * brief blank. Nobody dismisses the keyguard over a screen saver, so this also clears [dreaming]:
     * a missed dreaming-stopped can never leave the feature silent.
     */
    @Synchronized
    fun onUnlocked() {
        dreaming = false
        startOrResumeLocked()
    }

    /**
     * The screen is on with the keyguard down, seen from a screen-on or from an app window rather
     * than from an unlock. While a screen saver is showing that is the screen saver, not the user, so
     * it is ignored (#253).
     */
    @Synchronized
    fun onScreenOn() {
        if (dreaming) return
        startOrResumeLocked()
    }

    /**
     * A screen saver started. Ends the screen-on time exactly like [onScreenOff]: the user stopped
     * using the phone, whatever the platform calls the screen's state (#253).
     */
    @Synchronized
    fun onDreamingStarted() {
        dreaming = true
        onScreenOff()
    }

    /**
     * The screen saver ended. [awakeAndUnlocked] is true when it ended onto an unlocked, awake
     * screen (no keyguard, or one not locked yet), which is the user back on the phone: that resumes
     * the session inside the grace window or starts a fresh one. Onto the lock screen, the unlock
     * does that later.
     */
    @Synchronized
    fun onDreamingStopped(awakeAndUnlocked: Boolean) {
        dreaming = false
        if (awakeAndUnlocked) startOrResumeLocked()
    }

    private fun startOrResumeLocked() {
        if (!config.enabled) return
        val now = clock()
        when {
            sessionStartMs == null -> startLocked(now)
            offAtMs != null && now - offAtMs!! <= GRACE_MS -> resumeLocked(now)
            offAtMs != null -> startLocked(now)
            segmentStartMs == null -> resumeLocked(now)
        }
    }

    /**
     * The screen went off: bank the screen-on time and stop the clock. With no segment running the
     * screen was already off, so [offAtMs] stays where it is: the first screen-off is when the user
     * stopped, and a locked wake that goes dark again must not restart the grace window.
     */
    @Synchronized
    fun onScreenOff() {
        cancelSchedule()
        val segment = segmentStartMs ?: return
        val now = clock()
        accumulatedMs += now - segment
        segmentStartMs = null
        offAtMs = now
    }

    /**
     * The armed timer fired. Shows the pause when it is due AND the platform says it may interrupt;
     * otherwise defers and retries, without advancing the escalation.
     */
    @Synchronized
    fun onTimerFired(canInterrupt: Boolean) {
        if (!config.enabled) return
        if (segmentStartMs == null || sessionStartMs == null) return
        val now = clock()
        val elapsed = elapsedLocked(now)
        val due = lastPauseAtMs + thresholdMs()
        if (elapsed < due) {
            schedule(due - elapsed)
            return
        }
        if (!canInterrupt) {
            schedule(DEFER_MS)
            return
        }
        pausesShown++
        onPause(
            Pause(
                minutes = (elapsed / 60_000L).toInt().coerceAtLeast(1),
                seconds = pauseSeconds(pausesShown, config.firstPauseSeconds)
            )
        )
        lastPauseAtMs = elapsed
        armLocked()
    }

    /** Forget the session and the escalation. Used when the feature or Nudge is switched off. */
    @Synchronized
    fun reset() {
        clearLocked()
    }

    private fun startLocked(now: Long) {
        sessionStartMs = now
        segmentStartMs = now
        accumulatedMs = 0L
        offAtMs = null
        pausesShown = 0
        lastPauseAtMs = 0L
        armLocked()
    }

    private fun resumeLocked(now: Long) {
        if (sessionStartMs == null) {
            startLocked(now)
            return
        }
        segmentStartMs = now
        offAtMs = null
        armLocked()
    }

    private fun clearLocked() {
        cancelSchedule()
        sessionStartMs = null
        segmentStartMs = null
        accumulatedMs = 0L
        offAtMs = null
        pausesShown = 0
        lastPauseAtMs = 0L
    }

    private fun armLocked() {
        if (segmentStartMs == null || sessionStartMs == null) return
        val due = lastPauseAtMs + thresholdMs()
        val remaining = due - elapsedLocked(clock())
        schedule(remaining.coerceAtLeast(0L))
    }

    private fun elapsedLocked(now: Long): Long {
        val segment = segmentStartMs ?: return accumulatedMs
        return accumulatedMs + (now - segment).coerceAtLeast(0L)
    }

    private fun thresholdMs(): Long = config.thresholdMinutes * 60_000L

    companion object {
        const val DEFAULT_THRESHOLD_MINUTES = 20
        const val DEFAULT_FIRST_PAUSE_SECONDS = 5

        const val MIN_THRESHOLD_MINUTES = 5
        const val MAX_THRESHOLD_MINUTES = 180
        const val MIN_PAUSE_SECONDS = 5
        const val MAX_PAUSE_SECONDS = 30

        /** A blank shorter than this continues the session, the same window `SittingTracker` uses. */
        const val GRACE_MS = 2 * 60_000L

        /** How soon a deferred pause retries. */
        const val DEFER_MS = 30_000L

        /**
         * The pause for threshold [index] (1-based). Doubles from [firstSeconds], capped at
         * [MAX_PAUSE_SECONDS]: 5, 10, 20, 30, 30...
         */
        fun pauseSeconds(index: Int, firstSeconds: Int): Int {
            if (index <= 1) return firstSeconds.coerceIn(MIN_PAUSE_SECONDS, MAX_PAUSE_SECONDS)
            var seconds = firstSeconds
            repeat(index - 1) {
                seconds *= 2
                if (seconds >= MAX_PAUSE_SECONDS) return MAX_PAUSE_SECONDS
            }
            return seconds.coerceAtMost(MAX_PAUSE_SECONDS)
        }
    }
}
