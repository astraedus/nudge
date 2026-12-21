package com.astraedus.nudge.domain.apps

import com.astraedus.nudge.R

/**
 * An in-app surface Nudge can tell apart from the rest of its host app (Reels, Shorts, ...).
 *
 * @param displayName the full name in English ("Instagram Reels"), for logs. The user reads [nameRes].
 * @param key the stable identifier stored on rules and in `surface_usage`. Never rename one.
 * @param shortLabel the short name in English ("Reels"), for logs. The user reads [shortLabelRes].
 * @param countNoun what the interaction counter calls one item on this surface ("reels"), or null
 *   when the surface is not a feed of countable items.
 * @param nameRes the full name the user reads ("Instagram Reels"): block screens, the tab cover,
 *   settings, where the app is not otherwise named.
 * @param shortLabelRes the short name the user reads inside the app's own rule editor and in rule
 *   summaries ("Reels"), where the app is already named.
 */
enum class InAppFeature(
    val displayName: String,
    val key: String,
    val shortLabel: String,
    val countNoun: String?,
    val nameRes: Int,
    val shortLabelRes: Int
) {
    REELS("Instagram Reels", "REELS", "Reels", "reels", R.string.feature_reels_name, R.string.feature_reels_short),
    SHORTS("YouTube Shorts", "SHORTS", "Shorts", "shorts", R.string.feature_shorts_name, R.string.feature_shorts_short),
    EXPLORE("Instagram Explore", "EXPLORE", "Explore", null, R.string.feature_explore_name, R.string.feature_explore_short),
    TIKTOK_FEED("TikTok Feed", "TIKTOK_FEED", "Feed", "videos", R.string.feature_tiktok_feed_name, R.string.feature_tiktok_feed_short);

    companion object {
        /** The feature stored as [key], or null for a key this build does not know. */
        fun forKey(key: String?): InAppFeature? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Everything Nudge knows about one app it has in-app feature support for, apart from the node
 * selectors (those are `InAppDetector` and `domain/surfaces`).
 *
 * @param features the surfaces a rule can target, in the order the rule editor lists them.
 * @param defaultWebDomains the comma-separated domains "Block on web too" starts from.
 */
data class SupportedApp(
    val packageName: String,
    val features: List<InAppFeature>,
    val defaultWebDomains: String
)

/**
 * The apps with in-app feature support. [all] is the registration point: the package set, the rule
 * editor's feature list and the default web domains are all derived from it.
 */
object SupportedApps {

    const val INSTAGRAM = "com.instagram.android"
    const val YOUTUBE = "com.google.android.youtube"
    const val TIKTOK = "com.zhiliaoapp.musically"

    /** TikTok's package in the regions that ship it under a second name. */
    const val TIKTOK_TRILL = "com.ss.android.ugc.trill"

    val all: List<SupportedApp> = listOf(
        SupportedApp(
            packageName = INSTAGRAM,
            features = listOf(InAppFeature.REELS, InAppFeature.EXPLORE),
            defaultWebDomains = "instagram.com,www.instagram.com"
        ),
        SupportedApp(
            packageName = YOUTUBE,
            features = listOf(InAppFeature.SHORTS),
            defaultWebDomains = "youtube.com,www.youtube.com,m.youtube.com"
        ),
        SupportedApp(
            packageName = TIKTOK,
            features = listOf(InAppFeature.TIKTOK_FEED),
            defaultWebDomains = "tiktok.com,www.tiktok.com"
        ),
        SupportedApp(
            packageName = TIKTOK_TRILL,
            features = listOf(InAppFeature.TIKTOK_FEED),
            defaultWebDomains = "tiktok.com,www.tiktok.com"
        )
    )

    private val byPackage: Map<String, SupportedApp> = all.associateBy { it.packageName }

    /** Every package with in-app feature support. */
    val packages: Set<String> = byPackage.keys

    fun forPackage(packageName: String): SupportedApp? = byPackage[packageName]
}
