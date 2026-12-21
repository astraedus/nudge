package com.astraedus.nudge.ui.whatsnew

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import com.astraedus.nudge.BuildConfig
import com.astraedus.nudge.R
import com.astraedus.nudge.data.preferences.NudgePreferences
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.testing.FakeNudgePreferences
import com.astraedus.nudge.testing.InMemoryPreferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L1 (pure unit) for which "What's new" notes are shown after an update, the stored stamp that
 * decides it, and L4 (data gate) for the shipped notes themselves.
 */
class WhatsNewTest {

    // Which words a note carries does not matter to which notes are shown; any real pair will do.
    private fun note(code: Int) = ReleaseNote(
        code,
        "v$code",
        listOf(WhatsNewItem(R.string.whats_new_1_37_recap_title, R.string.whats_new_1_37_recap_detail))
    )

    private val notes = listOf(note(50), note(40), note(30), note(20), note(10))

    private fun codes(seen: Int, current: Int) =
        WhatsNew.unseen(seen, current, notes).map { it.versionCode }

    @Test
    fun `nothing is shown when the running build has been seen`() {
        assertEquals(emptyList<Int>(), codes(seen = 50, current = 50))
    }

    @Test
    fun `an update shows the notes between the seen build and the running one, newest first`() {
        assertEquals(listOf(40, 30), codes(seen = 20, current = 40))
    }

    @Test
    fun `a bug-fix update with no note of its own shows nothing`() {
        assertEquals(emptyList<Int>(), codes(seen = 40, current = 45))
    }

    @Test
    fun `a note for a build newer than the running one is never shown`() {
        assertEquals(listOf(30), codes(seen = 20, current = 39))
    }

    @Test
    fun `a long gap shows at most the newest few`() {
        assertEquals(
            listOf(50, 40, 30).take(WhatsNew.MAX_UNSEEN_RELEASES),
            codes(seen = 5, current = 50)
        )
    }

    @Test
    fun `an install from before the note existed gets only the newest note, not the back catalogue`() {
        assertEquals(listOf(50), codes(seen = 0, current = 50))
        // and still that one when the running build is a later bug-fix release
        assertEquals(listOf(50), codes(seen = 0, current = 55))
    }

    @Test
    fun `finishing setup stamps the running build, so a new install is told nothing`() = runBlocking {
        val prefs = FakeNudgePreferences()
        assertEquals(0, prefs.whatsNewSeenVersion.first())

        prefs.setOnboardingComplete(true, appVersionCode = 50)

        assertEquals(50, prefs.whatsNewSeenVersion.first())
        assertEquals(emptyList<Int>(), codes(seen = prefs.whatsNewSeenVersion.first(), current = 50))
    }

    @Test
    fun `nothing is readable for the sheet until setup is finished, then the stamp arrives with it`() = runBlocking {
        // Home is drawn before the write that finishes setup lands. Reading "0" in that gap would
        // show a brand-new user the note meant for an old install.
        val prefs = FakeNudgePreferences()
        assertEquals(null, prefs.whatsNewSeenAfterSetup.first())

        prefs.setOnboardingComplete(true, appVersionCode = 50)

        assertEquals(50, prefs.whatsNewSeenAfterSetup.first())
    }

    @Test
    fun `an install set up before the stamp existed reads as never seen`() = runBlocking {
        // What such an install has on disk: setup done, no stamp. The setter cannot produce it
        // (it stamps), so the store is seeded directly under the key's on-disk name.
        val prefs = NudgePreferences(
            InMemoryPreferencesDataStore(preferencesOf(booleanPreferencesKey("onboarding_complete") to true))
        )
        assertTrue(prefs.isOnboardingComplete.first())
        assertEquals(0, prefs.whatsNewSeenAfterSetup.first())
    }

    @Test
    fun `finishing setup again never overwrites the stamp`() = runBlocking {
        // The QA reset and any repeat of setup call the same setter on a later build. If that moved
        // the stamp up, the update it happened on would lose its note.
        val prefs = FakeNudgePreferences { setOnboardingComplete(true, appVersionCode = 40) }

        prefs.setOnboardingComplete(true, appVersionCode = 50)

        assertEquals(40, prefs.whatsNewSeenVersion.first())
    }

    @Test
    fun `an install that set up before the stamp existed is shown the note, then never again`() = runBlocking {
        val prefs = FakeNudgePreferences()
        assertEquals(listOf(50), codes(seen = prefs.whatsNewSeenVersion.first(), current = 50))

        prefs.setWhatsNewSeenVersion(50)

        assertEquals(emptyList<Int>(), codes(seen = prefs.whatsNewSeenVersion.first(), current = 50))
    }

    @Test
    fun `the stamp never goes down`() = runBlocking {
        val prefs = FakeNudgePreferences { setWhatsNewSeenVersion(50) }

        prefs.setWhatsNewSeenVersion(40)

        assertEquals(50, prefs.whatsNewSeenVersion.first())
    }

    // ── The shipped notes ──────────────────────────────────────────────────────────────────────

    @Test
    fun `shipped notes are newest first with no version listed twice`() {
        val shipped = WhatsNew.releases.map { it.versionCode }
        assertEquals(shipped.sortedDescending().distinct(), shipped)
    }

    @Test
    fun `no shipped note is for a build newer than this one`() {
        // A note above the running versionCode can never be shown: it means the entry was added
        // without the version bump, or with a mistyped code.
        WhatsNew.releases.forEach {
            assertTrue(
                "${it.versionName} is listed as build ${it.versionCode}, above this build (${BuildConfig.VERSION_CODE})",
                it.versionCode <= BuildConfig.VERSION_CODE
            )
        }
    }

    @Test
    fun `the note for this build carries this build's version name`() {
        WhatsNew.releases.filter { it.versionCode == BuildConfig.VERSION_CODE }.forEach {
            assertEquals(BuildConfig.VERSION_NAME, it.versionName)
        }
    }

    @Test
    fun `every shipped note is short`() {
        WhatsNew.releases.forEach { note ->
            assertTrue("${note.versionName} needs 1 to 4 items", note.items.size in 1..4)
            note.items.forEach { item ->
                // In English, from the shipped strings: the lengths an English phone shows.
                val title = EnglishStrings.string(item.title)
                val detail = EnglishStrings.string(item.detail)
                assertTrue("title too long (max 44): $title", title.length in 1..44)
                assertTrue("detail too long (max 90): $detail", detail.length in 1..90)
            }
        }
    }

    @Test
    fun `the notes kept their words when they moved to strings_guide xml`() {
        val newest = WhatsNew.releases.first { it.versionName == "1.37.0" }
        assertEquals(
            listOf(
                "Your year recap" to "Your year with Nudge, card by card. On Home until mid-January, and in Usage Stats.",
                "Send feedback" to "Settings → About → Send feedback. By email or on GitHub."
            ),
            newest.items.map { EnglishStrings.string(it.title) to EnglishStrings.string(it.detail) }
        )
        val guideNote = WhatsNew.releases.first { it.versionName == "1.35.0" }
        assertEquals(listOf(true, false), guideNote.items.map { it.opensGuide })
        assertEquals("What's new", EnglishStrings.string(guideNote.items[1].title))
    }
}
