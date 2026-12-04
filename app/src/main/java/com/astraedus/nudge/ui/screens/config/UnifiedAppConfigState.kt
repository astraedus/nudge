package com.astraedus.nudge.ui.screens.config

import androidx.compose.runtime.Immutable
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.model.FeatureMode
import com.astraedus.nudge.domain.surfaces.PlatformSurfacesRegistry

@Immutable
data class FeatureOverride(
    val mode: FeatureMode = FeatureMode.INHERIT,
    val delaySeconds: Int = 15,
    val autoKickEnabled: Boolean = false,
    val autoKickAfter: Int = 30,
    val autoKickCooldownMinutesText: String = "1",
    val originalAutoKickCooldownSeconds: Int = 60
)

@Immutable
data class FeatureInfo(
    val key: String,
    val displayName: String
)

@Immutable
data class UnifiedAppConfigState(
    val packageName: String = "",
    val appName: String = "",

    // Always-active settings
    val enabled: Boolean = true,
    val dailyLimitEnabled: Boolean = false,
    val dailyLimitMinutes: Int = 30,
    val showCounter: Boolean = true,
    val showTimeRemaining: Boolean = false,
    val grayscale: Boolean = false,

    /**
     * On the device's browser list. A browser's own rule is websites-only (its daily limit counts
     * and blocks only its websites, #190), which [dailyLimitInfo] has to say.
     */
    val isBrowser: Boolean = false,

    // Web domain blocking
    val webDomainEnabled: Boolean = false,
    val webDomains: String = "",
    /**
     * Mode the configured websites block with while the app itself is NOT blocked
     * ([blocksWholeApp] false). While the app IS blocked, websites simply follow the app's mode
     * and this is kept in sync so switching whole-app blocking off does not silently change what
     * the websites do. Never [BlockMode.NONE] — "off" is expressed by [webDomainEnabled].
     */
    val webBlockMode: BlockMode = BlockMode.DELAY,

    // Default behavior
    val defaultMode: BlockMode = BlockMode.DELAY,
    /**
     * Mode to restore when the user turns whole-app blocking back on after switching it off.
     * Without this, toggling off and on again would silently discard a configured Hard Block or
     * Breathing choice and substitute the DELAY default.
     */
    val lastBlockingMode: BlockMode = BlockMode.DELAY,
    val defaultDelaySeconds: Int = 15,
    val defaultAutoKickEnabled: Boolean = false,
    val defaultAutoKickByInteractions: Boolean = true,
    val defaultAutoKickAfter: Int = 30,
    val defaultAutoKickAfterMinutesText: String = "",
    val defaultAutoKickCooldownMinutesText: String = "1",
    val originalAutoKickCooldownSeconds: Int = 60,
    val originalAutoKickAfterMinutes: Int? = null,
    /** Usage reminder (#77): see `UsageReminderInput` for the save contract. */
    val reminderEnabled: Boolean = false,
    val remindAfterMinutesText: String = "",
    val originalRemindAfterMinutes: Int? = null,

    // Feature overrides (only for supported apps)
    val availableFeatures: List<FeatureInfo> = emptyList(),
    val featureOverrides: Map<String, FeatureOverride> = emptyMap(),

    // Scheduled override
    val scheduledOverrideEnabled: Boolean = false,
    /** Days and times vs. after first unlock. Wired by the ViewModel when reading the saved rule. */
    val scheduledOverrideFirstUnlock: Boolean = false,
    val scheduleDays: Set<Int> = setOf(1, 2, 3, 4, 5),
    /**
     * Whether these days were chosen (or loaded from a saved override). A new override switched to
     * After first unlock selects every day when this is false; a saved one keeps its days.
     */
    val scheduleDaysTouched: Boolean = false,
    val scheduleStartHour: Int = 6,
    val scheduleStartMinute: Int = 0,
    val scheduleEndHour: Int = 9,
    val scheduleEndMinute: Int = 0,
    val scheduledMode: BlockMode = BlockMode.HARD_BLOCK,
    val scheduledDelaySeconds: Int = 15,
    val scheduledFeatureOverrides: Map<String, FeatureOverride> = emptyMap(),
    /** Minutes the first-unlock window lasts. Wired by the ViewModel when reading the saved rule. */
    val firstUnlockMinutes: Int = 30,
    /**
     * Minutes from midnight when the logical day starts. One global setting, shown while editing
     * first-unlock rules. Wired by the ViewModel from preferences.
     */
    val dayStartMinute: Int = 4 * 60,
    /**
     * Whether the scheduled override will not take effect until the next first unlock.
     * Wired by the ViewModel from the rule's arming state.
     */
    val startsAtNextUnlock: Boolean = false,

    // Platform surface capabilities (Tab Vanish / Following steer)
    /**
     * Cover the in-app tab (e.g. Instagram's Reels tab) while a rule covering that feature
     * resolves to a HARD_BLOCK, so the icon disappears instead of merely refusing to open.
     * Default true: it only ever activates behind a decision that is already the strongest
     * block mode, so it adds enforcement only where the user already asked for it.
     */
    val tabVanish: Boolean = true,
    /**
     * Experimental, per-rule opt-in: on arrival at the app's home feed, steer it to the
     * Following/subscriptions feed. Default false, unlike every other capability flag here --
     * this is the first thing Nudge does *inside* another app rather than around it.
     */
    val followingSteer: Boolean = false,
    /**
     * "Keep the pass on short trips" (#110), per app, opt-in. The user's CHOICE, kept even while the
     * row is hidden; what is saved is [effectiveKeepPassOnShortTrips].
     */
    val keepPassOnShortTrips: Boolean = false,

    // UI state
    val isLoading: Boolean = true,
    val isSaved: Boolean = false,
    val hasExistingRules: Boolean = false,
    val showDeleteConfirmation: Boolean = false
) {
    val supportsFeatures: Boolean get() = availableFeatures.isNotEmpty()

    /**
     * Whether the app itself is gated. False means the app-level rule is [BlockMode.NONE]: the app
     * opens freely and only the feature overrides (Shorts, Reels, …) and the daily limit apply.
     */
    val blocksWholeApp: Boolean get() = defaultMode != BlockMode.NONE

    /**
     * Whether the "keep the pass on short trips" row is offered: only when opening the app itself
     * earns a pass, i.e. its mode spends a duration (Delay, Hold, Breathing). A hard block never
     * grants a pass, so there is nothing to keep. Asked of [BlockMode.usesDuration], the same set
     * the engine's timed-mode branch decides with, so the row and the engine cannot disagree.
     */
    val showKeepPassOnShortTrips: Boolean
        get() = blocksWholeApp && defaultMode.usesDuration

    /**
     * What a save persists: the choice, but only where the row is offered. Switching the app to a
     * hard block therefore saves it off (no hidden setting can survive on a rule that cannot use
     * it), while the choice itself stays in this state for as long as the screen is open.
     */
    val effectiveKeepPassOnShortTrips: Boolean
        get() = keepPassOnShortTrips && showKeepPassOnShortTrips

    /**
     * The mode the shared `delaySeconds` control is currently editing the duration OF: the app's own
     * mode when the app is blocked, and otherwise the website mode — a web-only rule still needs
     * its countdown length editable.
     */
    private val durationMode: BlockMode
        get() = if (blocksWholeApp) defaultMode else webBlockMode

    /**
     * Whether the shared `delaySeconds` control is meaningful, i.e. whether the live mode spends a
     * duration at all. Asked of [BlockMode.usesDuration] rather than listed here, so a mode added to
     * the picker cannot ship with an uneditable duration.
     */
    val showDelayDuration: Boolean
        get() = if (blocksWholeApp) {
            durationMode.usesDuration
        } else {
            webDomainEnabled && durationMode.usesDuration
        }

    /**
     * The Daily Time Limit info text: what the limit counts and what it blocks once spent, the same
     * cases `LimitScope.of` decides (#190), so the editor never promises a different limit from the
     * one enforced. Read off what this screen saves: a feature turned on is a feature override with
     * a mode ([FeatureMode.toBlockMode] non-null), the only overrides written as rules.
     */
    val dailyLimitInfo: String
        get() {
            val counts = when {
                isBrowser -> if (webDomainEnabled) {
                    "It counts only time on the websites below. When it runs out, those websites " +
                        "are blocked for the rest of the day. The rest of the browser stays open."
                } else {
                    "In a browser it counts only time on websites you add below. With none added, " +
                        "it has nothing to count."
                }
                !blocksWholeApp && featureOverrides.values.any { it.mode.toBlockMode() != null } ->
                    "With \"Block the whole app\" off, it counts only time on the features turned " +
                        "on below. When it runs out, those features are blocked for the rest of the " +
                        "day. The rest of the app stays open."
                else ->
                    "It counts all your time in the app. When it runs out, the app is blocked for " +
                        "the rest of the day."
            }
            val websites = if (webDomainEnabled && !isBrowser) {
                "\n\nTime on the websites below counts too, and they are blocked when it runs out."
            } else {
                ""
            }
            val rightAway = if (isBrowser && !webDomainEnabled) "" else " This happens right away, even mid-use."
            return "Set how much time you can spend here each day.\n\n$counts$rightAway$websites"
        }

    /**
     * What to call that control. A HOLD rule's seconds are not a countdown the user watches, they
     * are how long a thumb has to stay down, and "Delay Duration" over a hold picker reads as a
     * second, separate wait.
     */
    val delayDurationLabel: String
        get() = if (durationMode == BlockMode.HOLD) "Hold Duration" else "Delay Duration"

    /**
     * Whether this package exposes a vanishable in-app tab to cover (e.g. Instagram's Reels
     * tab). Asked of [PlatformSurfacesRegistry] rather than a hardcoded package list -- that is
     * what makes a new platform a registry entry rather than a UI edit.
     */
    val supportsTabVanish: Boolean
        get() = PlatformSurfacesRegistry.forPackage(packageName)?.vanishableTabs?.isNotEmpty() == true

    /**
     * Whether this package exposes a Following-feed steer target (e.g. Instagram's Home ->
     * Following). Asked of [PlatformSurfacesRegistry] for the same reason as [supportsTabVanish].
     */
    val supportsFollowingSteer: Boolean
        get() = PlatformSurfacesRegistry.forPackage(packageName)?.followingSteer != null

    /**
     * Display name of the feature Tab Vanish would cover (e.g. "Reels"), resolved through the
     * existing [FEATURES_BY_PACKAGE] map rather than hardcoded, so the Tab Vanish copy doesn't
     * bake in one platform's feature name. Null when nothing is vanishable for this package.
     */
    val vanishableFeatureLabel: String?
        get() {
            val featureKey = PlatformSurfacesRegistry.forPackage(packageName)
                ?.vanishableTabs
                ?.keys
                ?.firstOrNull()
                ?: return null
            return FEATURES_BY_PACKAGE[packageName]?.firstOrNull { it.key == featureKey }?.displayName
        }

    companion object {
        val FEATURES_BY_PACKAGE: Map<String, List<FeatureInfo>> = mapOf(
            "com.instagram.android" to listOf(
                FeatureInfo("REELS", "Reels"),
                FeatureInfo("EXPLORE", "Explore")
            ),
            "com.google.android.youtube" to listOf(
                FeatureInfo("SHORTS", "Shorts")
            ),
            "com.zhiliaoapp.musically" to listOf(
                FeatureInfo("TIKTOK_FEED", "Feed")
            ),
            "com.ss.android.ugc.trill" to listOf(
                FeatureInfo("TIKTOK_FEED", "Feed")
            )
        )

        /**
         * Default web domains for common social apps.
         * Used to auto-populate when "Block on web too" is toggled on.
         */
        val DEFAULT_WEB_DOMAINS: Map<String, String> = mapOf(
            "com.instagram.android" to "instagram.com,www.instagram.com",
            "com.google.android.youtube" to "youtube.com,www.youtube.com,m.youtube.com",
            "com.zhiliaoapp.musically" to "tiktok.com,www.tiktok.com",
            "com.ss.android.ugc.trill" to "tiktok.com,www.tiktok.com"
        )
    }
}
