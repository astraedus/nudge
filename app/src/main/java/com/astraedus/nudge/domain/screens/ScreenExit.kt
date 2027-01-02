package com.astraedus.nudge.domain.screens

/**
 * How a walk-away leaves a blocked SCREEN (#189): with the Back button, into the rest of the app.
 *
 * Going home, which is what every other block does, would be a trap here. Android brings an app
 * back on the screen it was left on, so a blocked screen sent home is the first thing the app shows
 * next time, blocked again, and the parts of the app the user did not block are out of reach until
 * it is swiped out of Recents. The same dead end as a blocked website's tab (#78).
 *
 * Back is a request the app may answer in its own way (close a full-screen video first, or ignore
 * it), so the result is checked: one more Back if the screen is still there, then home.
 *
 * Pure. The caller presses, waits and asks again every [POLL_MS].
 */
class ScreenExit(
    private val packageName: String,
    private val screenKey: String,
    private val startedAtMs: Long
) {
    enum class Step { WAIT, PRESS_BACK, GO_HOME, LEFT_SCREEN, LEFT_APP }

    private var backs = 0
    private var lastBackAtMs = 0L

    /**
     * @param front the app in front as far as the event stream says, null when unknown.
     * @param ownPackage Nudge: its block screen is still closing.
     * @param screenOnDisplay the blocked-screen key in front in [packageName], null when the app
     *   shows a screen no rule names.
     */
    fun next(front: String?, ownPackage: String, screenOnDisplay: String?, nowMs: Long): Step = when {
        front != null && front != packageName && front != ownPackage -> Step.LEFT_APP
        front == packageName && screenOnDisplay != screenKey -> Step.LEFT_SCREEN
        nowMs - startedAtMs >= GIVE_UP_MS -> Step.GO_HOME
        front != packageName -> Step.WAIT
        backs > 0 && nowMs - lastBackAtMs < BACK_SETTLE_MS -> Step.WAIT
        backs >= MAX_BACKS -> Step.GO_HOME
        else -> {
            backs++
            lastBackAtMs = nowMs
            Step.PRESS_BACK
        }
    }

    companion object {
        const val POLL_MS = 150L

        /** How long one Back gets to close the screen before it is judged not to have. */
        const val BACK_SETTLE_MS = 800L
        const val MAX_BACKS = 2

        /** Never leave the user on the blocked screen longer than this, whatever the app does. */
        const val GIVE_UP_MS = 3_000L
    }
}
