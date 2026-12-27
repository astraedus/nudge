package com.astraedus.nudge.service

import com.astraedus.nudge.data.db.entity.BlockRule
import com.astraedus.nudge.domain.web.WebSessionKey
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Per-package snapshot of everything the accessibility hot path needs to know about a rule WITHOUT
 * touching the database. One entry exists for every package that needs *any* foreground awareness:
 * the interaction counter, the time-remaining overlay, a time-based auto-kick, or a daily time
 * limit (which needs the clock so the budget is enforced mid-session, not only on re-entry).
 *
 * [showCounter] is what decides whether the floating interaction counter is drawn — it is NOT the
 * same question as "does this package have an entry". A rule can want a time-based auto-kick (or a
 * time-remaining overlay) with the counter switched off, and must not get a counter overlay it
 * never asked for.
 */
data class CounterCacheEntry(
    val showCounter: Boolean = false,
    val autoKickAfter: Int? = null,
    val showTimeRemaining: Boolean = false,
    val dailyLimitMinutes: Int? = null,
    val autoKickCooldownSeconds: Int = 60,
    /** Time-based auto-kick threshold in minutes of session foreground time. Null = disabled. */
    val autoKickAfterMinutes: Int? = null,
    /**
     * Usage-reminder threshold in minutes of session foreground time
     * ([#77](https://github.com/astraedus/nudge/issues/77)). Null = off. Read on the same clock and
     * against the same session baseline as [autoKickAfterMinutes]; app-level only (see
     * [webEntriesFor]).
     */
    val remindAfterMinutes: Int? = null
) {
    /**
     * True when this package needs the periodic foreground-time tick — i.e. something here is driven
     * by a clock rather than by accessibility events. Without a tick, a passively-watched app
     * (zero taps, zero scrolls) produces no events and neither the time-remaining overlay, nor the
     * time-based auto-kick, nor a daily budget running out would ever be noticed.
     *
     * **A daily limit is the third arm, and it was missing until v1.18.4.** The first two arms are
     * the features that DISPLAY a running number, so the predicate read as "who needs the number
     * refreshed" — and a plain daily limit (no time-remaining overlay, no time kick) satisfied
     * neither. Measured on the bench: 150 seconds of continuous foreground time on a 1-minute
     * budget produced exactly ONE evaluation, at t=0, so the limit was only enforced the next time
     * the user re-opened the app. "Daily limits should definitely be enforced even mid session"
     * (product call, 2026-09-29), so a budget is now a clock consumer in its own right; the
     * enforcement itself already lived on the tick path in [TimeRemainingHandler].
     *
     * A package with neither still spins no timer — that is what keeps the clock off the battery
     * for rules that need nothing from it ([#63](https://github.com/astraedus/nudge/issues/63)).
     * **The usage reminder (#77) is the fourth arm**, for the same reason as the daily limit: a
     * reminder-only rule draws nothing and kicks nothing, and with no clock its threshold would only
     * ever be looked at on an accessibility event that a passively-watched app never produces.
     * Note the daily-limit arm SUBSUMES the old time-remaining arm rather than sitting beside it:
     * the readout is only ever drawn for a rule that has a limit ([TimeRemainingHandler]), so
     * `showTimeRemaining && dailyLimitMinutes != null` cannot be true without the second arm
     * already being true, and spelling it out again would be a condition that can never decide
     * anything.
     */
    val needsForegroundTimeTick: Boolean
        get() = autoKickAfterMinutes != null || dailyLimitMinutes != null || remindAfterMinutes != null

    /**
     * True when some rule actually configures an auto-kick for this package — the only thing that
     * can justify an armed auto-kick cooldown.
     *
     * **Not the same question as cache membership**, and conflating them is a bug the way
     * `hasEntry`/[showCounter] was. Since a daily limit alone puts a package in the cache (see
     * [needsForegroundTimeTick]), membership no longer implies that anything here can kick — so a
     * user who turns auto-kick OFF while keeping a daily limit would have kept an armed cooldown
     * enforcing against a rule that no longer asks for it, which is precisely what
     * [com.astraedus.nudge.domain.block.CooldownGate] exists to prevent.
     */
    val configuresAutoKick: Boolean
        get() = autoKickAfter != null || autoKickAfterMinutes != null
}

