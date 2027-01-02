package com.astraedus.nudge.domain.events

import com.astraedus.nudge.domain.events.HostWindowAttribution.Companion.GEMINI_ACTIVITY_PREFIX
import com.astraedus.nudge.domain.events.HostWindowAttribution.Companion.GEMINI_PACKAGE
import com.astraedus.nudge.domain.events.HostWindowAttribution.Companion.GOOGLE_APP_PACKAGE
import com.astraedus.nudge.domain.windows.WindowFixtures.fullscreenApp
import com.astraedus.nudge.domain.windows.WindowFixtures.snapshot
import com.astraedus.nudge.domain.windows.WindowFixtures.window
import com.astraedus.nudge.domain.windows.WindowKind
import com.astraedus.nudge.testing.anAccessibilityEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Issue [#277](https://github.com/astraedus/nudge/issues/277): the Gemini app is a shell, and its
 * screen is a Google app window. Layer L1: the one pure place that says which app a host window is.
 *
 * The event shapes are the ones captured on the bench Pixel 3 (2027-01-02, Gemini 1.0.411): a
 * `WINDOW_STATE_CHANGED` from `com.google.android.googlequicksearchbox` with class
 * `com.google.android.apps.search.assistant.surfaces.voice.robin.main.MainActivity` in window 9223,
 * which the window list reports as `9223:application:com.google.android.googlequicksearchbox`.
 */
class HostWindowAttributionTest {

    private val geminiWindow = 9223
    private val geminiActivity = GEMINI_ACTIVITY_PREFIX + "main.MainActivity"
    private val googleSearchActivity = "com.google.android.apps.search.googleapp.activity.GoogleAppActivity"

    private val attribution = HostWindowAttribution()
    private var installed = setOf(GEMINI_PACKAGE)

    private fun attribute(record: AccessibilityEventRecord) =
        attribution.attribute(record) { it in installed }

    private fun stateChange(
        className: String?,
        windowId: Int = geminiWindow,
        pkg: String = GOOGLE_APP_PACKAGE,
        contentChangeTypes: Int = 0
    ) = anAccessibilityEvent(
        type = A11yEventType.WINDOW_STATE_CHANGED,
        packageName = pkg,
        className = className,
        windowId = windowId,
        contentChangeTypes = contentChangeTypes
    )

    private fun inWindow(type: A11yEventType, windowId: Int = geminiWindow, pkg: String = GOOGLE_APP_PACKAGE) =
        anAccessibilityEvent(type = type, packageName = pkg, className = "android.widget.TextView", windowId = windowId)

    @Test
    fun `the Gemini screen inside the Google app is Gemini when Gemini is installed`() {
        assertEquals(GEMINI_PACKAGE, attribute(stateChange(geminiActivity)).packageName)
    }

    @Test
    fun `any activity on the robin surface counts, not one exact class`() {
        // The reporter's Android 16 build of the Google app may name the activity differently.
        val other = GEMINI_ACTIVITY_PREFIX + "overlay.OverlayActivity"
        assertEquals(GEMINI_PACKAGE, attribute(stateChange(other)).packageName)
    }

    @Test
    fun `with Gemini not installed the window stays the Google app's`() {
        installed = emptySet()
        assertEquals(GOOGLE_APP_PACKAGE, attribute(stateChange(geminiActivity)).packageName)
        assertEquals(
            GOOGLE_APP_PACKAGE,
            attribute(inWindow(A11yEventType.WINDOW_CONTENT_CHANGED)).packageName
        )
    }

    @Test
    fun `the content, scroll and click events that follow in the same window keep Gemini`() {
        attribute(stateChange(geminiActivity))
        for (type in listOf(
            A11yEventType.WINDOW_CONTENT_CHANGED,
            A11yEventType.VIEW_SCROLLED,
            A11yEventType.VIEW_CLICKED,
            A11yEventType.WINDOWS_CHANGED
        )) {
            assertEquals(type.name, GEMINI_PACKAGE, attribute(inWindow(type)).packageName)
        }
    }

    @Test
    fun `a pane change or a framework class in that window does not forget it`() {
        attribute(stateChange(geminiActivity))
        attribute(
            stateChange(
                "android.view.ViewGroup",
                contentChangeTypes = AccessibilityEventRecord.PANE_CHANGE_TYPES
            )
        )
        attribute(stateChange("android.widget.FrameLayout"))
        assertEquals(GEMINI_PACKAGE, attribute(inWindow(A11yEventType.WINDOW_CONTENT_CHANGED)).packageName)
    }

    @Test
    fun `a non-Gemini Google activity in that window is the Google app again`() {
        attribute(stateChange(geminiActivity))
        assertEquals(GOOGLE_APP_PACKAGE, attribute(stateChange(googleSearchActivity)).packageName)
        assertEquals(
            GOOGLE_APP_PACKAGE,
            attribute(inWindow(A11yEventType.WINDOW_CONTENT_CHANGED)).packageName
        )
    }

    @Test
    fun `the Google app in another window is still the Google app`() {
        attribute(stateChange(geminiActivity))
        assertEquals(GOOGLE_APP_PACKAGE, attribute(stateChange(googleSearchActivity, windowId = 9300)).packageName)
        assertEquals(
            GOOGLE_APP_PACKAGE,
            attribute(inWindow(A11yEventType.WINDOW_CONTENT_CHANGED, windowId = 9300)).packageName
        )
        // ...and the Gemini window is untouched by it.
        assertEquals(GEMINI_PACKAGE, attribute(inWindow(A11yEventType.WINDOW_CONTENT_CHANGED)).packageName)
    }

    @Test
    fun `another package reporting the Gemini window id keeps its own package`() {
        attribute(stateChange(geminiActivity))
        val gms = "com.google.android.gms"
        assertEquals(gms, attribute(inWindow(A11yEventType.WINDOW_CONTENT_CHANGED, pkg = gms)).packageName)
    }

    @Test
    fun `Gemini uninstalled mid-session drops the window back to the Google app`() {
        attribute(stateChange(geminiActivity))
        installed = emptySet()
        assertEquals(
            GOOGLE_APP_PACKAGE,
            attribute(inWindow(A11yEventType.WINDOW_CONTENT_CHANGED)).packageName
        )
    }

    @Test
    fun `an event with no window id is attributed by its own class only`() {
        val undefined = AccessibilityEventRecord.UNDEFINED
        assertEquals(GEMINI_PACKAGE, attribute(stateChange(geminiActivity, windowId = undefined)).packageName)
        assertEquals(
            GOOGLE_APP_PACKAGE,
            attribute(inWindow(A11yEventType.WINDOW_CONTENT_CHANGED, windowId = undefined)).packageName
        )
    }

    @Test
    fun `every other app passes through as the same record`() {
        val instagram = anAccessibilityEvent(
            type = A11yEventType.WINDOW_STATE_CHANGED,
            packageName = "com.instagram.android",
            className = "com.instagram.mainactivity.MainActivity",
            windowId = 12
        )
        assertSame(instagram, attribute(instagram))
    }

    @Test
    fun `the window list and the active-window read are relabelled the same way`() {
        attribute(stateChange(geminiActivity))
        val ime = 9400
        val list = snapshot(
            fullscreenApp(geminiWindow, GOOGLE_APP_PACKAGE, focused = true),
            window(ime, WindowKind.INPUT_METHOD)
        )
        val relabelled = attribution.relabel(list)!!
        assertEquals(GEMINI_PACKAGE, relabelled.windows.first { it.windowId == geminiWindow }.packageName)
        assertNull(relabelled.windows.first { it.windowId == ime }.packageName)

        assertEquals(GEMINI_PACKAGE, attribution.packageOfWindow(geminiWindow, GOOGLE_APP_PACKAGE))
        assertEquals(GOOGLE_APP_PACKAGE, attribution.packageOfWindow(9300, GOOGLE_APP_PACKAGE))
    }

    @Test
    fun `a list with no attributed window is returned as it is`() {
        val list = snapshot(fullscreenApp(12, "com.instagram.android"))
        assertSame(list, attribution.relabel(list))
        attribute(stateChange(geminiActivity))
        assertSame(list, attribution.relabel(list))
        assertNull(attribution.relabel(null))
    }

    @Test
    fun `the table is bounded and forgets the oldest window first`() {
        val small = HostWindowAttribution(maxTracked = 2)
        for (id in listOf(1, 2, 3)) small.attribute(stateChange(geminiActivity, windowId = id)) { true }
        val content = { id: Int -> small.attribute(inWindow(A11yEventType.WINDOW_CONTENT_CHANGED, windowId = id)) { true } }
        assertEquals(GOOGLE_APP_PACKAGE, content(1).packageName)
        assertEquals(GEMINI_PACKAGE, content(3).packageName)
    }
}
