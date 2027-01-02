package com.astraedus.nudge.ui.screens.config

import androidx.compose.runtime.Immutable
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.apps.SupportedApps
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.model.FeatureMode
import com.astraedus.nudge.domain.surfaces.PlatformSurfacesRegistry
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.text
import com.astraedus.nudge.domain.apps.InAppFeature
import com.astraedus.nudge.domain.text.raw
import com.astraedus.nudge.domain.screens.ScreenKey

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
    /** English, as the logs and stored-rule tests know it; the screen shows [label]. */
    val displayName: String
) {
    /** The feature's short name in the user's language ("Reels"), or a screen's readable one (#189). */
    val label: UiText
        get() = InAppFeature.forKey(key)?.let { text(it.shortLabelRes) } ?: raw(displayName)
}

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
    val showDeleteConfirmation: Boolean = false,
    /** The "Block one screen" sheet is open and Nudge is noting the app's screens (#189). */
    val showScreenPicker: Boolean = false
) {
    val supportsFeatures: Boolean get() = availableFeatures.isNotEmpty()

    /**
     * The single screens of this app the user added (#189), always-on or only in the schedule, in
     * the order they were added. They are feature overrides like Reels; only the key is different.
     */
    val screenFeatures: List<FeatureInfo>
        get() = (featureOverrides.keys + scheduledFeatureOverrides.keys)
            .mapNotNull { key -> ScreenKey.classOf(key)?.let { FeatureInfo(key, ScreenKey.nameOf(it)) } }

    /** Everything inside the app a rule can target: its known features, then the user's screens. */
    val hasFeatureRules: Boolean get() = supportsFeatures || screenFeatures.isNotEmpty()

    /**
     * Whether "Block one screen" is offered. Not for a browser: its own rule is websites-only, and
     * its pages all live on one screen.
     */
    val supportsScreens: Boolean get() = !isBrowser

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
    val dailyLimitInfo: UiText
        get() {
            val counts = text(
                when {
                    isBrowser ->
                        if (webDomainEnabled) R.string.config_daily_limit_info_browser_sites
                        else R.string.config_daily_limit_info_browser_none
                    !blocksWholeApp && featureOverrides.values.any { it.mode.toBlockMode() != null } ->
                        R.string.config_daily_limit_info_features
                    else -> R.string.config_daily_limit_info_whole_app
                }
            )
            // Each part is a whole sentence of its own: the explanation (plus "right away" except for a
            // browser with no websites, which has nothing to count) is one paragraph, the websites
            // sentence another.
            val explanation = if (isBrowser && !webDomainEnabled) {
                counts
            } else {
                UiText.Joined(listOf(counts, text(R.string.config_daily_limit_info_right_away)), " ")
            }
            val paragraphs = listOfNotNull(
                text(R.string.config_daily_limit_info_intro),
                explanation,
                if (webDomainEnabled && !isBrowser) text(R.string.config_daily_limit_info_websites_too) else null
            )
            return UiText.Joined(paragraphs, "\n\n")
        }

    /**
     * What to call that control. A HOLD rule's seconds are not a countdown the user watches, they
     * are how long a thumb has to stay down, and "Delay Duration" over a hold picker reads as a
     * second, separate wait.
     */
    val delayDurationLabelRes: Int
        get() = if (durationMode == BlockMode.HOLD) R.string.config_hold_duration else R.string.config_delay_duration

    /** The title of the custom-duration dialog for that control: "Custom Hold Duration" / "Custom Delay Duration". */
    val customDelayDurationTitleRes: Int
        get() = if (durationMode == BlockMode.HOLD) {
            R.string.config_custom_hold_duration
        } else {
            R.string.config_custom_delay_duration
        }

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
    val vanishableFeatureLabel: UiText?
        get() {
            val featureKey = PlatformSurfacesRegistry.forPackage(packageName)
                ?.vanishableTabs
                ?.keys
                ?.firstOrNull()
                ?: return null
            return FEATURES_BY_PACKAGE[packageName]?.firstOrNull { it.key == featureKey }?.label
        }

    companion object {
        /** The features a rule for each supported app can target. Derived from [SupportedApps]. */
        val FEATURES_BY_PACKAGE: Map<String, List<FeatureInfo>> = SupportedApps.all.associate { app ->
            app.packageName to app.features.map { FeatureInfo(it.key, it.shortLabel) }
        }

        /**
         * Default web domains for common social apps.
         * Used to auto-populate when "Block on web too" is toggled on.
         */
        val DEFAULT_WEB_DOMAINS: Map<String, String> =
            SupportedApps.all.associate { it.packageName to it.defaultWebDomains }
    }
}
