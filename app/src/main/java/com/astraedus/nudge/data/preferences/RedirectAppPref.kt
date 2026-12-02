package com.astraedus.nudge.data.preferences

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey

/**
 * How the redirect apps (the short ordered list of "better apps" offered on every block screen,
 * #197) are stored.
 *
 * Two strings, so the list needs no migration in either direction:
 * - [KEY] (`redirect_app_package`) holds the FIRST app, exactly as 1.32.1 and earlier stored the one
 *   redirect app. An existing choice therefore reads as a list of one with nothing rewritten.
 * - [MORE_KEY] holds the rest, comma-separated (a package name cannot contain a comma).
 *
 * Slot one IS the old key, never a copy of it. That makes a downgrade safe too: an older build
 * reads and writes only [KEY], and whatever it leaves there is the first app when this build reads
 * again. If it removed the app, [KEY] is absent and the list reads as empty, whatever [MORE_KEY]
 * still holds: the user's last word was "no redirect app", from the only screen that could say it.
 *
 * Split out of [NudgePreferences] because that class is not JVM-constructible (an Android `Context`
 * and a DataStore delegate) while these two functions are the whole contract, and `Preferences` is
 * plain JVM. `RedirectAppPrefTest` drives them directly and through a real file-backed DataStore.
 *
 * DEVICE-LOCAL, like the Nuke list: a package name chosen on one phone may not exist on the next,
 * and the render-time re-check would only skip it anyway. Not in the backup format.
 */
internal object RedirectAppPref {

    /** The first redirect app. The 1.32.1 key: renaming it forgets every existing choice. */
    val KEY = stringPreferencesKey("redirect_app_package")

    /** The second and later redirect apps, in order, comma-separated. */
    val MORE_KEY = stringPreferencesKey("redirect_app_packages_more")

    private const val SEPARATOR = ","

    /** The saved apps in the order they were picked; empty when none. Blanks and repeats are dropped. */
    fun read(prefs: Preferences): List<String> {
        val first = prefs[KEY].clean() ?: return emptyList()
        val more = prefs[MORE_KEY].orEmpty().split(SEPARATOR).mapNotNull { it.clean() }
        return (listOf(first) + more).distinct()
    }

    /** Save [packages] in order (blanks and repeats dropped), or clear both keys when none are left. */
    fun write(prefs: MutablePreferences, packages: List<String>) {
        val list = packages.mapNotNull { it.clean() }.distinct()
        if (list.isEmpty()) {
            prefs.remove(KEY)
            prefs.remove(MORE_KEY)
            return
        }
        prefs[KEY] = list.first()
        val more = list.drop(1)
        if (more.isEmpty()) prefs.remove(MORE_KEY) else prefs[MORE_KEY] = more.joinToString(SEPARATOR)
    }

    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
}
