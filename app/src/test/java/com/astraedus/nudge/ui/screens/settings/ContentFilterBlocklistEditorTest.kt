package com.astraedus.nudge.ui.screens.settings

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.ContentFilterUserList
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The block list editor's decisions: [blocklistSubmit] (adding is strengthening, so never gated) and
 * [blocklistRemoveNeedsUnlock] (removal weakens, so Strict Mode gates it).
 */
class ContentFilterBlocklistEditorTest {

    @Test
    fun `removing a block needs the unlock under strict mode, and only then`() {
        val current = setOf("crypto", "stake.com")
        assertTrue(blocklistRemoveNeedsUnlock("crypto", current, strictModeEnabled = true))
        assertFalse(blocklistRemoveNeedsUnlock("crypto", current, strictModeEnabled = false))
    }

    @Test
    fun `a removal that loses nothing is never gated`() {
        assertFalse(
            blocklistRemoveNeedsUnlock("absent", setOf("crypto"), strictModeEnabled = true)
        )
    }

    @Test
    fun `a new entry is stored in canonical form with no challenge`() {
        assertEquals(
            UserListSubmit.Add(entry = "crypto", needsUnlock = false),
            blocklistSubmit("  CRYPTO ", current = emptySet())
        )
    }

    @Test
    fun `a pasted URL becomes its site`() {
        assertEquals(
            UserListSubmit.Add(entry = "stake.com", needsUnlock = false),
            blocklistSubmit("https://www.stake.com/casino", current = emptySet())
        )
    }

    @Test
    fun `junk is rejected with a reason`() {
        assertEquals(
            UserListSubmit.Rejected(BLOCKLIST_INVALID),
            blocklistSubmit("!!!", current = emptySet())
        )
    }

    @Test
    fun `a duplicate is rejected`() {
        assertEquals(
            UserListSubmit.Rejected(BLOCKLIST_DUPLICATE),
            blocklistSubmit("CRYPTO", current = setOf("crypto"))
        )
    }

    @Test
    fun `a full list refuses another entry`() {
        val full = (1..ContentFilterUserList.MAX_ENTRIES).map { "word$it" }.toSet()
        assertEquals(
            UserListSubmit.Rejected(BLOCKLIST_FULL),
            blocklistSubmit("crypto", current = full)
        )
    }

    @Test
    fun `the rejection messages keep their wording`() {
        assertEquals(
            "Enter a word or a site, up to ${ContentFilterUserList.MAX_ENTRY_LENGTH} characters.",
            EnglishStrings.resolve(BLOCKLIST_INVALID)
        )
        assertEquals("Already on the list.", EnglishStrings.resolve(BLOCKLIST_DUPLICATE))
        assertEquals(
            "The list is full (${ContentFilterUserList.MAX_ENTRIES}). Remove one first.",
            EnglishStrings.resolve(BLOCKLIST_FULL)
        )
    }

    @Test
    fun `strict mode adds the unlock sentence to the description`() {
        val subtitle = "Words and phrases block pages and searches containing them. A site blocks pages " +
            "on that site and its subdomains."
        assertEquals(subtitle, EnglishStrings.resolve(blocklistCopy(strictModeEnabled = false).subtitle))
        assertEquals(
            "$subtitle Removing one requires the unlock challenge.",
            EnglishStrings.resolve(blocklistCopy(strictModeEnabled = true).subtitle)
        )
    }

    @Test
    fun `the list's labels keep their wording`() {
        val copy = blocklistCopy(strictModeEnabled = false)
        assertEquals("Blocked words & sites", EnglishStrings.string(copy.title))
        assertEquals("Nothing blocked yet.", EnglishStrings.string(copy.empty))
        assertEquals(
            "Remove a blocked word or site",
            EnglishStrings.string(R.string.settings_filter_blocklist_unlock_prompt)
        )
    }
}
