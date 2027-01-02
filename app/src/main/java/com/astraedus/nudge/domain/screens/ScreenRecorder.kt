package com.astraedus.nudge.domain.screens

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** One screen the user opened while picking. [lastSeenMs] is wall-clock time, for the order only. */
data class SeenScreen(val className: String, val lastSeenMs: Long)

/** Nudge is listening for the screens of [packageName]; [seen] is newest first. */
data class ScreenRecording(
    val packageName: String,
    val startedAtMs: Long,
    val seen: List<SeenScreen> = emptyList()
)

/**
 * The hand-off between "the user is showing Nudge which screen to block" (the app editor) and the
 * accessibility service, which is the one thing that can see it (#189).
 *
 * In memory only, for ONE app, only while the picker is open: nothing here is written to disk, and
 * a picker that was left open stops listening by itself after [MAX_RECORDING_MS].
 */
@Singleton
class ScreenRecorder @Inject constructor() {

    private val _recording = MutableStateFlow<ScreenRecording?>(null)
    val recording: StateFlow<ScreenRecording?> = _recording.asStateFlow()

    fun start(packageName: String, nowMs: Long) {
        _recording.value = ScreenRecording(packageName, startedAtMs = nowMs)
    }

    fun stop() {
        _recording.value = null
    }

    fun isRecording(packageName: String): Boolean = _recording.value?.packageName == packageName

    /** [className] is in front in [packageName]. Ignored unless that is the app being recorded. */
    fun onScreen(packageName: String, className: String, nowMs: Long) {
        _recording.update { current ->
            when {
                current == null || current.packageName != packageName -> current
                nowMs - current.startedAtMs > MAX_RECORDING_MS -> null
                else -> current.copy(
                    seen = (listOf(SeenScreen(className, nowMs)) +
                        current.seen.filter { it.className != className }).take(MAX_SEEN)
                )
            }
        }
    }

    companion object {
        /** Enough to find the one that was just open; a longer list is a list nobody can read. */
        const val MAX_SEEN = 6
        const val MAX_RECORDING_MS = 15 * 60_000L
    }
}
