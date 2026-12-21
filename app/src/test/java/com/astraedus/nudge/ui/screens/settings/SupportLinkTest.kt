package com.astraedus.nudge.ui.screens.settings

import com.astraedus.nudge.R
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URI

class SupportLinkTest {
    @Test
    fun `ko-fi link is https on ko-fi dot com with the owner's page`() {
        val uri = URI(SupportLink.KOFI_URL)
        assertEquals("https", uri.scheme)
        assertEquals("ko-fi.com", uri.host)
        assertEquals("/antiraedus", uri.path)
    }

    @Test
    fun `the no-browser toast names the link it could not open`() {
        assertEquals(
            "No browser found to open ${SupportLink.KOFI_URL}",
            EnglishStrings.string(R.string.settings_support_no_browser, SupportLink.KOFI_URL)
        )
    }
}
