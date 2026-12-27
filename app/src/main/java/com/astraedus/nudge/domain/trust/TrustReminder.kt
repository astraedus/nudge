package com.astraedus.nudge.domain.trust

/**
 * When to say "You're here to ..." during a session. Pure: the service feeds it what is in front and
 * arms a timer for what it answers.
 *
 * Under [TrustSession.LONG_MS] the reminder comes after every [TrustSession.remindEveryMinutes] spent
 * IN the session's apps: time elsewhere or with the screen off does not count. From there up nothing
 * is timed; the reason shows when one of the apps is opened ([onFront]'s answer).
 *
 * In memory only. A process death forgets the time so far, so the next reminder comes later, never
 * twice. Not thread-safe: the service calls it on the main thread.
 *
 * @param clock monotonic milliseconds.
 */
class TrustReminder(private val clock: () -> Long) {

    private var session: TrustSession? = null
    private var insideSince: Long? = null
    private var spentMs = 0L
    private var front: String? = null
    private val lastSeen = HashMap<String, Long>()

    /** The running session, or null. The same session again (a note, a photo) keeps the count. */
    fun setSession(value: TrustSession?) {
        if (value?.id != session?.id) {
            insideSince = null
            spentMs = 0L
            front = null
            lastSeen.clear()
        }
        session = value
    }

    /**
     * [packageName] is in front (null: nothing is, the screen is off or it is the home screen).
     *
     * @return true when this opens one of a long session's apps afresh, so the reason should show:
     *   never on the way back from a photo picker or a short look at something else ([AWAY_MS]).
     */
    fun onFront(packageName: String?): Boolean {
        val previous = front
        front = packageName
        if (previous != null && previous != packageName) lastSeen[previous] = clock()
        val inside = packageName != null && session?.covers(packageName) == true
        val since = insideSince
        when {
            inside && since == null -> insideSince = clock()
            !inside && since != null -> {
                spentMs += (clock() - since).coerceAtLeast(0L)
                insideSince = null
            }
        }
        if (!inside || packageName == previous || session?.isLong != true) return false
        val seen = lastSeen[packageName] ?: return true
        return clock() - seen >= AWAY_MS
    }

    /**
     * A Nudge screen is over whatever was in front. The count stops, but going back to the app
     * underneath is not opening it, however long the screen was up.
     */
    fun onCovered() {
        insideSince?.let { spentMs += (clock() - it).coerceAtLeast(0L) }
        insideSince = null
    }

    /** How long until the next timed reminder, or null when none is coming while things stay so. */
    fun dueInMs(): Long? {
        val running = session ?: return null
        if (running.isLong) return null
        val since = insideSince ?: return null
        val spent = spentMs + (clock() - since).coerceAtLeast(0L)
        return (running.remindEveryMinutes * 60_000L - spent).coerceAtLeast(0L)
    }

    /** The reminder was shown: count again from now. */
    fun onShown() {
        spentMs = 0L
        if (insideSince != null) insideSince = clock()
    }

    companion object {
        /** Away from an app for this long and coming back counts as opening it. */
        const val AWAY_MS: Long = 2 * 60_000L
    }
}
