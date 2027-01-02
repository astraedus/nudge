package com.astraedus.nudge.domain.apps

import com.astraedus.nudge.domain.screens.ScreenKey
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.raw
import com.astraedus.nudge.domain.text.text

/**
 * The short name of a stored feature key, everywhere a rule names one: "Reels" for a feature Nudge
 * knows, the screen's own name for a picked screen (#189). A key this build does not know (a rule
 * imported from a newer version) is shown title-cased rather than dropped.
 */
fun featureShortName(key: String): UiText =
    InAppFeature.forKey(key)?.let { text(it.shortLabelRes) }
        ?: ScreenKey.classOf(key)?.let { raw(ScreenKey.nameOf(it)) }
        ?: raw(key.lowercase().replaceFirstChar { it.uppercaseChar() })
