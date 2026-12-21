package com.astraedus.nudge.ui.text

import android.content.Context
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.astraedus.nudge.domain.text.UiText

/**
 * The one place a [UiText] becomes a string: the UI edge. Composables call [asString]; services,
 * notifiers, widgets and activities call [resolve] with their context.
 */
fun UiText.resolve(resources: Resources): String = when (this) {
    is UiText.Raw -> value
    is UiText.Res ->
        // No args: read as-is. getString(id, *emptyArray()) would run String.format on copy that
        // was never written as a format string.
        if (args.isEmpty()) resources.getString(id)
        else resources.getString(id, *resolveArgs(args, resources))
    is UiText.Plural -> {
        val formatArgs = if (args.isEmpty()) arrayOf<Any>(count) else resolveArgs(args, resources)
        resources.getQuantityString(id, count, *formatArgs)
    }
    is UiText.Joined -> parts.joinToString(separator) { it.resolve(resources) }
}

fun UiText.resolve(context: Context): String = resolve(context.resources)

/** [UiText] as a string in a composable; recomposes when the configuration (locale) changes. */
@Composable
@ReadOnlyComposable
fun UiText.asString(): String {
    // Read the configuration so a locale change invalidates this call, as stringResource does.
    LocalConfiguration.current
    return resolve(LocalContext.current.resources)
}

private fun resolveArgs(args: List<Any>, resources: Resources): Array<Any> =
    args.map { if (it is UiText) it.resolve(resources) else it }.toTypedArray()
