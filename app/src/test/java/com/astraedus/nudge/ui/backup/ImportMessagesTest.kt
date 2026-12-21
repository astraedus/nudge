package com.astraedus.nudge.ui.backup

import com.astraedus.nudge.data.export.ExportedGroup
import com.astraedus.nudge.data.export.ExportedHistoryEvent
import com.astraedus.nudge.data.export.ExportedSettings
import com.astraedus.nudge.data.export.ImportResult
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.raw
import com.astraedus.nudge.domain.usecase.ImportOutcome
import com.astraedus.nudge.domain.usecase.ImportPreview
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.testing.aBlockRule
import com.astraedus.nudge.testing.anExportedRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The user-facing half of [issue #20](https://github.com/astraedus/nudge/issues/20). Skipping a bad
 * rule instead of discarding the backup is only safe if the user is TOLD -- a silent skip is quiet
 * data loss with extra steps. These pin the wording so a refactor cannot drop the disclosure.
 *
 * Extended for usage history: history has its own lines, its own counts, and -- for a rules-only
 * backup -- no lines at all.
 */
class ImportMessagesTest {

    private val app1Rule = anExportedRule(aBlockRule(packageName = "com.app1"))

    private fun historyEvent(ts: Long) = ExportedHistoryEvent(
        packageName = "com.app1",
        timestamp = ts,
        wasBlocked = true,
        blockMode = "DELAY",
        userChangedMind = false
    )

    private fun preview(result: ImportResult, newHistoryCount: Int = 0) =
        ImportPreview(result, newHistoryCount)

    /** The builders return UiText; every expectation below is the English the dialog shows. */
    private fun previewText(preview: ImportPreview) = EnglishStrings.resolve(buildImportPreviewMessage(preview))

    private fun outcomeText(outcome: ImportOutcome) = EnglishStrings.resolve(buildImportOutcomeMessage(outcome))

    /** Skip reasons as the parser hands them over, already worded. */
    private fun reasons(vararg reasons: String): List<UiText> = reasons.map(::raw)

    // --- Preview ---------------------------------------------------------------------------

    @Test
    fun `preview warns about entries that will be left out before anything is written`() {
        val message = previewText(
            preview(
                ImportResult(
                    rules = listOf(app1Rule),
                    groups = emptyList(),
                    version = 1,
                    invalidCount = 2,
                    invalidReasons = reasons(
                        "Rule 2: Unknown block mode: TELEPORT",
                        "Rule 5: No value for mode"
                    )
                )
            )
        )

        assertTrue(message.contains("Import 1 rule?"))
        assertTrue(message.contains("2 entries could not be read"))
        assertTrue(message.contains("TELEPORT"))
    }

    @Test
    fun `preview says nothing about invalid entries when there are none`() {
        val message = previewText(
            preview(ImportResult(rules = listOf(app1Rule), groups = emptyList(), version = 1))
        )

        assertFalse(message.contains("could not be read"))
        assertTrue(message.contains("Duplicate rules will be skipped."))
    }

    /**
     * Regression: the group count used to be concatenated with a dangling `else` branch, so a file
     * WITH groups silently lost the "?" and the duplicate warning off the end of the sentence.
     */
    @Test
    fun `preview keeps the full sentence when the file contains groups`() {
        val message = previewText(
            preview(
                ImportResult(
                    rules = listOf(app1Rule),
                    groups = listOf(ExportedGroup("Social", listOf("com.instagram.android"))),
                    version = 1
                )
            )
        )

        assertTrue(message.contains("Import 1 rule and 1 group?"))
        assertTrue(message.contains("Duplicate rules will be skipped."))
    }

    // --- Preview: history ------------------------------------------------------------------

    @Test
    fun `preview reports both how much history the file holds and how much of it is new`() {
        val message = previewText(
            preview(
                ImportResult(
                    rules = listOf(app1Rule),
                    groups = emptyList(),
                    version = 1,
                    history = (1..40L).map(::historyEvent)
                ),
                newHistoryCount = 12
            )
        )

        assertTrue(message.contains("40 history events"))
        assertTrue(message.contains("(12 new)"))
    }

    /**
     * A backup from before history existed must read EXACTLY as it used to -- no line about a
     * feature the file knows nothing about, and certainly not "0 history events".
     */
    @Test
    fun `preview of a rules-only file never mentions history`() {
        val message = previewText(
            preview(ImportResult(rules = listOf(app1Rule), groups = emptyList(), version = 1))
        )

        assertFalse(message.lowercase().contains("history"))
    }

    @Test
    fun `preview reports unreadable history separately from unreadable rules`() {
        val message = previewText(
            preview(
                ImportResult(
                    rules = listOf(app1Rule),
                    groups = emptyList(),
                    version = 1,
                    invalidCount = 1,
                    invalidReasons = reasons("Rule 2: Unknown block mode: TELEPORT"),
                    history = listOf(historyEvent(1)),
                    invalidHistoryCount = 4,
                    invalidHistoryReasons = reasons(
                        "History event 3: \"timestamp\" is missing or is not a number"
                    )
                ),
                newHistoryCount = 1
            )
        )

        assertTrue(message.contains("1 entry could not be read"))
        assertTrue(message.contains("4 history events could not be read"))
        assertTrue(message.contains("timestamp"))
    }

    // --- Outcome ---------------------------------------------------------------------------

    @Test
    fun `outcome reports unreadable entries separately from duplicates`() {
        val message = outcomeText(
            ImportOutcome(
                importedCount = 4,
                duplicateCount = 2,
                groupsCreated = 1,
                invalidCount = 3,
                invalidReasons = reasons("Rule 2: bad", "Rule 7: bad", "Group 1: bad")
            )
        )

        assertTrue(message.contains("Imported: 4 rules"))
        assertTrue(message.contains("Groups created: 1"))
        assertTrue(message.contains("Skipped (duplicates): 2"))
        assertTrue(message.contains("Skipped (could not be read): 3"))
    }

    @Test
    fun `outcome stays quiet about counts that are zero`() {
        val message = outcomeText(
            ImportOutcome(importedCount = 3, duplicateCount = 0, groupsCreated = 0)
        )

        assertTrue(message.contains("Imported: 3 rules"))
        assertFalse(message.contains("duplicates"))
        assertFalse(message.contains("could not be read"))
        assertFalse(message.contains("Groups created"))
        assertFalse("a rules-only import must not mention history", message.contains("History"))
    }

    @Test
    fun `a long list of reasons is collapsed instead of filling the dialog`() {
        val message = outcomeText(
            ImportOutcome(
                importedCount = 1,
                duplicateCount = 0,
                groupsCreated = 0,
                invalidCount = 9,
                invalidReasons = (1..9).map { raw("Rule $it: bad") }
            )
        )

        assertTrue(message.contains("Skipped (could not be read): 9"))
        assertTrue(message.contains("...and 6 more"))
        assertFalse("only the first few reasons are listed", message.contains("Rule 9: bad"))
    }

    // --- Outcome: history ------------------------------------------------------------------

    @Test
    fun `outcome reports restored, duplicate and unreadable history as three distinct numbers`() {
        val message = outcomeText(
            ImportOutcome(
                importedCount = 2,
                duplicateCount = 0,
                groupsCreated = 0,
                historyImportedCount = 118,
                historyDuplicateCount = 40,
                historyInvalidCount = 3
            )
        )

        assertTrue(message.contains("History events restored: 118"))
        assertTrue(message.contains("History already present: 40"))
        assertTrue(message.contains("History could not be read: 3"))
    }

    /**
     * Re-importing the same backup is a legitimate thing to do, and the dialog must say so plainly
     * rather than reading like a failure: 0 restored, all of it already present.
     */
    @Test
    fun `an idempotent re-import still reports the history it recognised`() {
        val message = outcomeText(
            ImportOutcome(
                importedCount = 0,
                duplicateCount = 3,
                groupsCreated = 0,
                historyImportedCount = 0,
                historyDuplicateCount = 158
            )
        )

        assertTrue(message.contains("History events restored: 0"))
        assertTrue(message.contains("History already present: 158"))
        assertFalse(message.contains("could not be read"))
    }

    // --- Settings ----------------------------------------------------------------------------

    /**
     * Settings are the one payload that REPLACES what is already on the device -- rules and history
     * only ever add. So the preview has to say so before anything is written, not after.
     */
    @Test
    fun `preview warns that settings will replace this device's`() {
        val message = previewText(
            preview(
                ImportResult(
                    rules = listOf(app1Rule),
                    groups = emptyList(),
                    version = 1,
                    settings = ExportedSettings(strictModeEnabled = true)
                )
            )
        )

        assertTrue(message.contains("app settings"))
        assertTrue(message.contains("replacing this device's"))
    }

    /** A backup from before settings existed must read EXACTLY as it always did. */
    @Test
    fun `preview of a file without settings never mentions them`() {
        val message = previewText(
            preview(ImportResult(rules = listOf(app1Rule), groups = emptyList(), version = 1))
        )

        assertFalse(message.lowercase().contains("setting"))
    }

    @Test
    fun `preview reports unreadable settings separately from rules and history`() {
        val message = previewText(
            preview(
                ImportResult(
                    rules = listOf(app1Rule),
                    groups = emptyList(),
                    version = 1,
                    invalidCount = 1,
                    invalidReasons = reasons("Rule 2: Unknown block mode: TELEPORT"),
                    invalidHistoryCount = 2,
                    invalidHistoryReasons = reasons("History event 3: \"timestamp\" is not a number"),
                    settings = ExportedSettings(strictModeEnabled = true),
                    invalidSettingsCount = 1,
                    invalidSettingsReasons = reasons("Setting \"contentFilterMode\": unknown block mode: TELEPORT")
                )
            )
        )

        assertTrue(message.contains("1 entry could not be read"))
        assertTrue(message.contains("2 history events could not be read"))
        assertTrue(message.contains("1 setting could not be read"))
        assertTrue(message.contains("contentFilterMode"))
    }

    @Test
    fun `outcome confirms settings were restored`() {
        val message = outcomeText(
            ImportOutcome(
                importedCount = 2,
                duplicateCount = 0,
                groupsCreated = 0,
                settingsApplied = true,
                settingsInvalidCount = 2
            )
        )

        assertTrue(message.contains("App settings restored"))
        assertTrue(message.contains("Settings that could not be read: 2"))
    }

    @Test
    fun `outcome of a file without settings never mentions them`() {
        val message = outcomeText(
            ImportOutcome(importedCount = 3, duplicateCount = 0, groupsCreated = 0)
        )

        assertFalse(message.lowercase().contains("setting"))
    }

    // --- Exact text: every line is its own resource, so pin how they join ----------------------

    @Test
    fun `the preview reads exactly as it did before the words moved into resources`() {
        val message = previewText(
            preview(
                ImportResult(
                    rules = listOf(app1Rule, app1Rule),
                    groups = listOf(ExportedGroup("Social", listOf("com.instagram.android"))),
                    version = 1,
                    invalidCount = 5,
                    invalidReasons = reasons("Rule 2: a", "Rule 3: b", "Rule 4: c", "Rule 5: d", "Rule 6: e"),
                    history = (1..40L).map(::historyEvent),
                    settings = ExportedSettings(strictModeEnabled = true),
                    invalidHistoryCount = 1,
                    invalidHistoryReasons = reasons("History event 3: x"),
                    invalidSettingsCount = 2,
                    invalidSettingsReasons = reasons("Setting \"a\": y", "Setting \"b\": z")
                ),
                newHistoryCount = 1
            )
        )

        assertEquals(
            "Import 2 rules and 1 group?\n\n" +
                "Duplicate rules will be skipped.\n\n" +
                "Includes 40 history events (1 new).\n\n" +
                "5 entries could not be read and will be left out:\n" +
                "• Rule 2: a\n• Rule 3: b\n• Rule 4: c\n• ...and 2 more\n\n" +
                "Also restores app settings, replacing this device's.\n\n" +
                "1 history event could not be read and will be left out:\n" +
                "• History event 3: x\n\n" +
                "2 settings could not be read and will be left out:\n" +
                "• Setting \"a\": y\n• Setting \"b\": z",
            message
        )
    }

    @Test
    fun `the outcome reads exactly as it did before the words moved into resources`() {
        val message = outcomeText(
            ImportOutcome(
                importedCount = 1,
                duplicateCount = 2,
                groupsCreated = 1,
                invalidCount = 1,
                invalidReasons = reasons("Rule 2: bad"),
                historyImportedCount = 5,
                historyDuplicateCount = 3,
                historyInvalidCount = 1,
                settingsApplied = true,
                settingsInvalidCount = 1
            )
        )

        assertEquals(
            "Imported: 1 rule\nGroups created: 1\nSkipped (duplicates): 2\n\n" +
                "History events restored: 5\nHistory already present: 3\nHistory could not be read: 1\n\n" +
                "App settings restored\nSettings that could not be read: 1\n\n" +
                "Skipped (could not be read): 1\n• Rule 2: bad",
            message
        )
    }

    /**
     * With settings in the file but none of them readable, "Settings that could not be read" sits
     * directly under the line before it, one newline down, exactly where it always appeared.
     */
    @Test
    fun `unreadable settings without restored settings stay under the line before them`() {
        val message = outcomeText(
            ImportOutcome(importedCount = 2, duplicateCount = 0, groupsCreated = 0, settingsInvalidCount = 3)
        )

        assertEquals("Imported: 2 rules\nSettings that could not be read: 3", message)
    }
}
