package com.astraedus.nudge.i18n

import com.astraedus.nudge.testing.SourceScan
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * L1 invariants over every translation of the app's strings.
 *
 * The bug classes these guard are invisible to the compiler and to every English test:
 *  - a translation that drops or renumbers a `%1$s` either crashes `String.format` on a phone set
 *    to that language (MissingFormatArgumentException) or shows the wrong value in the sentence;
 *  - a Russian or Ukrainian plural with no `few`/`many` form shows the `other` form for
 *    "2 минуты" / "5 хвилин", which reads broken to a native speaker;
 *  - a `<string-array>` cannot be edited in Weblate, where community translation happens;
 *  - a translated `translatable="false"` string (the app label the accessibility service anchors
 *    on) silently changes behaviour per language.
 *
 * Completeness (every key translated) is deliberately NOT asserted: lint's MissingTranslation is a
 * warning, because a string added in English shows English until Weblate catches up, which is a
 * gap, not a break. `tools/i18n/check_strings.py` is the fast local mirror of these checks.
 */
class StringResourcesTest {

    private val res = SourceScan.mainFile("res")

    /** values-<qualifier> -> the CLDR plural categories Android needs for it. */
    private val requiredQuantities = mapOf(
        "de" to setOf("one", "other"),
        "fr" to setOf("one", "many", "other"),
        "es" to setOf("one", "many", "other"),
        "pt-rBR" to setOf("one", "many", "other"),
        "ru" to setOf("one", "few", "many", "other"),
        "uk" to setOf("one", "few", "many", "other"),
    )

    /** values-<qualifier> -> its Play / F-Droid listing folder under fastlane/metadata/android. */
    private val listingFolder = mapOf(
        "de" to "de-DE", "fr" to "fr-FR", "es" to "es-ES", "pt-rBR" to "pt-BR", "ru" to "ru-RU", "uk" to "uk",
    )

    private sealed interface Entry { val translatable: Boolean }
    private data class Str(val text: String, override val translatable: Boolean) : Entry
    private data class Plurals(val items: Map<String, String>, override val translatable: Boolean) : Entry

