package com.astraedus.nudge.ui.screens.settings

import com.astraedus.nudge.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** L1: the code dialog never says Strict Mode locked something while Strict Mode is off (1.42.0 gate). */
class UnlockDialogCopyTest {

    private val prompt = R.string.settings_unlock_prompt_override

    @Test
    fun `with Strict Mode off the title is what the code is for`() {
        assertEquals(UnlockDialogCopy(titleRes = prompt, promptRes = null), unlockDialogCopy(false, prompt))
    }

    @Test
    fun `with Strict Mode on the dialog keeps its own title over the prompt`() {
        assertEquals(UnlockDialogCopy(titleRes = null, promptRes = prompt), unlockDialogCopy(true, prompt))
    }
}
