package com.astraedus.nudge.util

import android.content.pm.ApplicationInfo
import com.astraedus.nudge.domain.packages.AppCategory

/** Maps `ApplicationInfo.category` to [AppCategory]; anything unlisted (incl. API 31+ ACCESSIBILITY) is UNDEFINED. */
internal fun categoryOf(androidCategory: Int): AppCategory = when (androidCategory) {
    ApplicationInfo.CATEGORY_GAME -> AppCategory.GAME
    ApplicationInfo.CATEGORY_AUDIO -> AppCategory.AUDIO
    ApplicationInfo.CATEGORY_VIDEO -> AppCategory.VIDEO
    ApplicationInfo.CATEGORY_IMAGE -> AppCategory.IMAGE
    ApplicationInfo.CATEGORY_SOCIAL -> AppCategory.SOCIAL
    ApplicationInfo.CATEGORY_NEWS -> AppCategory.NEWS
    ApplicationInfo.CATEGORY_MAPS -> AppCategory.MAPS
    ApplicationInfo.CATEGORY_PRODUCTIVITY -> AppCategory.PRODUCTIVITY
    else -> AppCategory.UNDEFINED
}
