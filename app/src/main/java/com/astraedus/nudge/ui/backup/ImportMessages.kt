package com.astraedus.nudge.ui.backup

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.plural
import com.astraedus.nudge.domain.text.text
import com.astraedus.nudge.domain.usecase.ImportOutcome
import com.astraedus.nudge.domain.usecase.ImportPreview

/**
 * Pure text builders for the import dialogs.
 *
 * They live outside the composable so the wording -- especially "we skipped N entries you had in
 * your backup", the one thing the user must not miss -- is JVM-testable rather than only verifiable
 * by eye on a device. Each returns a [UiText]: every line is its own resource, joined with the same
 * line breaks the dialog always had (a blank line between sections, one newline within a section).
 */

/** Cap on how many per-entry reasons a dialog lists before collapsing the rest into a count. */
private const val MAX_LISTED_REASONS = 3

private const val LINE = "\n"
private const val SECTION = "\n\n"

/**
 * Body text of the "Import backup" confirmation dialog, shown BEFORE anything is written.
 *
 * A file with no history reads EXACTLY as it did before history existed -- a rules-only backup from
 * an older Nudge must not sprout a line about a feature it knows nothing about.
 */
fun buildImportPreviewMessage(preview: ImportPreview): UiText {
    val result = preview.result
    val rules = plural(R.plurals.import_count_rules, result.rules.size)
    val sections = mutableListOf<UiText>()
    sections += if (result.groups.isNotEmpty()) {
        text(
            R.string.import_preview_question_rules_groups,
            rules,
            plural(R.plurals.import_count_groups, result.groups.size)
        )
    } else {
        text(R.string.import_preview_question_rules, rules)
    }
    sections += text(R.string.import_preview_duplicates_skipped)
    if (result.history.isNotEmpty()) {
        sections += text(
            R.string.import_preview_history,
            plural(R.plurals.import_count_history_events, result.history.size),
            plural(R.plurals.import_count_new, preview.newHistoryCount)
        )
    }
    if (result.invalidCount > 0) {
        sections += withReasons(
            plural(R.plurals.import_preview_entries_unreadable, result.invalidCount),
            result.invalidReasons
        )
    }
    if (result.settings != null) {
        // Warned BEFORE anything is written, because unlike rules and history this REPLACES what
        // is already on the device: custom block messages, the content filter, Strict Mode.
        sections += text(R.string.import_preview_settings_restored)
    }
    if (result.invalidHistoryCount > 0) {
        sections += withReasons(
            plural(R.plurals.import_preview_history_unreadable, result.invalidHistoryCount),
            result.invalidHistoryReasons
        )
    }
    if (result.invalidSettingsCount > 0) {
        sections += withReasons(
            plural(R.plurals.import_preview_settings_unreadable, result.invalidSettingsCount),
            result.invalidSettingsReasons
        )
    }
    return UiText.Joined(sections, SECTION)
}

/** Body text of the "Import Complete" dialog. */
fun buildImportOutcomeMessage(outcome: ImportOutcome): UiText {
    val sections = mutableListOf<MutableList<UiText>>()

    val rules = mutableListOf(plural(R.plurals.import_outcome_imported_rules, outcome.importedCount))
    if (outcome.groupsCreated > 0) rules += text(R.string.import_outcome_groups_created, outcome.groupsCreated)
    if (outcome.duplicateCount > 0) rules += text(R.string.import_outcome_duplicates_skipped, outcome.duplicateCount)
    sections.add(rules)

    if (outcome.hasHistory) {
        val history = mutableListOf(text(R.string.import_outcome_history_restored, outcome.historyImportedCount))
        if (outcome.historyDuplicateCount > 0) {
            history += text(R.string.import_outcome_history_present, outcome.historyDuplicateCount)
        }
        if (outcome.historyInvalidCount > 0) {
            history += text(R.string.import_outcome_history_unreadable, outcome.historyInvalidCount)
        }
        sections.add(history)
    }

    if (outcome.settingsApplied) sections.add(mutableListOf(text(R.string.import_outcome_settings_restored)))
    if (outcome.settingsInvalidCount > 0) {
        // Directly under the line before it, whichever section that is: under "App settings
        // restored" when settings applied, under the history or rule counts when none could be read.
        sections.last().add(text(R.string.import_outcome_settings_unreadable, outcome.settingsInvalidCount))
    }

    if (outcome.invalidCount > 0) {
        val skipped = mutableListOf(text(R.string.import_outcome_unreadable_skipped, outcome.invalidCount))
        skipped += reasonLines(outcome.invalidReasons)
        sections.add(skipped)
    }

    return UiText.Joined(sections.map { UiText.Joined(it, LINE) }, SECTION)
}

/**
 * Whether the import touched history at all. A rules-only file stays silent about it: reporting
 * "History events restored: 0" on a v1 backup is noise that reads like a failure.
 */
private val ImportOutcome.hasHistory: Boolean
    get() = historyImportedCount > 0 || historyDuplicateCount > 0 || historyInvalidCount > 0

/** [header], then its bulleted reasons, one per line. */
private fun withReasons(header: UiText, reasons: List<UiText>): UiText =
    UiText.Joined(listOf(header) + reasonLines(reasons), LINE)

/** The first few reasons as bullets, then "...and N more" for the rest. */
private fun reasonLines(reasons: List<UiText>): List<UiText> {
    val lines = reasons.take(MAX_LISTED_REASONS).map { text(R.string.import_reason_list_item, it) }
    val extra = reasons.size - MAX_LISTED_REASONS
    return if (extra > 0) {
        lines + text(R.string.import_reason_list_item, plural(R.plurals.import_reasons_more, extra))
    } else {
        lines
    }
}
