package com.astraedus.nudge.ui.overlay

import com.astraedus.nudge.R
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Test

/** The count-dependent overlay and Nuke sentences: 1 reads singular, the rest plural. */
class OverlayPluralsTest {

    @Test
    fun `hold description and open action pluralise the seconds`() {
        assertEquals(
            "Hold to open. Press and hold for 1 second. Let go and it starts over.",
            EnglishStrings.plural(R.plurals.overlay_hold_description, 1)
        )
        assertEquals(
            "Hold to open. Press and hold for 5 seconds. Let go and it starts over.",
            EnglishStrings.plural(R.plurals.overlay_hold_description, 5)
        )
        assertEquals("Open after 1 second", EnglishStrings.plural(R.plurals.overlay_hold_open_action, 1))
        assertEquals("Open after 10 seconds", EnglishStrings.plural(R.plurals.overlay_hold_open_action, 10))
    }

    @Test
    fun `phone nudge minutes pluralise`() {
        assertEquals("1 minute.", EnglishStrings.plural(R.plurals.overlay_phone_nudge_minutes, 1))
        assertEquals("15 minutes.", EnglishStrings.plural(R.plurals.overlay_phone_nudge_minutes, 15))
    }

    @Test
    fun `nuke status counts apps`() {
        assertEquals("Nuke is on · 1 app", EnglishStrings.plural(R.plurals.nuke_status_on, 1))
        assertEquals("Nuke is on · 7 apps", EnglishStrings.plural(R.plurals.nuke_status_on, 7))
    }

    @Test
    fun `profile refusals pluralise`() {
        assertEquals("Keep it to 1 character.", EnglishStrings.plural(R.plurals.nuke_profile_refusal_name_too_long, 1))
        assertEquals("Keep it to 24 characters.", EnglishStrings.plural(R.plurals.nuke_profile_refusal_name_too_long, 24))
        assertEquals("You can keep up to 1 profile.", EnglishStrings.plural(R.plurals.nuke_profile_refusal_too_many, 1))
        assertEquals("You can keep up to 5 profiles.", EnglishStrings.plural(R.plurals.nuke_profile_refusal_too_many, 5))
    }

    @Test
    fun `lock countdown pluralises days and hours`() {
        assertEquals("1 more day", EnglishStrings.plural(R.plurals.nuke_more_days, 1))
        assertEquals("3 more days", EnglishStrings.plural(R.plurals.nuke_more_days, 3))
        assertEquals("1 more hour", EnglishStrings.plural(R.plurals.nuke_more_hours, 1))
        assertEquals("2 days 3 h more", EnglishStrings.plural(R.plurals.nuke_more_days_hours, 2, 2, 3))
    }
}
