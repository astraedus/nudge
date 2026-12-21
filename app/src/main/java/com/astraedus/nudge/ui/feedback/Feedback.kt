package com.astraedus.nudge.ui.feedback

import java.net.URLEncoder

/**
 * Where feedback goes and what it says. Pure, so the addresses and the encoding are tested on the
 * JVM (`android.net.Uri` is not available there, hence [URLEncoder]).
 *
 * Nudge has no INTERNET permission and this does not change that: both routes hand a prefilled
 * message to an app the user already has (their mail app, or their browser on the public issue
 * page), and nothing is sent until they press send there. That is also why there is no "sent"
 * confirmation in Nudge: it cannot know.
 */
object Feedback {

    const val EMAIL = "hello@raeduslabs.com"
    const val ISSUES_URL = "https://github.com/astraedus/nudge/issues/new"
    // NOT translated: SUBJECT and the diagnostic footer in [body] are matched by an inbox filter.
    const val SUBJECT = "Nudge feedback"

    /** What the user wrote, then the two facts every bug report needs and nobody remembers to add. */
    fun body(message: String, appVersion: String, androidRelease: String, device: String): String =
        message.trim() + "\n\n--\nNudge $appVersion, Android $androidRelease, $device"

    fun mailto(body: String): String =
        "mailto:$EMAIL?subject=${encode(SUBJECT)}&body=${encode(body)}"

    fun issueUrl(body: String): String =
        "$ISSUES_URL?title=${encode(SUBJECT)}&body=${encode(body)}"

    /** Percent-encoding with `%20` for a space: mail apps show a form-style `+` literally. */
    internal fun encode(text: String): String =
        URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
