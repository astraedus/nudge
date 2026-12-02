package com.astraedus.nudge.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * How the redirect apps are stored (#197). [NudgePreferences] cannot be built on the JVM, so its two
 * redirect members are one-line delegations to [RedirectAppPref], and this drives that object both
 * in memory and through a REAL file-backed DataStore (the same `preferences_pb` format the app
 * writes), so "saved, then read back after a restart" is a fact, not an assumption.
 *
 * The upgrade and downgrade tests write and read the way 1.32.1 did ([V1_32_1], copied from the
 * `v1.32.1` tag), over the production [RedirectAppPref.KEY].
 */
class RedirectAppPrefTest {

    @get:Rule val tmp = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() = scopes.forEach { it.cancel() }

    /** 1.32.1's whole redirect-app storage (`git show v1.32.1:…/RedirectAppPref.kt`). */
    private object V1_32_1 {
        fun read(prefs: Preferences): String? = prefs[RedirectAppPref.KEY]?.trim()?.takeIf { it.isNotEmpty() }

        fun write(prefs: MutablePreferences, packageName: String?) {
            val pkg = packageName?.trim()
            if (pkg.isNullOrEmpty()) prefs.remove(RedirectAppPref.KEY) else prefs[RedirectAppPref.KEY] = pkg
        }
    }

    private val wikipedia = "org.wikipedia"
    private val tasks = "org.tasks"
    private val books = "org.example.books"

    @Test
    fun `nothing stored reads as no redirect apps`() {
        assertEquals(emptyList<String>(), RedirectAppPref.read(preferencesOf()))
    }

    @Test
    fun `a list round-trips in the order it was picked`() {
        val prefs = mutablePreferencesOf()
        RedirectAppPref.write(prefs, listOf(tasks, wikipedia, books))
        assertEquals(listOf(tasks, wikipedia, books), RedirectAppPref.read(prefs))
    }

    @Test
    fun `blanks and repeats are dropped on write and on read`() {
        val prefs = mutablePreferencesOf()
        RedirectAppPref.write(prefs, listOf(" $wikipedia ", "", wikipedia, "  ", tasks))
        assertEquals(listOf(wikipedia, tasks), RedirectAppPref.read(prefs))

        val handEdited = preferencesOf(
            RedirectAppPref.KEY to " $wikipedia ",
            RedirectAppPref.MORE_KEY to ",$tasks,, $wikipedia ,"
        )
        assertEquals(listOf(wikipedia, tasks), RedirectAppPref.read(handEdited))
    }

    @Test
    fun `writing an empty list clears both keys instead of storing empty strings`() {
        listOf(emptyList(), listOf(""), listOf("  ", "")).forEach { blank ->
            val prefs = mutablePreferencesOf(RedirectAppPref.KEY to wikipedia, RedirectAppPref.MORE_KEY to tasks)
            RedirectAppPref.write(prefs, blank)
            assertFalse("$blank must remove the first key", prefs.contains(RedirectAppPref.KEY))
            assertFalse("$blank must remove the rest", prefs.contains(RedirectAppPref.MORE_KEY))
        }
    }

    @Test
    fun `one app is stored exactly as 1_32_1 stored it, with no second key`() {
        val prefs = mutablePreferencesOf()
        RedirectAppPref.write(prefs, listOf(wikipedia))
        assertEquals(mutablePreferencesOf(RedirectAppPref.KEY to wikipedia), prefs)
    }

    /** The keys are part of the on-disk format: renaming either silently forgets users' choices. */
    @Test
    fun `the storage keys are stable`() {
        assertEquals(stringPreferencesKey("redirect_app_package"), RedirectAppPref.KEY)
        assertEquals(stringPreferencesKey("redirect_app_packages_more"), RedirectAppPref.MORE_KEY)
    }

    /**
     * THE upgrade (#197): a phone on 1.32.1 saved one redirect app; this build opens the same file
     * and shows it as a list of one, with no migration step and nothing for the user to do.
     */
    @Test
    fun `a redirect app saved by 1_32_1 reads as a list of one after the upgrade`() = runBlocking {
        val file = newStoreFile()
        val old = open(file)
        old.edit { V1_32_1.write(it, wikipedia) }
        close(old)

        val upgraded = open(file)
        assertEquals(listOf(wikipedia), RedirectAppPref.read(upgraded.data.first()))
    }

    @Test
    fun `after a downgrade 1_32_1 reads the first app`() {
        val prefs = mutablePreferencesOf()
        RedirectAppPref.write(prefs, listOf(tasks, wikipedia, books))
        assertEquals(tasks, V1_32_1.read(prefs))
    }

    @Test
    fun `an app picked on 1_32_1 after a downgrade is first when this build reads again`() {
        val prefs = mutablePreferencesOf()
        RedirectAppPref.write(prefs, listOf(tasks, wikipedia))
        V1_32_1.write(prefs, books)
        assertEquals(listOf(books, wikipedia), RedirectAppPref.read(prefs))

        V1_32_1.write(prefs, wikipedia) // picking one already in the rest moves it up, once
        assertEquals(listOf(wikipedia), RedirectAppPref.read(prefs))
    }

    @Test
    fun `removing the app on 1_32_1 after a downgrade reads as no redirect apps`() {
        val prefs = mutablePreferencesOf()
        RedirectAppPref.write(prefs, listOf(tasks, wikipedia, books))
        V1_32_1.write(prefs, null)
        assertEquals(emptyList<String>(), RedirectAppPref.read(prefs))
    }

    @Test
    fun `save, change and remove survive a fresh DataStore over the same file`() = runBlocking {
        val file = newStoreFile()

        val first = open(file)
        first.edit { RedirectAppPref.write(it, listOf(wikipedia)) }
        assertEquals(listOf(wikipedia), RedirectAppPref.read(first.data.first()))
        first.edit { RedirectAppPref.write(it, listOf(wikipedia, tasks, books)) }
        close(first)

        // A second instance over the same file: what a process restart sees.
        val reopened = open(file)
        assertEquals(listOf(wikipedia, tasks, books), RedirectAppPref.read(reopened.data.first()))
        reopened.edit { RedirectAppPref.write(it, emptyList()) }
        assertEquals(emptyList<String>(), RedirectAppPref.read(reopened.data.first()))
    }

    private fun newStoreFile(): File = tmp.newFile("nudge_prefs.preferences_pb").also { it.delete() }

    private val stores = mutableMapOf<DataStore<Preferences>, CoroutineScope>()

    private fun open(file: File): DataStore<Preferences> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        return PreferenceDataStoreFactory.create(scope = scope) { file }.also { stores[it] = scope }
    }

    /** DataStore releases the file only once its scope has completed. */
    private suspend fun close(store: DataStore<Preferences>) {
        val scope = stores.remove(store) ?: return
        val job = scope.coroutineContext[kotlinx.coroutines.Job]!!
        scope.cancel()
        job.join()
    }
}
