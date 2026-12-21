package com.astraedus.nudge.ui.screens.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.astraedus.nudge.R

/**
 * The "Support the developer" row in Settings → About: a voluntary Ko-fi tip, the same link
 * SoulSync carries. It unlocks nothing; Nudge stays free with every feature.
 *
 * Opening it needs no INTERNET permission (Nudge has none): the URL is handed to whatever browser
 * the user has, exactly like the Source Code row.
 */
internal object SupportLink {
    const val KOFI_URL = "https://ko-fi.com/antiraedus"
}

/** Opens [url] in the user's browser; a phone with no browser gets a toast instead of a crash. */
internal fun openExternalLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, context.getString(R.string.settings_support_no_browser, url), Toast.LENGTH_LONG)
            .show()
    }
}
