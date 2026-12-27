package com.astraedus.nudge.ui.trust

import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.trust.TrustLimits
import com.astraedus.nudge.domain.trust.TrustSession
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.ui.nuke.NukeCustomDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** L1: the timed session screens' words, read in the English that ships. */
class TrustCopyTest {

    private fun en(text: UiText) = EnglishStrings.resolve(text)

    private fun session(plannedMs: Long, lastedMs: Long, usedMs: Long?, apps: Int = 2) = TrustSession(
        id = 1,
        reason = "Message people",
        packages = List(apps) { "app.$it" },
        startedAtMs = 0L,
        plannedMs = plannedMs,
        remindEveryMinutes = 25,
        openFeatures = false,
        startedElapsedMs = 0L,
        bootCount = 1,
        endedAtMs = lastedMs,
        usedMs = usedMs
    )

    @Test
    fun `the length chips`() {
        assertEquals(
            listOf("30 min", "1 h", "2 h", "10 min", "25 min", "1 h 30 min", "2 days"),
            listOf(30, 60, 120, 10, 25, 90, 2 * 24 * 60).map { en(TrustCopy.lengthLabel(it)) }
        )
    }

    @Test
    fun `time left`() = assertEquals("35 min left", en(TrustCopy.left(35 * MIN)))

    @Test
    fun `the end says why it is over and how many apps are blocked`() {
        assertEquals(
            "Time's up. Twitter and Instagram are blocked again.",
            en(TrustCopy.blockedAgain(session(HOUR, HOUR, null), "Twitter and Instagram"))
        )
        assertEquals(
            "Twitter is blocked again.",
            en(TrustCopy.blockedAgain(session(HOUR, 10 * MIN, null, apps = 1), "Twitter"))
        )
    }

    @Test
    fun `time used, for an hour, for days, and when it is not known`() {
        assertEquals("41 min used of 1 h", en(TrustCopy.used(session(HOUR, HOUR, 41 * MIN))))
        assertEquals("5 h 20 min used over 3 days", en(TrustCopy.used(session(72 * HOUR, 72 * HOUR, 320 * MIN))))
        assertEquals("ended on its first day", "20 min used of 3 days", en(TrustCopy.used(session(72 * HOUR, HOUR, 20 * MIN))))
        assertEquals("1 h", en(TrustCopy.used(session(HOUR, HOUR, null))))
        assertEquals("nearest minute", "2 min used of 3 min", en(TrustCopy.used(session(3 * MIN, 3 * MIN, 120_315))))
        assertEquals("never opened", "0 min used of 1 h", en(TrustCopy.used(session(HOUR, HOUR, 0))))
    }

    @Test
    fun `parts of apps are named once each`() {
        assertEquals("Reels", en(TrustCopy.featureNames(listOf("REELS"))))
        assertEquals("Reels, Shorts", en(TrustCopy.featureNames(listOf("REELS", "SHORTS"))))
    }

    @Test
    fun `the custom length stops at three days and a stored photo at its size`() {
        val max = TrustLimits.MAX_LENGTH_MINUTES
        assertEquals(max, NukeCustomDuration.minutesOrNull("72", "", max))
        assertNull(NukeCustomDuration.minutesOrNull("72", "1", max))

        assertEquals(1600 to 1200, ReceiptJpeg.fit(4000, 3000))
        assertEquals(900 to 1600, ReceiptJpeg.fit(1080, 1920))
        assertEquals("never enlarged", 640 to 480, ReceiptJpeg.fit(640, 480))
    }

    private companion object {
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
    }
}
