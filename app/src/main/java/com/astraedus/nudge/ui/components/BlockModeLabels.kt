package com.astraedus.nudge.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.model.BlockMode

/**
 * The words the app puts on a [BlockMode], in ONE place.
 *
 * Two screens offer the same mode picker — the rule editor and the unified app config — and they
 * each carried their own `when` over every mode, so the same enum could be called two different
 * things depending on which screen the user reached it from. Worse, a new mode had to be spelled
 * out twice before it was fully visible, and the compiler only told you about the copy you
 * remembered to look at.
 *
 * Every function is an exhaustive `when` with no `else`, so adding a mode to [BlockMode] does not
 * compile until it has been given a name and a sentence. The `*Res` functions return the string
 * resource (pure, unit-testable); the composable wrappers read it in the current language.
 */
internal fun blockModeLabelRes(mode: BlockMode): Int = when (mode) {
    BlockMode.NONE -> R.string.block_mode_off
    BlockMode.HARD_BLOCK -> R.string.block_mode_hard_block
    BlockMode.DELAY -> R.string.block_mode_delay
    BlockMode.HOLD -> R.string.block_mode_hold
    BlockMode.BREATHING -> R.string.block_mode_breathing
    BlockMode.MIRROR -> R.string.block_mode_mirror
}

@Composable
@ReadOnlyComposable
internal fun blockModeLabel(mode: BlockMode): String = stringResource(blockModeLabelRes(mode))

/**
 * The label inside a compact picker, where each option gets a fraction of the screen width.
 * One word each: "Hard Block" in a quarter-width segment with `maxLines = 1` was clipped to "Hard"
 * and, overflowing, drawn off-centre (device QA, groups PR 2).
 */
internal fun blockModeShortLabelRes(mode: BlockMode): Int = when (mode) {
    BlockMode.HARD_BLOCK -> R.string.block_mode_hard_block_short
    BlockMode.NONE, BlockMode.DELAY, BlockMode.HOLD, BlockMode.BREATHING, BlockMode.MIRROR ->
        blockModeLabelRes(mode)
}

@Composable
@ReadOnlyComposable
internal fun blockModeShortLabel(mode: BlockMode): String = stringResource(blockModeShortLabelRes(mode))

/**
 * One line under the picker saying what the selected mode actually does. [manyApps] is true where
 * the rule covers several apps (a group, an All apps rule): Hard Block then reads "these apps", not
 * "the app". Required, so every picker states which it is (device QA screenshot review, PR 4).
 * Each variant is a whole sentence of its own, never a fragment spliced in: word order and grammar
 * around "these apps" / "the app" differ per language.
 */
internal fun blockModeDescriptionRes(mode: BlockMode, manyApps: Boolean): Int = when (mode) {
    BlockMode.NONE -> R.string.block_mode_desc_off
    BlockMode.HARD_BLOCK ->
        if (manyApps) R.string.block_mode_desc_hard_block_many else R.string.block_mode_desc_hard_block_one
    BlockMode.DELAY -> R.string.block_mode_desc_delay
    BlockMode.HOLD -> R.string.block_mode_desc_hold
    BlockMode.BREATHING -> R.string.block_mode_desc_breathing
    BlockMode.MIRROR ->
        if (manyApps) R.string.block_mode_desc_mirror_many else R.string.block_mode_desc_mirror_one
}

@Composable
@ReadOnlyComposable
internal fun blockModeDescription(mode: BlockMode, manyApps: Boolean): String =
    stringResource(blockModeDescriptionRes(mode, manyApps))
