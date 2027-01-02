package com.astraedus.nudge.service

import com.astraedus.nudge.NudgeIdentity
import com.astraedus.nudge.domain.events.A11yEventType
import com.astraedus.nudge.domain.events.AccessibilityEventRecord
import com.astraedus.nudge.domain.events.EventClassifier
import com.astraedus.nudge.domain.events.ForegroundSignal
import com.astraedus.nudge.domain.events.HostWindowAttribution
import com.astraedus.nudge.domain.events.HostWindowAttribution.Companion.GEMINI_ACTIVITY_PREFIX
import com.astraedus.nudge.domain.events.HostWindowAttribution.Companion.GEMINI_PACKAGE
import com.astraedus.nudge.domain.events.HostWindowAttribution.Companion.GOOGLE_APP_PACKAGE
import com.astraedus.nudge.domain.windows.WindowFixtures.fullscreenApp
import com.astraedus.nudge.domain.windows.WindowFixtures.snapshot
import com.astraedus.nudge.domain.windows.WindowFixtures.window
import com.astraedus.nudge.domain.windows.WindowKind
import com.astraedus.nudge.domain.windows.WindowSnapshot
import com.astraedus.nudge.testing.anAccessibilityEvent
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Issue [#277](https://github.com/astraedus/nudge/issues/277): an app that also ships a keyboard was
 * invisible to Nudge, and the Gemini screen (a Google app window) could never match a Gemini rule.
 * Layer L1, through the production classifier wired from the service's own package sets, the way
 * the service wires it (window evidence relabelled by the same [HostWindowAttribution]).
 *
 * The Google app (`com.google.android.googlequicksearchbox`) ships Google voice typing, an input
 * method enabled by default on most phones with Google services, so it is in the live
 * enabled-keyboards set (#76). Bench Pixel 3, 2027-01-02: `ime list -s` lists
 * `com.google.android.googlequicksearchbox/com.google.android.voicesearch.ime.VoiceInputMethodService`,
 * and with a Hard Block on Gemini every Google app window logged
 * `ignoring transient non-app window package=com.google.android.googlequicksearchbox`.
 *
 * Why not L2 (a recorded capture replay): `scripts/a11y-capture.sh` records events, not the window
 * list, and the window list is the evidence this fix turns on. The list each test builds is the one
 * the bench logged (`9223:application:com.google.android.googlequicksearchbox:focused:active`).
 */
class KeyboardOwningAppTest {

    private val geminiWindow = 9223
    private val voiceImeWindow = 9500
    private val gboardWindow = 9600
    private val googleSearchWindow = 9300
    private val gboard = "com.google.android.inputmethod.latin"
    private val swiftKey = "com.touchtype.swiftkey"
    private val geminiActivity = GEMINI_ACTIVITY_PREFIX + "main.MainActivity"
    private val googleSearchActivity = "com.google.android.apps.search.googleapp.activity.GoogleAppActivity"

    private var windows: WindowSnapshot? = null
    private var geminiInstalled = true
    private val attribution = HostWindowAttribution()

    /** Every ENABLED keyboard on the bench: the static floor, Google voice typing, and SwiftKey. */
    private val classifier = EventClassifier(
        ownPackageName = NudgeIdentity.APPLICATION_ID,
        systemPackages = NudgeAccessibilityService.SYSTEM_PACKAGES,
        imePackages = { NudgeAccessibilityService.IME_PACKAGES + GOOGLE_APP_PACKAGE + swiftKey },
        frameworkPackage = NudgeAccessibilityService.FRAMEWORK_PACKAGE,
        awarenessOverlayClassNames = AwarenessOverlayWindow.CLASS_NAMES,
        windows = { attribution.relabel(windows) }
    )

    /** The service's order: attribute the event, then classify it. */
    private fun signalFor(record: AccessibilityEventRecord, currentIme: String? = gboard): ForegroundSignal =
        classifier.classify(
            attribution.attribute(record) { it == GEMINI_PACKAGE && geminiInstalled },
            currentIme,
            launcherPackages = emptySet(),
            pipOnlyPackages = emptySet()
        )

    private fun stateChange(pkg: String, windowId: Int, className: String? = null) = anAccessibilityEvent(
        type = A11yEventType.WINDOW_STATE_CHANGED,
        packageName = pkg,
        className = className,
        windowId = windowId
    )

    // --- part A: a keyboard is its window, not its package ----------------------------------

    @Test
    fun `the Google app's own window is an app window although its package is an enabled keyboard`() {
        windows = snapshot(fullscreenApp(googleSearchWindow, GOOGLE_APP_PACKAGE, focused = true))
        assertEquals(
            ForegroundSignal.AppWindow(GOOGLE_APP_PACKAGE),
            signalFor(stateChange(GOOGLE_APP_PACKAGE, googleSearchWindow, googleSearchActivity))
        )
    }

    @Test
    fun `Google voice typing's own keyboard window is still transient`() {
        // Voice typing over Instagram: the Google app's INPUT_METHOD window, not an app window.
        windows = snapshot(
            fullscreenApp(10, "com.instagram.android", focused = true),
            window(voiceImeWindow, WindowKind.INPUT_METHOD)
        )
        assertEquals(
            ForegroundSignal.Transient(GOOGLE_APP_PACKAGE),
            signalFor(stateChange(GOOGLE_APP_PACKAGE, voiceImeWindow, "android.inputmethodservice.SoftInputWindow"))
        )
    }

    @Test
    fun `with no window evidence a keyboard-owning package keeps the old transient answer`() {
        windows = null
        assertEquals(
            ForegroundSignal.Transient(GOOGLE_APP_PACKAGE),
            signalFor(stateChange(GOOGLE_APP_PACKAGE, googleSearchWindow, googleSearchActivity))
        )
        // ...and so does an id the list does not contain, or an undefined one.
        windows = snapshot(fullscreenApp(10, "com.instagram.android", focused = true))
        assertEquals(
            ForegroundSignal.Transient(GOOGLE_APP_PACKAGE),
            signalFor(stateChange(GOOGLE_APP_PACKAGE, googleSearchWindow))
        )
        assertEquals(
            ForegroundSignal.Transient(GOOGLE_APP_PACKAGE),
            signalFor(stateChange(GOOGLE_APP_PACKAGE, AccessibilityEventRecord.UNDEFINED))
        )
    }

    @Test
    fun `an application window the list resolves to ANOTHER package does not count as the keyboard's`() {
        windows = snapshot(fullscreenApp(10, "com.instagram.android", focused = true))
        assertEquals(ForegroundSignal.Transient(swiftKey), signalFor(stateChange(swiftKey, 10)))
    }

    @Test
    fun `third-party and Gboard keyboards over a blocked app are unchanged`() {
        windows = snapshot(
            fullscreenApp(10, "com.instagram.android", focused = true),
            window(gboardWindow, WindowKind.INPUT_METHOD)
        )
        assertEquals(ForegroundSignal.Transient(swiftKey), signalFor(stateChange(swiftKey, gboardWindow), currentIme = swiftKey))
        assertEquals(ForegroundSignal.Transient(gboard), signalFor(stateChange(gboard, gboardWindow)))
        // FUTO, on no list, the active default: transient by package and by window alike.
        val futo = "org.futo.inputmethod.latin"
        assertEquals(ForegroundSignal.Transient(futo), signalFor(stateChange(futo, gboardWindow), currentIme = futo))
    }

    // --- part B: the Gemini screen is Gemini ------------------------------------------------

    @Test
    fun `the Gemini screen classifies as Gemini, not the Google app and not a keyboard`() {
        windows = snapshot(fullscreenApp(geminiWindow, GOOGLE_APP_PACKAGE, focused = true))
        assertEquals(
            ForegroundSignal.AppWindow(GEMINI_PACKAGE),
            signalFor(stateChange(GOOGLE_APP_PACKAGE, geminiWindow, geminiActivity))
        )
    }

    @Test
    fun `typing in Gemini with the keyboard up is still Gemini, not a panel drawn with the keyboard`() {
        // Without the relabelled window list, "Gemini" owns no window and the Google app's window
        // holds focus while the keyboard is up: exactly #76's "drawn with the keyboard" evidence.
        windows = snapshot(
            fullscreenApp(geminiWindow, GOOGLE_APP_PACKAGE, focused = true),
            window(gboardWindow, WindowKind.INPUT_METHOD)
        )
        assertEquals(
            ForegroundSignal.AppWindow(GEMINI_PACKAGE),
            signalFor(stateChange(GOOGLE_APP_PACKAGE, geminiWindow, geminiActivity))
        )
    }

    @Test
    fun `without Gemini installed the same window is the Google app`() {
        geminiInstalled = false
        windows = snapshot(fullscreenApp(geminiWindow, GOOGLE_APP_PACKAGE, focused = true))
        assertEquals(
            ForegroundSignal.AppWindow(GOOGLE_APP_PACKAGE),
            signalFor(stateChange(GOOGLE_APP_PACKAGE, geminiWindow, geminiActivity))
        )
    }

    @Test
    fun `Google search in its own window is the Google app while Gemini is open beside it`() {
        windows = snapshot(fullscreenApp(geminiWindow, GOOGLE_APP_PACKAGE, focused = true))
        signalFor(stateChange(GOOGLE_APP_PACKAGE, geminiWindow, geminiActivity))
        windows = snapshot(
            fullscreenApp(geminiWindow, GOOGLE_APP_PACKAGE, focused = false),
            fullscreenApp(googleSearchWindow, GOOGLE_APP_PACKAGE, focused = true)
        )
        assertEquals(
            ForegroundSignal.AppWindow(GOOGLE_APP_PACKAGE),
            signalFor(stateChange(GOOGLE_APP_PACKAGE, googleSearchWindow, googleSearchActivity))
        )
    }
}
