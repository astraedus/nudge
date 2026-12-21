package com.astraedus.nudge.domain.apps

import com.astraedus.nudge.service.InAppDetector
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.ui.screens.config.FeatureInfo
import com.astraedus.nudge.ui.screens.config.UnifiedAppConfigState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import com.astraedus.nudge.domain.text.UiText
import org.junit.Test

/**
 * Pins the catalogue to the values the four hand-written copies held before they were merged into
 * it. The literals here are deliberate: feature keys are stored on rules and in `surface_usage`,
 * and the web domains seed saved rules, so a changed value is a data change, not a rename.
 */
class SupportedAppsTest {

    @Test
    fun `the supported packages are the four the detector listed`() {
        val expected = setOf(
            "com.instagram.android",
            "com.google.android.youtube",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill"
        )
        assertEquals(expected, SupportedApps.packages)
        assertEquals(expected, InAppDetector.SUPPORTED_PACKAGES)
    }

    @Test
    fun `feature keys and full names are unchanged`() {
        assertEquals(
            listOf(
                "REELS" to "Instagram Reels",
                "SHORTS" to "YouTube Shorts",
                "EXPLORE" to "Instagram Explore",
                "TIKTOK_FEED" to "TikTok Feed"
            ),
            InAppFeature.entries.map { it.key to it.displayName }
        )
    }

    @Test
    fun `every feature's names on screen come from resources whose English matches the log names`() {
        // The class, not one feature: a new feature without resources, or whose English drifted
        // from the name the logs use, fails here.
        InAppFeature.entries.forEach { feature ->
            assertEquals(feature.displayName, EnglishStrings.string(feature.nameRes))
            assertEquals(feature.shortLabel, EnglishStrings.string(feature.shortLabelRes))
        }
    }

    @Test
    fun `the counter nouns are unchanged and Explore has none`() {
        assertEquals("reels", InAppFeature.REELS.countNoun)
        assertEquals("shorts", InAppFeature.SHORTS.countNoun)
        assertEquals("videos", InAppFeature.TIKTOK_FEED.countNoun)
        assertNull(InAppFeature.EXPLORE.countNoun)
    }

    @Test
    fun `the rule editor lists the same features in the same order`() {
        assertEquals(
            mapOf(
                "com.instagram.android" to listOf(FeatureInfo("REELS", "Reels"), FeatureInfo("EXPLORE", "Explore")),
                "com.google.android.youtube" to listOf(FeatureInfo("SHORTS", "Shorts")),
                "com.zhiliaoapp.musically" to listOf(FeatureInfo("TIKTOK_FEED", "Feed")),
                "com.ss.android.ugc.trill" to listOf(FeatureInfo("TIKTOK_FEED", "Feed"))
            ),
            UnifiedAppConfigState.FEATURES_BY_PACKAGE
        )
    }

    @Test
    fun `the rule editor shows each feature's name from resources`() {
        // FeatureInfo.displayName is the English the logs use; the screen reads label, which must
        // be a resource (so it is translated) and read as the same English.
        UnifiedAppConfigState.FEATURES_BY_PACKAGE.values.flatten().forEach { feature ->
            assertTrue("${feature.key} label must be a resource", feature.label is UiText.Res)
            assertEquals(feature.displayName, EnglishStrings.resolve(feature.label))
        }
        assertEquals("FUTURE", EnglishStrings.resolve(FeatureInfo("FUTURE", "FUTURE").label))
    }

    @Test
    fun `the default web domains are unchanged`() {
        assertEquals(
            mapOf(
                "com.instagram.android" to "instagram.com,www.instagram.com",
                "com.google.android.youtube" to "youtube.com,www.youtube.com,m.youtube.com",
                "com.zhiliaoapp.musically" to "tiktok.com,www.tiktok.com",
                "com.ss.android.ugc.trill" to "tiktok.com,www.tiktok.com"
            ),
            UnifiedAppConfigState.DEFAULT_WEB_DOMAINS
        )
    }

    @Test
    fun `forKey resolves a stored key and returns null for an unknown one`() {
        assertEquals(InAppFeature.REELS, InAppFeature.forKey("REELS"))
        assertNull(InAppFeature.forKey("NOT_A_FEATURE"))
        assertNull(InAppFeature.forKey(null))
    }
}
