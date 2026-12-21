package com.astraedus.nudge.domain.engine

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.apps.InAppFeature
import com.astraedus.nudge.domain.model.ActiveRule
import com.astraedus.nudge.domain.model.AllAppsBlock
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.model.BlockRuleData
import com.astraedus.nudge.domain.groups.GroupMembershipResolver
import com.astraedus.nudge.domain.model.RuleTarget
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.listText
import com.astraedus.nudge.domain.text.raw
import com.astraedus.nudge.domain.text.text
import com.astraedus.nudge.domain.usage.LimitScope
import javax.inject.Inject

class RuleEvaluator @Inject constructor() {

    /**
     * Every rule that covers [packageName] ([RuleCoverage], spec 4.1), as [ActiveRule]s, schedules
     * not yet applied (the engine applies those).
     *
     * [facts] are the device facts group and All apps coverage need; the caller reads only those
     * [RuleCoverage.factsNeeded] says can matter. An All apps rule's [ActiveRule.allApps] carries its
     * allowed apps (its own, then the CURRENT members of its allowed groups) for the block screen.
     *
     * [limitScopeOf] says what each rule's daily limit counts (#190, [LimitScope.of]); the default,
     * null for every rule, is the whole app's time, every limit's meaning before #190.
     */
    fun resolveRulesForPackage(
        packageName: String,
        allRules: List<BlockRuleData>,
        membership: GroupMembershipResolver,
        facts: CoverageFacts,
        limitScopeOf: (BlockRuleData) -> LimitScope? = { null }
    ): List<ActiveRule> {
        val groupIdsForPackage = RuleCoverage.groupIdsOf(packageName, membership, facts)

        return allRules.filter { rule ->
            RuleCoverage.covers(rule, packageName, groupIdsForPackage, facts)
        }.map { rule ->
            val limitScope = limitScopeOf(rule)
            ActiveRule(
                mode = rule.mode,
                delaySeconds = rule.delaySeconds,
                dailyLimitMinutes = rule.dailyLimitMinutes,
                enabled = rule.enabled,
                scheduleDays = rule.scheduleDays,
                scheduleStartMinute = rule.scheduleStartMinute,
                scheduleEndMinute = rule.scheduleEndMinute,
                inAppFeatures = rule.inAppFeatures,
                grayscale = rule.grayscale,
                ruleName = buildRuleName(rule),
                tabVanish = rule.tabVanish,
                followingSteer = rule.followingSteer,
                keepPassOnShortTrips = rule.keepPassOnShortTrips,
                allApps = allAppsBlockOf(rule, membership),
                firstUnlockMinutes = rule.firstUnlockMinutes,
                armedAt = rule.armedAt,
                extraScheduleWindows = rule.extraScheduleWindows,
                limitScope = limitScope,
                limitFeatures = limitScope?.appFeatures
            )
        }
    }

    /**
     * What an All apps rule's block screen shows; null for any other rule.
     *
     * An allowed group contributes its hand-added apps (minus "Removed by you") here. Its CATEGORY
     * members need the installed apps, which the engine does not hold (nothing per app is stored,
     * spec 5.2), so the block screen resolves them on the device from [AllAppsBlock.exceptGroupIds]
     * through the same [AllAppsBlock.allowedPackagesOf]. Coverage itself never depended on this list:
     * a category member of an allowed group is not covered, through [RuleCoverage].
     */
    private fun allAppsBlockOf(
        rule: BlockRuleData,
        membership: GroupMembershipResolver
    ): AllAppsBlock? {
        val target = RuleTarget.of(rule) as? RuleTarget.AllApps ?: return null
        val exceptPackages = target.exceptPackages.toList()
        val liveGroupIds = target.exceptGroupIds.filter { it in membership.definitions }
        return AllAppsBlock(
            exceptPackages = exceptPackages,
            exceptGroupNames = rule.exceptGroupNames,
            exceptGroupIds = liveGroupIds,
            // No device facts: each group's hand-added apps minus "Removed by you".
            allowedPackages = AllAppsBlock.allowedPackagesOf(exceptPackages, liveGroupIds) { id ->
                membership.membersOf(id, installed = emptyMap(), essentials = emptySet(), browsers = emptySet())
            }
        )
    }

