package com.astraedus.nudge.domain.usecase

import com.astraedus.nudge.data.preferences.NudgePreferences
import com.astraedus.nudge.data.repository.BlockRuleRepository
import com.astraedus.nudge.data.repository.ContentFilter
import com.astraedus.nudge.data.repository.RepositoryRuleSnapshots
import com.astraedus.nudge.data.repository.RuleSnapshot
import com.astraedus.nudge.data.repository.RuleSnapshots
import com.astraedus.nudge.data.repository.UsageRepository
import com.astraedus.nudge.domain.ContentFilterAllowlist
import com.astraedus.nudge.domain.ContentFilterBlocklist
import com.astraedus.nudge.domain.WebDomainMatcher
import com.astraedus.nudge.domain.engine.BlockEngine
import com.astraedus.nudge.domain.engine.BrowserRouting
import com.astraedus.nudge.domain.engine.CoverageFacts
import com.astraedus.nudge.domain.engine.RuleCoverage
import com.astraedus.nudge.domain.engine.RuleEvaluator
import com.astraedus.nudge.domain.engine.RuleNameText
import com.astraedus.nudge.domain.engine.ScheduleEvaluator
import com.astraedus.nudge.domain.engine.WholeAppCoverage
import com.astraedus.nudge.domain.model.ActiveRule
import com.astraedus.nudge.domain.model.BlockDecision
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.model.BlockRuleData
import com.astraedus.nudge.domain.groups.GroupMembershipResolver
import com.astraedus.nudge.domain.model.WebBlockMode
import com.astraedus.nudge.domain.nuke.NukeEnforcement
import com.astraedus.nudge.domain.packages.EssentialPackages
import com.astraedus.nudge.domain.packages.PackageFacts
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.trust.TrustAccess
import com.astraedus.nudge.domain.trust.TrustLift
import com.astraedus.nudge.domain.usage.DailyBudget
import com.astraedus.nudge.domain.usage.LimitScope
import com.astraedus.nudge.domain.usage.SurfaceTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.IdentityHashMap
import javax.inject.Inject

