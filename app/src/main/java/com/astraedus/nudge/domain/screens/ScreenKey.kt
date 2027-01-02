package com.astraedus.nudge.domain.screens

/**
 * One screen (one Android activity) inside an app, as the thing a rule targets
 * (issue [#189](https://github.com/astraedus/nudge/issues/189)).
 *
 * It is stored where an in-app feature is stored, in `BlockRule.inAppFeatures`, as
 * `SCREEN:<activity class>`. A feature key is an opaque string all the way from the rule row to the
 * engine, the pass, the daily limit and the backup file, so a screen needs no table, no column and
 * no second path through any of them. The package is not part of the key: the rule already has it.
 *
 * A build that does not know the prefix never detects the key, so a backup restored into an older
 * Nudge keeps the rule and it does nothing there.
 */
object ScreenKey {

    const val PREFIX = "SCREEN:"

    /** The key for [className], or null for a name that cannot be stored (the column is comma-separated). */
    fun of(className: String): String? =
        className.trim().takeIf { it.isNotEmpty() && ',' !in it }?.let { PREFIX + it }

    fun isScreen(key: String?): Boolean = classOf(key) != null

    /** The activity class in [key], or null when it is not a screen key. */
    fun classOf(key: String?): String? =
        key?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.takeIf { it.isNotBlank() }

    /**
     * The name a person reads for [className]: the class without its package, without the word
     * every activity ends in, with its words apart. `com.tencent.mm.FinderHomeUI` reads
     * "Finder Home", `QRScanActivity` reads "QR Scan". Apps do not publish a better name, and this
     * one is the same on the block screen, in the rule list and in the editor.
     */
    fun nameOf(className: String): String {
        val simple = className.substringAfterLast('.').substringAfterLast('$')
        val trimmed = ENDINGS.firstOrNull { simple.length > it.length && simple.endsWith(it) }
            ?.let { simple.removeSuffix(it) }
            ?: simple
        return trimmed
            .replace('_', ' ')
            .replace(WORD_BREAK, " ")
            .trim()
            .ifEmpty { className }
    }

    private val ENDINGS = listOf("Activity", "UI")

    /** Between a small letter and a capital, and before the last capital of a run ("QRScan"). */
    private val WORD_BREAK = Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")
}
