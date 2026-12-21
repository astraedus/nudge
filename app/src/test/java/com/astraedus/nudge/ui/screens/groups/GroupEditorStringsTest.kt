package com.astraedus.nudge.ui.screens.groups

import com.astraedus.nudge.R
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Test

/** The group editor's wording, resolved to the English the screen shows (guards the extraction). */
class GroupEditorStringsTest {

    @Test
    fun `category chip description pluralises the app count`() {
        assertEquals(
            "Social, 1 app",
            EnglishStrings.plural(R.plurals.group_category_chip_description, 1, "Social", 1)
        )
        assertEquals(
            "Social, 3 apps",
            EnglishStrings.plural(R.plurals.group_category_chip_description, 3, "Social", 3)
        )
        assertEquals(
            "Games, 0 apps",
            EnglishStrings.plural(R.plurals.group_category_chip_description, 0, "Games", 0)
        )
    }

    @Test
    fun `counted headings and the remove description keep their wording`() {
        assertEquals("Apps · 4", EnglishStrings.string(R.string.group_apps_section_title_count, 4))
        assertEquals(
            "Removed by you · 2",
            EnglishStrings.string(R.string.group_removed_by_you_count, 2)
        )
        assertEquals("Remove Chat", EnglishStrings.string(R.string.group_remove_member, "Chat"))
    }

    @Test
    fun `strict mode prompts keep their wording`() {
        assertEquals("Change when your day starts", EnglishStrings.strings["group_challenge_change_day_start"])
        assertEquals(
            "Save changes that reduce blocking",
            EnglishStrings.strings["group_challenge_save_reduces_blocking"]
        )
        assertEquals("Delete this group", EnglishStrings.strings["group_challenge_delete_group"])
    }
}
