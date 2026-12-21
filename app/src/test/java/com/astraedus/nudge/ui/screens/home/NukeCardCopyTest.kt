package com.astraedus.nudge.ui.screens.home

import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Test

class NukeCardCopyTest {

    private fun copy(summary: NukeSummary) =
        nukeCardCopy(summary).let { EnglishStrings.resolve(it.first) to EnglishStrings.resolve(it.second) }

    @Test
    fun `on with one app and with many apps`() {
        assertEquals(
            "Nuke is on · 1 app" to "Scan your code to end it",
            copy(NukeSummary(active = true, hasKey = true, appCount = 1))
        )
        assertEquals(
            "Nuke is on · 3 apps" to "Scan your code to end it",
            copy(NukeSummary(active = true, hasKey = true, appCount = 3))
        )
    }

    @Test
    fun `off and ready names the app count with the right plural`() {
        assertEquals(
            "Nuke is off" to "1 app ready",
            copy(NukeSummary(active = false, hasKey = true, appCount = 1))
        )
        assertEquals(
            "Nuke is off" to "4 apps ready",
            copy(NukeSummary(active = false, hasKey = true, appCount = 4))
        )
    }
}
