package com.astraedus.nudge.domain.text

import com.astraedus.nudge.R

/**
 * Words a person will read, described without resolving them, so pure code (domain, view models,
 * copy builders) can say WHAT to show while staying JVM-testable and locale-free.
 *
 * Every user-visible word lives in `res/values/strings.xml` (and its translations under
 * `res/values-<lang>/`). Code that is not a composable returns a [UiText] naming the resource; the
 * UI edge turns it into a string with `ui/text/UiTextResolver.kt` (`asString()` in a composable,
 * `resolve(context)` in a service or notifier). Tests assert on the structure, or resolve it to the
 * real English with the test helper `testing/EnglishStrings`.
 *
 * Ids are plain `Int`s (`R.string.x`, `R.plurals.x`): the domain layer may not import androidx, so
 * there is no `@StringRes` here. Use the [text] / [plural] factories, never build a sentence by
 * concatenating pieces: word order differs per language, so a whole sentence is one resource with
 * positional `%1$s` args.
 */
sealed interface UiText {

    /** Text that is already final: a user-typed name, an app label, a domain. Never English copy. */
    data class Raw(val value: String) : UiText

    /**
     * A `<string>` resource. [args] fill its `%1$s`/`%1$d` placeholders in order; an arg may itself
     * be a [UiText] (resolved first). No args means the string is read as-is, unformatted.
     */
    data class Res(val id: Int, val args: List<Any> = emptyList()) : UiText

    /**
     * A `<plurals>` resource. [count] picks the form (one/few/many/other, per language). With no
     * [args] the count itself fills `%1$d`; otherwise [args] fill the placeholders (put the count in
     * them where the sentence shows it).
     */
    data class Plural(val id: Int, val count: Int, val args: List<Any> = emptyList()) : UiText

    /**
     * Several finished texts shown one after the other, e.g. a list of separate sentences. Not for
     * building one sentence out of fragments: that is one [Res] with args.
     */
    data class Joined(val parts: List<UiText>, val separator: String = " ") : UiText
}

/** A `<string>` resource, with optional format args (each a value or a [UiText]). */
fun text(id: Int, vararg args: Any): UiText = UiText.Res(id, args.toList())

/** A `<plurals>` resource chosen by [count]; no args means the count fills `%1$d`. */
fun plural(id: Int, count: Int, vararg args: Any): UiText = UiText.Plural(id, count, args.toList())

/** Final text that needs no translation (a name, a label from the system). */
fun raw(value: String): UiText = UiText.Raw(value)

/**
 * [items] as one list in the reader's language ("Sat, Sun", "Work, Spotify"). Each next item is
 * joined on with the two-item pattern [pairId] (`%1$s, %2$s` in English), so a translation chooses
 * its own separator ("、", " ; "). Empty when there are no items.
 */
fun listText(items: List<UiText>, pairId: Int = R.string.common_list_pair): UiText =
    items.reduceOrNull { joined, next -> UiText.Res(pairId, listOf(joined, next)) } ?: raw("")