    private fun load(file: File): Map<String, Entry> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val out = mutableMapOf<String, Entry>()
        val nodes = root.childNodes
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val name = el.getAttribute("name")
            val translatable = el.getAttribute("translatable") != "false"
            val entry = when (el.tagName) {
                "string" -> Str(el.textContent, translatable)
                "plurals" -> {
                    val items = el.getElementsByTagName("item")
                    Plurals((0 until items.length).associate {
                        val item = items.item(it) as Element
                        item.getAttribute("quantity") to item.textContent
                    }, translatable)
                }
                else -> continue
            }
            assertTrue("${file.path}: \"$name\" defined twice", out.put(name, entry) == null)
        }
        return out
    }

    private val default: Map<String, Entry> by lazy {
        val files = File(res, "values").listFiles { f: File -> f.extension == "xml" }.orEmpty()
        files.flatMap { load(it).entries }.associate { it.key to it.value }
    }

    /** Every values-<lang> folder: shipped, or in progress on Weblate. */
    private val languageDirs: List<File> by lazy {
        res.listFiles { f: File -> f.isDirectory && f.name.startsWith("values-") }
            .orEmpty()
            // Configuration qualifiers, not languages.
            .filterNot { it.name.removePrefix("values-").let { q -> q.startsWith("night") || q.startsWith("v") && q.drop(1).all(Char::isDigit) } }
            .sortedBy { it.name }
    }

    /** The languages that ship (plural rules and a store listing known). */
    private val translationDirs: List<File> by lazy {
        languageDirs.filter { it.name.removePrefix("values-") in requiredQuantities }
    }

    /** `val shippedLanguages = listOf(...)` in app/build.gradle.kts, the build's localeFilters. */
    private val shippedLanguages: List<String> by lazy {
        val gradle = SourceScan.appFile("build.gradle.kts").readText()
        val list = Regex("""val shippedLanguages = listOf\(([^)]*)\)""").find(gradle)
        assertTrue("app/build.gradle.kts: val shippedLanguages = listOf(...) not found", list != null)
        assertTrue("app/build.gradle.kts: localeFilters += shippedLanguages", "localeFilters += shippedLanguages" in gradle)
        Regex("\"([^\"]+)\"").findAll(list!!.groupValues[1]).map { it.groupValues[1] }.toList()
    }

    /** (position, conversion) pairs; `%%` is a literal percent, not a placeholder. */
    private fun placeholders(text: String): List<Pair<Int, Char>> {
        var auto = 0
        return PLACEHOLDER.findAll(text).mapNotNull { m ->
            val conversion = m.groupValues[2].single()
            if (conversion == '%') null
            else (m.groupValues[1].toIntOrNull() ?: ++auto) to conversion
        }.sortedBy { it.first }.toList()
    }

    @Test
    fun `the build ships exactly the languages we know the plural rules and listing of`() {
        // A values-<lang> folder outside this list is a translation in progress: Weblate commits
        // it, the build leaves it out (localeFilters), so a 1% language never reaches a phone.
        assertEquals(
            "shippedLanguages in app/build.gradle.kts must be \"en\" + the requiredQuantities " +
                "languages. To ship a language add it to both, plus listingFolder, its store listing " +
                "and tools/i18n/check_strings.py.",
            (listOf("en") + requiredQuantities.keys).sorted(), shippedLanguages.sorted(),
        )
        assertEquals("listingFolder", requiredQuantities.keys.sorted(), listingFolder.keys.sorted())
        requiredQuantities.keys.forEach { lang ->
            assertTrue("values-$lang/strings.xml missing for a shipped language", File(res, "values-$lang/strings.xml").isFile)
        }
    }

    @Test
    fun `no string-array anywhere and translations live only in strings_xml`() {
        res.walkTopDown().filter { it.isFile && it.extension == "xml" && it.parentFile.name.startsWith("values") }
            .forEach { assertTrue("${it.path}: <string-array> (Weblate cannot edit it)", "<string-array" !in it.readText()) }
        languageDirs.forEach { dir ->
            val names = dir.listFiles().orEmpty().map { it.name }
            assertEquals("${dir.name}: one strings.xml per language (Weblate)", listOf("strings.xml"), names)
        }
        // Weblate maps one English file to one file per language, so the English sits in one too.
        val englishWithStrings = File(res, "values").listFiles().orEmpty()
            .filter { it.extension == "xml" && Regex("<(string|plurals)\\b").containsMatchIn(it.readText()) }
            .map { it.name }
        assertEquals("values/: every string in strings.xml", listOf("strings.xml"), englishWithStrings)
    }

    @Test
    fun `a translation names only translatable keys the English has, of the same kind`() {
        languageDirs.forEach { dir ->
            load(File(dir, "strings.xml")).forEach { (name, entry) ->
                val source = default[name]
                assertTrue("${dir.name}: \"$name\" is not in values/ (deleted or typo'd key)", source != null)
                assertTrue("${dir.name}: \"$name\" is translatable=\"false\" in values/", source!!.translatable)
                assertEquals("${dir.name}: \"$name\" kind", source::class, entry::class)
            }
        }
    }

    @Test
    fun `a translated string has exactly the English placeholders`() {
        languageDirs.forEach { dir ->
            load(File(dir, "strings.xml")).forEach { (name, entry) ->
                val source = default[name]
                if (entry is Str && source is Str) {
                    val choice = CHOICE_ARGS[name]
                    if (choice == null) {
                        assertEquals("${dir.name}: $name", placeholders(source.text), placeholders(entry.text))
                    } else {
                        val got = placeholders(entry.text).toSet()
                        assertTrue("${dir.name}: $name uses $got, must pick from $choice", got.isNotEmpty() && choice.containsAll(got))
                    }
                }
            }
        }
    }

    @Test
    fun `every plural has its language's categories and no invented placeholder`() {
        default.forEach { (name, entry) ->
            if (entry is Plurals) assertTrue("values: $name needs one + other", entry.items.keys.containsAll(setOf("one", "other")))
        }
        translationDirs.forEach { dir ->
            val need = requiredQuantities.getValue(dir.name.removePrefix("values-"))
            load(File(dir, "strings.xml")).forEach { (name, entry) ->
                val source = default[name]
                if (entry !is Plurals || source !is Plurals) return@forEach
                assertTrue("${dir.name}: $name has ${entry.items.keys}, needs $need", entry.items.keys.containsAll(need))
                val english = placeholders(source.items.getValue("other")).toSet()
                entry.items.forEach { (quantity, text) ->
                    val got = placeholders(text).toSet()
                    assertTrue("${dir.name}: $name[$quantity] $got not in English $english", english.containsAll(got))
                    // `one` may say "a minute" without the number; every other form shows it.
                    if (quantity != "one") assertEquals("${dir.name}: $name[$quantity]", english, got)
                }
            }
        }
    }

    @Test
    fun `an English plural whose one form equals its other form is a word with no singular`() {
        // "1 points", "1 times", "1 blocks" shipped because a one form was copied from other. An
        // identical pair is only right when no word in it changes with the count; such keys are
        // listed here on purpose.
        val noSingular = setOf("import_count_new", "import_reasons_more", "allapps_always_allowed_more", "picker_title_selected")
        val identical = default.filter { (_, entry) -> entry is Plurals && entry.items["one"] == entry.items["other"] }.keys
        assertEquals("English plurals with a copied one form", noSingular, identical)
    }

    @Test
    fun `every language has a store listing within Play's limits`() {
        val listings = SourceScan.rootFile("fastlane/metadata/android")
        (listOf("en-US") + translationDirs.map { listingFolder.getValue(it.name.removePrefix("values-")) })
            .forEach { locale ->
                val dir = File(listings, locale)
                mapOf("title.txt" to 30, "short_description.txt" to 80, "full_description.txt" to 4000)
                    .forEach { (file, limit) ->
                        val f = File(dir, file)
                        assertTrue("$locale/$file missing", f.isFile)
                        val length = f.readText().trimEnd('\n').codePointCount(0, f.readText().trimEnd('\n').length)
                        assertTrue("$locale/$file is $length chars, Play allows $limit", length in 1..limit)
                    }
            }
    }

    private companion object {
        /**
         * Strings whose code passes more args than the English uses, so each language picks the
         * one it reads naturally: the hour labels get %1$d = the 12-hour number and %2$d = the 0-23
         * hour ("9am" in English, "21 Uhr" / "21:00" elsewhere). Mirrors CHOICE_ARGS in
         * tools/i18n/check_strings.py.
         */
        val CHOICE_ARGS = mapOf(
            "insights_hour_am" to setOf(1 to 'd', 2 to 'd'),
            "insights_hour_pm" to setOf(1 to 'd', 2 to 'd'),
        )

        val PLACEHOLDER = Regex("""%(?:(\d+)\$)?[-#+ 0,(]*\d*(?:\.\d+)?([sdfxXc%])""")
    }
}
