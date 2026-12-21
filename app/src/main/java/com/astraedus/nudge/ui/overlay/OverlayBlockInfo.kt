package com.astraedus.nudge.ui.overlay

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.raw
import com.astraedus.nudge.domain.text.text
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.usage.SurfaceKey
import com.astraedus.nudge.domain.web.WebSessionKey
import com.astraedus.nudge.ui.components.rule.RuleSummary

/**
 * The pure decisions behind the block screen's additions: for All apps (spec 3.9) which name the
 * rule line shows, whether there is an "Until" line, which allowed apps get an icon, and whether the
 * redirect bubble shows; for the countdown screens (#202) whether and what the "used today" line
 * says. Kept out of [BlockOverlayActivity] (not JVM-constructible) so they are L1-testable.
 */
internal object OverlayBlockInfo {

    /** Most allowed-app icons the block screen offers. */
    const val MAX_ALLOWED_ICONS = 4

    /**
     * The rule name the rule line shows. An All apps block says what it leaves open
     * ("All apps except Spotify, Maps"); every other block shows the name the service sent.
     * [exceptNames] are group names first, then the installed except-app labels.
     */
    fun visibleRuleName(ruleName: String?, isAllApps: Boolean, exceptNames: List<String>): UiText? =
        if (isAllApps) RuleSummary.allAppsTitle(exceptNames) else ruleName?.let { raw(it) }

    /** "Until 8:42 AM" for a block that carries an end time, or null (no line) for one that does not. */
    fun untilLine(untilMs: Long?, formatClock: (Long) -> String): UiText? =
        untilMs?.let { RuleSummary.untilText(formatClock(it)) }

    /**
     * The packages to show under "Open an allowed app": [allowed] in list order, without the blocked
     * packages, without anything not launchable (which also covers not installed), without
     * duplicates, capped at [MAX_ALLOWED_ICONS].
     */
    fun allowedIconPackages(
        allowed: List<String>,
        blockedPackages: Set<String>,
        isLaunchable: (String) -> Boolean
    ): List<String> = allowed.asSequence()
        .filter { it.isNotBlank() && it !in blockedPackages }
        .distinct()
        .filter(isLaunchable)
        .take(MAX_ALLOWED_ICONS)
        .toList()

    /** The redirect bubble shows on every block except an All apps one (the allowed icons replace it). */
    fun showRedirectBubble(isAllApps: Boolean): Boolean = !isAllApps

    /**
     * How long the block screen's first frame may wait for today's usage reading. Normally it is
     * done well before (it runs alongside the message and redirect reads); on a phone too slow for
     * this the line fills in a moment later. Far below the platform's 5 s input-dispatch ANR.
     */
    const val TODAY_USAGE_FIRST_FRAME_BUDGET_MS = 100L

    /** Below this much use today the "used today" line is not shown: "0m" is not worth a line. */
    const val TODAY_USAGE_MIN_SHOWN_MS = 60_000L

    /**
     * The block modes whose screen gets the "You've used X for Y today" line (#202): the ones where
     * the user waits out a countdown (or a hold) and then the app opens. HARD_BLOCK never opens the
     * app, so there is no wait to put the number beside; Nuke is its own screen with no rule copy.
     */
    val TODAY_USAGE_MODES: Set<BlockMode> =
        setOf(BlockMode.DELAY, BlockMode.HOLD, BlockMode.BREATHING, BlockMode.MIRROR)

    /**
     * Whether this block reads today's use at all. Asked before the read, so a screen that will
     * never show the line never pays for the usage query. A WEB block reads it too since #190: its
     * number is the time on that website ([usageSubject]), which before #190 was not recorded, so
     * that screen used to show no line rather than the browser's or the app's time.
     */
    fun readsTodayUsage(mode: BlockMode, nuke: Boolean): Boolean =
        mode in TODAY_USAGE_MODES && !nuke

    /**
     * What the block screen's time lines are about (#190).
     *
     * @property label the name the lines use ("Instagram Reels", "youtube.com", "Instagram"); null:
     *   no "used today" line.
     * @property surfaces the recorded surfaces ([SurfaceKey]) whose time today the "used today" line
     *   reads; null: the app's whole foreground time, as before #190.
     */
    data class UsageSubject(val label: String?, val surfaces: Set<String>?)

    /**
     * The block's subject: the website for a web block, the in-app feature for a feature block,
     * otherwise the app. A block on Reels says how long was spent on Reels today, not in Instagram.
     *
     * @param featureLabel the feature's display name, or null when [featureKey] is not one we know
     *   (the block is then about the app).
     */
    fun usageSubject(
        packageName: String,
        appLabel: String?,
        featureKey: String?,
        featureLabel: String?,
        webDomain: String?
    ): UsageSubject {
        if (!webDomain.isNullOrBlank()) {
            val key = SurfaceKey.web(webDomain) ?: return UsageSubject(null, null)
            return UsageSubject(WebSessionKey.domainOf(key), setOf(key))
        }
        if (!featureKey.isNullOrBlank() && !featureLabel.isNullOrBlank() && packageName.isNotBlank()) {
            return UsageSubject(featureLabel, setOf(SurfaceKey.feature(featureKey, packageName)))
        }
        return UsageSubject(appLabel, null)
    }

    /**
     * "12m left today", or "12m left today on Instagram Reels" when the limit counts only time on
     * [surfaceLabel] (#190), so the number is not read as the whole app's.
     */
    fun leftTodayText(remainingMs: Long, surfaceLabel: String?): UiText =
        if (surfaceLabel.isNullOrBlank()) {
            text(R.string.overlay_left_today, formatDuration(remainingMs))
        } else {
            text(R.string.overlay_left_today_on_surface, formatDuration(remainingMs), surfaceLabel)
        }

    /** "Daily limit reached", or "Daily limit reached on Instagram Reels" for a limit on [surfaceLabel] alone. */
    fun limitReachedText(surfaceLabel: String?): UiText =
        if (surfaceLabel.isNullOrBlank()) {
            text(R.string.overlay_limit_reached)
        } else {
            text(R.string.overlay_limit_reached_on_surface, surfaceLabel)
        }

    /**
     * "You've used Instagram for 1h 12m today", or null (no line). [appLabel] is the block's subject
     * ([UsageSubject.label]): the app, the feature ("Instagram Reels") or the website. Null: with no name, with no reading
     * ([usageMs] null: not read, or the read failed), or under [TODAY_USAGE_MIN_SHOWN_MS]. Usage
     * Access not granted reads as 0, so it lands under the minimum and shows nothing. The time is in
     * the block screen's own duration format, the one its "X left today" line uses.
     */
    fun todayUsageLine(appLabel: String?, usageMs: Long?): UiText? {
        if (appLabel.isNullOrBlank() || usageMs == null || usageMs < TODAY_USAGE_MIN_SHOWN_MS) return null
        return text(R.string.overlay_today_usage, appLabel, formatDuration(usageMs))
    }
}
