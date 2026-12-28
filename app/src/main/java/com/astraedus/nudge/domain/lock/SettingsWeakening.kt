package com.astraedus.nudge.domain.lock

/**
 * The Settings-screen master switches that Strict Mode protects.
 *
 * Sibling concept to `RuleWeakening`, which covers per-rule edits; this covers the global toggles.
 */
enum class LockedToggle {
    /** The commitment lock itself. */
    STRICT_MODE,

    /** The "daily 2-minute pass" escape-hatch master switch. */
    EMERGENCY_PASS,

    /** The "Block restricted websites" content-filter master switch. */
    CONTENT_FILTER,

    /** The content filter's "Strict keyword matching" sub-toggle. */
    CONTENT_FILTER_STRICT_KEYWORDS,

    /** "Ask before opening": a block's wait ends in a choice instead of the app opening by itself. */
    ASK_BEFORE_OPENING,

    /** "Override": blocked apps can be opened for a while by holding a button. */
    OVERRIDE
}

/**
 * Pure policy for which Settings flips must pass the typed unlock challenge.
 *
 * Same rule Strict Mode applies everywhere else — gate protection-WEAKENING actions, never
 * strengthening ones:
 * - [LockedToggle.STRICT_MODE]: turning the lock OFF weakens; turning it on is free.
 * - [LockedToggle.EMERGENCY_PASS]: turning the pass ON weakens (it re-opens a one-tap bypass on
 *   every block overlay); turning it off is free.
 * - [LockedToggle.CONTENT_FILTER] and [LockedToggle.CONTENT_FILTER_STRICT_KEYWORDS]: turning the
 *   filter (or its strict keyword matching) OFF weakens; turning it on is free.
 * - [LockedToggle.ASK_BEFORE_OPENING]: turning it OFF weakens, because every wait then lets the user
 *   in without a decision; turning it on is free.
 * - [LockedToggle.OVERRIDE]: turning it ON weakens and takes the code **even while Strict Mode is off**.
 *   Somebody who turned it off did so because they were using it out of habit, and a switch they can
 *   flip straight back would not stop that. Turning it off is free.
 *
 * The pass toggle is deliberately **not frozen** while Strict Mode is on (v1.10.0). Freezing it was
 * the old design and it also hid the pass from the overlays outright; now a user who opted into the
 * escape hatch keeps it, and re-opening it merely costs a challenge. Overlay visibility is governed
 * by the toggle alone (see `ui/overlay/resolveEmergencyPassState`).
 */
object SettingsWeakening {

    /** True when flipping [toggle] to [enable] must pass the unlock challenge first. */
    fun requiresUnlock(toggle: LockedToggle, enable: Boolean, strictModeEnabled: Boolean): Boolean =
        isWeakening(toggle, enable) && (strictModeEnabled || toggle == LockedToggle.OVERRIDE)

    /**
     * True when moving the logical day start from [currentMinute] to [newMinute] must pass the
     * unlock challenge first (spec 5.6).
     *
     * ANY change is weakening, in either direction, and only when this phone actually has an enabled
     * first-unlock rule for the change to affect. The day start is the anchor every first-unlock
     * window is measured from: moving it can reshuffle which unlocks count for which day and which
     * minutes each rule covers, so there is no direction that is unambiguously "more protection".
     *
     * Not a [LockedToggle]: the condition is a value change on a row, not a switch being turned on,
     * so it cannot be expressed through [requiresUnlock]'s enable/disable shape.
     */
    fun requiresDayStartUnlock(
        currentMinute: Int,
        newMinute: Int,
        hasEnabledFirstUnlockRule: Boolean,
        strictModeEnabled: Boolean
    ): Boolean = strictModeEnabled && hasEnabledFirstUnlockRule && currentMinute != newMinute

    /**
     * True when changing the Strict Mode difficulty from [currentLength] to [newLength] characters
     * must pass the unlock challenge first ([#242](https://github.com/astraedus/nudge/issues/242)).
     *
     * LOWERING it weakens the lock even though the lock stays on: a shorter code is less friction
     * between the impulse and the unlock, which is the whole mechanism, and the Settings escape
     * guard asks for a code of the same length. Raising it is strengthening and stays free. This is
     * the same direction the backup import already judges (`ImportedSettingsWeakening`); the two
     * are pinned together by `SettingsWeakeningDifficultyTest`, so the screen and the import can
     * not disagree again.
     *
     * Not a [LockedToggle] for the same reason as [requiresDayStartUnlock]: it is a value change on
     * a row, not a switch.
     */
    fun requiresDifficultyUnlock(
        currentLength: Int,
        newLength: Int,
        strictModeEnabled: Boolean
    ): Boolean = strictModeEnabled && newLength < currentLength

    private fun isWeakening(toggle: LockedToggle, enable: Boolean): Boolean = when (toggle) {
        LockedToggle.STRICT_MODE,
        LockedToggle.CONTENT_FILTER,
        LockedToggle.CONTENT_FILTER_STRICT_KEYWORDS,
        LockedToggle.ASK_BEFORE_OPENING -> !enable
        LockedToggle.EMERGENCY_PASS,
        LockedToggle.OVERRIDE -> enable
    }
}
