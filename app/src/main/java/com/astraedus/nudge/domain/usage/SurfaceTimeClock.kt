package com.astraedus.nudge.domain.usage

/**
 * Counts time on the ONE surface ([SurfaceKey]) on screen, in memory, filed under the day it was
 * spent (#190). Pure; `SurfaceTimeRecorder` owns one, locks it and writes what it [drain]s.
 *
 * The service tells it what is on screen as it finds out ([observe]: a feature detected, a website
 * in the URL bar, or null for "nothing recorded is on screen") and when the user leaves ([stop]: an
 * app change, Home, the screen going off). The clock's periodic tick [confirm]s that the same app is
 * still in front.
 *
 * - **One surface at a time.** Observing a different key closes the open one at that instant, so
 *   time on Reels and time on Explore can never overlap.
 * - **Unconfirmed time is capped** at [maxUnconfirmedMs] past the last observation or confirmation.
 *   Only the START of an open span is ever seen for sure; a lost leave event must cost at most this
 *   much over-count, never the rest of the day. The same reasoning as `ForegroundSpanTracker`'s
 *   open-tail limit.
 * - **Split at local midnight** ([dayStartOf] / [nextDayStartOf], calendar arithmetic, so a DST day
 *   is 23 or 25 hours wide): a span from 23:50 to 00:20 is 10 minutes yesterday and 20 today.
 * - **Time never runs backwards.** A clock that steps back credits nothing for the step.
 *
 * Not thread-safe.
 *
 * @param dayStartOf local midnight that starts the day containing a moment.
 * @param nextDayStartOf local midnight that starts the day after the day starting at the argument.
 */
class SurfaceTimeClock(
    private val dayStartOf: (Long) -> Long,
    private val nextDayStartOf: (Long) -> Long,
    private val maxUnconfirmedMs: Long = DEFAULT_MAX_UNCONFIRMED_MS
) {

    /** A surface on one day: the key of everything counted. */
    data class SurfaceDay(val surface: String, val dayStart: Long)

    private var openKey: String? = null
    private var openOwner: String? = null
    private var openStartMs = 0L
    private var lastSeenMs = 0L
    private val pending = HashMap<SurfaceDay, Long>()

    /** The surface counting now, or null. */
    val currentSurface: String? get() = openKey

    /** The app the current surface is in (the browser, for a website), or null. */
    val currentOwner: String? get() = openOwner

    /**
     * [key] is on screen in [owner] at [nowMs] (null: nothing recorded is). The open span is
     * credited up to now and, for the same key, kept open and confirmed.
     *
     * A null from an app OTHER than the one being counted changes nothing: it says only that
     * nothing recorded is on screen in that app (a content change from the keyboard or the status
     * bar, say), not that the user left the counted one. Leaving is [stop] / [leaveUnlessIn].
     *
     * @return whether the surface counting changed.
     */
    fun observe(key: String?, owner: String, nowMs: Long): Boolean {
        if (key != null && key == openKey && owner == openOwner) {
            creditOpenSpan(nowMs)
            lastSeenMs = nowMs
            return false
        }
        if (key == null && (openKey == null || owner != openOwner)) return false
        creditOpenSpan(nowMs)
        openKey = key
        openOwner = if (key == null) null else owner
        openStartMs = nowMs
        lastSeenMs = nowMs
        return true
    }

    /** [owner] is still in front (the foreground tick): the open span is confirmed if it is [owner]'s. */
    fun confirm(owner: String, nowMs: Long) {
        if (openKey == null || owner != openOwner) return
        creditOpenSpan(nowMs)
        lastSeenMs = maxOf(lastSeenMs, nowMs)
    }

    /** Nothing recorded is on screen any more. */
    fun stop(nowMs: Long) {
        observe(null, openOwner ?: return, nowMs)
    }

    /** [stop], unless [packageName] is the app the current surface is in. */
    fun leaveUnlessIn(packageName: String, nowMs: Long) {
        if (openKey != null && packageName != openOwner) stop(nowMs)
    }

    /**
     * Everything counted so far, the open span included up to [nowMs], removed from this clock for
     * writing. The open span stays open from [nowMs].
     */
    fun drain(nowMs: Long): Map<SurfaceDay, Long> {
        creditOpenSpan(nowMs)
        if (pending.isEmpty()) return emptyMap()
        val batch = HashMap(pending)
        pending.clear()
        return batch
    }

    /** Puts back a [drain]ed batch whose write failed, so its time is written with the next one. */
    fun restore(batch: Map<SurfaceDay, Long>) {
        batch.forEach { (day, ms) -> pending.merge(day, ms, Long::plus) }
    }

    /**
     * What this clock holds and has not handed to [drain], for [surfaces] on the day starting at
     * [dayStart]: counted spans plus the open one up to [nowMs]. Reads only; nothing is credited.
     */
    fun unwrittenMs(surfaces: Set<String>, dayStart: Long, nowMs: Long): Long {
        var total = 0L
        pending.forEach { (day, ms) -> if (day.dayStart == dayStart && day.surface in surfaces) total += ms }
        val key = openKey
        if (key != null && key in surfaces) {
            splitByDay(openStartMs, openEndAt(nowMs)) { day, ms -> if (day == dayStart) total += ms }
        }
        return total
    }

    private fun openEndAt(nowMs: Long): Long =
        minOf(nowMs, lastSeenMs + maxUnconfirmedMs).coerceAtLeast(openStartMs)

    /** Credits the open span up to [nowMs] (capped) and moves its start to [nowMs]. */
    private fun creditOpenSpan(nowMs: Long) {
        val key = openKey
        if (key != null) {
            splitByDay(openStartMs, openEndAt(nowMs)) { day, ms ->
                pending.merge(SurfaceDay(key, day), ms, Long::plus)
            }
        }
        openStartMs = maxOf(openStartMs, nowMs)
    }

    private inline fun splitByDay(startMs: Long, endMs: Long, credit: (dayStart: Long, ms: Long) -> Unit) {
        var from = startMs
        while (from < endMs) {
            val day = dayStartOf(from)
            val until = minOf(endMs, nextDayStartOf(day))
            if (until <= from) return // a day function that does not move forward: never loop
            credit(day, until - from)
            from = until
        }
    }

    companion object {
        /**
         * Two of the service's 30-second foreground ticks plus slack: while a limited app is in front
         * the tick confirms the surface well inside this, so only a lost leave event ever reaches it.
         */
        const val DEFAULT_MAX_UNCONFIRMED_MS = 75_000L
    }
}
