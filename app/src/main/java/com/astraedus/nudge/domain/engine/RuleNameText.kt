package com.astraedus.nudge.domain.engine

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.text

/**
 * The words the block screen's rule footer ("Rule: <name>") shows, as string resources. Shared by
 * [RuleEvaluator], [BlockEngine] and the web/content-filter paths of the block use case so every
 * rule name is built from the same keys.
 *
 * The mode names are the shared `block_mode_*` labels the rule editor shows, so the block screen
 * and the editor can never call one mode by two names.
 */
internal object RuleNameText {

    /** The mode's display name ("Hard Block", "Delay", ...). NONE reads "Off". */
    fun modeNameRes(mode: BlockMode): Int = when (mode) {
        BlockMode.NONE -> R.string.block_mode_off
        BlockMode.HARD_BLOCK -> R.string.block_mode_hard_block
        BlockMode.DELAY -> R.string.block_mode_delay
        BlockMode.HOLD -> R.string.block_mode_hold
        BlockMode.BREATHING -> R.string.block_mode_breathing
        BlockMode.MIRROR -> R.string.block_mode_mirror
    }

    /** "Social (limit reached)": a rule whose daily limit is spent. */
    fun limitReached(name: UiText): UiText = text(R.string.engine_rule_name_limit_reached, name)

    /** "Web - Delay": a website rule, named after its web mode. */
    fun web(mode: BlockMode): UiText = text(R.string.engine_rule_name_web, text(modeNameRes(mode)))

    /** The content filter's block (adult content and the user's keywords). */
    val RESTRICTED_CONTENT: UiText = text(R.string.engine_rule_name_restricted_content)

    /** What the overlay's rule footer calls a Nuke block. */
    val NUKE: UiText = text(R.string.engine_rule_name_nuke)
}
