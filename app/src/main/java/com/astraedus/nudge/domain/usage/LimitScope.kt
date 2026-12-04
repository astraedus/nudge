package com.astraedus.nudge.domain.usage

import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.model.BlockRuleData

/**
 * What a rule's daily limit counts, and therefore what it blocks once spent (#190).
 *
 * A limit counts the time spent on what its rule targets, nothing else:
 *
 *  1. **A rule on in-app features** (its own `inAppFeatures`): time while one of those features is
 *     detected in the app. Spent, it blocks those features.
 *  2. **A rule set directly on a browser**: websites-only, as it is everywhere else (`BrowserRouting`).
 *     Time while one of its websites is in the URL bar. Spent, it blocks those websites.
 *  3. **An app rule that leaves the app open** (mode NONE, "Block the whole app" off) **with features
 *     turned on below it** (enabled feature rules on the same app): those features. The editor keeps
 *     the limit on the app-level row and writes each feature as its own row, so this is the one case
 *     where the scope is read off the rule's siblings. Spent, it blocks those features and the rest of
 *     the app stays usable.
 *  4. **Everything else** (the whole app blocked, a group, All apps, or an app rule with no features):
 *     the whole app's foreground time from UsageStats, exactly as before. Spent, it blocks the app.
 *
 * In every case a rule's WEBSITES add their time on top: a limit on an app with `instagram.com`
 * below it is one budget for both, which is what its editor shows. Before #190 that site time was
 * never counted ("does not yet count towards it").
 *
 * @property countsApp the app's whole foreground time counts (case 4). When false, the limit applies
 *   in the app only on [features].
 * @property features the in-app features the limit is narrowed to; empty when [countsApp].
 * @property surfaces the recorded surfaces ([SurfaceKey]) whose time counts: the features in their
 *   app, and the websites.
 */
data class LimitScope(
    val countsApp: Boolean,
    val features: Set<String>,
    val surfaces: Set<String>
) {
    /**
     * Where in the APP this limit applies, for the engine: null = wherever its rule applies (the
     * whole app), otherwise only while one of these features is on screen (an empty set: nowhere in
     * the app, a websites-only browser rule).
     */
    val appFeatures: Set<String>? get() = if (countsApp) null else features

    companion object {
        /** A whole-app limit with no websites: the scope every limit had before #190. */
        val WHOLE_APP = LimitScope(countsApp = true, features = emptySet(), surfaces = emptySet())

        /**
         * The scope of [rule]'s daily limit, or null when it has none.
         *
         * @param packageName the app the limit is being counted for: [rule]'s own package for a rule
         *   on an app, the evaluated app for a group or All apps rule.
         * @param enabledRules every enabled rule, for case 3's siblings.
         * @param isBrowser whether a package is a browser, asked only of a rule set directly on an app.
         */
        fun of(
            rule: BlockRuleData,
            packageName: String?,
            enabledRules: List<BlockRuleData>,
            isBrowser: (String) -> Boolean
        ): LimitScope? {
            if (rule.dailyLimitMinutes == null) return null
            val webKeys = SurfaceKey.webKeys(rule.webDomains)
            val own = rule.inAppFeatures.orEmpty().filter { it.isNotBlank() }.toSet()
            val appPackage = rule.packageName ?: packageName

            val features: Set<String>? = when {
                own.isNotEmpty() -> own
                rule.packageName != null && isBrowser(rule.packageName) -> emptySet()
                rule.packageName != null && rule.mode == BlockMode.NONE ->
                    featuresTurnedOnBelow(rule.packageName, enabledRules).ifEmpty { null }
                else -> null
            }
            if (features == null) {
                return LimitScope(countsApp = true, features = emptySet(), surfaces = webKeys)
            }
            val featureKeys = if (appPackage == null) {
                emptySet()
            } else {
                features.mapTo(mutableSetOf()) { SurfaceKey.feature(it, appPackage) }
            }
            return LimitScope(countsApp = false, features = features, surfaces = featureKeys + webKeys)
        }

        /** The features enabled rules set directly on [packageName] block (case 3). */
        private fun featuresTurnedOnBelow(packageName: String, enabledRules: List<BlockRuleData>): Set<String> =
            enabledRules.asSequence()
                .filter { it.enabled && it.packageName == packageName }
                .flatMap { it.inAppFeatures.orEmpty().asSequence() }
                .filter { it.isNotBlank() }
                .toSet()

        /**
         * Every surface some enabled rule names: the features rules turn on in their apps, and every
         * website a rule lists. The service records time only on these, so a page or a screen no rule
         * mentions is never written down.
         */
        fun recordedSurfaces(enabledRules: List<BlockRuleData>): Set<String> {
            val keys = mutableSetOf<String>()
            enabledRules.forEach { rule ->
                if (!rule.enabled) return@forEach
                keys += SurfaceKey.webKeys(rule.webDomains)
                val pkg = rule.packageName ?: return@forEach
                rule.inAppFeatures.orEmpty().filter { it.isNotBlank() }
                    .forEach { keys += SurfaceKey.feature(it, pkg) }
            }
            return keys
        }
    }
}