class EvaluateBlockUseCase @Inject constructor(
    /**
     * The rule tables. Production injects the `@Singleton` `RuleSnapshotSource`, so once it is warm
     * an evaluation reads no database at all (spec 5.7); see that class for the cold start.
     */
    private val ruleSnapshots: RuleSnapshots,
    private val usageRepository: UsageRepository,
    /**
     * Recorded time on features and websites (#190), what a narrowed daily limit is spent against.
     * No default: a defaulted "nothing recorded" would make every feature and website limit
     * silently unspendable.
     */
    private val surfaceTime: SurfaceTime,
    private val blockEngine: BlockEngine,
    private val ruleEvaluator: RuleEvaluator,
    private val scheduleEvaluator: ScheduleEvaluator,
    private val preferences: NudgePreferences,
    private val contentFilter: ContentFilter,
    /**
     * Nuke Mode. No default, on purpose: every construction site has to say what Nuke is, because a
     * defaulted "never nuked" here is the silent no-op that would let every nuked app open.
     */
    private val nukeEnforcement: NukeEnforcement,
    /**
     * The one essentials list (spec 5.4): what group and All apps rules may never cover. No default:
     * a defaulted empty list would let an All apps rule block the phone app.
     */
    private val essentialPackages: EssentialPackages,
    /** Launchable or not, per package: what an All apps rule covers (spec 4.1). Cached per package. */
    private val packageFacts: PackageFacts,
    /**
     * Timed sessions (#261). No default, like Nuke: every construction site says whether one can be
     * running, because a defaulted "none" here would leave the apps blocked in the middle of one.
     */
    private val trustAccess: TrustAccess
) {

    /**
     * A use case that reads [blockRuleRepository] on every call, exactly as evaluation did before
     * the snapshot. For hand-built instances (the use-case tests); it is not a no-op, only uncached:
     * same rows, same mapping, same decisions, one query per table per evaluation.
     */
    constructor(
        blockRuleRepository: BlockRuleRepository,
        usageRepository: UsageRepository,
        surfaceTime: SurfaceTime,
        blockEngine: BlockEngine,
        ruleEvaluator: RuleEvaluator,
        scheduleEvaluator: ScheduleEvaluator,
        preferences: NudgePreferences,
        contentFilter: ContentFilter,
        nukeEnforcement: NukeEnforcement,
        essentialPackages: EssentialPackages,
        packageFacts: PackageFacts,
        trustAccess: TrustAccess
    ) : this(
        ruleSnapshots = RepositoryRuleSnapshots(blockRuleRepository),
        usageRepository = usageRepository,
        surfaceTime = surfaceTime,
        blockEngine = blockEngine,
        ruleEvaluator = ruleEvaluator,
        scheduleEvaluator = scheduleEvaluator,
        preferences = preferences,
        contentFilter = contentFilter,
        nukeEnforcement = nukeEnforcement,
        essentialPackages = essentialPackages,
        packageFacts = packageFacts,
        trustAccess = trustAccess
    )

    /**
     * Evaluate whether a package should be blocked right now.
     * Combines rule resolution, daily usage lookup, and the block engine decision.
     *
     * @param detectedFeature If the accessibility service detected an in-app feature
     *   (e.g. "REELS", "SHORTS"), pass it here so the engine can match feature-level rules.
     * @param includeWholeAppRulesForFeature Whether feature evaluation should also consider
     *   whole-app rules. This is disabled after a whole-app delay has completed so in-app rules
     *   can still fire without looping the whole-app gate.
     * @param excludeDirectRules Resolve GROUP rules only, dropping rules that name [packageName]
     *   directly. The service passes true when it evaluates a browser covered by a group as an app
     *   (spec 5.5): a direct rule on a browser keeps its web-only meaning (spec follow-up F5), so it
     *   must not take part in the browser's app-level decision.
     */
    suspend fun invoke(
        packageName: String,
        detectedFeature: String? = null,
        includeWholeAppRulesForFeature: Boolean = true,
        excludeDirectRules: Boolean = false
    ): BlockDecision {
        // NUKE FIRST, and before any rule or usage read: a nuked app's rules are irrelevant, so there
        // is no reason to pay for them. Every app-level caller comes through here (the foreground
        // event, the content-change fallback, in-app feature detection, the Reels tab cover, the
        // daily-limit clock), so there is exactly one place Nuke joins evaluation.
        if (nukeEnforcement.isNuked(packageName)) {
            return blockEngine.evaluate(
                packageName = packageName,
                activeRules = emptyList(),
                dailyUsageMs = 0L,
                nuked = true
            )
        }

        val activeRules = resolveActiveRules(packageName, excludeDirectRules)
        val usage = UsageReads()
        val usageMsOf = usage.prefetch(activeRules, packageName)

        return blockEngine.evaluate(
            packageName = packageName,
            activeRules = activeRules,
            dailyUsageMs = 0L, // every limit is read per rule through usageMsOf
            detectedFeature = detectedFeature,
            includeWholeAppRulesForFeature = includeWholeAppRulesForFeature,
            usageMsOf = usageMsOf
        )
    }

    /**
     * Is [packageName] covered right now by a whole-app GROUP or ALL APPS rule ([WholeAppCoverage],
     * spec 5.5)?
     * The question that decides whether a BROWSER is evaluated as an app before its websites.
     *
     * Reads [ruleSnapshots] like every evaluation does, so it fails CLOSED exactly as they do: before
     * the in-memory snapshot's first emission (or while its collector is failing) `current()` reads
     * the tables directly. Answering from `RuleSnapshotSource.snapshot.value` instead would say "not
     * covered" for that window, and Chrome in a hard-blocked group would open freely in the first
     * moments after the process starts, while a cold Instagram in the same group is blocked.
     */
    suspend fun isCoveredWhole(packageName: String, now: Calendar = Calendar.getInstance()): Boolean {
        val snapshot = ruleSnapshots.current()
        val facts = coverageFacts(packageName, snapshot.ruleData, snapshot.membership)
        return WholeAppCoverage.coversNow(
            packageName = packageName,
            rules = snapshot.ruleData,
            membership = snapshot.membership,
            facts = facts
        ) { rule -> scheduleEvaluator.isActiveAt(rule, now) }
    }

    /**
     * What the daily-limit clock re-derives for [packageName] once its budget has run out while the
     * user is still in it (`NudgeAccessibilityService.enforceExhaustedBudget`). The service only acts
     * on a HARD_BLOCK; anything else means "do nothing".
     *
     * An app, or a nuked browser, gets [invoke] with every rule, as before.
     *
     * A BROWSER gets the answer its entry path gives for the page on screen (issue #192). A rule set
     * directly on a browser is websites-only everywhere else (`evaluateBrowser`, [BrowserRouting]):
     * evaluating it here as an app made a spent limit hard-block the whole browser on any site,
     * the one place the two paths disagreed. So:
     *  1. covered whole by a group or All apps rule ([isCoveredWhole]): the GROUP rules as an app,
     *     `excludeDirectRules`, exactly as the entry path. A hard block there blocks the browser.
     *     Any other answer (a delay the user is already past, an allow) goes on to the site;
     *  2. the site on screen ([urlBarText]) through [evaluateWebDomain], the same call the entry path
     *     makes. A spent limit blocks it only if it is one of the rule's sites. An unreadable or
     *     missing URL is [BlockDecision.Allow]: no evidence, no block, the clock's failure direction.
     *
     * An app is asked WITH the feature on screen (#190): a limit narrowed to Reels is spent only by
     * time on Reels, and blocks only Reels (the decision carries the feature).
     *
     * @param browser whether [packageName] is a browser (`WebDomainDetector.isBrowser`).
     * @param urlBarText the browser's URL bar text right now; ignored for an app.
     * @param detectedFeature the in-app feature on screen, or null; ignored for a browser.
     */
    suspend fun evaluateSpentBudget(
        packageName: String,
        browser: Boolean,
        urlBarText: String?,
        detectedFeature: String? = null
    ): SpentBudgetDecision {
        if (!browser || nukeEnforcement.isNuked(packageName)) {
            return SpentBudgetDecision(invoke(packageName, detectedFeature = detectedFeature))
        }
        if (BrowserRouting.route(isCoveredWhole(packageName)) == BrowserRouting.Route.APP_FIRST) {
            val app = invoke(packageName, excludeDirectRules = true)
            if (app is BlockDecision.Block && app.mode == BlockMode.HARD_BLOCK) {
                return SpentBudgetDecision(app)
            }
        }
        val domain = urlBarText?.let { WebDomainMatcher.extractDomain(it) }
            ?: return SpentBudgetDecision(BlockDecision.Allow)
        val web = evaluateWebDomain(urlBarText)
        return SpentBudgetDecision(
            decision = web.decision,
            webDomain = domain,
            trackingPackage = web.trackingPackage
        )
    }

    /**
     * The daily limit that applies to what is on screen in [packageName] right now, with its time
     * left, or null when none does (#190). What the "42m left" readout draws and what the daily-limit
     * clock enforces (`TimeRemainingHandler`), read the way [evaluateSpentBudget] decides, so the
     * clock fires when that decision would block:
     *  - an app: its rules, with [detectedFeature]. A limit narrowed to Reels has no budget on the
     *    Home feed, so nothing counts down and nothing is enforced there;
     *  - a browser: the group or All apps rules covering it whole, and the website rules matching
     *    [urlBarText].
     * Nuked: null (Nuke is not a limit).
     */
    suspend fun budgetOnScreen(
        packageName: String,
        browser: Boolean,
        detectedFeature: String?,
        urlBarText: String?
    ): DailyBudget? {
        if (nukeEnforcement.isNuked(packageName)) return null
        val usage = UsageReads()
        if (!browser) {
            val rules = resolveActiveRules(packageName)
            return blockEngine.dailyBudget(rules, detectedFeature, usage.prefetch(rules, packageName))
        }
        val asApp = if (BrowserRouting.route(isCoveredWhole(packageName)) == BrowserRouting.Route.APP_FIRST) {
            val rules = resolveActiveRules(packageName, excludeDirectRules = true)
            blockEngine.dailyBudget(rules, null, usage.prefetch(rules, packageName))
        } else {
            null
        }
        val web = urlBarText?.let { url ->
            val rules = webRulesMatching(url, ruleSnapshots.current())
            blockEngine.dailyBudget(rules.map { it.active }, null, usage.prefetchWeb(rules))
        }
        return DailyBudget.tightest(listOf(asApp, web))
    }

    /**
     * Every rule that applies to [packageName] right now, as [ActiveRule]s, schedules NOT yet
     * applied (the engine applies those).
     *
     * Shared by [invoke] and [isFollowingSteerEnabled]. The entity-to-domain mapping it used to do
     * inline now happens once per table change, in `RuleSnapshot.of` (`BlockRule.toRuleData`), so
     * this is in-memory filtering over a handful of rules.
     */
    private suspend fun resolveActiveRules(
        packageName: String,
        excludeDirectRules: Boolean = false
    ): List<ActiveRule> {
        val snapshot = ruleSnapshots.current()
        val rules = if (excludeDirectRules) {
            snapshot.ruleData.filter { it.packageName == null }
        } else {
            snapshot.ruleData
        }
        val facts = coverageFacts(packageName, rules, snapshot.membership)
        // Browser-ness is read only when a rule set directly on this package has a limit: it is the
        // one thing that makes such a limit websites-only (LimitScope case 2).
        val isBrowser = rules.any { it.packageName == packageName && it.dailyLimitMinutes != null } &&
            packageName in essentialPackages.browsers()
        val active = ruleEvaluator.resolveRulesForPackage(packageName, rules, snapshot.membership, facts) { rule ->
            LimitScope.of(rule, packageName, snapshot.ruleData) { it == packageName && isBrowser }
        }
        // A timed session's app (#261): the whole-app part of its rules is off until time is up. Every
        // app-level question comes through here, so there is one place a session joins evaluation.
        // Callers have already asked about Nuke, which no session lifts.
        return if (active.isEmpty()) active else TrustLift.lift(active, trustAccess.grantFor(packageName))
    }

    /** The parts of [packageName] ("REELS") a rule acts on: what "Open Reels too" would open. */
    suspend fun blockedFeaturesIn(packageName: String): Set<String> = TrustLift.featuresIn(
        ruleSnapshots.current().let { snapshot ->
            val facts = coverageFacts(packageName, snapshot.ruleData, snapshot.membership)
            ruleEvaluator.resolveRulesForPackage(packageName, snapshot.ruleData, snapshot.membership, facts) { rule ->
                LimitScope.of(rule, packageName, snapshot.ruleData) { false }
            }
        }
    )

    /**
     * The device facts coverage of [packageName] needs, read only when a rule can consult them: a
     * package with only its own rules reads none. The category is read first, and only when a rule
     * reaches a group that matches by category ([RuleCoverage.categoryNeeded]), because it decides
     * which groups the package is in; that decides whether essentials and launchability matter
     * ([RuleCoverage.factsNeeded]). Category and launchability are one cached [PackageFacts] read,
     * the essentials list a 5-minute cache, so once warm this adds no database or binder call. A
     * browser (the one browser list, cached with the essentials) joins no group by category, so it is
     * checked exactly when the category is read.
     *
     * A fact that is not needed is reported as false (or a null category); no rule in [rules] reads it.
     */
    private suspend fun coverageFacts(
        packageName: String,
        rules: List<BlockRuleData>,
        membership: GroupMembershipResolver
    ): CoverageFacts {
        val categoryFact = if (RuleCoverage.categoryNeeded(rules, membership)) {
            packageFacts.factsFor(packageName)
        } else {
            null
        }
        val category = categoryFact?.category
        val browser = category != null && packageName in essentialPackages.browsers()
        val needed = RuleCoverage.factsNeeded(rules, membership.groupIdsOf(packageName, category, browser))
        return CoverageFacts(
            essential = needed.essential && packageName in essentialPackages.current(),
            launchable = needed.launchable && (categoryFact ?: packageFacts.factsFor(packageName)).launchable,
            category = category,
            browser = browser
        )
    }

    /**
     * Whether any rule that applies to [packageName] RIGHT NOW opts into the Following steer.
     *
     * Not a [BlockDecision] field, and deliberately so: the steer runs while the app is being
     * ALLOWED, and `BlockDecision.Allow` carries nothing. Answering it through the engine would
     * have meant inventing a decision for "not blocked, but do something anyway", which is the
     * shape [BlockMode.NONE]'s grayscale flag already fails at.
     *
     * The schedule IS honoured, so a rule scoped to 9-5 does not steer at 9pm: a per-rule toggle
     * that ignored its own rule's schedule would be a different feature wearing the same switch.
     */
    suspend fun isFollowingSteerEnabled(packageName: String): Boolean =
        resolveActiveRules(packageName).any {
            it.enabled && it.followingSteer && scheduleEvaluator.isActiveNow(it)
        }

    /**
     * Evaluate whether a detected web domain should be blocked.
     * Checks all enabled rules that have webDomains configured and matches
     * the detected URL against them.
     *
     * Each matching rule enforces at its OWN web mode ([WebBlockMode.resolve]) rather than the
     * app-level mode (issue #21) — that is what lets a rule leave the app open while still
     * blocking the site. A rule whose web mode resolves to [BlockMode.NONE] enforces nothing and
     * is dropped here, so a URL covered only by such rules still falls through to the generic
     * content filter instead of being treated as "handled, allowed".
     *
     * @param urlBarText The text from the browser's URL bar
     * @return BlockDecision and the matching rule's associated packageName (for usage tracking)
     */
    suspend fun evaluateWebDomain(urlBarText: String): WebDomainBlockResult {
        val matchingRules = webRulesMatching(urlBarText, ruleSnapshots.current())

        if (matchingRules.isEmpty()) {
            // No enforcing per-rule web domain match. Fall through to the generic
            // content filter (bundled blocklist + keywords) if it is enabled.
            return evaluateContentFilter(urlBarText)
        }

        // The first matching rule's package names the block (its app, for the overlay). Each rule's
        // LIMIT counts its own time (#190): its websites, plus its app or its features.
        val trackingPackage = matchingRules.first().packageName ?: "web"
        val usageMsOf = UsageReads().prefetchWeb(matchingRules)

        val decision = blockEngine.evaluate(
            packageName = trackingPackage,
            activeRules = matchingRules.map { it.active },
            dailyUsageMs = 0L, // every limit is read per rule through usageMsOf
            usageMsOf = usageMsOf
        )

        return WebDomainBlockResult(decision, trackingPackage)
    }

    /**
     * The enabled rules whose websites include the site in [urlBarText] and that enforce something
     * there, as [ActiveRule]s at their WEB mode.
     *
     * Each matching rule enforces at its OWN web mode ([WebBlockMode.resolve]) rather than the
     * app-level mode (issue #21): that is what lets a rule leave the app open while still blocking
     * the site. A rule whose web mode resolves to [BlockMode.NONE] enforces nothing and is dropped
     * here, so a URL covered only by such rules still falls through to the generic content filter
     * instead of being treated as "handled, allowed".
     *
     * A website rule's limit applies on the site whatever it is narrowed to in the app
     * ([ActiveRule.limitFeatures] stays null) and counts what the rule targets
     * ([ActiveRule.limitScope], [LimitScope.of]): the site's time is in it in every case.
     */
    private suspend fun webRulesMatching(urlBarText: String, snapshot: RuleSnapshot): List<WebRule> {
        val matching = snapshot.enabledRules.zip(snapshot.ruleData).mapNotNull { (rule, data) ->
            if (rule.webDomains == null || !WebDomainMatcher.matches(urlBarText, rule.webDomains)) {
                return@mapNotNull null
            }
            val webMode = WebBlockMode.resolve(rule.mode, rule.webBlockMode)
            // The website half of a rule on a timed session's app opens with the app (#261): needing
            // Twitter for an hour means twitter.com too.
            when {
                webMode == BlockMode.NONE -> null
                rule.packageName?.let { trustAccess.grantFor(it) } != null -> null
                else -> Triple(rule, data, webMode)
            }
        }
        if (matching.isEmpty()) return emptyList()
        val browsers = if (matching.any { it.first.dailyLimitMinutes != null && it.first.packageName != null }) {
            essentialPackages.browsers()
        } else {
            emptySet()
        }
        return matching.map { (rule, data, webMode) ->
            WebRule(
                packageName = rule.packageName,
                active = ActiveRule(
                    mode = webMode,
                    delaySeconds = rule.delaySeconds,
                    dailyLimitMinutes = rule.dailyLimitMinutes,
                    enabled = rule.enabled,
                    // The schedule as the snapshot already parsed it: every window (#187), the same
                    // reading the app path evaluates, never a second parse of the row.
                    scheduleDays = data.scheduleDays,
                    scheduleStartMinute = data.scheduleStartMinute,
                    scheduleEndMinute = data.scheduleEndMinute,
                    extraScheduleWindows = data.extraScheduleWindows,
                    inAppFeatures = null, // Web domain rules apply as whole-app rules
                    grayscale = rule.grayscale,
                    ruleName = buildWebDomainRuleName(rule.packageName, webMode),
                    // A website rule's window is the app rule's, first-unlock included: the same rule
                    // row carries both, and on a browser the whole-app window is what decides.
                    firstUnlockMinutes = rule.firstUnlockMinutes,
                    armedAt = rule.armedAt,
                    limitScope = LimitScope.of(data, rule.packageName, snapshot.ruleData) { it in browsers },
                    limitFeatures = null
                )
            )
        }
    }

    /** A rule matched on a website: its own package (null for a group rule) and its web-mode rule. */
    private class WebRule(val packageName: String?, val active: ActiveRule)

    /**
     * Generic content-filter evaluation: when enabled, blocks [urlBarText] if it
     * matches the bundled blocklist or a high-signal keyword, using the
     * user-configured content-filter mode. The rule name surfaced on the overlay
     * is intentionally generic ("Restricted content").
     */
    private suspend fun evaluateContentFilter(urlBarText: String): WebDomainBlockResult {
        if (!preferences.contentFilterEnabled.first()) {
            return WebDomainBlockResult(BlockDecision.Allow, null)
        }
        val strict = preferences.contentFilterStrictKeywords.first()
        // The user's own blocks are live whenever the filter is on, independent of the strict
        // toggle. Their exceptions are needed for the strict layer and for those blocks; with both
        // absent there is nothing to read.
        val userBlocklist = ContentFilterBlocklist(preferences.contentFilterBlocklist.first())
        val allowlist = if (strict || !userBlocklist.isEmpty) {
            ContentFilterAllowlist(preferences.contentFilterAllowlist.first())
        } else {
            ContentFilterAllowlist.EMPTY
        }
        if (!contentFilter.isBlocked(urlBarText, strict, allowlist, userBlocklist)) {
            return WebDomainBlockResult(BlockDecision.Allow, null)
        }

        val mode = try {
            BlockMode.valueOf(preferences.contentFilterMode.first())
        } catch (_: Exception) {
            BlockMode.HARD_BLOCK
        }

        // Track usage under a synthetic "web" package, consistent with how
        // web-domain rules without an associated app are tracked.
        val trackingPackage = "web"

        val activeRule = ActiveRule(
            mode = mode,
            delaySeconds = CONTENT_FILTER_DELAY_SECONDS,
            dailyLimitMinutes = null,
            enabled = true,
            inAppFeatures = null,
            grayscale = false,
            ruleName = RuleNameText.RESTRICTED_CONTENT
        )

        // The content filter has no limit, so there is no usage to read.
        val decision = blockEngine.evaluate(
            packageName = trackingPackage,
            activeRules = listOf(activeRule),
            dailyUsageMs = 0L
        )

        return WebDomainBlockResult(decision, trackingPackage)
    }

    /**
     * Today's time for each daily limit, read once per evaluation (#190).
     *
     * **A whole app's time MUST come from `UsageStatsManager`** (issue #14). The obvious-looking
     * alternative, the Room `usage_events` table, cannot work: that table logs block/allow
     * *decisions* and holds no foreground duration at all. It once carried a `durationMs` column that
     * was never written, so summing it returned 0 for every package forever (column deleted in issue
     * #22), and the daily-limit HARD_BLOCK never fired. The read is a synchronous binder call, hence
     * [Dispatchers.IO]; it returns 0 without throwing when Usage Access has not been granted, which
     * fails toward *allowing* the app: a permission the user has not granted must not manufacture a
     * block.
     *
     * **Time on features and websites comes from [surfaceTime]**: the `surface_usage` table plus
     * what is counted but not yet written. A limit narrowed to them ([LimitScope.countsApp] false)
     * never reads the app's time at all.
     *
     * Nothing is read for a rule without a limit, because [BlockEngine] cannot consult the number.
     * That matters: `queryEvents` returns the whole device's event log for the day and is filtered in
     * Kotlin, and this runs on the accessibility hot path (re-entered on every debounced content
     * change while a feed is being scrolled). Each app and each set of surfaces is read at most once
     * per evaluation.
     */
    private inner class UsageReads {
        private val appMsByPackage = HashMap<String, Long>()
        private val surfaceMsBySet = HashMap<Set<String>, Long>()

        private suspend fun appMs(packageName: String): Long = appMsByPackage.getOrPut(packageName) {
            // Time in a timed session does not count towards the limit (#261).
            val sessions = trustAccess.windowsToday(packageName)
            withContext(Dispatchers.IO) {
                if (sessions.isEmpty()) {
                    usageRepository.getDailyForegroundTimeMs(packageName)
                } else {
                    usageRepository.getDailyForegroundTimeMsOutside(packageName, sessions)
                }
            }
        }

        private suspend fun surfaceMs(surfaces: Set<String>): Long =
            if (surfaces.isEmpty()) 0L else surfaceMsBySet.getOrPut(surfaces) { surfaceTime.todayMs(surfaces) }

        /** [rule]'s limit's time today, its app time counted in [appPackage] (null: no app to count). */
        private suspend fun limitMs(rule: ActiveRule, appPackage: String?): Long {
            val scope = rule.limitScope ?: LimitScope.WHOLE_APP
            val app = if (scope.countsApp && appPackage != null) appMs(appPackage) else 0L
            return app + surfaceMs(scope.surfaces)
        }

        /** Every limit in [rules], counted in [packageName], read now; the engine asks synchronously. */
        suspend fun prefetch(rules: List<ActiveRule>, packageName: String): (ActiveRule) -> Long =
            prefetchAll(rules.map { it to packageName })

        /** The same for website rules, each counted in its own app (none for a group rule). */
        suspend fun prefetchWeb(rules: List<WebRule>): (ActiveRule) -> Long =
            prefetchAll(rules.map { it.active to it.packageName })

        private suspend fun prefetchAll(rules: List<Pair<ActiveRule, String?>>): (ActiveRule) -> Long {
            val byRule = IdentityHashMap<ActiveRule, Long>()
            rules.forEach { (rule, pkg) ->
                if (rule.dailyLimitMinutes != null) byRule[rule] = limitMs(rule, pkg)
            }
            return { rule -> byRule[rule] ?: 0L }
        }
    }

    // NONE reads "Web - Off", unreachable: NONE rules are filtered out before this point.
    private fun buildWebDomainRuleName(packageName: String?, mode: BlockMode): UiText =
        RuleNameText.web(mode)

    private companion object {
        // Default delay applied when content filter mode is DELAY (no per-rule
        // delay exists for the generic filter).
        const val CONTENT_FILTER_DELAY_SECONDS = 15
    }
}

data class WebDomainBlockResult(
    val decision: BlockDecision,
    val trackingPackage: String?
)

/**
 * [EvaluateBlockUseCase.evaluateSpentBudget]'s answer.
 *
 * @property webDomain set when the decision is about the website on screen rather than the app (a
 *   browser that was not blocked as an app); the block then belongs to that site.
 * @property trackingPackage the package whose rule matched that site ([WebDomainBlockResult]).
 */
data class SpentBudgetDecision(
    val decision: BlockDecision,
    val webDomain: String? = null,
    val trackingPackage: String? = null
)
