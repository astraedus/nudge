package com.astraedus.nudge.domain.usage

/**
 * Turns a raw `UsageEvents` stream into **non-overlapping** foreground spans.
 *
 * **Why this exists.** Every screen-time number in the app used to pair `ACTIVITY_RESUMED` with
 * `ACTIVITY_PAUSED` through a `package -> startTime` map — three separate copies of it, one per
 * read path. A map keyed by package can hold several open spans at once, and each one was then
 * credited *from its RESUMED all the way to now*. Two consequences, both reported from a real
 * daily-driver phone as **~17 hours of screen time before lunchtime**:
 *
 * 1. Nothing said only ONE app can be in the foreground. Whenever a PAUSED went missing — a
 *    killed process, a dropped event, an activity the platform stopped without pausing — that
 *    app's span stayed open while the next app opened its own. Their totals then covered the
 *    same wall-clock minutes, so a day could add up to far more than 24 hours.
 * 2. An open span had no upper bound. A RESUMED from three days ago with no matching close was
 *    worth three days of "screen time", spread across every bar in between.
 *
 * This tracker is the single answer to "which app is in the foreground, from when":
 *
 * - **One span at a time.** A RESUMED for a different package closes the open one *at that
 *   instant* — the app the user just left stopped being foreground exactly when the next one
 *   started. Sum over apps of foreground time in any interval can therefore never exceed the
 *   interval itself, which is what makes the "a day cannot exceed 24 hours" guarantee structural
 *   rather than a clamp bolted on afterwards.
 * - **Everything that ends the foreground ends the span**: PAUSED, the STOPPED of the very
 *   activity that opened it, the screen going non-interactive, the keyguard appearing, the device
 *   shutting down. The screen turning off is the important one — it is the moment a phone left in
 *   a pocket stops accruing time, and the old code had no idea it had happened.
 * - **Nothing is foreground while the screen is dark** (#253). After `SCREEN_NON_INTERACTIVE`
 *   no span is credited until the screen is reported on again (`SCREEN_INTERACTIVE`, or
 *   `KEYGUARD_HIDDEN`, which only an unlock produces). The platform keeps reporting activities
 *   while the screen is off: a screen saver ("screen saver while charging") starts with
 *   `SCREEN_NON_INTERACTIVE` and then *resumes an activity*, and before this rule that RESUMED
 *   reopened a span in the dark. On a phone where nothing closed it again, the screen saver
 *   was billed until morning (#253: ~3 h of System UI and ~5 h of launcher, 12am-6am, gone the
 *   night the screen saver was switched off).
 * - **A screen saver is never usage.** Its activity ([isScreenSaverActivity]) ends the
 *   foreground instead of opening a span, for phones that do not report the screen going
 *   non-interactive when one starts.
 * - **An open span is inferred, so it is capped** ([openTailLimitMs]). Only the *start* of that
 *   span was observed; extending it to "now" with no limit is how a lost close event became a
 *   day of usage. Time we actually measured (both endpoints seen) is never capped.
 *
 * Pure Kotlin, no Android types — the platform loop lives in `ScreenTimeProvider`, which feeds
 * every read path (weekly bars, hourly heatmap, Willpower's session stats) through this one
 * class. JVM-tested in `ForegroundSpanTrackerTest`.
 *
 * Not thread-safe. Build one, feed it in timestamp order, [finish] it, discard it.
 *
 * @param openTailLimitMs how far a still-open span may be extended towards "now".
 * @param onSpan receives each closed span as `[startMs, endMs)`, in order, never overlapping.
 */
