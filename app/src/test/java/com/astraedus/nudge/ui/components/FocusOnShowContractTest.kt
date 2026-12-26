package com.astraedus.nudge.ui.components

import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kaizen K025, Play crash group b5f0c29f (1.40.0 / vc100, Vivo V2048, Android 11):
 * `IllegalStateException: FocusRequester is not initialized` from the Nuke "Save as profile" dialog.
 *
 * Layer: none of L1-L4 can hold the behaviour. The crash is a race on a real Looper between a dialog
 * window attaching (its content composes only then) and an effect in the caller's composition that
 * asked a `FocusRequester` for a field in that not-yet-composed window. Robolectric and an emulator
 * suite are deliberately deferred (`docs/testing-strategy.md`). So the fix makes the defect
 * unwritable instead: a field that should open focused carries [focusOnShow], whose request is made
 * by the field's own modifier node after it is attached and cannot throw. L6 (bench device) checks
 * that both dialogs still open with the field focused and the keyboard up.
 *
 * What this file guards is the absence of the defect CLASS (testing-strategy rule (e)): no effect
 * anywhere in the app asks for focus. An effect is the "on open" spelling, and it is the one that
 * races; focusing from a click handler or a key event is fine and is not matched.
 */
class FocusOnShowContractTest {

    /** Each composition effect call in [code] paired with its trailing lambda body. */
    private fun effectBodies(code: String): List<Pair<String, String>> {
        val bodies = mutableListOf<Pair<String, String>>()
        for (call in EFFECT.findAll(code)) {
            val open = code.indexOf('{', call.range.last)
            if (open < 0) continue
            var depth = 0
            for (i in open until code.length) {
                when (code[i]) {
                    '{' -> depth++
                    '}' -> if (--depth == 0) {
                        bodies += call.value to code.substring(open, i + 1)
                        break
                    }
                }
            }
        }
        return bodies
    }

    @Test
    fun `no composition effect in the app asks for focus`() {
        val sources = SourceScan.kotlinSources()
        var effects = 0
        val offenders = sources.flatMap { file ->
            effectBodies(SourceScan.code(file))
                .also { effects += it.size }
                .filter { (_, body) -> body.contains("requestFocus(") }
                .map { (call, _) -> "${file.name}: $call" }
        }
        assertTrue(
            "found only $effects effects in ${sources.size} files, so the scan is not reading the app",
            sources.size > 200 && effects > 20
        )
        assertEquals(
            "an effect that calls requestFocus() races a dialog's window: if the field is in a dialog it " +
                "may not be composed yet, and FocusRequester.requestFocus() throws 'FocusRequester is " +
                "not initialized' (K025, Play group b5f0c29f). Put Modifier.focusOnShow() on the field",
            emptyList<String>(),
            offenders
        )
    }

    private companion object {
        val EFFECT = Regex("""\b(LaunchedEffect|DisposableEffect|SideEffect)\b""")
    }
}
