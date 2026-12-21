package com.astraedus.nudge.domain.model

import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.usage.LimitScope

data class ActiveRule(
    val mode: BlockMode,
    val delaySeconds: Int,
    val dailyLimitMinutes: Int?,
    val enabled: Boolean,
    val scheduleDays: List<Int>? = null,
    val scheduleStartMinute: Int? = null,
    val scheduleEndMinute: Int? = null,
    val inAppFeatures: List<String>? = null,
    val grayscale: Boolean = false,
    /** The block screen's "Rule: <name>", in words to resolve on screen. */
    val ruleName: UiText? = null,
    /** See [com.astraedus.nudge.data.db.entity.BlockRule.tabVanish]. */
    val tabVanish: Boolean = true,
    /** See [com.astraedus.nudge.data.db.entity.BlockRule.followingSteer]. */
    val followingSteer: Boolean = false,
    /** See [com.astraedus.nudge.data.db.entity.BlockRule.keepPassOnShortTrips]. */
    val keepPassOnShortTrips: Boolean = false,
    /**
     * Set when this rule is an All apps rule: what its block screen shows (spec 3.9). Null for an
     * app or group rule. Carried onto [BlockDecision.Block.allApps] only when THIS rule decides.
     */
    val allApps: AllAppsBlock? = null,
    /**
     * Non-null = active for this many minutes after the first unlock of the logical day (spec 5.3).
     * When set, [scheduleStartMinute] and [scheduleEndMinute] are ignored: the "When" choice is one
     * of days-and-times or first-unlock, never both.
     */
    val firstUnlockMinutes: Int? = null,
    /** Wall-clock ms of the last write that armed the rule (`RuleArming`). 0 = never armed. */
    val armedAt: Long = 0L,
    /**
     * What this rule's daily limit counts (#190), for the use case that reads the time. Null: the
     * whole app's foreground time, as every limit counted before.
     */
    val limitScope: LimitScope? = null,
    /**
     * Where in the app this rule's daily limit applies, for [com.astraedus.nudge.domain.engine.BlockEngine]:
     * null = wherever the rule applies; a set = only while one of these features is on screen
     * ([LimitScope.appFeatures]). A website rule's limit applies on its site, so the web path leaves
     * this null even when the limit is narrowed in the app.
     */
    val limitFeatures: Set<String>? = null,
    /**
     * The rule's days-and-times windows after window 1 (#187), already decoded and EFFECTIVE
     * ([ScheduleWindows.effective]): empty unless this is a days-and-times rule. The rule is on when
     * any window is on. Parsed once at the row mapping, never during evaluation.
     */
    val extraScheduleWindows: List<ScheduleWindow> = emptyList()
)