class ForegroundSpanTracker(
    private val openTailLimitMs: Long = DEFAULT_OPEN_TAIL_LIMIT_MS,
    private val onSpan: (packageName: String, startMs: Long, endMs: Long) -> Unit
) {

    private var openPackage: String? = null
    private var openClassName: String? = null
    private var openStartMs = 0L

    /** End of the last emitted span — spans are a partition of time, so none may reach back past it. */
    private var lastEmittedEndMs = Long.MIN_VALUE

    /**
     * The screen was last reported non-interactive and has not been reported on since (#253).
     * A span opened in this state is held, not credited: it is credited from the moment the
     * screen comes back on, or dropped if it closes first.
     *
     * Starts false: the stream starts at an arbitrary instant and we cannot see the screen
     * state before it. [onScreenOn] covers that case from the other side, by moving the start of
     * any span still open forward to the moment the screen came on.
     */
    private var screenDark = false

    /** The stream's dispatch: one platform event, already named. `ScreenTimeProvider.feed` calls this. */
    fun onEvent(kind: UsageEventKind, packageName: String?, className: String?, timestampMs: Long) {
        when (kind) {
            UsageEventKind.SCREEN_NON_INTERACTIVE -> onScreenOff(timestampMs)
            UsageEventKind.SCREEN_INTERACTIVE,
            UsageEventKind.KEYGUARD_HIDDEN -> onScreenOn(timestampMs)
            UsageEventKind.KEYGUARD_SHOWN -> onForegroundEnded(timestampMs)
            UsageEventKind.DEVICE_SHUTDOWN -> onDeviceShutdown(timestampMs)
            UsageEventKind.ACTIVITY_RESUMED -> packageName?.let { onResumed(it, className, timestampMs) }
            UsageEventKind.ACTIVITY_PAUSED -> packageName?.let { onPaused(it, timestampMs) }
            UsageEventKind.ACTIVITY_STOPPED -> packageName?.let { onStopped(it, className, timestampMs) }
        }
    }

    /**
     * An activity moved to the foreground.
     *
     * A different package taking the foreground **closes** whatever was open, at this timestamp.
     * A second RESUMED for the package already open keeps the span open and moves its start
     * forward ([kotlin.math.max], so an out-of-order event cannot lengthen it): the later
     * timestamp is the one the app is demonstrably foreground from, and crediting the earlier one
     * would invent time the user did not spend. That is the reading the single-day path has
     * always used for a malformed sequence.
     */
    fun onResumed(packageName: String, className: String?, timestampMs: Long) {
        if (className != null && isScreenSaverActivity(className)) {
            // The phone is showing a screen saver: whatever was foreground stopped being used
            // here, and the screen saver itself is not something the user is doing (#253).
            closeOpenSpan(timestampMs)
            return
        }
        if (packageName == openPackage) {
            openStartMs = maxOf(openStartMs, timestampMs)
            openClassName = className
            return
        }
        closeOpenSpan(timestampMs)
        openPackage = packageName
        openClassName = className
        openStartMs = timestampMs
    }

    /** A PAUSED for anything other than the open package has no start to measure from — ignored. */
    fun onPaused(packageName: String, timestampMs: Long) {
        if (packageName != openPackage) return
        closeOpenSpan(timestampMs)
    }

    /**
     * An activity became invisible (`ACTIVITY_STOPPED`) — a backstop for a PAUSED the platform
     * never delivered.
     *
     * Matched on the **class**, not just the package. Moving between two activities of one app
     * emits `A PAUSED, B RESUMED, A STOPPED`; treating that trailing STOPPED as "this package is
     * no longer foreground" would close B's freshly opened span and lose the whole visit. Only
     * the STOPPED of the exact activity that opened the span ends it.
     */
    fun onStopped(packageName: String, className: String?, timestampMs: Long) {
        if (packageName != openPackage) return
        if (className == null || className != openClassName) return
        closeOpenSpan(timestampMs)
    }

    /**
     * Nothing is in the foreground any more, whatever was: the screen went non-interactive, the
     * keyguard came up, or the device shut down.
     *
     * These are device-level events (the platform reports them under package `"android"`), and
     * they are the reason a phone that goes into a pocket mid-session stops accruing time even
     * when the app's own PAUSED never arrives.
     */
    fun onForegroundEnded(timestampMs: Long) {
        closeOpenSpan(timestampMs)
    }

    /**
     * `SCREEN_NON_INTERACTIVE`: the open span ends here, and nothing opened until the screen is on
     * again counts (#253). Captured on a Pixel 3 / Android 12 with the screen saver set to start
     * while charging: `SCREEN_NON_INTERACTIVE` at 22:03:40, the launcher PAUSED and the screen
     * saver's activity RESUMED at 22:03:41 (`test/resources/usage-captures/`).
     */
    fun onScreenOff(timestampMs: Long) {
        closeOpenSpan(timestampMs)
        screenDark = true
    }

    /**
     * `SCREEN_INTERACTIVE` or `KEYGUARD_HIDDEN`: the screen is on. A span still open was opened in
     * the dark (or before the stream began, when we could not see the screen), so it is credited
     * from now, not from its RESUMED.
     */
    fun onScreenOn(timestampMs: Long) {
        screenDark = false
        if (openPackage != null) openStartMs = maxOf(openStartMs, timestampMs)
    }

    /**
     * `DEVICE_SHUTDOWN` ends the foreground, and forgets the screen state: after a reboot we have
     * no event saying the screen is on, and assuming it is dark would zero everything after it.
     */
    fun onDeviceShutdown(timestampMs: Long) {
        closeOpenSpan(timestampMs)
        screenDark = false
    }

    /**
     * Closes the stream.
     *
     * A span still open is time we have **not** measured — only its start was observed — so it is
     * counted only when the caller's window actually reaches the present
     * ([extendOpenSpanToNow]), and then only as far as [openTailLimitMs] past its start. For a
     * window that has already ended, an open span means the closing event fell outside the query,
     * and inventing an end would credit a past day with time we cannot see.
     *
     * Idempotent: the open span is consumed, so a second call adds nothing.
     */
    fun finish(nowMs: Long, extendOpenSpanToNow: Boolean) {
        if (openPackage != null && extendOpenSpanToNow && !screenDark) {
            closeOpenSpan(minOf(nowMs, openStartMs + openTailLimitMs))
        }
        openPackage = null
        openClassName = null
    }

    private fun closeOpenSpan(endMs: Long) {
        val packageName = openPackage ?: return
        val startMs = openStartMs
        openPackage = null
        openClassName = null
        // Opened while the screen was dark and closed before it came back on: nothing was used.
        if (screenDark) return

        // Never reach back into an already-emitted span: consumers add spans up, so an overlap
        // would be double-counted. Nothing above can produce one; this keeps that true if
        // something later does.
        val start = maxOf(startMs, lastEmittedEndMs)
        if (start >= endMs) return
        lastEmittedEndMs = endMs
        onSpan(packageName, start, endMs)
    }

    companion object {
        /**
         * How far a still-open span may be extended towards "now" — 4 hours.
         *
         * With screen-off, keyguard, shutdown and STOPPED all closing spans, a span still open
         * means the screen has been on and this one app foreground the whole time since its
         * RESUMED. Four hours covers a genuinely long film or gaming session; past that, the far
         * likelier explanation is a close event we never received, and the honest answer is to
         * stop counting rather than to keep billing an app for a phone that is not even on.
         *
         * This caps only what is INFERRED. A span whose end we actually observed is never
         * shortened, however long it is.
         */
        const val DEFAULT_OPEN_TAIL_LIMIT_MS = 4L * 60L * 60L * 1000L

        /**
         * The activity Android hosts every screen saver in (API 30+), whatever app the screen
         * saver comes from: the platform starts it in the screen saver's own package, so the
         * package name says nothing (deskclock on the bench Pixel 3, System UI on newer Pixels).
         * Matched on this class-name suffix: the bench Pixel 3 (Android 12) reported the class
         * under the public `service.dreams` package, and AOSP first put it under
         * `com.android.internal`; the suffix covers both. (A suffix, not the full name, also keeps
         * a platform package name out of domain/, which `LayerDependencyTest` scans for.)
         */
        const val SCREEN_SAVER_ACTIVITY_SUFFIX = ".service.dreams.DreamActivity"

        /** True for the activity a screen saver runs in. */
        fun isScreenSaverActivity(className: String): Boolean =
            className.endsWith(SCREEN_SAVER_ACTIVITY_SUFFIX)
    }
}
