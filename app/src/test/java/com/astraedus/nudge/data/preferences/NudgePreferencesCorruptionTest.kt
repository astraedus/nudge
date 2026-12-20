package com.astraedus.nudge.data.preferences

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.astraedus.nudge.BuildConfig
import com.astraedus.nudge.testing.SourceScan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * A `nudge_prefs` file that cannot be parsed (Play crash group eb18d331, kaizen K024: an HONOR 10i
 * on 1.35.1 hit `CorruptionException: Unable to parse preferences proto`, caused by
 * `InvalidProtocolBufferException: Protocol message contained an invalid tag (zero)`).
 *
 * Runs a REAL file-backed DataStore, the same `preferences_pb` format the app writes, filled with
 * zero bytes: exactly the bytes that make protobuf read a tag of zero. Without a handler every read
 * throws, which is the crash; through [NudgePreferences.CorruptionHandler] the file is replaced and
 * the app reads defaults with setup kept. The last test pins that the app's DataStore is actually
 * built with the handler, so the behaviour tests cannot pass while production stays unwired.
 */
class NudgePreferencesCorruptionTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val stores = mutableMapOf<DataStore<Preferences>, CoroutineScope>()

    @After
    fun tearDown() {
        stores.values.forEach { it.cancel() }
    }

    @Test
    fun `without a handler a zero-filled file makes every read throw (the Play crash)`() = runBlocking {
        val store = open(zeroFilledFile(), handler = null)

        val first = runCatching { store.data.first() }.exceptionOrNull()
        val second = runCatching { store.data.first() }.exceptionOrNull()

        assertTrue("expected CorruptionException, got $first", first is CorruptionException)
        assertTrue("a retry fails the same way, got $second", second is CorruptionException)
    }

    @Test
    fun `through the app's handler a zero-filled file reads as defaults with setup kept`() = runBlocking {
        val prefs = NudgePreferences(open(zeroFilledFile(), NudgePreferences.CorruptionHandler))

        assertTrue("the master switch defaults on", prefs.isGlobalEnabled.first())
        assertTrue("setup is kept, or the monitor would stop", prefs.isOnboardingComplete.first())
        assertTrue("so protection keeps running", prefs.shouldMonitor.first())
        assertEquals(
            "stamped like setOnboardingComplete, so no old What's new notes pop up",
            BuildConfig.VERSION_CODE,
            prefs.whatsNewSeenAfterSetup.first()
        )
    }

    @Test
    fun `the replacement is a valid file, so a write after recovery survives a reopen`() = runBlocking {
        val file = zeroFilledFile()
        val recovered = open(file, NudgePreferences.CorruptionHandler)
        NudgePreferences(recovered).setGlobalEnabled(false)
        close(recovered)

        // Reopened WITHOUT a handler: if the file on disk were still damaged this would throw.
        val reopened = NudgePreferences(open(file, handler = null))
        assertFalse(reopened.isGlobalEnabled.first())
        assertTrue(reopened.isOnboardingComplete.first())
    }

    @Test
    fun `every DataStore the app builds passes a corruption handler`() {
        val builders = Regex("""\b(preferencesDataStore|dataStore|(?:Preference)?DataStoreFactory\.create)\s*\(""")
        val sites = SourceScan.kotlinSources().flatMap { file ->
            val code = SourceScan.code(file)
            builders.findAll(code).map { match ->
                val args = argumentsAt(code, match.range.last)
                Triple(file.name, match.groupValues[1], args)
            }.toList()
        }

        assertTrue(
            "nudge_prefs must be built in NudgePreferences.kt",
            sites.any { (name, _, args) -> name == "NudgePreferences.kt" && "\"nudge_prefs\"" in args }
        )
        sites.forEach { (name, builder, args) ->
            assertTrue(
                "$builder(...) in $name has no corruptionHandler: a damaged file would crash every read",
                "corruptionHandler" in args
            )
        }
        val prefsSite = sites.single { (_, _, args) -> "\"nudge_prefs\"" in args }
        assertTrue(
            "nudge_prefs must use NudgePreferences.CorruptionHandler, got: ${prefsSite.third}",
            "corruptionHandler = NudgePreferences.CorruptionHandler" in prefsSite.third
        )
    }

    /** Zero bytes where the first field tag should be: what a torn write leaves behind. */
    private fun zeroFilledFile(): File =
        tmp.newFile("nudge_prefs.preferences_pb").also { it.writeBytes(ByteArray(64)) }

    private fun open(file: File, handler: ReplaceFileCorruptionHandler<Preferences>?): DataStore<Preferences> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        return PreferenceDataStoreFactory.create(corruptionHandler = handler, scope = scope) { file }
            .also { stores[it] = scope }
    }

    /** DataStore releases the file only once its scope has completed. */
    private suspend fun close(store: DataStore<Preferences>) {
        val scope = stores.remove(store) ?: return
        val job = scope.coroutineContext[Job]!!
        scope.cancel()
        job.join()
    }

    /** The text between the `(` at [openParen] and its matching `)`. */
    private fun argumentsAt(code: String, openParen: Int): String {
        var depth = 0
        for (i in openParen until code.length) {
            when (code[i]) {
                '(' -> depth++
                ')' -> if (--depth == 0) return code.substring(openParen + 1, i)
            }
        }
        return code.substring(openParen + 1)
    }
}
