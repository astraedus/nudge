package com.astraedus.nudge.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.astraedus.nudge.ui.widget.NudgeWidgetUpdater
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Redraws the home-screen widgets when the language changes.
 *
 * Widget text is resolved in the language in effect when it is published, and a language change
 * writes no preference and no row, so without this the widgets would keep the old language until
 * the next block or toggle. `ACTION_LOCALE_CHANGED` arrives for a change of the phone's language
 * and, on Android 13+, for a change of Nudge's own language in system settings (the documented
 * "receiver's effective locale"), and a manifest receiver gets it even when the process was not
 * running.
 */
class LocaleChangedReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface LocaleChangedEntryPoint {
        fun widgetUpdater(): NudgeWidgetUpdater
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_LOCALE_CHANGED) return
        val updater = EntryPointAccessors.fromApplication(
            context.applicationContext,
            LocaleChangedEntryPoint::class.java
        ).widgetUpdater()
        // Hold the broadcast open until the redraw finishes: once onReceive returns, a process
        // that was started only for this broadcast may be reclaimed before the widgets are drawn.
        val pending = goAsync()
        updater.refreshForLocaleChange().invokeOnCompletion { pending.finish() }
    }
}
