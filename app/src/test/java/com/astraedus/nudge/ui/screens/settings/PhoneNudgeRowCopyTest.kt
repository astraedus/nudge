package com.astraedus.nudge.ui.screens.settings

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.text
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Test

/** The escalation line under the first-pause picker. Pure, so the copy is pinned. */
class PhoneNudgeRowCopyTest {

    @Test
    fun `the escalation preview spells out the later pauses`() {
        assertEquals("Later pauses: 10 s, 20 s, then 30 s", EnglishStrings.resolve(escalationPreview(5)))
        assertEquals("Later pauses: 20 s, 30 s, then 30 s", EnglishStrings.resolve(escalationPreview(10)))
        assertEquals("Later pauses: 30 s", EnglishStrings.resolve(escalationPreview(30)))
    }

    @Test
    fun `the escalation preview passes the pauses as positional args`() {
        assertEquals(text(R.string.settings_phone_nudge_later_pauses, 10, 20, 30), escalationPreview(5))
        assertEquals(text(R.string.settings_phone_nudge_later_pauses_single, 30), escalationPreview(30))
    }

    @Test
    fun `the subtitle counts the threshold minutes, singular for one`() {
        assertEquals(
            "After 20 minutes on your phone in one go, show a pause screen. Counts every app.",
            EnglishStrings.resolve(phoneNudgeSubtitle(20))
        )
        assertEquals(
            "After 1 minute on your phone in one go, show a pause screen. Counts every app.",
            EnglishStrings.resolve(phoneNudgeSubtitle(1))
        )
    }

    @Test
    fun `the row and picker labels keep their wording`() {
        assertEquals("Phone nudge", EnglishStrings.string(R.string.settings_phone_nudge_title))
        assertEquals("Pause after", EnglishStrings.string(R.string.settings_phone_nudge_threshold_label))
        assertEquals("First pause length", EnglishStrings.string(R.string.settings_phone_nudge_pause_label))
        // The picker values: minutes reuse the shared duration_min, seconds have their own short form.
        assertEquals("20 min", EnglishStrings.string(R.string.duration_min, 20))
        assertEquals("5 s", EnglishStrings.string(R.string.settings_phone_nudge_seconds, 5))
    }
}
