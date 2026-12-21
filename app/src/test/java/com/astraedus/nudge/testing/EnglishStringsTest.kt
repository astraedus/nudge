package com.astraedus.nudge.testing

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.raw
import com.astraedus.nudge.domain.text.text
import org.junit.Assert.assertEquals
import org.junit.Test

/** The test-side resolver reads the shipped English and formats it like Android does. */
class EnglishStringsTest {

    @Test
    fun `a string without args is read as written, escapes applied`() {
        assertEquals(
            "Today's screen time, blocks and walk-aways at a glance.",
            EnglishStrings.string(R.string.widget_today_description),
        )
    }

    @Test
    fun `positional args fill the placeholders, a UiText arg is resolved first`() {
        assertEquals("3 blocked, 1 walked away", EnglishStrings.string(R.string.widget_today_compact_counts, 3, 1))
        assertEquals(
            "Add widget: Today",
            EnglishStrings.resolve(text(R.string.widget_pin_row_title, text(R.string.widget_today_title))),
        )
    }

    @Test
    fun `joined parts keep their order and separator`() {
        val joined = UiText.Joined(listOf(raw("a"), text(R.string.widget_today_title)), " · ")
        assertEquals("a · Today", EnglishStrings.resolve(joined))
    }

    @Test
    fun `aapt escaping - quotes keep whitespace, runs collapse, escapes decode`() {
        assertEquals("a b", EnglishStrings.unescape("  a \n   b  "))
        assertEquals("don't \"x\"", EnglishStrings.unescape("""don\'t \"x\""""))
        assertEquals("two  spaces", EnglishStrings.unescape("\"two  spaces\""))
        assertEquals("line\nnext", EnglishStrings.unescape("""line\nnext"""))
        assertEquals("\u2026", EnglishStrings.unescape("""\u2026"""))
    }
}
