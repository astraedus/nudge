package com.astraedus.nudge.testing

import com.astraedus.nudge.domain.usage.SurfaceKey
import com.astraedus.nudge.domain.usage.SurfaceTime

/**
 * Today's recorded time per surface (#190), in memory, for JVM tests. What the real
 * `SurfaceTimeRecorder` answers from the `surface_usage` table plus its unwritten time.
 *
 * ```
 * val surfaces = FakeSurfaceTime().apply { set(SurfaceKey.feature("REELS", IG), 20 * 60_000L) }
 * ```
 */
class FakeSurfaceTime : SurfaceTime {
    /** Surface key ([SurfaceKey]) to milliseconds today. Unlisted surfaces read as 0. */
    val msBySurface: MutableMap<String, Long> = mutableMapOf()

    /** Every set of surfaces asked about, in order. For "must not read" and "read once" checks. */
    val reads: MutableList<Set<String>> = mutableListOf()

    fun set(surface: String, ms: Long) {
        msBySurface[surface] = ms
    }

    /** Time on [featureKey] in [packageName] today. */
    fun setFeature(featureKey: String, packageName: String, ms: Long) = set(SurfaceKey.feature(featureKey, packageName), ms)

    /** Time on [domain] today. */
    fun setWeb(domain: String, ms: Long) = set(requireNotNull(SurfaceKey.web(domain)), ms)

    override suspend fun todayMs(surfaces: Set<String>): Long {
        reads += surfaces
        return surfaces.sumOf { msBySurface[it] ?: 0L }
    }
}
