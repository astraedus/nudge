package com.astraedus.nudge.testing

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Resolves a [UiText] to the app's real English, read from every XML file in `app/src/main/res/values/`, so a
 * JVM test can assert on the words a person sees without Robolectric or a device.
 *
 * Fixture honesty (docs/testing-strategy.md rule b): nothing is retyped here. The text comes from
 * the shipped resource files and the id-to-name map from the generated `R` class, so a test that
 * passes through this helper fails when strings.xml changes, exactly as the screen would.
 *
 * English plural rule only (one for 1, other for everything else), which is what `values/` holds.
 * Android string escaping is applied the way aapt2 does it: `\n`, `\'`, `\"`, `\uXXXX`, surrounding
 * double quotes keep whitespace, otherwise runs of whitespace collapse to one space.
 */
object EnglishStrings {

    private val stringNames: Map<Int, String> by lazy { idsToNames(R.string::class.java) }
    private val pluralNames: Map<Int, String> by lazy { idsToNames(R.plurals::class.java) }

    /** Every `<string>` in values/, name to English text. */
    val strings: Map<String, String> by lazy { parse().first }

    /** Every `<plurals>` in values/, name to (quantity to English text). */
    val plurals: Map<String, Map<String, String>> by lazy { parse().second }

    /** The English of `R.string.<id>`, formatted with [args] when there are any. */
    fun string(id: Int, vararg args: Any): String = resolve(UiText.Res(id, args.toList()))

    /** The English of `R.plurals.<id>` for [count]; no args means the count fills `%1$d`. */
    fun plural(id: Int, count: Int, vararg args: Any): String =
        resolve(UiText.Plural(id, count, args.toList()))

    fun resolve(text: UiText): String = when (text) {
        is UiText.Raw -> text.value
        is UiText.Res -> {
            val name = stringNames[text.id] ?: error("no R.string id ${text.id}")
            val raw = strings[name] ?: error("R.string.$name is not in res/values")
            if (text.args.isEmpty()) raw else String.format(Locale.US, raw, *resolveArgs(text.args))
        }
        is UiText.Plural -> {
            val name = pluralNames[text.id] ?: error("no R.plurals id ${text.id}")
            val forms = plurals[name] ?: error("R.plurals.$name is not in res/values")
            val quantity = if (text.count == 1) "one" else "other"
            val raw = forms[quantity] ?: forms["other"] ?: error("R.plurals.$name has no $quantity")
            val args = if (text.args.isEmpty()) arrayOf<Any>(text.count) else resolveArgs(text.args)
            String.format(Locale.US, raw, *args)
        }
        is UiText.Joined -> text.parts.joinToString(text.separator) { resolve(it) }
    }

    private fun resolveArgs(args: List<Any>): Array<Any> =
        args.map { if (it is UiText) resolve(it) else it }.toTypedArray()

    private fun idsToNames(rClass: Class<*>): Map<Int, String> =
        rClass.fields.associate { it.getInt(null) to it.name }

    private fun parse(): Pair<Map<String, String>, Map<String, Map<String, String>>> {
        val strings = mutableMapOf<String, String>()
        val plurals = mutableMapOf<String, Map<String, String>>()
        val dir = SourceScan.mainFile("res/values")
        val files = dir.listFiles { f: File -> f.extension == "xml" }.orEmpty().sortedBy { it.name }
        for (file in files) {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val root = doc.documentElement
            val nodes = root.childNodes
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as? Element ?: continue
                when (el.tagName) {
                    "string" -> strings[el.getAttribute("name")] = unescape(el.textContent)
                    "plurals" -> {
                        val items = el.getElementsByTagName("item")
                        plurals[el.getAttribute("name")] = (0 until items.length).associate {
                            val item = items.item(it) as Element
                            item.getAttribute("quantity") to unescape(item.textContent)
                        }
                    }
                }
            }
        }
        return strings to plurals
    }

    /** aapt2's string processing, enough for the escapes strings.xml may use. */
    internal fun unescape(source: String): String {
        val out = StringBuilder()
        var quoted = false
        var pendingSpace = false
        var i = 0
        val s = source.trim()
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> quoted = !quoted
                c == '\\' && i + 1 < s.length -> {
                    if (pendingSpace) { out.append(' '); pendingSpace = false }
                    val n = s[++i]
                    when (n) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'u' -> { out.append(s.substring(i + 1, i + 5).toInt(16).toChar()); i += 4 }
                        else -> out.append(n)
                    }
                }
                c.isWhitespace() && !quoted -> pendingSpace = out.isNotEmpty()
                else -> {
                    if (pendingSpace) { out.append(' '); pendingSpace = false }
                    out.append(c)
                }
            }
            i++
        }
        return out.toString()
    }
}
