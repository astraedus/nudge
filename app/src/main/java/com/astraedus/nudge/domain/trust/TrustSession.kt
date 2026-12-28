package com.astraedus.nudge.domain.trust

import com.astraedus.nudge.domain.nuke.NukeClockReading

/** One reading of the two clocks a session's end is worked out from. */
data class TrustNow(val wallMs: Long, val clock: NukeClockReading)

/**
 * One timed session ("Override" on screen, #261): the user said which apps they need, what for and for how
 * long, and Nudge lets those apps open until the time is up. It LOOSENS rules for a while and then
 * they apply again by themselves; it never blocks anything.
 *
 * @property packages the apps, in the order they were picked.
 * @property openFeatures the "Open Reels too" switch: false keeps blocks on parts of those apps on.
 * @property startedElapsedMs monotonic clock at the start, with [bootCount] naming the boot it is from.
 * @property endedAtMs wall clock when it ended, or null while it has not been ended.
 * @property usedMs time spent in the apps, worked out once when it ended. Null: not known (running,
 *   or no usage access).
 * @property closed the "Done?" screen was answered, so nothing asks about this session any more.
 */
data class TrustSession(
    val id: Long,
    val reason: String,
    val packages: List<String>,
    val startedAtMs: Long,
    val plannedMs: Long,
    val remindEveryMinutes: Int,
    val openFeatures: Boolean,
    val startedElapsedMs: Long,
    val bootCount: Int?,
    val endedAtMs: Long? = null,
    val usedMs: Long? = null,
    val closed: Boolean = false,
    val photo: String? = null
) {
    /** Long sessions show the reason when an app is opened instead of on a timer. */
    val isLong: Boolean get() = plannedMs >= LONG_MS

    fun covers(packageName: String): Boolean = packageName in packages

    /**
     * Time since the start.
     *
     * Same boot: the monotonic clock alone, so changing the date or time moves nothing. After a
     * reboot that clock started again, so the wall clock is all there is, and a wall clock from
     * BEFORE the start counts as the whole session: a clock that cannot be right must not keep apps
     * open. When the phone will not say its boot count, the later of the two readings.
     */
    fun elapsedMs(now: TrustNow): Long {
        val wall = now.wallMs - startedAtMs
        val sinceStart = now.clock.elapsedMs - startedElapsedMs
        val sameBoot = when {
            sinceStart < 0 -> false
            bootCount != null && now.clock.bootCount != null -> bootCount == now.clock.bootCount
            else -> null
        }
        val elapsed = when (sameBoot) {
            true -> sinceStart
            false -> if (wall < 0) plannedMs else maxOf(wall, now.clock.elapsedMs)
            null -> maxOf(wall, sinceStart)
        }
        return elapsed.coerceIn(0L, plannedMs)
    }

    fun remainingMs(now: TrustNow): Long = plannedMs - elapsedMs(now)

    /** Whether the apps are open right now. The one question every enforcement path asks. */
    fun isRunning(now: TrustNow): Boolean = endedAtMs == null && remainingMs(now) > 0

    /** Not ended yet, but its time is up: something has to write the end down. */
    fun isOverdue(now: TrustNow): Boolean = endedAtMs == null && remainingMs(now) <= 0

    /** When it ended, for one found [isOverdue] at [now]: the moment its time ran out, not later. */
    fun overdueEndMs(now: TrustNow): Long = (startedAtMs + plannedMs).coerceIn(startedAtMs, maxOf(startedAtMs, now.wallMs))

    companion object {
        /** From here up a session is [isLong] (Anti, 2026-12-27: "less than 8 hours"). */
        const val LONG_MS: Long = 8 * 60 * 60_000L
    }
}

/** The lengths the start screen offers and accepts. */
object TrustLimits {
    val LENGTH_CHOICES_MINUTES: List<Int> = listOf(30, 60, 120)
    const val DEFAULT_LENGTH_MINUTES = 60
    const val MIN_LENGTH_MINUTES = 1
    /** Three days, the longest a session can be. */
    const val MAX_LENGTH_MINUTES = 3 * 24 * 60

    /** How long the start button is held, without letting go. The same with Strict Mode on or off. */
    const val HOLD_TO_START_MS = 30_000L

    val REMIND_CHOICES_MINUTES: List<Int> = listOf(10, 25)
    const val DEFAULT_REMIND_MINUTES = 25
    const val MIN_REMIND_MINUTES = 1
    const val MAX_REMIND_MINUTES = 8 * 60

    const val MAX_REASON_CHARS = 120
    const val MAX_NOTE_CHARS = 200

    fun isLong(lengthMinutes: Int): Boolean = lengthMinutes * 60_000L >= TrustSession.LONG_MS
}

/** Everything a new session needs from the start screen. Null from [of] when it cannot start. */
data class TrustRequest(
    val reason: String,
    val packages: List<String>,
    val lengthMinutes: Int,
    val remindEveryMinutes: Int,
    val openFeatures: Boolean
) {
    companion object {
        /** A valid request, or null: no app, no reason, or a length outside [TrustLimits]. */
        fun of(
            reason: String,
            packages: List<String>,
            lengthMinutes: Int,
            remindEveryMinutes: Int,
            openFeatures: Boolean
        ): TrustRequest? {
            val cleanReason = reason.trim().take(TrustLimits.MAX_REASON_CHARS)
            val apps = packages.filter { it.isNotBlank() }.distinct()
            if (cleanReason.isEmpty() || apps.isEmpty()) return null
            if (lengthMinutes !in TrustLimits.MIN_LENGTH_MINUTES..TrustLimits.MAX_LENGTH_MINUTES) return null
            return TrustRequest(
                reason = cleanReason,
                packages = apps,
                lengthMinutes = lengthMinutes,
                remindEveryMinutes = remindEveryMinutes
                    .coerceIn(TrustLimits.MIN_REMIND_MINUTES, TrustLimits.MAX_REMIND_MINUTES),
                openFeatures = openFeatures
            )
        }
    }
}
