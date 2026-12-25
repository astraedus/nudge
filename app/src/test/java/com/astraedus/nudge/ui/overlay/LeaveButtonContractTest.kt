package com.astraedus.nudge.ui.overlay

import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shared [LeaveButton]'s WIRING. Compose UI is not JVM-testable in this repo, so, like
 * `RedirectAppContractTest` and `HoldModeContractTest`, this pins the shape of the source.
 *
 * Each assertion is a class of defect:
 *  - a block body that regrows its own small leave button instead of the shared big one (leaving
 *    must be the easiest thing on every block screen);
 *  - the leave button sliding below the redirect bubble or the daily pass, where the quieter
 *    controls would out-rank it;
 *  - the capped-width modifiers swapped into an order that silently drops the cap;
 *  - the centre visual made clickable (on HOLD it is the press-and-hold that lets the user IN).
 */
class LeaveButtonContractTest {

    private fun code(name: String): String =
        SourceScan.code(SourceScan.kotlinFile("com/astraedus/nudge/ui/overlay/$name.kt"))

    /** Body file -> the exact call it must make to the shared button. */
    private val bodies = mapOf(
        "DelayContent" to "LeaveButton(onClick = onCancel)",
        "HoldContent" to "LeaveButton(onClick = onCancel)",
        "BreathingContent" to "LeaveButton(onClick = onCancel)",
        "MirrorContent" to "LeaveButton(onClick = onCancel)",
        "HardBlockContent" to """LeaveButton(text = stringResource(R.string.overlay_go_back), onClick = onGoBack)""",
        "NukeBlockContent" to """LeaveButton(text = stringResource(R.string.overlay_go_home), onClick = onGoHome)"""
    )

    @Test
    fun `every block body renders the shared leave button wired to its walk-away`() {
        bodies.forEach { (body, call) ->
            val source = code(body)
            assertTrue("$body must call $call", source.contains(call))
            assertFalse("$body must not keep its own small OutlinedButton", source.contains("OutlinedButton("))
            assertFalse("$body must not keep its own bare Button", Regex("""\bButton\(""").containsMatchIn(source))
        }
    }

    @Test
    fun `the leave button sits above the redirect bubble and the daily pass`() {
        bodies.keys.forEach { body ->
            val source = code(body)
            val leave = source.indexOf("LeaveButton(")
            val redirect = source.indexOf("redirect()")
            assertTrue("$body: leave button before the redirect bubble", leave in 0 until redirect)
            val pass = source.indexOf("EmergencyPassAction(")
            if (pass >= 0) assertTrue("$body: leave button before the daily pass", leave < pass)
        }
    }

    @Test
    fun `the visual sits above the leave button on the timed overlays`() {
        mapOf(
            "DelayContent" to "CircularProgressIndicator(",
            "HoldContent" to "HoldTarget(",
            "BreathingContent" to "BreathingBloom(",
            // The camera feed is the visual; the countdown number sits over it, above the exits.
            "MirrorContent" to "FrontCameraPreview("
        ).forEach { (body, visual) ->
            val source = code(body)
            assertTrue(
                "$body: $visual must come before the leave button",
                source.indexOf(visual) in 0 until source.indexOf("LeaveButton(")
            )
        }
    }

    /**
     * #213, "Ask before opening": a finished wait ends in a question. With the setting on, only the
     * tap on Continue may let the user in, on every block that waits.
     */
    @Test
    fun `every timed overlay asks before it opens the app, above and quieter than leaving`() {
        mapOf(
            "DelayContent" to "ContinueSlot(asking = countdown.asking, onContinue = onContinue)",
            "HoldContent" to "onHoldComplete = if (askFirst) ({ asking = true }) else onComplete",
            "BreathingContent" to "ContinueSlot(asking = asking, onContinue = onComplete)",
            "MirrorContent" to "asking = countdown.asking,"
        ).forEach { (body, call) ->
            val source = code(body)
            assertTrue("$body must ask: $call", source.indexOf(call) in 0 until source.indexOf("LeaveButton("))
            assertTrue("$body asks unless told not to", source.contains("askFirst: Boolean = true"))
        }
        assertTrue(code("HoldTarget").contains("ContinueSlot(asking = asking, onContinue = onContinue)"))
        assertTrue(
            "the countdown opens the app by itself only when it is not asking",
            code("OverlayCountdown").contains("if (!askFirst && completed.compareAndSet(false, true)) currentOnComplete()")
        )
        assertTrue(
            "nor does the breathing clock",
            code("BreathingContent").contains("if (moment == BreathingMoment.DONE && !askFirst) {")
        )

        assertTrue(
            "Mirror asks its question when it can be answered, not during the wait",
            code("MirrorContent").contains("val questionToCome = countdown.askFirst && !countdown.asking")
        )

        val button = code("ContinueButton")
        assertTrue("it grants the pass, so it fires once", button.contains("if (tapped.compareAndSet(false, true)) onContinue()"))
        assertTrue("outlined, so leaving stays the loudest control", button.contains("OutlinedButton("))
        assertEquals("Continue", EnglishStrings.strings["overlay_continue"])
    }

    @Test
    fun `the activity hands the setting to every timed overlay`() {
        assertEquals(
            BlockMode.entries.count { it.usesDuration },
            Regex("""askFirst = askBeforeOpening\b""").findAll(code("BlockOverlayActivity")).count()
        )
    }

    @Test
    fun `the shared button is a filled, capped, thumb-sized primary target`() {
        val source = code("LeaveButton")
        assertTrue("filled Button, not Outlined/Text", Regex("""\bButton\(""").containsMatchIn(source))
        assertFalse(source.contains("OutlinedButton"))
        assertTrue("at least 56dp tall", source.contains("heightIn(min = 56.dp)"))
        assertTrue(
            "capped at 320dp, cap applied BEFORE fillMaxWidth or it never bites",
            source.indexOf("widthIn(max = 320.dp)") in 0 until source.indexOf("fillMaxWidth()")
        )
        assertTrue(
            "default label comes from the overlay_leave_button resource",
            source.contains("text: String = stringResource(R.string.overlay_leave_button)")
        )
        assertEquals("I changed my mind", EnglishStrings.strings["overlay_leave_button"])
        assertEquals("Go Back", EnglishStrings.strings["overlay_go_back"])
        assertEquals("Go home", EnglishStrings.strings["overlay_go_home"])
    }

    @Test
    fun `the countdown ring is never clickable`() {
        assertFalse(
            "the only click target on the delay overlay's centre is the leave button, not the ring",
            Regex("""\.clickable\(|\.combinedClickable\(""").containsMatchIn(code("DelayContent"))
        )
    }
}
