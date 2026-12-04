package com.astraedus.nudge.domain.usage

import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.model.BlockRuleData
import com.astraedus.nudge.domain.web.WebSessionKey
import com.astraedus.nudge.testing.aBlockRuleData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * L1: what a rule's daily limit counts (#190, [LimitScope.of]), case by case, and the surface keys
 * time is recorded under ([SurfaceKey]).
 */
class LimitScopeTest {

    private val ig = "com.instagram.android"
    private val chrome = "com.android.chrome"
    private val isBrowser: (String) -> Boolean = { it == chrome }

    private fun scopeOf(rule: BlockRuleData, all: List<BlockRuleData> = listOf(rule), pkg: String? = rule.packageName) =
        LimitScope.of(rule, pkg, all, isBrowser)

    @Test
    fun `no limit, no scope`() {
        assertNull(scopeOf(aBlockRuleData(packageName = ig, dailyLimitMinutes = null)))
    }

    @Test
    fun `case 1 - a rule on features counts those features in its app`() {
        val rule = aBlockRuleData(packageName = ig, mode = BlockMode.DELAY, inAppFeatures = listOf("REELS"), dailyLimitMinutes = 20)
        val scope = scopeOf(rule)!!
        assertEquals(false, scope.countsApp)
        assertEquals(setOf("REELS"), scope.appFeatures)
        assertEquals(setOf(SurfaceKey.feature("REELS", ig)), scope.surfaces)
    }

    @Test
    fun `case 2 - a rule set directly on a browser counts only its websites`() {
        val rule = aBlockRuleData(packageName = chrome, mode = BlockMode.DELAY, webDomains = "example.com, www.news.org", dailyLimitMinutes = 5)
        val scope = scopeOf(rule)!!
        assertEquals(false, scope.countsApp)
        assertEquals("nowhere in the browser as an app", emptySet<String>(), scope.appFeatures)
        assertEquals(setOf(WebSessionKey.forDomain("example.com"), WebSessionKey.forDomain("news.org")), scope.surfaces)
    }

    @Test
    fun `case 3 - an app left open with features on below it counts those features`() {
        val app = aBlockRuleData(id = 1, packageName = ig, mode = BlockMode.NONE, dailyLimitMinutes = 20)
        val reels = aBlockRuleData(id = 2, packageName = ig, mode = BlockMode.DELAY, inAppFeatures = listOf("REELS"))
        val explore = aBlockRuleData(id = 3, packageName = ig, mode = BlockMode.HARD_BLOCK, inAppFeatures = listOf("EXPLORE"))
        val otherApp = aBlockRuleData(id = 4, packageName = "com.google.android.youtube", mode = BlockMode.DELAY, inAppFeatures = listOf("SHORTS"))
        val off = aBlockRuleData(id = 5, packageName = ig, mode = BlockMode.DELAY, inAppFeatures = listOf("TIKTOK_FEED"), enabled = false)

        val scope = scopeOf(app, listOf(app, reels, explore, otherApp, off))!!
        assertEquals(setOf("REELS", "EXPLORE"), scope.appFeatures)
        assertEquals(setOf(SurfaceKey.feature("REELS", ig), SurfaceKey.feature("EXPLORE", ig)), scope.surfaces)
    }

    @Test
    fun `case 4 - the whole app blocked, or no features, counts the whole app`() {
        val reels = aBlockRuleData(id = 2, packageName = ig, mode = BlockMode.DELAY, inAppFeatures = listOf("REELS"))
        val wholeOn = aBlockRuleData(id = 1, packageName = ig, mode = BlockMode.DELAY, dailyLimitMinutes = 20)
        assertEquals(LimitScope.WHOLE_APP, scopeOf(wholeOn, listOf(wholeOn, reels)))

        val noFeatures = wholeOn.copy(mode = BlockMode.NONE)
        assertEquals(LimitScope.WHOLE_APP, scopeOf(noFeatures))
        assertNull(LimitScope.WHOLE_APP.appFeatures)
    }

    @Test
    fun `case 4 - a group or All apps rule counts the evaluated app whole`() {
        val group = aBlockRuleData(packageName = null, groupId = 7, mode = BlockMode.NONE, dailyLimitMinutes = 20)
        assertEquals(LimitScope.WHOLE_APP, scopeOf(group, pkg = ig))
        // A browser in a group is still counted as an app by the group's limit (it covers it whole).
        assertEquals(LimitScope.WHOLE_APP, scopeOf(group, pkg = chrome))
    }

    @Test
    fun `websites add their time in every case`() {
        val site = WebSessionKey.forDomain("instagram.com")!!
        val whole = aBlockRuleData(packageName = ig, mode = BlockMode.NONE, webDomains = "instagram.com", dailyLimitMinutes = 20)
        assertEquals(LimitScope(countsApp = true, features = emptySet(), surfaces = setOf(site)), scopeOf(whole))

        val onReels = whole.copy(inAppFeatures = listOf("REELS"))
        assertEquals(setOf(SurfaceKey.feature("REELS", ig), site), scopeOf(onReels)!!.surfaces)
    }

    @Test
    fun `only surfaces some enabled rule names are recorded`() {
        val rules = listOf(
            aBlockRuleData(id = 1, packageName = ig, inAppFeatures = listOf("REELS", " ")),
            aBlockRuleData(id = 2, packageName = chrome, webDomains = "www.example.com"),
            aBlockRuleData(id = 3, packageName = null, groupId = 7, webDomains = "news.org"),
            aBlockRuleData(id = 4, packageName = ig, inAppFeatures = listOf("EXPLORE"), enabled = false)
        )
        assertEquals(
            setOf(SurfaceKey.feature("REELS", ig), SurfaceKey.web("example.com"), SurfaceKey.web("news.org")),
            LimitScope.recordedSurfaces(rules)
        )
    }

    // ── SurfaceKey ────────────────────────────────────────────────────────

    @Test
    fun `a feature key carries its app, and reads back only in that app`() {
        val key = SurfaceKey.feature("TIKTOK_FEED", "com.zhiliaoapp.musically")
        assertEquals("feature:TIKTOK_FEED@com.zhiliaoapp.musically", key)
        assertEquals("TIKTOK_FEED", SurfaceKey.featureOf(key, "com.zhiliaoapp.musically"))
        assertNull(SurfaceKey.featureOf(key, "com.ss.android.ugc.trill"))
        assertNull(SurfaceKey.featureOf(SurfaceKey.web("tiktok.com"), "com.zhiliaoapp.musically"))
        assertNull(SurfaceKey.featureOf(null, ig))
        assertNull(SurfaceKey.featureOf("feature:@$ig", ig))
    }

    @Test
    fun `a website key is the one rule matching uses, so www and m read the same site`() {
        assertEquals(WebSessionKey.forDomain("youtube.com"), SurfaceKey.web("www.youtube.com"))
        assertEquals(SurfaceKey.web("youtube.com"), SurfaceKey.web("m.youtube.com"))
        assertEquals(emptySet<String>(), SurfaceKey.webKeys(null))
    }
}
