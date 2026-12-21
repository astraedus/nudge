package com.astraedus.nudge.ui.feedback

import java.net.URI
import java.net.URLDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackTest {

    private val body = Feedback.body(
        message = "  Banking app won't open & it's 100% Nudge?\nSecond line  ",
        appVersion = "1.37.0 (95)",
        androidRelease = "14",
        device = "Google Pixel 8"
    )

    @Test
    fun `the body is the trimmed message then the version line`() {
        assertEquals(
            "Banking app won't open & it's 100% Nudge?\nSecond line\n\n--\nNudge 1.37.0 (95), Android 14, Google Pixel 8",
            body
        )
    }

    @Test
    fun `the mailto link survives a round trip with every awkward character`() {
        val link = Feedback.mailto(body)
        assertTrue(link.startsWith("mailto:${Feedback.EMAIL}?subject=Nudge%20feedback&body="))
        // A raw & or a + in the body would end the field early or turn into a space in the mail app.
        val encodedBody = link.substringAfter("&body=")
        assertFalse(encodedBody.contains("&"))
        assertFalse(encodedBody.contains("+"))
        assertEquals(body, URLDecoder.decode(encodedBody, "UTF-8"))
    }

    @Test
    fun `the github link is a valid url to the new issue page of this repo`() {
        val uri = URI(Feedback.issueUrl(body))
        assertEquals("github.com", uri.host)
        assertEquals("/astraedus/nudge/issues/new", uri.path)
        assertEquals("title=Nudge feedback&body=$body", uri.query)
    }
}
