package com.astraedus.nudge.domain.trust

import com.astraedus.nudge.domain.model.ActiveRule
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.model.BlockRuleData

/** What a running session allows in one of its apps. */
data class TrustGrant(val openFeatures: Boolean)

/** A stretch of wall-clock time, end exclusive. */
data class TimeWindow(val startMs: Long, val endMs: Long) {
    /** Milliseconds of [spanStart]..[spanEnd] inside this window. */
    fun overlapMs(spanStart: Long, spanEnd: Long): Long =
        (minOf(spanEnd, endMs) - maxOf(spanStart, startMs)).coerceAtLeast(0L)
}

/**
 * "Is a timed session letting this app through right now?", asked by the evaluation use case. An
 * interface so the use case stays testable without Room or a clock.
 */
interface TrustAccess {
    /** The running session's grant for [packageName], or null when none covers it. */
    suspend fun grantFor(packageName: String): TrustGrant?

    /**
     * When today sessions covered [packageName], running or over: time in the app then does not
     * count towards its daily limit. Empty on the days nobody used a session, which is what keeps
     * the ordinary limit read exactly as it was.
     */
    suspend fun windowsToday(packageName: String): List<TimeWindow>

    companion object {
        /** For tests and callers with no session in play. */
        val NONE = object : TrustAccess {
            override suspend fun grantFor(packageName: String): TrustGrant? = null
            override suspend fun windowsToday(packageName: String): List<TimeWindow> = emptyList()
        }
    }
}

/** What a session does to an app's rules. Pure, so every rule shape is a test. */
object TrustLift {

    /**
     * [rules] as they apply under [grant].
     *
     * "Open Reels too" on: none of them. Off: whatever is about the whole app is gone (its wait, its
     * hard block, its daily limit, its grayscale) and whatever is about a PART of the app stays: a
     * rule on Reels, a daily limit that only counts Reels, and Instagram's Following steer. The last
     * two sit on a whole-app rule, so that rule is kept with everything about the whole app off.
     */
    fun lift(rules: List<ActiveRule>, grant: TrustGrant?): List<ActiveRule> = when {
        grant == null -> rules
        grant.openFeatures -> emptyList()
        else -> rules.mapNotNull { rule ->
            when {
                !rule.inAppFeatures.isNullOrEmpty() -> rule
                rule.dailyLimitMinutes != null && !rule.limitFeatures.isNullOrEmpty() ->
                    rule.copy(mode = BlockMode.NONE, grayscale = false)
                rule.followingSteer ->
                    rule.copy(mode = BlockMode.NONE, grayscale = false, dailyLimitMinutes = null)
                else -> null
            }
        }
    }

    /**
     * [rules] as far as recording time on features and websites goes while [session] runs: time in
     * its apps counts towards no limit of theirs, except a limit on a part it leaves blocked.
     */
    fun recordedRules(rules: List<BlockRuleData>, session: TrustSession?): List<BlockRuleData> =
        if (session == null) rules else rules.mapNotNull { rule ->
            when {
                rule.packageName == null || !session.covers(rule.packageName) -> rule
                session.openFeatures -> null
                else -> rule.copy(webDomains = null)
            }
        }

    /** The parts of an app its [rules] act on, which is what "Open Reels too" would open. */
    fun featuresIn(rules: List<ActiveRule>): Set<String> = rules
        .filter { it.enabled }
        .flatMapTo(LinkedHashSet()) { rule ->
            val blocked = if (rule.mode != BlockMode.NONE || rule.dailyLimitMinutes != null) {
                rule.inAppFeatures.orEmpty()
            } else {
                emptyList()
            }
            blocked + if (rule.dailyLimitMinutes != null) rule.limitFeatures.orEmpty() else emptySet()
        }
}
