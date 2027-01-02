package com.astraedus.nudge.service

import com.astraedus.nudge.domain.events.A11yEventType
import com.astraedus.nudge.domain.events.AccessibilityEventRecord
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.model.BlockRuleData
import com.astraedus.nudge.domain.screens.ScreenExit
import com.astraedus.nudge.domain.screens.ScreenKey
import com.astraedus.nudge.domain.screens.ScreenRecorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenWatchTest {
    private val target = "example.VideoActivity"
    private val key = "SCREEN:$target"
    private val recorder = ScreenRecorder()
    private val rule = BlockRuleData(1, "app", null, BlockMode.HARD_BLOCK, 0, null, true,
        inAppFeatures = listOf(key))
    private var rules: List<BlockRuleData>? = listOf(rule)
    private val watch = ScreenWatch({ rules }, recorder, { _, name -> name.endsWith("Activity") }, { 100 })

    private fun window(name: String, id: Int, pkg: String = "app") =
        AccessibilityEventRecord(A11yEventType.WINDOW_STATE_CHANGED, pkg, name, id)

    @Test
    fun `a dialog keeps the block and a different activity clears it even in the same package`() {
        val video = window(target, 1)
        watch.onEvent(video, "app")
        watch.onEvent(window("Dialog", 2), "app")
        assertEquals(key, watch.ruledOnScreen("app"))
        watch.onEvent(window("example.InboxActivity", 3), "app")
        assertNull(watch.ruledOnScreen("app"))
        watch.onVerifiedReturn(video.copy(type = A11yEventType.WINDOW_CONTENT_CHANGED))
        assertEquals(key, watch.ruledOnScreen("app"))
        watch.onVerifiedReturn(video.copy(windowId = 99))
        assertNull(watch.ruledOnScreen("app"))
    }

    @Test
    fun `cold startup remembers the window but a disabled rule cannot block it`() {
        rules = null
        watch.onEvent(window(target, 1), "app")
        rules = listOf(rule.copy(enabled = false))
        assertNull(watch.ruledOnScreen("app"))
        rules = listOf(rule)
        assertEquals(key, watch.ruledOnScreen("app"))
    }

    @Test
    fun `picker scopes and deduplicates by package even before there is a rule`() {
        rules = emptyList()
        recorder.start("app", 0)
        watch.onEvent(window(target, 1), "app")
        watch.onEvent(window("OtherActivity", 2, "other"), "other")
        watch.onEvent(window(target, 3), "app")
        assertEquals(target, recorder.recording.value!!.seen.single().className)
        assertNull(watch.ruledOnScreen("app"))
        recorder.onScreen("app", target, ScreenRecorder.MAX_RECORDING_MS + 1)
        assertNull(recorder.recording.value)
        assertNull(ScreenKey.of("one,two"))
    }

    @Test
    fun `walk away never presses back in a different app and stops on the first safe screen`() {
        val exit = ScreenExit("app", key, 0)
        assertEquals(ScreenExit.Step.WAIT, exit.next("nudge", "nudge", key, 100))
        assertEquals(ScreenExit.Step.PRESS_BACK, exit.next("app", "nudge", key, 200))
        assertEquals(ScreenExit.Step.WAIT, exit.next("app", "nudge", key, 300))
        assertEquals(ScreenExit.Step.LEFT_SCREEN, exit.next("app", "nudge", null, 400))
        assertEquals(ScreenExit.Step.LEFT_APP, exit.next("other", "nudge", key, 500))
    }
}
