package com.astraedus.nudge.ui.components

import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.ui.components.rule.BLOCKING_MODES
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.astraedus.nudge.testing.SourceScan

/**
 * L1 (pure unit) + a source scan. The sentence under the mode picker said "Completely blocks the
 * app." on the group and All apps editors, which cover many apps (screenshot review, PR 4). The
 * invariant is over every mode: a picker for many apps never says "the app".
 */
class BlockModeDescriptionTest {

    @Test
    fun `hard block reads plural for many apps and singular for one`() {
        assertEquals(
            "Completely blocks these apps. You can only go back to the home screen.",
            EnglishStrings.string(blockModeDescriptionRes(BlockMode.HARD_BLOCK, manyApps = true))
        )
        assertEquals(
            "Completely blocks the app. You can only go back to the home screen.",
            EnglishStrings.string(blockModeDescriptionRes(BlockMode.HARD_BLOCK, manyApps = false))
        )
    }

    @Test
    fun `no mode's sentence for many apps names a single app`() {
        for (mode in BLOCKING_MODES) {
            val text = EnglishStrings.string(blockModeDescriptionRes(mode, manyApps = true))
            assertFalse("$mode -> \"$text\"", text.contains("the app", ignoreCase = true))
        }
    }

    @Test
    fun `the group and All apps editors ask for the many-apps sentence`() {
        // Both editors draw the one shared How / When block, and it asks for that sentence.
        val shared = SourceScan.kotlinFile("com/astraedus/nudge/ui/components/rule/HowAndWhenFields.kt").readText()
        assertTrue(shared.contains("blockModeDescription(mode, manyApps = true)"))
        for (path in listOf("groups/GroupEditorScreen.kt", "allapps/AllAppsEditorScreen.kt")) {
            val source = SourceScan.kotlinFile("com/astraedus/nudge/ui/screens/$path").readText()
            assertTrue(path, source.contains("HowAndWhenFields("))
            assertFalse(path, source.contains("blockModeDescription("))
        }
    }
}
