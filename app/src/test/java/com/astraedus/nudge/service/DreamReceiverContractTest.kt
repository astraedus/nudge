package com.astraedus.nudge.service

import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L5, source-level: the phone nudge hears a screen saver start and end (#253).
 *
 * `NudgeAccessibilityService` cannot be constructed on the JVM, so the wiring is pinned over the
 * source text, as [UserPresentReceiverContractTest] does for the unlock receiver. What the phone
 * nudge DOES with these calls is pinned by `PhoneNudgeTest`; this file pins that the calls happen:
 * a screen saver starting from an awake screen sends no `ACTION_SCREEN_OFF`, so without this
 * receiver the session clock runs through a night on the charger ("426 minutes").
 */
class DreamReceiverContractTest {

    private val serviceSource: String by lazy {
        SourceScan.code(SourceScan.kotlinFile("com/astraedus/nudge/service/NudgeAccessibilityService.kt"))
    }

    private fun lazyBody(name: String): String =
        Regex("private val $name by lazy \\{[\\s\\S]*?\\n    \\}").find(serviceSource)?.value.orEmpty()

    private val dreamReceiverBody: String by lazy { lazyBody("dreamReceiver") }
    private val unlockReceiverBody: String by lazy { lazyBody("unlockReceiver") }

    @Test
    fun `the dream receiver routes start and stop to the phone nudge`() {
        assertTrue("the dream receiver must be declared", dreamReceiverBody.isNotEmpty())
        assertTrue(
            "a screen saver starting ends the screen-on time",
            Regex("Intent\\.ACTION_DREAMING_STARTED\\s*->\\s*phoneNudge\\.onDreamingStarted\\(\\)")
                .containsMatchIn(dreamReceiverBody)
        )
        assertTrue(
            "a screen saver ending lets the phone nudge resume onto an unlocked screen",
            Regex("Intent\\.ACTION_DREAMING_STOPPED\\s*->\\s*phoneNudge\\.onDreamingStopped\\(\\)")
                .containsMatchIn(dreamReceiverBody)
        )
    }

    @Test
    fun `registered for both actions once, and unregistered in teardown`() {
        assertEquals(
            "one registration",
            1,
            Regex("(?<!un)registerReceiver\\(\\s*dreamReceiver").findAll(serviceSource).count()
        )
        val registration = serviceSource.indexOf("registerReceiver(\n                dreamReceiver")
        assertTrue("the receiver must be registered", registration >= 0)
        val filter = serviceSource.substring(registration, (registration + 400).coerceAtMost(serviceSource.length))
        assertTrue("start", filter.contains("addAction(Intent.ACTION_DREAMING_STARTED)"))
        assertTrue("stop", filter.contains("addAction(Intent.ACTION_DREAMING_STOPPED)"))
        assertTrue(
            "teardown must unregister it (#57: a dead service must not be kept alive)",
            serviceSource.contains(
                "teardown.step(\"unregister_dream_receiver\") { unregisterReceiver(dreamReceiver) }"
            )
        )
        assertEquals(
            "one unregistration",
            1,
            Regex("unregisterReceiver\\(dreamReceiver\\)").findAll(serviceSource).count()
        )
    }

    @Test
    fun `a screen-on is not an unlock for the phone nudge`() {
        val screenOn = unlockReceiverBody.substring(
            unlockReceiverBody.indexOf("Intent.ACTION_SCREEN_ON ->").coerceAtLeast(0),
            unlockReceiverBody.indexOf("Intent.ACTION_USER_PRESENT ->").coerceAtLeast(0)
        )
        assertTrue("SCREEN_ON branch found", screenOn.isNotEmpty())
        assertTrue(
            "a screen-on goes through the call a screen saver can veto",
            screenOn.contains("phoneNudge.onScreenOn()")
        )
        assertFalse(
            "a screen-on must not claim an unlock, which would end the screen saver",
            screenOn.contains("phoneNudge.onUnlocked()")
        )
        assertFalse(
            "the app-window fallback must not claim an unlock either",
            Regex("!phoneNudge\\.isActive[\\s\\S]{0,200}phoneNudge\\.onUnlocked\\(\\)")
                .containsMatchIn(serviceSource)
        )
    }
}
