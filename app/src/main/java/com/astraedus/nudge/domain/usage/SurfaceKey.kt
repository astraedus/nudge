package com.astraedus.nudge.domain.usage

import com.astraedus.nudge.domain.web.WebSessionKey

/**
 * The names under which time on ONE surface is recorded (`surface_usage.surface`) and read back for
 * a daily limit (#190). A surface is a part of an app, or a website, that a rule can target:
 *
 *  - an in-app feature in one app: `feature:REELS@com.instagram.android`. The package is part of the
 *    key because a feature key alone is not one surface: `TIKTOK_FEED` is the feed of two different
 *    TikTok packages, and a limit set on one of them must not be spent in the other;
 *  - a website: `web:youtube.com`, exactly [WebSessionKey.forDomain], so the domain is normalised
 *    the way rule matching normalises it (`www.`/`m.` stripped) and a rule's own domain list maps
 *    straight onto stored keys with no scan.
 *
 * Whole-app time is NOT a surface: it comes from UsageStats, as it always has.
 */
object SurfaceKey {

    const val FEATURE_PREFIX = "feature:"

    /** The key for [featureKey] (an `InAppDetector.Feature.key`) inside [packageName]. */
    fun feature(featureKey: String, packageName: String): String =
        "$FEATURE_PREFIX$featureKey@$packageName"

    /** The feature in [key] when it is a [feature] key inside [packageName], else null. */
    fun featureOf(key: String?, packageName: String): String? {
        if (key == null || !key.startsWith(FEATURE_PREFIX)) return null
        val suffix = "@$packageName"
        if (!key.endsWith(suffix)) return null
        return key.substring(FEATURE_PREFIX.length, key.length - suffix.length).takeIf { it.isNotEmpty() }
    }

    /** The key for [domain], or null when it normalises to nothing. */
    fun web(domain: String): String? = WebSessionKey.forDomain(domain)

    /** Every website key [webDomains] (a rule's comma-separated list) names. */
    fun webKeys(webDomains: String?): Set<String> =
        webDomains?.split(',')?.mapNotNullTo(mutableSetOf()) { web(it) } ?: emptySet()
}
