package com.astraedus.nudge.ui.screens.settings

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
}
