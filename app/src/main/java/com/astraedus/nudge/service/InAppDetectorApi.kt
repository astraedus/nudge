package com.astraedus.nudge.service

import android.view.accessibility.AccessibilityNodeInfo
import com.astraedus.nudge.domain.apps.InAppFeature

/** Thin interface extracted for testability. */
interface InAppDetectorApi {
    fun detectFeature(packageName: String, rootNode: AccessibilityNodeInfo?): InAppFeature?
}
