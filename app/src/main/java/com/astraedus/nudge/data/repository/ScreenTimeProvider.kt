package com.astraedus.nudge.data.repository

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.usage.DailyUsageAccumulator
import com.astraedus.nudge.domain.usage.ForegroundSpanTracker
import com.astraedus.nudge.domain.usage.HourlyUsageAccumulator
import com.astraedus.nudge.domain.usage.UsageEventKind
import com.astraedus.nudge.domain.usage.WeeklyUsage
import com.astraedus.nudge.util.hasUsageAccess

/**
 * Provides screen time data from Android's UsageStatsManager.
 *
 * This is the correct data source for "Screen Time" display. The internal
 * Room DB (usage_events table) only logs block/allow decisions and does NOT
 * track foreground duration at all — it carried an always-zero `durationMs`
 * column until issue #22 removed it.
 *
 * **One app is in the foreground at a time.** Every read here goes through
 * [ForegroundSpanTracker], which turns the event stream into non-overlapping spans, so no two
 * apps can be billed for the same minute and no day can add up to more than the day. Each read
 * path used to pair events with its own `package -> startTime` map, which allowed exactly that:
 * a real phone reported ~17 hours of screen time before lunchtime, because several apps held
 * open spans at once and each was credited from its RESUMED through to now (v1.15.1).
 *
 * Requires PACKAGE_USAGE_STATS permission (granted via Settings > Special Access > Usage Access).
 * Returns 0 gracefully when permission is missing.
 *
 * **A failed read is no usage on screen, never a crash (K022).** `queryEvents` is a binder call,
 * and on Android 15+ a large result comes back in slices that a SECOND binder call fetches while
 * the result is being unparcelled; when that fetch fails the platform throws
 * `BadParcelableException`, a RuntimeException. Every read here used to catch only
 * `SecurityException`, so on Android 16 phones the Home screen's 30 s poll took the app down
 * (Play vitals group 30d5ab9b, 1.34.1 / vc89). The public reads below are for SCREENS and go through
 * [readOr], which turns any RuntimeException into the read's empty result. The one enforcement
 * read, [readPerAppSessionStats], deliberately does not: see its KDoc.
 *
 * **The home screen and System UI are not screen time (#253).** They are how you get around the
 * phone, not something you use on it, so [notApps] is left out of every total and list a screen
 * shows ([getWeeklyUsage], [getHourlyScreenTime]). They are still fed to the tracker, because going
 * home is what ends an app's span. The per-app reads are untouched: they answer for one named
 * package, and a daily limit must count what it always counted.
 *
 * Provided by `RepositoryModule`, which supplies [notApps] from the device.
 */
