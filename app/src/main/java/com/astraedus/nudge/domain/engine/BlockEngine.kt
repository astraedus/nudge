package com.astraedus.nudge.domain.engine

import com.astraedus.nudge.domain.model.ActiveRule
import com.astraedus.nudge.domain.model.BlockDecision
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.usage.DailyBudget
import java.util.Calendar
import javax.inject.Inject

class BlockEngine internal constructor(
    private val scheduleEvaluator: ScheduleEvaluator,
    logger: NudgeLog,
    /**
     * The wall clock, read ONCE per evaluation: the schedule filter and [BlockDecision.Block.until]
     * see the same moment, so a block decided at 08:59:59.9 cannot carry the "until" of a window
     * the next millisecond says is over. A parameter for the tests only (Hilt uses the secondary
     * constructor, which reads the real clock).
     */
    private val clock: () -> Calendar
) {

    @Inject
    constructor(scheduleEvaluator: ScheduleEvaluator, logger: NudgeLog = NudgeLog.NoOp) :
        this(scheduleEvaluator, logger, { Calendar.getInstance() })

    private val logger: NudgeLog = logger.tagged("BlockEngine")

    /**
     * Evaluate whether a package should be blocked based on active rules and daily usage.
     *
     * @param detectedFeature If non-null, feature-scoped rules whose [ActiveRule.inAppFeatures]
     *   list contains this feature will be considered. Whole-app rules are also considered unless
     *   [includeWholeAppRulesForFeature] is false.
     *
     * Priority: NUKE > HARD_BLOCK > time budget exceeded > DELAY > HOLD > MIRROR > BREATHING > Allow
     *
     * @param nuked whether Nuke Mode covers [packageName] right now
     *   ([com.astraedus.nudge.domain.nuke.NukePolicy.isNuked], decided by the caller because it
     *   needs persisted state and the device's safety floor). When true it is the FIRST step and
     *   the only one: a hard block with no delay, no budget arithmetic and no rule consulted, so it
     *   overrides every mode and every limit rather than competing with them. Grants (passthrough,
     *   the daily pass, a cooldown) are not inputs here at all; the service skips all three for a
     *   nuked app before it asks. See `docs/architecture/nuke-mode.md`.
     *
     * [BlockMode.NONE] deliberately matches none of the block branches below, so a rule carrying
     * it yields Allow. It still participates in the time-budget check, which keys off
     * `dailyLimitMinutes` rather than the mode — an app-level NONE rule with a daily limit means
     * "don't gate this app, but stop me after N minutes", and its counter/overlay settings still
     * apply. This is what lets a feature-scoped rule (Shorts, Reels) block while its host app
     * stays open.
     *
     * **Each limit counts its own time (#190).** [usageMsOf] answers, per rule, the time its limit is
     * spent against: the whole app for a whole-app limit, the time on its features or websites for a
     * narrowed one ([ActiveRule.limitScope]). It defaults to [dailyUsageMs] for every rule, which is
     * every limit's meaning before #190. A limit narrowed to features ([ActiveRule.limitFeatures])
     * applies only while one of them is [detectedFeature]: spent, it blocks THAT feature (the block
     * carries it as [BlockDecision.Block.feature]) and leaves the rest of the app open.
     */
    fun evaluate(
        packageName: String,
        activeRules: List<ActiveRule>,
        dailyUsageMs: Long,
        detectedFeature: String? = null,
        includeWholeAppRulesForFeature: Boolean = true,
        nuked: Boolean = false,
        usageMsOf: (ActiveRule) -> Long = { dailyUsageMs }
    ): BlockDecision {
        if (nuked) {
            logger.i("block package=$packageName reason=nuke")
            return NUKE_DECISION
        }

        logger.d(
            "evaluate package=$packageName rules=${activeRules.size} " +
                "detectedFeature=$detectedFeature " +
                "includeWholeAppRulesForFeature=$includeWholeAppRulesForFeature"
        )

        val now = clock()
        val liveRules = activeRules
            .filter { it.enabled }
            .filter { scheduleEvaluator.isActiveAt(it, now) }
        val applicableRules = liveRules.filter { appliesHere(it, detectedFeature, includeWholeAppRulesForFeature) }
        val budgetRules = budgetRulesOf(liveRules, applicableRules, detectedFeature)

        if (applicableRules.isEmpty() && budgetRules.isEmpty()) {
            logger.d("allow package=$packageName reason=no_applicable_rules")
            return BlockDecision.Allow
        }

        // The limit shown is the one with the least time left (each counting its own time); with
        // equal time left, the smaller limit, which is the old "minimum limit" answer when every
        // limit counted the same number.
        val usageByRule = budgetRules.associateWith { usageMsOf(it) }
        if (usageByRule.isNotEmpty()) {
            logger.d("limits package=$packageName usedMs=${usageByRule.map { (rule, ms) -> "${rule.dailyLimitMinutes}m:$ms" }}")
        }
        val shownBudget = budgetRules.minWithOrNull(
            compareBy<ActiveRule> { remainingMs(it, usageByRule.getValue(it)) }.thenBy { it.dailyLimitMinutes }
        )
        val minDailyLimit = shownBudget?.dailyLimitMinutes
        val dailyTimeRemainingMs = shownBudget?.let { remainingMs(it, usageByRule.getValue(it)) }
        val dailyLimitSurfaceOnly = shownBudget?.limitScope?.countsApp == false

        // Check whether any applicable rule wants grayscale
        val wantsGrayscale = applicableRules.any { it.grayscale }

        // Check for unconditional HARD_BLOCK (no daily limit)
        val unconditionalHardBlockRule = applicableRules.firstOrNull {
            it.mode == BlockMode.HARD_BLOCK && it.dailyLimitMinutes == null
        }
        if (unconditionalHardBlockRule != null) {
            logger.i("block package=$packageName reason=unconditional_hard_block grayscale=$wantsGrayscale")
            return BlockDecision.Block(
                BlockMode.HARD_BLOCK,
                grayscale = wantsGrayscale,
                ruleName = unconditionalHardBlockRule.ruleName,
                dailyTimeRemainingMs = dailyTimeRemainingMs,
                dailyLimitMinutes = minDailyLimit,
                dailyLimitSurfaceOnly = dailyLimitSurfaceOnly,
                tabVanish = unconditionalHardBlockRule.tabVanish,
                feature = featureDecidedBy(unconditionalHardBlockRule, detectedFeature),
                until = untilOf(unconditionalHardBlockRule, now),
                allApps = unconditionalHardBlockRule.allApps
            )
        }

        // Check if any time budget is exceeded
        val timeBudgetRule = budgetRules.firstOrNull { rule ->
            remainingMs(rule, usageByRule.getValue(rule)) <= 0L
        }
        if (timeBudgetRule != null) {
            logger.i("block package=$packageName reason=time_budget_exceeded grayscale=$wantsGrayscale")
            val budgetRuleName = timeBudgetRule.ruleName?.let { RuleNameText.limitReached(it) }
            return BlockDecision.Block(
                BlockMode.HARD_BLOCK,
                grayscale = wantsGrayscale,
                ruleName = budgetRuleName,
                dailyTimeRemainingMs = dailyTimeRemainingMs,
                dailyLimitMinutes = minDailyLimit,
                dailyLimitSurfaceOnly = dailyLimitSurfaceOnly,
                tabVanish = timeBudgetRule.tabVanish,
                // A limit narrowed to the feature on screen blocks that feature, not the app (#190).
                feature = featureDecidedBy(timeBudgetRule, detectedFeature)
                    ?: detectedFeature?.takeIf { limitNarrowedTo(timeBudgetRule, it) },
                until = budgetUntilOf(timeBudgetRule, now),
                allApps = timeBudgetRule.allApps,
                budgetResetAt = nextMidnight(now)
            )
        }

        // The timed modes, strongest first. One ordered scan rather than a block per mode: these
        // branches were three copies of the same eight lines, and BlockMode.HOLD arriving as a
        // fourth copy is exactly how one of them ends up subtly different from its siblings.
        TIMED_MODES_STRONGEST_FIRST.forEach { mode ->
            val rule = applicableRules.firstOrNull { it.mode == mode }
            if (rule != null) {
                logger.i(
                    "block package=$packageName reason=${mode.name.lowercase()}_rule " +
                        "delaySeconds=${rule.delaySeconds} grayscale=$wantsGrayscale"
                )
                return BlockDecision.Block(
                    mode,
                    rule.delaySeconds,
                    wantsGrayscale,
                    ruleName = rule.ruleName,
                    dailyTimeRemainingMs = dailyTimeRemainingMs,
                    dailyLimitMinutes = minDailyLimit,
                    dailyLimitSurfaceOnly = dailyLimitSurfaceOnly,
                    tabVanish = rule.tabVanish,
                    keepPassOnShortTrips = rule.keepPassOnShortTrips,
                    feature = featureDecidedBy(rule, detectedFeature),
                    until = untilOf(rule, now),
                    allApps = rule.allApps
                )
            }
        }

        logger.d("allow package=$packageName reason=no_matching_block_mode")
        return BlockDecision.Allow
    }

    /**
     * The daily limit that applies to what is on screen, with its time left, or null when none does
     * (#190): the same rules, schedules and per-rule time [evaluate] spends limits against, so the
     * "42m left" readout and the daily-limit clock can never disagree with the block decision.
     */
    fun dailyBudget(
        activeRules: List<ActiveRule>,
        detectedFeature: String?,
        usageMsOf: (ActiveRule) -> Long
    ): DailyBudget? {
        val now = clock()
        val liveRules = activeRules.filter { it.enabled && scheduleEvaluator.isActiveAt(it, now) }
        val applicable = liveRules.filter { appliesHere(it, detectedFeature, includeWhole = true) }
        return DailyBudget.tightest(
            budgetRulesOf(liveRules, applicable, detectedFeature).map { rule ->
                DailyBudget(
                    limitMinutes = rule.dailyLimitMinutes ?: return@map null,
                    remainingMs = remainingMs(rule, usageMsOf(rule)),
                    surfaceOnly = rule.limitScope?.countsApp == false
                )
            }
        )
    }

    /**
     * The rules whose daily limit applies to this evaluation: applicable rules with a limit that is
     * not narrowed away from what is on screen, plus a rule whose limit is narrowed to the feature on
     * screen even when whole-app rules are suppressed (a completed whole-app delay): its limit is a
     * feature limit, and a passthrough for the app is not a pass for the limit. In rule order.
     */
    private fun budgetRulesOf(
        liveRules: List<ActiveRule>,
        applicableRules: List<ActiveRule>,
        detectedFeature: String?
    ): List<ActiveRule> =
        (applicableRules + liveRules.filter { limitNarrowedTo(it, detectedFeature) })
            .distinct()
            .filter { it.dailyLimitMinutes != null && limitAppliesHere(it, detectedFeature) }

    /**
     * Whether [rule] is one the question asks about: with a feature on screen, rules naming that
     * feature and (unless suppressed by a passthrough) whole-app rules; with none, whole-app rules.
     */
    private fun appliesHere(rule: ActiveRule, detectedFeature: String?, includeWhole: Boolean): Boolean {
        val wholeApp = rule.inAppFeatures.isNullOrEmpty()
        return if (detectedFeature != null) {
            detectedFeature in rule.inAppFeatures.orEmpty() || (includeWhole && wholeApp)
        } else {
            wholeApp
        }
    }

    /** Whether [rule]'s limit is narrowed to features and [detectedFeature] is one of them. */
    private fun limitNarrowedTo(rule: ActiveRule, detectedFeature: String?): Boolean =
        detectedFeature != null && rule.limitFeatures?.contains(detectedFeature) == true

    /** Whether [rule]'s daily limit applies to what is on screen ([ActiveRule.limitFeatures]). */
    private fun limitAppliesHere(rule: ActiveRule, detectedFeature: String?): Boolean =
        rule.limitFeatures == null || limitNarrowedTo(rule, detectedFeature)

    private fun remainingMs(rule: ActiveRule, usageMs: Long): Long =
        ((rule.dailyLimitMinutes ?: 0).toLong() * 60_000L - usageMs).coerceAtLeast(0L)

    /**
     * [BlockDecision.Block.feature] for a block [rule] decided: the detected feature when [rule] is
     * a feature rule naming it, otherwise null.
     *
     * The FEATURE BELONGS TO THE RULE, NOT TO THE QUESTION (issue #131). A feature evaluation also
     * matches whole-app rules (`includeWholeAppRulesForFeature`), and when one of those decides,
     * the block the user meets is the whole-app block, the same one the foreground path launches
     * for the same tap. Labelling it with the feature that happened to be on screen made it a
     * second block with a second fingerprint, so it launched and counted twice.
     */
    private fun featureDecidedBy(rule: ActiveRule, detectedFeature: String?): String? =
        detectedFeature?.takeIf { rule.inAppFeatures?.contains(it) == true }

    /**
     * [BlockDecision.Block.until] for the rule that decided: when its days-and-times window ends
     * (spec 3.9), or null for a rule that is on all the time. Read off the deciding rule only, like
     * `tabVanish`.
     */
    private fun untilOf(rule: ActiveRule, now: Calendar): Long? =
        scheduleEvaluator.windowEndAt(rule, now)

    /**
     * [untilOf] for a block decided by a spent daily limit. The budget is spent against TODAY's
     * usage (`TimeTracker.startOfToday`), so the block also ends at the next local midnight, when
     * usage starts again from zero: an overnight 22:00-06:00 rule whose limit ran out at 23:30 opens
     * at 00:00, and saying "Until 6:00 AM" would be a promise the engine does not keep. Null when the
     * rule is on all the time, as for every other block: the screen's daily-limit line covers that.
     */
    private fun budgetUntilOf(rule: ActiveRule, now: Calendar): Long? {
        val windowEnd = untilOf(rule, now) ?: return null
        return minOf(windowEnd, nextMidnight(now))
    }

    /**
     * When today's usage starts again from zero. Shared with `ScheduleBoundaries`, which wakes the
     * block screen at this instant, so the two can never name different midnights.
     */
    private fun nextMidnight(now: Calendar): Long =
        ScheduleWalk.nextLocalMidnight(now.timeInMillis, now.timeZone.toZoneId())

    companion object {
        /** What the overlay's rule footer calls a Nuke block. */
        val NUKE_RULE_NAME: UiText = RuleNameText.NUKE

        /**
         * The one decision Nuke produces. A HARD_BLOCK (so every consumer that already understands a
         * hard block -- stats, the walk-away row, `enforceExhaustedBudget` -- handles it unchanged)
         * flagged [BlockDecision.Block.nuke] so the overlay can drop the daily pass and say why.
         * No grayscale, no daily-limit fields, no tab cover: Nuke is not a rule and carries none of
         * a rule's options.
         */
        val NUKE_DECISION = BlockDecision.Block(
            mode = BlockMode.HARD_BLOCK,
            ruleName = NUKE_RULE_NAME,
            nuke = true
        )

        /**
         * The modes that gate an app behind a duration, in the order a tie is broken when several
         * matching rules are active at once.
         *
         * [BlockMode.HOLD] sits beside [BlockMode.DELAY] because they are the same price in
         * wall-clock time (see `RuleWeakening.modeStrength`, which ranks them equal); the order
         * within the pair only decides which rule wins when a user has configured both for one app
         * at the same moment, and DELAY first keeps that answer identical to what it was before
         * HOLD existed. [BlockMode.MIRROR] is the same price again (a DELAY with the front camera
         * as its picture), so it joins the tier after HOLD: adding it changes no existing answer.
         *
         * NOT `BlockMode.entries`: [BlockMode.NONE] gates nothing and [BlockMode.HARD_BLOCK] is
         * decided above, ahead of the daily budget.
         */
        private val TIMED_MODES_STRONGEST_FIRST =
            listOf(BlockMode.DELAY, BlockMode.HOLD, BlockMode.MIRROR, BlockMode.BREATHING)
    }
}
