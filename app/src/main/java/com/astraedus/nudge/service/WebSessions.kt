package com.astraedus.nudge.service

import com.astraedus.nudge.data.repository.SurfaceTimeRecorder
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.usage.DailyBudget
import com.astraedus.nudge.domain.usage.SurfaceKey
import com.astraedus.nudge.domain.usage.UsageProvider
import com.astraedus.nudge.domain.web.WebSessionKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The website in the foreground of a browser: which one it is, its foreground-time clock, and the
 * time-based auto-kick that clock drives.
 *
 * The accessibility service decides WHEN a site is in front (its web-domain evaluation) and what a
 * block looks like; this class owns the session those decisions start, continue and end.
 */
internal class WebSessions(
    scope: CoroutineScope,
    tickIntervalMs: Long,
    private val log: NudgeLog,
    logger: NudgeLog,
    private val counterCache: CounterCacheRefresher,
    private val interactionTracker: InteractionTracker,
    usage: UsageProvider,
    private val surfaceTime: SurfaceTimeRecorder,
    private val emergencyPass: EmergencyPassManager,
    private val passthrough: PassthroughManager,
    private val autoKickExecutor: AutoKickExecutor,
    /** The master toggle, as the service last read it. */
    private val isGloballyEnabled: () -> Boolean,
    /** Tell the service which surface (or none) is on screen, and in which app. */
    private val observeSurface: (key: String?, owner: String) -> Unit,
    private val dailyBudgetOnScreen: suspend (packageName: String) -> DailyBudget?,
    private val enforceExhaustedBudget: suspend (packageName: String) -> Unit
) {

    /**
     * The [WebSessionKey] of the blocked domain currently in the foreground, or null when the user
     * is not on one. This is the web equivalent of "which app is in front" and is what the web
     * foreground-time clock, the auto-kick and its cooldown are keyed by.
     */
    @Volatile
    private var activeWebSessionKey: String? = null

    /**
     * The web foreground-time clock. Deliberately a SECOND job rather than a reuse of
     * [foregroundTimeJob]: browsers are not in the counter cache, so every browser window event runs
     * `clearOverlays` -> `stopForegroundTimeTicker()` and the shared job would be torn down and
     * restarted (re-reading usage) on each one. Keeping them separate also means nothing on the
     * app-level hot path changes shape.
     */
    private val webClock = ForegroundClock(
        scope = scope,
        tickIntervalMs = tickIntervalMs,
        logger = logger,
        label = "web"
    )

    /** Resolves a `web:` key to the browser's clock. See [WebSessionUsageProvider]. */
    private val webSessionUsageProvider = WebSessionUsageProvider(usage)

    /** The time-based auto-kick, reading the web clock. Same class, same evaluator, same executor. */
    private val autoKickWebTimeHandler = AutoKickTimeHandler(
        counterCache = counterCache,
        interactionTracker = interactionTracker,
        usageProvider = webSessionUsageProvider,
        logger = logger
    )

    /** The browser the current web session is running in, or null between sessions. */
    val browserPackage: String? get() = webSessionUsageProvider.browserPackage

    /**
     * Record that [domain] is the website in the foreground of [browserPackage], starting or
     * continuing its session.
     *
     * This is the web equivalent of the `counterCache.hasEntry` / `onAppChanged` /
     * `updateForegroundTimeTicker` block at the top of [evaluateForegroundPackage], and it is called
     * from BOTH the passthrough branch and the evaluate branch of [evaluateWebDomain] for the reason
     * that block sits above that function's own early returns: a user who has just completed a delay
     * is exactly who a time-based auto-kick is for, and their minutes must keep accruing.
     *
     * A domain with no cache entry (no rule wants a clock on it) ends any running session, so the
     * ticker only exists while it can do something.
     */
    suspend fun onWebDomainForeground(browserPackage: String, domain: String?) {
        // Counted whatever the clock below does: a website's time counts towards a daily limit
        // whether or not any rule also gives it an auto-kick (#190).
        observeSurface(domain?.let { SurfaceKey.web(it) }, browserPackage)
        val key = domain
            ?.let { WebSessionKey.forDomain(it) }
            ?.takeIf { counterCache.getEntry(it) != null }

        if (key == null) {
            end("not_a_tracked_domain")
            return
        }
        // Cheap guard first: this runs on every debounced content change for the whole visit, and
        // everything below it only has to happen when the domain actually changes.
        if (key == activeWebSessionKey && webClock.isRunning) return

        activeWebSessionKey = key
        webSessionUsageProvider.browserPackage = browserPackage
        // Same session semantics as an app: a short hop away and back CONTINUES the session (a
        // detour must not refill a time budget), a real break restarts it.
        //
        // On Main because InteractionTracker holds plain (non-concurrent) maps and its other
        // structural writer, `interactionHandler.onAppChanged`, always runs on the accessibility
        // event thread. This function runs on the service's IO scope, so without the hop the two
        // would interleave on `currentPackage` / `lastLeftAt` whenever a browser window event and a
        // domain change land together — which is exactly when they both fire.
        withContext(Dispatchers.Main) { interactionTracker.onAppChanged(key) }
        startWebTimeTicker(key)
    }

    /**
     * Start (or keep) the 30s web foreground-time clock for [key].
     *
     * Idempotent per key for the same reason [updateForegroundTimeTicker] is: this is re-entered on
     * every debounced content change while the user browses, and restarting the job each time would
     * keep resetting the `delay` so the clock would never tick.
     */
    private fun startWebTimeTicker(key: String) {
        webClock.start(key) { tickWebTime(it) }
    }

    /** End the current web session: no domain is in front, so nothing should be on its clock. */
    fun end(reason: String) {
        if (activeWebSessionKey == null && !webClock.isRunning) return
        activeWebSessionKey = null
        webSessionUsageProvider.browserPackage = null
        webClock.stop(reason)
    }

    /**
     * One pass of the web foreground-time clock. Mirrors [tickForegroundTime]: re-check the master
     * toggle and the emergency pass (a timer is not covered by the synchronous event gate), then
     * feed the same [AutoKickTimeHandler] / [AutoKickExecutor] the app path uses.
     */
    private suspend fun tickWebTime(key: String) {
        if (!isGloballyEnabled()) return
        if (activeWebSessionKey != key) return
        val browser = webSessionUsageProvider.browserPackage ?: return
        surfaceTime.confirm(browser)
        if (emergencyPass.isPassActive(browser)) return

        val entry = counterCache.getEntry(key)
        // A website's own daily limit (#190), enforced mid-visit like an app's. Only when the
        // browser has no limit of its own: then the browser's app clock already asks
        // [TimeRemainingHandler], which reads the same budget, and asking twice would block twice.
        if (entry?.dailyLimitMinutes != null &&
            counterCache.getEntry(browser)?.dailyLimitMinutes == null &&
            dailyBudgetOnScreen(browser)?.spent == true
        ) {
            log.i("block package=$browser reason=daily_limit_reached site=$key source=web_clock")
            enforceExhaustedBudget(browser)
            return
        }

        if (entry?.configuresAutoKick != true || !autoKickWebTimeHandler.shouldKick(key)) return

        withContext(Dispatchers.Main) {
            autoKickExecutor.kick(key, reason = "web session time")
        }
        // The kick is only real if the site re-blocks on return: leaving the completed-delay pass
        // in place would put the user straight back on the page they were just removed from.
        passthrough.clearWebGrant()
        end("auto_kicked")
    }
}