class ScreenTimeProvider(
    private val context: Context,
    private val timeTracker: TimeTracker,
    rootLogger: NudgeLog = NudgeLog.NoOp,
    /** Home screens and System UI on this phone, resolved on each read: the launcher can change. */
    val notApps: () -> Set<String> = { emptySet() },
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val log: NudgeLog = rootLogger.tagged("ScreenTimeProvider")

    /** Foreground time for one app over a range, plus how many sessions it was spread over. */
    data class SessionStats(val totalMs: Long, val sessionCount: Int) {
        /** Mean session length, or null when there is nothing to average. */
        val averageMs: Long? get() = if (sessionCount > 0) totalMs / sessionCount else null
    }

    private val usageStatsManager: UsageStatsManager? by lazy {
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
    }

    /**
     * Check if Usage Access permission is granted.
     *
     * Delegates to the one shared [hasUsageAccess]: this used to be a byte-identical copy of
     * the check in `SettingsScreen`, and both called an API 29 method on a `minSdk 26` app.
     */
    fun hasPermission(): Boolean = hasUsageAccess(context)

    /**
     * Per-app foreground time AND the number of foreground sessions that produced it, for
     * an arbitrary range — one `queryEvents` pass, one place that pairs RESUMED with PAUSED.
     *
     * This is a RANGE primitive, not a day one. Day-scoped and week-scoped totals all come from
     * [getWeeklyUsage] instead, so the bars and the drill-down under them can never be two
     * different computations of the same calendar day (they were, and they disagreed).
     *
     * The session count is what makes an *average session length* computable
     * (`totalMs / sessionCount`), which the Willpower screen uses to estimate how much
     * time a walk-away actually saved.
     *
     * For screens: a failed read is an empty map (K022). Enforcement reads [readPerAppSessionStats].
     */
    fun getPerAppSessionStats(rangeStartMs: Long, rangeEndMs: Long): Map<String, SessionStats> =
        readOr("session stats", { emptyMap() }) { readPerAppSessionStats(rangeStartMs, rangeEndMs) }

    /**
     * [getPerAppSessionStats] for ENFORCEMENT: missing usage access is still an empty map, as it
     * always was, but any other read failure is THROWN, not turned into "no usage".
     *
     * Why the difference: today's foreground time is what a daily limit is spent against, and
     * every enforcement caller already decides for itself what a failed read means (the block
     * evaluation is abandoned for that one event and the next event evaluates afresh, the
     * auto-kick verdict is None, the "time left" overlay skips that tick, the countdown's usage
     * line is left off). Reading a failure as 0 ms here would replace all of that with a confident
     * "nothing used today": decisions made on a false number, and a "time left" line showing the
     * whole limit. K022 changes what screens show, not what enforcement decides.
     */
    fun readPerAppSessionStats(rangeStartMs: Long, rangeEndMs: Long = UNTIL_NOW): Map<String, SessionStats> {
        val perApp = mutableMapOf<String, SessionStats>()
        val read = readSpans(rangeStartMs, rangeEndMs) { pkg, startMs, endMs ->
            val existing = perApp[pkg] ?: SessionStats(0L, 0)
            perApp[pkg] = SessionStats(
                totalMs = existing.totalMs + (endMs - startMs),
                sessionCount = existing.sessionCount + 1
            )
        }
        return if (read) perApp else emptyMap()
    }

    /**
     * Every foreground span between [rangeStartMs] and [rangeEndMs], in order, for a caller that
     * adds them up its own way (a daily limit that leaves out a timed session, #261). An enforcement
     * read, with [readPerAppSessionStats]' failure rule: false without usage access or for an empty
     * range, any other failure is thrown.
     *
     * The app in front has no end yet, and counts only when the range reaches the present. "Until
     * now" is therefore [UNTIL_NOW], never the caller's own `System.currentTimeMillis()`: this
     * method reads the clock again, and when a millisecond passed in between, the caller's "now" was
     * already the past and the whole sitting the user was in was left out. A spent daily limit then
     * read as unspent, now and then.
     */
    fun readSpans(
        rangeStartMs: Long,
        rangeEndMs: Long = UNTIL_NOW,
        onSpan: (packageName: String, startMs: Long, endMs: Long) -> Unit
    ): Boolean {
        return try {
            val usm = usageStatsManager ?: return false
            val now = clock()
            val effectiveEnd = rangeEndMs.coerceAtMost(now)
            if (rangeStartMs >= effectiveEnd) return false

            val events = usm.queryEvents(rangeStartMs, effectiveEnd) ?: return false
            val tracker = ForegroundSpanTracker(onSpan = onSpan)
            feed(events, tracker)
            tracker.finish(nowMs = now, extendOpenSpanToNow = rangeEndMs >= now)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * Per-day, per-app foreground time for the [WEEK_DAYS]-day window ending at [lastDayStartMs].
     *
     * **The one source of truth for every day-scoped screen-time number in the app** — the weekly
     * bars, the day drill-down's hero total, and its per-app list all read this single value.
     *
     * It replaced a `queryUsageStats(INTERVAL_DAILY)` series that ran beside the drill-down's
     * event-based computation. Those pre-aggregated buckets are stale and midnight-misaligned on
     * Android 12+ (see [getPerAppSessionStats]), so the two could flatly contradict each other:
     * a Wednesday bar rendered tall and dark while drilling into that Wednesday showed "0s" and
     * "No usage recorded". Both are now the same numbers, not merely two computations expected
     * to agree.
     *
     * **One pass, not seven.** A single `queryEvents` over the whole window feeds
     * [DailyUsageAccumulator], which splits each RESUMED->PAUSED span across the days it covers.
     * Seven per-day queries would cost seven binder round-trips on every 30 s Home/Stats poll on
     * a 3 GB Pixel 3, and could not see a session crossing midnight at all — each half would be
     * an unpaired event in its own day's query and would be dropped from both.
     *
     * Day boundaries come from `TimeTracker.startOfDayDaysBefore` (calendar arithmetic), so they
     * are true local midnights either side of a DST transition.
     *
     * Returns a zeroed window (right shape, no data) without permission, on a read failure (any
     * RuntimeException from the platform read, K022), or for a window that lies entirely in the
     * future.
     *
     * @param lastDayStartMs start-of-day epoch millis for the last day of the window (default: today)
     */
    fun getWeeklyUsage(lastDayStartMs: Long = timeTracker.startOfToday()): WeeklyUsage {
        val dayStarts = (WEEK_DAYS - 1 downTo 0).map { daysAgo ->
            timeTracker.startOfDayDaysBefore(lastDayStartMs, daysAgo)
        }
        // A negative "days before" walks forward: the exclusive end of the window is the start of
        // the day AFTER the last one. Calendar arithmetic again, not `+ DAY_MS`.
        val windowEndMs = timeTracker.startOfDayDaysBefore(lastDayStartMs, -1)
        val windowStartMs = dayStarts.first()

        return readOr("weekly usage", { WeeklyUsage.empty(dayStarts) }) {
            val usm = usageStatsManager ?: return WeeklyUsage.empty(dayStarts)
            val now = clock()
            val effectiveEnd = windowEndMs.coerceAtMost(now)
            if (windowStartMs >= effectiveEnd) return WeeklyUsage.empty(dayStarts)

            val events = usm.queryEvents(windowStartMs, effectiveEnd)
                ?: return WeeklyUsage.empty(dayStarts)
            val accumulator = DailyUsageAccumulator(dayStarts + windowEndMs)
            feed(events, accumulator.eventSink)

            WeeklyUsage(dayStarts, accumulator.finish(windowEndMs = windowEndMs, nowMs = now)).without(notApps())
        }
    }

    /**
     * Get per-hour screen time breakdown for an arbitrary day.
     * Returns a list of 24 entries (index = hour 0-23), each value in milliseconds.
     *
     * @param dayStartMs start of the day (midnight), epoch millis
     * @param dayEndMs end of the day (next midnight or now for today), epoch millis
     */
    fun getHourlyScreenTime(dayStartMs: Long, dayEndMs: Long): List<Long> =
        hourlyScreenTime(dayStartMs, dayEndMs, packageName = null)

    /**
     * Get per-hour screen time breakdown for a specific app on an arbitrary day.
     *
     * @param packageName the app's package name
     * @param dayStartMs start of the day (midnight), epoch millis
     * @param dayEndMs end of the day (next midnight or now for today), epoch millis
     */
    fun getPerAppHourlyScreenTime(packageName: String, dayStartMs: Long, dayEndMs: Long): List<Long> =
        hourlyScreenTime(dayStartMs, dayEndMs, packageName)

    /**
     * The one hourly read, for the whole device ([packageName] null) or for one app.
     *
     * **Every event is fed to the tracker, and the filter is applied to the resulting spans, not
     * to the stream.** Filtering first is what the per-app version used to do, and it blinded the
     * tracker: without the other apps' RESUMED events nothing could tell it this app had stopped
     * being foreground, so one missing PAUSED billed the app through to now and painted hours the
     * phone spent in a pocket.
     *
     * A failed read (K022) is 24 empty hours.
     */
    private fun hourlyScreenTime(
        dayStartMs: Long,
        dayEndMs: Long,
        packageName: String?
    ): List<Long> {
        return readOr("hourly screen time", { HourlyUsageAccumulator.empty() }) {
            val usm = usageStatsManager ?: return HourlyUsageAccumulator.empty()
            val now = clock()
            val effectiveEnd = dayEndMs.coerceAtMost(now)
            if (dayStartMs >= effectiveEnd) return HourlyUsageAccumulator.empty()

            val events = usm.queryEvents(dayStartMs, effectiveEnd)
                ?: return HourlyUsageAccumulator.empty()

            val accumulator = HourlyUsageAccumulator(dayStartMs, effectiveEnd)
            // The whole device leaves out the home screen and System UI, as the day's total does,
            // so the hours add up to the number above them.
            val left = if (packageName == null) notApps() else emptySet()
            val tracker = ForegroundSpanTracker { pkg, startMs, endMs ->
                val counts = if (packageName == null) pkg !in left else pkg == packageName
                if (counts) accumulator.add(startMs, endMs)
            }
            feed(events, tracker)
            tracker.finish(nowMs = now, extendOpenSpanToNow = dayEndMs >= now)

            accumulator.totals()
        }
    }

    /**
     * The one guard for the SCREEN reads (K022): [read], or [empty] if the platform read throws.
     *
     * RuntimeException, not a list of types: the crash was `BadParcelableException`, but a dead
     * system_server or an oversized binder reply reach us as other RuntimeExceptions, and a screen
     * showing one poll of "no usage" is always better than the app closing. Missing usage access
     * (`SecurityException`) is the normal no-permission state, so it is not logged; anything else
     * is, once per failed read (the Home poll is every 30 s, so a persistent failure is one line
     * per poll, not a flood).
     *
     * Inline on purpose: the reads above keep their early `?: return <empty>` exits, which return
     * from the enclosing read with the same empty value the guard would have given.
     */
    private inline fun <T> readOr(what: String, empty: () -> T, read: () -> T): T =
        try {
            read()
        } catch (_: SecurityException) {
            empty()
        } catch (e: RuntimeException) {
            log.w("$what: usage read failed, showing no usage for this read", e)
            empty()
        }

    /**
     * Walks a `queryEvents` cursor into a [ForegroundSpanTracker] — the **one** place platform
     * event types are interpreted, shared by the weekly bars, the hourly heatmap and the session
     * stats. Three hand-rolled copies of this loop is how the three of them came to disagree.
     *
     * `ACTIVITY_STOPPED`, `SCREEN_NON_INTERACTIVE`, `KEYGUARD_SHOWN` and `DEVICE_SHUTDOWN` all
     * close the open span. The screen-off pair is the important one: a phone put down mid-session
     * often never delivers the app's own `ACTIVITY_PAUSED`, and before these were handled that
     * app kept accruing "screen time" for as long as the phone stayed dark. They are device-level
     * events, reported by the platform under package `"android"`, and the constants are added
     * after our minSdk of 26 — harmless, since they are compile-time ints and an older device
     * simply never emits them (`ACTIVITY_RESUMED` itself is an API-29 constant).
     *
     * `SCREEN_INTERACTIVE` and `KEYGUARD_HIDDEN` are read too (#253): between screen-off and
     * screen-on nothing is credited, because a screen saver resumes an activity in the dark.
     * The rules live in [ForegroundSpanTracker.onEvent]; this loop only names the events.
     */
    private fun feed(events: UsageEvents, tracker: ForegroundSpanTracker) {
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            // Naming only: what each event MEANS is decided in ForegroundSpanTracker.onEvent, so a
            // recorded dumpsys capture replays through the same decision in a JVM test.
            val kind = when (event.eventType) {
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> UsageEventKind.SCREEN_NON_INTERACTIVE
                UsageEvents.Event.SCREEN_INTERACTIVE -> UsageEventKind.SCREEN_INTERACTIVE
                UsageEvents.Event.KEYGUARD_SHOWN -> UsageEventKind.KEYGUARD_SHOWN
                UsageEvents.Event.KEYGUARD_HIDDEN -> UsageEventKind.KEYGUARD_HIDDEN
                UsageEvents.Event.DEVICE_SHUTDOWN -> UsageEventKind.DEVICE_SHUTDOWN
                UsageEvents.Event.ACTIVITY_RESUMED -> UsageEventKind.ACTIVITY_RESUMED
                UsageEvents.Event.ACTIVITY_PAUSED -> UsageEventKind.ACTIVITY_PAUSED
                UsageEvents.Event.ACTIVITY_STOPPED -> UsageEventKind.ACTIVITY_STOPPED
                else -> null
            } ?: continue
            tracker.onEvent(kind, event.packageName, event.className, event.timeStamp)
        }
    }

    companion object {
        /**
         * Days in a weekly window. Aliases the domain's one definition so a trailing week means
         * the same span here, on the dashboard and in the widgets. Must match
         * `StatsDaySelection.WINDOW_DAYS` — the screens index
         * into [WeeklyUsage] by the bar the user tapped. Pinned by `WeeklyUsageTest`.
         */
        const val WEEK_DAYS = TimeTracker.WEEK_DAYS

        /** A range that runs up to the moment it is read, the app in front included. See [readSpans]. */
        const val UNTIL_NOW = Long.MAX_VALUE
    }
}