class CounterCacheRefresher(
    private val refreshIntervalMs: Long = 10_000L
) {
    // Atomic reference swap -- readers never see a half-populated map
    @Volatile
    private var enabledPackages: Map<String, CounterCacheEntry> = emptyMap()
    @Volatile
    private var lastRefreshTime: Long = 0L

    /** One load at a time, or a slow periodic one could overwrite what a forced one just learned. */
    private val refreshing = Mutex()

    /**
     * True when this package is TRACKED at all (counter, time-remaining overlay, time-kick, or a
     * daily limit). Use this for "should I keep foreground state for this app"; use
     * [isCounterEnabled] for "should I draw / feed the interaction counter", and
     * [CounterCacheEntry.configuresAutoKick] for "may an armed cooldown still enforce".
     *
     * Membership answers less than it used to, and deliberately: since a daily limit alone puts a
     * package here, "tracked" now means only "something needs the foreground clock". Every other
     * question has its own predicate above, because this one standing in for them is how a
     * time-kick-only rule nearly grew a counter (v1.10.0) and how a limit-only rule would have kept
     * a dead auto-kick cooldown alive (v1.18.4).
     */
    fun hasEntry(packageName: String): Boolean = packageName in enabledPackages

    /** True only when the user actually asked for the floating interaction counter. */
    fun isCounterEnabled(packageName: String): Boolean =
        enabledPackages[packageName]?.showCounter == true

    fun getAutoKickAfter(packageName: String): Int? = enabledPackages[packageName]?.autoKickAfter

    fun getEntry(packageName: String): CounterCacheEntry? = enabledPackages[packageName]

    fun snapshot(): Set<String> = enabledPackages.keys

    suspend fun refreshIfNeeded(
        now: Long,
        loadEnabledPackages: suspend () -> Map<String, CounterCacheEntry>
    ): Boolean {
        if ((now - lastRefreshTime) < refreshIntervalMs) return false
        return refreshing.withLock {
            // Asked again: a forced refresh may have just finished.
            if ((now - lastRefreshTime) < refreshIntervalMs) return@withLock false
            lastRefreshTime = now
            enabledPackages = loadEnabledPackages()
            true
        }
    }

    suspend fun forceRefresh(
        loadEnabledPackages: suspend () -> Map<String, CounterCacheEntry>
    ) {
        refreshing.withLock {
            lastRefreshTime = System.currentTimeMillis()
            enabledPackages = loadEnabledPackages()
        }
    }

    companion object {
        /**
         * The cache entry an app-level [rule] contributes under its package, or null when it needs
         * no foreground awareness at all (or targets a group rather than a package).
         *
         * A time-based auto-kick needs no counter and no overlay, so it must be able to put a
         * package in the cache on its own, otherwise the hot path would never see it. A DAILY LIMIT
         * is the same case and was once missing (v1.18.4): without an entry
         * `updateForegroundTimeTicker` has nothing to read and the budget is only enforced on
         * re-entry. The usage reminder (#77) is the same case again. So the predicate is "wants a
         * drawn overlay" OR [CounterCacheEntry.needsForegroundTimeTick], read off the entry itself,
         * never a hand-kept list of rule fields: the next clock consumer joins by being added to
         * that one property. The interaction trigger ([BlockRule.autoKickAfter]) alone is not
         * enough, because it is fed by the counter.
         *
         * Only for a rule that names a package. The cache itself is built by
         * [CounterCacheCoverage], which applies [entryFor] to every app any rule covers, groups and
         * All apps included (#146).
         */
        fun appEntryFor(rule: BlockRule): Pair<String, CounterCacheEntry>? {
            val pkg = rule.packageName ?: return null
            return entryFor(rule)?.let { pkg to it }
        }

        /**
         * The entry [rule] contributes to EACH app it covers, whatever its target (an app, a group,
         * All apps), or null when it wants nothing here. See [appEntryFor] for the predicate.
         */
        fun entryFor(rule: BlockRule): CounterCacheEntry? {
            val entry = CounterCacheEntry(
                showCounter = rule.showCounter,
                autoKickAfter = rule.autoKickAfter,
                showTimeRemaining = rule.showTimeRemaining,
                dailyLimitMinutes = rule.dailyLimitMinutes,
                autoKickCooldownSeconds = rule.autoKickCooldownSeconds,
                autoKickAfterMinutes = rule.autoKickAfterMinutes,
                remindAfterMinutes = rule.remindAfterMinutes
            )
            val wanted = entry.showCounter || entry.showTimeRemaining || entry.needsForegroundTimeTick
            return if (wanted) entry else null
        }

        /**
         * The cache entries a rule's WEBSITES contribute, one per configured domain, keyed by
         * [WebSessionKey]. Empty unless the rule actually enforces on the web AND wants something
         * clock-driven there: a time auto-kick, or a daily limit (#190).
         *
         * A daily limit's entry is what starts the web clock on that site, and the clock's tick is
         * what blocks the site the moment the limit runs out mid-visit, as an app's does. The time
         * itself is recorded per website whether or not an entry exists (`SurfaceTimeRecorder`).
         *
         * Why per domain and not per browser package: a cooldown or a kick armed on
         * `com.android.chrome` would lock the entire browser. Why not per app package: time on
         * instagram.com would then spend the Instagram app's session.
         *
         * The usage reminder (#77) is not carried across either, for now: it would need the site,
         * not the browser, named in its notification, and nothing here posts one for a `web:` key.
         * The editor says so ("apps only") rather than offering a control that does nothing on the
         * web; `CounterCacheWebEntriesTest` pins that these entries never carry one.
         *
         * The counter and the time-remaining overlay are deliberately NOT carried across. The
         * counter is fed by tap/scroll events, which arrive carrying the browser's package rather
         * than a domain; the "X left" overlay is drawn for the app in front, which on a website is
         * the browser, and a browser with a limit of its own already draws it for its websites.
         * Promising either here would put a control in the UI that silently does nothing, which is
         * the defect class this whole area exists to fix.
         *
         * @param webEnforces whether the rule's resolved web mode actually blocks
         *   ([com.astraedus.nudge.domain.model.WebBlockMode.resolve] != NONE). A rule that blocks
         *   nothing on the web must not eject the user from a site it is not blocking.
         */
        fun webEntriesFor(
            webDomains: String?,
            webEnforces: Boolean,
            autoKickAfterMinutes: Int?,
            autoKickCooldownSeconds: Int,
            dailyLimitMinutes: Int? = null
        ): List<Pair<String, CounterCacheEntry>> {
            if (!webEnforces || webDomains.isNullOrBlank()) return emptyList()
            if (autoKickAfterMinutes == null && dailyLimitMinutes == null) return emptyList()
            return webDomains.split(',')
                .mapNotNull { WebSessionKey.forDomain(it) }
                .distinct()
                .map { key ->
                    key to CounterCacheEntry(
                        showCounter = false,
                        autoKickAfter = null,
                        showTimeRemaining = false,
                        dailyLimitMinutes = dailyLimitMinutes,
                        autoKickCooldownSeconds = autoKickCooldownSeconds,
                        autoKickAfterMinutes = autoKickAfterMinutes
                    )
                }
        }

        /**
         * Collapses every rule targeting the same package into one entry. Where rules disagree the
         * merge always takes the STRICTEST interpretation: the lowest kick threshold, the lowest
         * daily limit, the longest cooldown, and any rule asking for an overlay wins.
         *
         * The cooldown is the longest among the entries that CONFIGURE an auto-kick
         * ([CounterCacheEntry.configuresAutoKick]); only when none does is it the longest of all
         * (it then guards nothing). Since #146 a group rule's members get entries, and a group row
         * carries the entity's default 60 s cooldown with no kick of its own (the group editor
         * offers neither), so a plain max would have let a limit-only group stretch a direct rule's
         * chosen 30 s kick cooldown to 60 s, a setting the user never made.
         */
        fun mergeEntries(
            entries: Iterable<Pair<String, CounterCacheEntry>>
        ): Map<String, CounterCacheEntry> {
            return entries
                .groupBy(keySelector = { it.first }, valueTransform = { it.second })
                .mapValues { (_, packageEntries) ->
                    CounterCacheEntry(
                        showCounter = packageEntries.any { it.showCounter },
                        autoKickAfter = packageEntries
                            .mapNotNull { it.autoKickAfter }
                            .minOrNull(),
                        showTimeRemaining = packageEntries.any { it.showTimeRemaining },
                        dailyLimitMinutes = packageEntries
                            .mapNotNull { it.dailyLimitMinutes }
                            .minOrNull(),
                        autoKickCooldownSeconds = (packageEntries.filter { it.configuresAutoKick }
                            .ifEmpty { packageEntries })
                            .maxOf { it.autoKickCooldownSeconds },
                        autoKickAfterMinutes = packageEntries
                            .mapNotNull { it.autoKickAfterMinutes }
                            .minOrNull(),
                        // Earliest reminder wins, like every threshold here. Whether the merged
                        // kick then supersedes it is decided on the MERGED entry, at read time
                        // (UseReminderEvaluator), so a kick on one rule correctly silences a later
                        // reminder on another rule for the same app.
                        remindAfterMinutes = packageEntries
                            .mapNotNull { it.remindAfterMinutes }
                            .minOrNull()
                    )
                }
        }
    }
}
