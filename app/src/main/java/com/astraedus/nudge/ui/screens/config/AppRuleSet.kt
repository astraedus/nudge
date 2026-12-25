package com.astraedus.nudge.ui.screens.config

import com.astraedus.nudge.data.db.entity.BlockRule
import com.astraedus.nudge.data.repository.toRuleData
import com.astraedus.nudge.domain.lock.RuleWeakening
import com.astraedus.nudge.domain.usage.LimitScope

/**
 * Every rule the app editor owns for one app. A save deletes and rewrites all of them, so Strict
 * Mode has to judge all of them: checking only the app-level and scheduled rows let a Shorts or
 * Reels block be switched off with no code (#242).
 *
 * @property features the feature rules (Shorts, Reels) by `inAppFeatures` key.
 * @property scheduledFeatures the feature rules inside the scheduled override, by the same key.
 */
data class AppRuleSet(
    val default: BlockRule? = null,
    val scheduled: BlockRule? = null,
    val features: Map<String, BlockRule> = emptyMap(),
    val scheduledFeatures: Map<String, BlockRule> = emptyMap()
) {
    val all: List<BlockRule>
        get() = listOfNotNull(default, scheduled) + features.values + scheduledFeatures.values
}

/**
 * Whether replacing [old] with [new] needs the Strict Mode challenge. Each rule is judged against
 * its own replacement by [RuleWeakening]; a rule with no replacement is a rule turned off. A rule
 * that did not exist before is creation and never weakens by itself, but see [limitStopsCoveringApp].
 */
fun appSaveWeakens(old: AppRuleSet, new: AppRuleSet, isBrowser: Boolean): Boolean =
    isReplacedByWeaker(old.default, new.default) ||
        isReplacedByWeaker(old.scheduled, new.scheduled) ||
        anyFeatureWeakened(old.features, new.features) ||
        anyFeatureWeakened(old.scheduledFeatures, new.scheduledFeatures) ||
        limitStopsCoveringApp(old, new, isBrowser)

private fun isReplacedByWeaker(old: BlockRule?, new: BlockRule?): Boolean =
    old != null && RuleWeakening.isWeakening(old, new ?: old.copy(enabled = false))

/** A feature rule that was off protected nothing, so only the enabled ones are judged. */
private fun anyFeatureWeakened(old: Map<String, BlockRule>, new: Map<String, BlockRule>): Boolean =
    old.any { (key, rule) -> rule.enabled && isReplacedByWeaker(rule, new[key]) }

/**
 * True when the app's daily limit covered the whole app and now covers only some features. On an app
 * left open, [LimitScope] narrows the limit to the features turned on below it (#190), so ADDING a
 * Reels rule frees the rest of the app from the limit without any single rule getting softer.
 */
private fun limitStopsCoveringApp(old: AppRuleSet, new: AppRuleSet, isBrowser: Boolean): Boolean {
    if (old.default?.enabled != true) return false
    return limitCoversApp(old, isBrowser) == true && limitCoversApp(new, isBrowser) == false
}

/** Null when the app has no daily limit; removing one is [RuleWeakening]'s question. */
private fun limitCoversApp(rules: AppRuleSet, isBrowser: Boolean): Boolean? {
    val default = rules.default ?: return null
    return LimitScope.of(
        rule = default.toRuleData(),
        packageName = default.packageName,
        enabledRules = rules.all.filter { it.enabled }.map { it.toRuleData() },
        isBrowser = { isBrowser }
    )?.countsApp
}
