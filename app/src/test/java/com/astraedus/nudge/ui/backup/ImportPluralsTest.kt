package com.astraedus.nudge.ui.backup

import com.astraedus.nudge.R
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The English of every count-driven backup string, for one and for many. Each replaced a
 * "rule(s)"-style string or a hand-written `if (count == 1)` branch, so both forms are pinned.
 */
class ImportPluralsTest {

    private fun en(id: Int, count: Int) = EnglishStrings.plural(id, count)

    @Test
    fun `preview counts`() {
        assertEquals("1 rule", en(R.plurals.import_count_rules, 1))
        assertEquals("3 rules", en(R.plurals.import_count_rules, 3))
        assertEquals("1 group", en(R.plurals.import_count_groups, 1))
        assertEquals("2 groups", en(R.plurals.import_count_groups, 2))
        assertEquals("1 history event", en(R.plurals.import_count_history_events, 1))
        assertEquals("40 history events", en(R.plurals.import_count_history_events, 40))
        assertEquals("1 new", en(R.plurals.import_count_new, 1))
        assertEquals("12 new", en(R.plurals.import_count_new, 12))
    }

    @Test
    fun `preview headers for entries that will be left out`() {
        assertEquals(
            "1 entry could not be read and will be left out:",
            en(R.plurals.import_preview_entries_unreadable, 1)
        )
        assertEquals(
            "2 entries could not be read and will be left out:",
            en(R.plurals.import_preview_entries_unreadable, 2)
        )
        assertEquals(
            "1 history event could not be read and will be left out:",
            en(R.plurals.import_preview_history_unreadable, 1)
        )
        assertEquals(
            "4 history events could not be read and will be left out:",
            en(R.plurals.import_preview_history_unreadable, 4)
        )
        assertEquals(
            "1 setting could not be read and will be left out:",
            en(R.plurals.import_preview_settings_unreadable, 1)
        )
        assertEquals(
            "2 settings could not be read and will be left out:",
            en(R.plurals.import_preview_settings_unreadable, 2)
        )
    }

    @Test
    fun `outcome and error counts`() {
        assertEquals("Imported: 1 rule", en(R.plurals.import_outcome_imported_rules, 1))
        assertEquals("Imported: 4 rules", en(R.plurals.import_outcome_imported_rules, 4))
        assertEquals(
            "No valid rules or groups found. 1 entry was invalid:",
            en(R.plurals.import_error_all_invalid, 1)
        )
        assertEquals(
            "No valid rules or groups found. All 10 entries were invalid:",
            en(R.plurals.import_error_all_invalid, 10)
        )
        assertEquals("...and 1 more", en(R.plurals.import_reasons_more, 1))
        assertEquals("...and 7 more", en(R.plurals.import_reasons_more, 7))
    }

    @Test
    fun `a truncated word or site list`() {
        assertEquals("only the first 1 entry was kept", en(R.plurals.import_reason_list_truncated, 1))
        assertEquals("only the first 500 entries were kept", en(R.plurals.import_reason_list_truncated, 500))
    }
}
