package com.astraedus.nudge.domain.usage

/**
 * The platform usage events the screen-time reader acts on, named exactly as Android names them
 * (`UsageEvents.Event` constants, and the `type=` field of `adb shell dumpsys usagestats`).
 *
 * Pure Kotlin so [ForegroundSpanTracker.onEvent] is the one place an event's meaning is decided,
 * and a recorded `dumpsys` capture replays through it in a JVM test by name
 * (`UsageCaptureReplayTest`). `ScreenTimeProvider.feed` maps the platform's ints onto these.
 */
enum class UsageEventKind {
    ACTIVITY_RESUMED,
    ACTIVITY_PAUSED,
    ACTIVITY_STOPPED,
    SCREEN_INTERACTIVE,
    SCREEN_NON_INTERACTIVE,
    KEYGUARD_SHOWN,
    KEYGUARD_HIDDEN,
    DEVICE_SHUTDOWN
}