    /**
     * Build a human-readable label describing what a rule does. The block overlay shows it as
     * "Rule: <name>".
     * Examples: "Reels - Delay", "Hard Block (30 min/day)", "Shorts - Breathing (scheduled)",
     * "Daily limit (30 min/day)" for a NONE rule that only caps usage.
     *
     * An All apps rule is [ALL_APPS_NAME] ("All apps (scheduled)"); the block screen replaces it
     * with "All apps except Spotify, Maps" from [AllAppsBlock].
     *
     * A GROUP rule is named after its group instead of its mode: "Social", "Social (scheduled)",
     * "Social (30 min/day)". The user made "Social"; an overlay over Instagram that says "Delay"
     * reads as a rule on Instagram itself, which they never wrote. A group rule whose group name did
     * not reach it (no group row) is [GROUP_FALLBACK_NAME], never a mode name, for the same reason.
     */
    internal fun buildRuleName(rule: BlockRuleData): UiText {
        // Mode name. A NONE rule blocks nothing itself, so the only way its label ever reaches an
        // overlay is the daily-limit path — call it what the user will actually be seeing.
        val modeName = when (rule.mode) {
            BlockMode.NONE -> text(
                if (rule.dailyLimitMinutes != null) R.string.engine_rule_name_daily_limit
                else R.string.engine_rule_name_no_block
            )
            else -> text(RuleNameText.modeNameRes(rule.mode))
        }
        val target: UiText = when (RuleTarget.of(rule)) {
            is RuleTarget.Group -> rule.groupName?.takeIf { it.isNotBlank() }?.let { raw(it) }
                ?: GROUP_FALLBACK_NAME
            // The block screen spells out the allowed apps by label (it has the PackageManager);
            // this is the name logs and every other reader see.
            is RuleTarget.AllApps -> ALL_APPS_NAME
            is RuleTarget.App, null -> modeName
        }

        // Feature prefix (e.g. "Reels", "Reels, Shorts"): each feature's short name, as the rule
        // editor shows it. Stored keys are upper case ("REELS"), so the old title-casing of the key
        // printed "REELS, SHORTS" and "TIKTOK_FEED".
        val features = rule.inAppFeatures
        val label = if (!features.isNullOrEmpty()) {
            text(R.string.engine_rule_name_with_feature, listText(features.map(::featureName)), target)
        } else {
            target
        }

        // Qualifiers
        val scheduled = rule.scheduleDays != null
        val limit = rule.dailyLimitMinutes
        return when {
            scheduled && limit != null ->
                text(R.string.engine_rule_name_scheduled_with_limit, label, limit)
            scheduled -> text(R.string.engine_rule_name_scheduled, label)
            limit != null -> text(R.string.engine_rule_name_with_limit, label, limit)
            else -> label
        }
    }

    /**
     * A feature key as its short name ("REELS" -> "Reels"). A key this build does not know (a rule
     * imported from a newer version) is shown title-cased rather than dropped.
     */
    private fun featureName(key: String): UiText =
        InAppFeature.forKey(key)?.let { text(it.shortLabelRes) }
            ?: raw(key.lowercase().replaceFirstChar { it.uppercaseChar() })

    companion object {
        /** The label of a group rule whose group name is unknown. */
        val GROUP_FALLBACK_NAME: UiText = text(R.string.engine_rule_name_group_fallback)

        /** The label of an All apps rule in the engine (the block screen adds the allowed names). */
        val ALL_APPS_NAME: UiText = text(R.string.engine_rule_name_all_apps)
    }
}
