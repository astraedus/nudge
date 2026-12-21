package com.astraedus.nudge.ui.overlay

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.astraedus.nudge.R

/**
 * The built-in block-screen messages, as string resource ids (one named `<string>` each, so a
 * translator sees every message on its own). A user can replace any of the three pools with their own
 * text ([resolvePool]); that text is shown as typed and never translated.
 */
object NudgeMessages {
    val delayTitleIds: List<Int> = listOf(
        R.string.overlay_delay_title_1,
        R.string.overlay_delay_title_2,
        R.string.overlay_delay_title_3,
        R.string.overlay_delay_title_4,
        R.string.overlay_delay_title_5,
    )

    val delaySubtitleIds: List<Int> = listOf(
        R.string.overlay_delay_subtitle_1,
        R.string.overlay_delay_subtitle_2,
        R.string.overlay_delay_subtitle_3,
        R.string.overlay_delay_subtitle_4,
        R.string.overlay_delay_subtitle_5,
    )

    val hardBlockMessageIds: List<Int> = listOf(
        R.string.overlay_hard_block_message_1,
        R.string.overlay_hard_block_message_2,
        R.string.overlay_hard_block_message_3,
        R.string.overlay_hard_block_message_4,
        R.string.overlay_hard_block_message_5,
    )

    val allMessageIds: List<Int>
        get() = delayTitleIds + delaySubtitleIds + hardBlockMessageIds

    fun getRandomId(): Int = allMessageIds.random()

    /**
     * Resolves the pool of messages to display, given the user's custom multiline text
     * and the built-in default list.
     *
     * The custom text is one message per line; lines are trimmed and blanks dropped.
     * If the result is empty (null/blank/whitespace-only custom text), falls back to
     * [default]. Pure (no Android imports) so it is JVM-unit-testable.
     */
    fun resolvePool(customRaw: String?, default: List<String>): List<String> {
        val lines = customRaw?.split("\n")?.map(String::trim)?.filter(String::isNotBlank) ?: emptyList()
        return lines.ifEmpty { default }
    }
}

/** The ids as text in the current language, for a service or activity (not a composable). */
fun List<Int>.resolve(resources: Resources): List<String> = map { resources.getString(it) }

/** The ids as text in the current language, as the default of a composable's message pool. */
@Composable
fun List<Int>.resolved(): List<String> = map { stringResource(it) }
