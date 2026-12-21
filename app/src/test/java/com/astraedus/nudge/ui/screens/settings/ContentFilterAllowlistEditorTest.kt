package com.astraedus.nudge.ui.screens.settings

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.ContentFilterAllowlist
import com.astraedus.nudge.domain.ContentFilterUserList
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Settings editor's one decision ([allowlistSubmit]): what a submitted entry becomes, and whether
 * Strict Mode stands in front of it.
 */
class ContentFilterAllowlistEditorTest {

    @Test
    fun `a new entry is stored in canonical form with no challenge when strict mode is off`() {
        assertEquals(
            UserListSubmit.Add(entry = "cnc", needsUnlock = false),
            allowlistSubmit("  CNC ", current = emptySet(), strictModeEnabled = false)
        )
    }

    @Test
    fun `a new entry under strict mode needs the unlock challenge`() {
        assertEquals(
            UserListSubmit.Add(entry = "cnc", needsUnlock = true),
            allowlistSubmit("cnc", current = setOf("bbc news"), strictModeEnabled = true)
        )
    }

    @Test
    fun `a pasted URL becomes its site`() {
        assertEquals(
            UserListSubmit.Add(entry = "cnc-shop.com", needsUnlock = false),
            allowlistSubmit("https://www.cnc-shop.com/catalog", current = emptySet(), strictModeEnabled = false)
        )
    }

    @Test
    fun `junk is rejected with a reason`() {
        assertEquals(
            UserListSubmit.Rejected(ALLOWLIST_INVALID),
            allowlistSubmit("!!!", current = emptySet(), strictModeEnabled = false)
        )
    }

    @Test
    fun `a duplicate is rejected before any challenge is raised`() {
        assertEquals(
            UserListSubmit.Rejected(ALLOWLIST_DUPLICATE),
            allowlistSubmit("CNC", current = setOf("cnc"), strictModeEnabled = true)
        )
    }

    @Test
    fun `a full list refuses another entry`() {
        val full = (1..ContentFilterUserList.MAX_ENTRIES).map { "word$it" }.toSet()
        assertEquals(
            UserListSubmit.Rejected(ALLOWLIST_FULL),
            allowlistSubmit("cnc", current = full, strictModeEnabled = false)
        )
    }

    @Test
    fun `the rejection messages keep their wording`() {
        assertEquals(
            "Enter a word or a site, up to ${ContentFilterUserList.MAX_ENTRY_LENGTH} characters.",
            EnglishStrings.resolve(ALLOWLIST_INVALID)
        )
        assertEquals("Already on the list.", EnglishStrings.resolve(ALLOWLIST_DUPLICATE))
        assertEquals(
            "The list is full (${ContentFilterUserList.MAX_ENTRIES}). Remove one first.",
            EnglishStrings.resolve(ALLOWLIST_FULL)
        )
    }

    @Test
    fun `the length limit message is a plural, singular for one`() {
        assertEquals(
            "Enter a word or a site, up to 1 character.",
            EnglishStrings.plural(R.plurals.settings_filter_entry_invalid, 1)
        )
        assertEquals(
            "Enter a word or a site, up to 5 characters.",
            EnglishStrings.plural(R.plurals.settings_filter_entry_invalid, 5)
        )
    }

    @Test
    fun `strict mode adds the unlock sentence to the description`() {
        val subtitle = "Words here excuse strict keyword matches and your blocked words. An allowed site " +
            "skips both on that site."
        assertEquals(subtitle, EnglishStrings.resolve(allowlistCopy(strictModeEnabled = false).subtitle))
        assertEquals(
            "$subtitle Adding one requires the unlock challenge.",
            EnglishStrings.resolve(allowlistCopy(strictModeEnabled = true).subtitle)
        )
    }

    @Test
    fun `the list's labels keep their wording`() {
        val copy = allowlistCopy(strictModeEnabled = false)
        assertEquals("Allowed words & sites", EnglishStrings.string(copy.title))
        assertEquals("No exceptions yet.", EnglishStrings.string(copy.empty))
        assertEquals(
            "Add an allowed word or site",
            EnglishStrings.string(R.string.settings_filter_allowlist_unlock_prompt)
        )
        assertEquals("Word or site", EnglishStrings.string(R.string.settings_filter_field_label))
        assertEquals("A word, phrase or site", EnglishStrings.string(R.string.settings_filter_field_placeholder))
        assertEquals("Remove cnc", EnglishStrings.string(R.string.settings_filter_remove_entry, "cnc"))
    }
}
