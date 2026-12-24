package com.astraedus.nudge.domain.usage

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Layer L2 (recorded-event replay) for screen time: a real `adb shell dumpsys usagestats` capture,
 * replayed through [ForegroundSpanTracker.onEvent], the same dispatch `ScreenTimeProvider.feed`
 * uses. Event names are read from the capture and matched to [UsageEventKind] by name, so nothing
 * here retypes the platform's meaning of an event.
 *
 * #253: a reporter's Screen Time showed ~3 h of System UI and ~5 h of launcher every night, gone
 * the night they switched off "screen saver while charging". The capture shows why: a screen saver
 * starts with SCREEN_NON_INTERACTIVE and then RESUMES an activity, which reopened a span in the dark.
 */
class UsageCaptureReplayTest {

    private val launcher = "com.google.android.apps.nexuslauncher"
    private val screenSaverPackage = "com.google.android.deskclock"
    private val nudge = "dev.astraedus.nudge"

    private data class Event(val kind: UsageEventKind, val pkg: String?, val cls: String?, val ms: Long)

    private val line = Regex("""time="([^"]+)" type=(\S+) package=(\S+)(?: class=(\S+))?""")
    private val clock = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    private fun load(name: String): List<Event> {
        val file = listOf("src/test/resources/usage-captures", "app/src/test/resources/usage-captures")
            .map { File(it, "$name.txt") }
            .first { it.isFile }
        val events = file.readLines()
            .filterNot { it.isBlank() || it.trimStart().startsWith("#") }
            .mapNotNull { raw ->
                val m = line.find(raw) ?: error("unparsed capture line: $raw")
                // Event types the reader does not act on (none in this capture) are skipped, as feed() skips them.
                val kind = UsageEventKind.entries.firstOrNull { it.name == m.groupValues[2] } ?: return@mapNotNull null
                val ms = LocalDateTime.parse(m.groupValues[1], clock).toInstant(ZoneOffset.UTC).toEpochMilli()
                Event(kind, m.groupValues[3], m.groupValues[4].ifEmpty { null }, ms)
            }
        check(events.isNotEmpty()) { "capture '$name' decoded to zero events" }
        return events
    }

    private fun replay(events: List<Event>, nowMs: Long = events.last().ms): Map<String, Long> {
        val totals = mutableMapOf<String, Long>()
        val tracker = ForegroundSpanTracker { pkg, start, end -> totals.merge(pkg, end - start, Long::plus) }
        events.forEach { tracker.onEvent(it.kind, it.pkg, it.cls, it.ms) }
        tracker.finish(nowMs = nowMs, extendOpenSpanToNow = true)
        return totals
    }

    @Test
    fun `bench capture - the screen saver is credited nothing, the launcher only until the screen went off`() {
        val totals = replay(load("pixel3-a12-screen-saver"))

        assertEquals("the screen saver is not usage", 0L, totals[screenSaverPackage] ?: 0L)
        assertEquals("launcher 22:02:38 -> 22:03:40", 62_000L, totals[launcher])
        assertEquals("Nudge 22:02:34 -> 22:02:38", 4_000L, totals[nudge])
    }

    @Test
    fun `#253 shape - the bench capture minus the keyguard (no PIN, or a phone that does not report it) bills nothing overnight`() {
        // The reporter's phone gave nothing that closed the screen saver's span until morning.
        // Removing KEYGUARD_SHOWN from the real capture is that phone, and then the screen saver
        // runs 22:03:41 -> 22:04:57; stretched to a night it is the hours they saw.
        val events = load("pixel3-a12-screen-saver").filterNot { it.kind == UsageEventKind.KEYGUARD_SHOWN }
        val totals = replay(events)

        assertEquals(0L, totals[screenSaverPackage] ?: 0L)
        assertEquals(62_000L, totals[launcher])
    }
}
