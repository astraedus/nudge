package com.astraedus.nudge.domain.apps

/**
 * An in-app surface Nudge can tell apart from the rest of its host app (Reels, Shorts, ...).
 *
 * @param displayName the full name shown on block screens and the tab cover ("Instagram Reels").
 * @param key the stable identifier stored on rules and in `surface_usage`. Never rename one.
 * @param shortLabel the name inside the app's own rule editor, where the app is already named.
 * @param countNoun what the interaction counter calls one item on this surface ("reels"), or null
 *   when the surface is not a feed of countable items.
 */
enum class InAppFeature(
    val displayName: String,
    val key: String,
    val shortLabel: String,
    val countNoun: String?
) {
    REELS("Instagram Reels", "REELS", "Reels", "reels"),
    SHORTS("YouTube Shorts", "SHORTS", "Shorts", "shorts"),
    EXPLORE("Instagram Explore", "EXPLORE", "Explore", null),
    TIKTOK_FEED("TikTok Feed", "TIKTOK_FEED", "Feed", "videos");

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
