package com.astraedus.nudge.domain.lock

import com.astraedus.nudge.domain.text.UiText

/**
 * UI-facing state for an in-flight Strict Mode unlock challenge.
 *
 * A ViewModel stashes one of these (plus a pending action) when a weakening method is invoked
 * while Strict Mode is on; the screen observes it to show the [com.astraedus.nudge.ui.components.ChallengeDialog].
 *
 * @param target the raw challenge string the user must type (compare via [StrictModeChallenge.verify]).
 * @param prompt short description of what is being unlocked (e.g. "Turn off Strict Mode"), as text
 *   the dialog resolves in the reader's language.
 */
data class ChallengeState(
    val target: String,
    val prompt: UiText
)
