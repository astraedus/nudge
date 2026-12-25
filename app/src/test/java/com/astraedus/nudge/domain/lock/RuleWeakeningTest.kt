package com.astraedus.nudge.domain.lock

import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.testing.aBlockRule
import com.astraedus.nudge.testing.aGroupRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for [RuleWeakening.isWeakening]. This decides which config edits demand the Strict Mode
 * challenge — getting "strengthening reads as weakening" wrong would gate harmless edits, and the
 * reverse would let users silently undo blocks, so each dimension is tested both directions.
 */
class RuleWeakeningTest {

    /** The shipped rule row, aimed at one app. Each test overrides only what it is about. */
    private val example = aBlockRule(packageName = "com.example")


    private fun rule(
        mode: String = "DELAY",
        delaySeconds: Int = 15,
        dailyLimitMinutes: Int? = null,
        enabled: Boolean = true,
        autoKickAfter: Int? = null,
        autoKickAfterMinutes: Int? = null,
        autoKickCooldownSeconds: Int = 60,
        webDomains: String? = null,
        webBlockMode: String? = null,
        tabVanish: Boolean = true,
        followingSteer: Boolean = false,
        remindAfterMinutes: Int? = null,
        keepPassOnShortTrips: Boolean = false,
        scheduleDays: String? = null,
        scheduleStartMinute: Int? = null,
        scheduleEndMinute: Int? = null,
        firstUnlockMinutes: Int? = null
    ) = aBlockRule(
        packageName = "com.example",
        mode = mode,
        delaySeconds = delaySeconds,
        dailyLimitMinutes = dailyLimitMinutes,
        enabled = enabled,
        autoKickAfter = autoKickAfter,
        autoKickAfterMinutes = autoKickAfterMinutes,
        autoKickCooldownSeconds = autoKickCooldownSeconds,
        webDomains = webDomains,
        webBlockMode = webBlockMode,
        tabVanish = tabVanish,
        followingSteer = followingSteer,
        remindAfterMinutes = remindAfterMinutes,
        keepPassOnShortTrips = keepPassOnShortTrips,
        scheduleDays = scheduleDays,
        scheduleStartMinute = scheduleStartMinute,
        scheduleEndMinute = scheduleEndMinute,
        firstUnlockMinutes = firstUnlockMinutes
    )

    // ── delay ──

    @Test
    fun `shorter delay is weakening`() {
        assertTrue(RuleWeakening.isWeakening(example.copy(delaySeconds = 30), example.copy(delaySeconds = 15)))
    }

    @Test
    fun `longer delay is not weakening`() {
        assertFalse(RuleWeakening.isWeakening(example.copy(delaySeconds = 15), example.copy(delaySeconds = 30)))
    }

    // ── mode ──

    @Test
    fun `mode HARD_BLOCK to DELAY is weakening`() {
        assertTrue(RuleWeakening.isWeakening(example.copy(mode = "HARD_BLOCK"), example.copy(mode = "DELAY")))
    }

    @Test
    fun `mode DELAY to HARD_BLOCK is not weakening`() {
        assertFalse(RuleWeakening.isWeakening(example.copy(mode = "DELAY"), example.copy(mode = "HARD_BLOCK")))
    }

    @Test
    fun `mode DELAY to BREATHING is weakening`() {
        assertTrue(RuleWeakening.isWeakening(example.copy(mode = "DELAY"), example.copy(mode = "BREATHING")))
    }

    @Test
    fun `mode BREATHING to DELAY is not weakening`() {
        assertFalse(RuleWeakening.isWeakening(example.copy(mode = "BREATHING"), example.copy(mode = "DELAY")))
    }

    // ── mode HOLD (ranks EQUAL to DELAY -- same wall-clock wait, so switching between the two
    // at a fixed duration is not a way around Strict Mode; see RuleWeakening.modeStrength) ──

    @Test
    fun `mode DELAY to HOLD at the same delaySeconds is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(mode = "DELAY", delaySeconds = 15),
                example.copy(mode = "HOLD", delaySeconds = 15)
            )
        )
    }

    @Test
    fun `mode HOLD to DELAY at the same delaySeconds is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(mode = "HOLD", delaySeconds = 15),
                example.copy(mode = "DELAY", delaySeconds = 15)
            )
        )
    }

    @Test
    fun `mode HARD_BLOCK to HOLD is weakening`() {
        assertTrue(RuleWeakening.isWeakening(example.copy(mode = "HARD_BLOCK"), example.copy(mode = "HOLD")))
    }

    @Test
    fun `mode HOLD to HARD_BLOCK is not weakening`() {
        assertFalse(RuleWeakening.isWeakening(example.copy(mode = "HOLD"), example.copy(mode = "HARD_BLOCK")))
    }

    @Test
    fun `mode HOLD to BREATHING is weakening`() {
        assertTrue(RuleWeakening.isWeakening(example.copy(mode = "HOLD"), example.copy(mode = "BREATHING")))
    }

    @Test
    fun `mode BREATHING to HOLD is not weakening`() {
        assertFalse(RuleWeakening.isWeakening(example.copy(mode = "BREATHING"), example.copy(mode = "HOLD")))
    }

    @Test
    fun `mode HOLD to NONE is weakening`() {
        assertTrue(RuleWeakening.isWeakening(example.copy(mode = "HOLD"), example.copy(mode = "NONE")))
    }

    @Test
    fun `shortening delaySeconds on a HOLD rule is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(
                example.copy(mode = "HOLD", delaySeconds = 30),
                example.copy(mode = "HOLD", delaySeconds = 15)
            )
        )
    }

    @Test
    fun `lengthening delaySeconds on a HOLD rule is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(mode = "HOLD", delaySeconds = 15),
                example.copy(mode = "HOLD", delaySeconds = 30)
            )
        )
    }

    @Test
    fun `softening a HOLD website block mode to BREATHING is weakening`() {
        val old = example.copy(mode = "NONE", webDomains = "instagram.com", webBlockMode = "HOLD")
        val new = example.copy(mode = "NONE", webDomains = "instagram.com", webBlockMode = "BREATHING")
        assertTrue(RuleWeakening.isWeakening(old, new))
    }

    @Test
    fun `changing a HOLD website block mode to DELAY is not weakening`() {
        val old = example.copy(mode = "NONE", webDomains = "instagram.com", webBlockMode = "HOLD")
        val new = example.copy(mode = "NONE", webDomains = "instagram.com", webBlockMode = "DELAY")
        assertFalse(RuleWeakening.isWeakening(old, new))
    }

    // ── mode MIRROR (ranks EQUAL to DELAY: it IS a delay, with the front camera as its picture,
    // and it falls back to the DELAY body when the camera is unavailable) ──

    @Test
    fun `MIRROR ranks equal to DELAY and HOLD, below HARD_BLOCK and above BREATHING`() {
        assertEquals(RuleWeakening.modeStrength("DELAY"), RuleWeakening.modeStrength("MIRROR"))
        assertEquals(RuleWeakening.modeStrength("HOLD"), RuleWeakening.modeStrength("MIRROR"))
        assertTrue(RuleWeakening.modeStrength("HARD_BLOCK") > RuleWeakening.modeStrength("MIRROR"))
        assertTrue(RuleWeakening.modeStrength("MIRROR") > RuleWeakening.modeStrength("BREATHING"))
    }

    @Test
    fun `switching between DELAY, HOLD and MIRROR at one duration is never weakening`() {
        val timed = listOf("DELAY", "HOLD", "MIRROR")
        for (from in timed) for (to in timed) {
            assertFalse(
                "$from -> $to",
                RuleWeakening.isWeakening(
                    example.copy(mode = from, delaySeconds = 15),
                    example.copy(mode = to, delaySeconds = 15)
                )
            )
        }
    }

    @Test
    fun `MIRROR to BREATHING or NONE is weakening, HARD_BLOCK to MIRROR too`() {
        assertTrue(RuleWeakening.isWeakening(example.copy(mode = "MIRROR"), example.copy(mode = "BREATHING")))
        assertTrue(RuleWeakening.isWeakening(example.copy(mode = "MIRROR"), example.copy(mode = "NONE")))
        assertTrue(RuleWeakening.isWeakening(example.copy(mode = "HARD_BLOCK"), example.copy(mode = "MIRROR")))
    }

    @Test
    fun `shortening delaySeconds on a MIRROR rule is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(
                example.copy(mode = "MIRROR", delaySeconds = 30),
                example.copy(mode = "MIRROR", delaySeconds = 15)
            )
        )
    }

    /** The class: every mode the enum has is ranked on purpose; an unranked one would read as 0. */
    @Test
    fun `every gating block mode ranks above NONE`() {
        BlockMode.entries
            .filter { it != BlockMode.NONE }
            .forEach { assertTrue("$it must be ranked", RuleWeakening.modeStrength(it.name) > 0) }
    }

    // ── mode NONE (whole-app blocking switched off) ──
    // Turning off the "Block the whole app" switch writes NONE, which drops ALL gating of the app.
    // It is the largest weakening the config screen can produce and must never save unchallenged.

    @Test
    fun `mode BREATHING to NONE is weakening`() {
        assertTrue(RuleWeakening.isWeakening(example.copy(mode = "BREATHING"), example.copy(mode = "NONE")))
    }

    @Test
    fun `mode HARD_BLOCK to NONE is weakening`() {
        assertTrue(RuleWeakening.isWeakening(example.copy(mode = "HARD_BLOCK"), example.copy(mode = "NONE")))
    }

    @Test
    fun `mode NONE to DELAY is not weakening`() {
        assertFalse(RuleWeakening.isWeakening(example.copy(mode = "NONE"), example.copy(mode = "DELAY")))
    }

    @Test
    fun `mode NONE to NONE is not weakening`() {
        assertFalse(RuleWeakening.isWeakening(example.copy(mode = "NONE"), example.copy(mode = "NONE")))
    }

    // ── daily limit ──

    @Test
    fun `lower daily limit is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(dailyLimitMinutes = 60),
                example.copy(dailyLimitMinutes = 30)
            )
        )
    }

    @Test
    fun `higher daily limit is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(
                example.copy(dailyLimitMinutes = 30),
                example.copy(dailyLimitMinutes = 60)
            )
        )
    }

    @Test
    fun `removing an existing daily limit is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(
                example.copy(dailyLimitMinutes = 30),
                example.copy(dailyLimitMinutes = null)
            )
        )
    }

    @Test
    fun `adding a daily limit where none existed is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(dailyLimitMinutes = null),
                example.copy(dailyLimitMinutes = 30)
            )
        )
    }

    // ── enabled ──

    @Test
    fun `disabling is weakening`() {
        assertTrue(RuleWeakening.isWeakening(example.copy(enabled = true), example.copy(enabled = false)))
    }

    @Test
    fun `enabling is not weakening`() {
        assertFalse(RuleWeakening.isWeakening(example.copy(enabled = false), example.copy(enabled = true)))
    }

    // ── auto-kick after (interaction count) ──

    @Test
    fun `raised autoKickAfter is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(
                example.copy(autoKickAfter = 20),
                example.copy(autoKickAfter = 40)
            )
        )
    }

    @Test
    fun `lowered autoKickAfter is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(autoKickAfter = 40),
                example.copy(autoKickAfter = 20)
            )
        )
    }

    @Test
    fun `removing an existing autoKickAfter is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(
                example.copy(autoKickAfter = 20),
                example.copy(autoKickAfter = null)
            )
        )
    }

    @Test
    fun `adding autoKickAfter where none existed is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(autoKickAfter = null),
                example.copy(autoKickAfter = 20)
            )
        )
    }

    @Test
    fun `autoKickAfter unset on both sides is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(autoKickAfter = null),
                example.copy(autoKickAfter = null)
            )
        )
    }

    // ── auto-kick after minutes (session time) ──

    @Test
    fun `raised autoKickAfterMinutes is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(
                example.copy(autoKickAfterMinutes = 10),
                example.copy(autoKickAfterMinutes = 20)
            )
        )
    }

    @Test
    fun `lowered autoKickAfterMinutes is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(autoKickAfterMinutes = 20),
                example.copy(autoKickAfterMinutes = 10)
            )
        )
    }

    @Test
    fun `removing an existing autoKickAfterMinutes is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(
                example.copy(autoKickAfterMinutes = 10),
                example.copy(autoKickAfterMinutes = null)
            )
        )
    }

    @Test
    fun `adding autoKickAfterMinutes where none existed is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(autoKickAfterMinutes = null),
                example.copy(autoKickAfterMinutes = 10)
            )
        )
    }

    @Test
    fun `autoKickAfterMinutes unset on both sides is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(autoKickAfterMinutes = null),
                example.copy(autoKickAfterMinutes = null)
            )
        )
    }

    // ── auto-kick cooldown ──

    @Test
    fun `lowered autoKickCooldownSeconds is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(
                example.copy(autoKickCooldownSeconds = 60),
                example.copy(autoKickCooldownSeconds = 30)
            )
        )
    }

    @Test
    fun `raised autoKickCooldownSeconds is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(autoKickCooldownSeconds = 30),
                example.copy(autoKickCooldownSeconds = 60)
            )
        )
    }

    @Test
    fun `unchanged autoKickCooldownSeconds is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                example.copy(autoKickCooldownSeconds = 60),
                example.copy(autoKickCooldownSeconds = 60)
            )
        )
    }

    @Test
    fun `lowering autoKickCooldownSeconds to zero is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(
                example.copy(autoKickCooldownSeconds = 60),
                example.copy(autoKickCooldownSeconds = 0)
            )
        )
    }

    // ── identity / mixed ──

    @Test
    fun `identical rule is not weakening`() {
        assertFalse(RuleWeakening.isWeakening(example, example))
    }

    @Test
    fun `weakening on one axis while strengthening another still counts as weakening`() {
        // Stronger mode (DELAY -> HARD_BLOCK) but shorter delay (30 -> 5).
        val old = example.copy(mode = "DELAY", delaySeconds = 30)
        val new = example.copy(mode = "HARD_BLOCK", delaySeconds = 5)
        assertTrue(RuleWeakening.isWeakening(old, new))
    }

    @Test
    fun `strengthening one auto-kick axis while weakening another still counts as weakening`() {
        // Lower autoKickAfter (60 -> 20, strengthening) but lower cooldown too (60 -> 10, weakening).
        val old = example.copy(autoKickAfter = 60, autoKickCooldownSeconds = 60)
        val new = example.copy(autoKickAfter = 20, autoKickCooldownSeconds = 10)
        assertTrue(RuleWeakening.isWeakening(old, new))
    }

    // ── web enforcement (issue #21: websites block independently of the app-level mode) ──

    @Test
    fun `softening the website block mode is weakening`() {
        val old = example.copy(mode = "NONE", webDomains = "instagram.com", webBlockMode = "HARD_BLOCK")
        val new = example.copy(mode = "NONE", webDomains = "instagram.com", webBlockMode = "BREATHING")
        assertTrue(RuleWeakening.isWeakening(old, new))
    }

    @Test
    fun `strengthening the website block mode is not weakening`() {
        val old = example.copy(mode = "NONE", webDomains = "instagram.com", webBlockMode = "DELAY")
        val new = example.copy(mode = "NONE", webDomains = "instagram.com", webBlockMode = "HARD_BLOCK")
        assertFalse(RuleWeakening.isWeakening(old, new))
    }

    /**
     * The Strict Mode hole this axis closes: with the app-level rule left alone at NONE, dropping
     * the independent web mode down to the (unblocking) app mode used to look like a no-op edit.
     */
    @Test
    fun `dropping an independent website mode back to an unblocking app mode is weakening`() {
        val old = example.copy(mode = "NONE", webDomains = "instagram.com", webBlockMode = "HARD_BLOCK")
        val new = example.copy(mode = "NONE", webDomains = "instagram.com", webBlockMode = null)
        assertTrue(RuleWeakening.isWeakening(old, new))
    }

    @Test
    fun `removing configured web domains is weakening`() {
        val old = example.copy(mode = "DELAY", webDomains = "instagram.com")
        val new = example.copy(mode = "DELAY", webDomains = null)
        assertTrue(RuleWeakening.isWeakening(old, new))
    }

    /** #242: only emptying the list used to count, so sites could be dropped or swapped one by one. */
    @Test
    fun `removing one website of several is weakening`() {
        val old = example.copy(webDomains = "instagram.com,reddit.com")
        assertTrue(RuleWeakening.isWeakening(old, old.copy(webDomains = "reddit.com")))
    }

    @Test
    fun `swapping a website for another is weakening`() {
        val old = example.copy(webDomains = "instagram.com")
        assertTrue(RuleWeakening.isWeakening(old, old.copy(webDomains = "example.com")))
    }

    @Test
    fun `adding, reordering or respelling the same websites is not weakening`() {
        val old = example.copy(webDomains = "instagram.com,www.reddit.com")
        listOf(
            "instagram.com,reddit.com,x.com",
            "reddit.com,instagram.com",
            " Instagram.com , m.reddit.com ,"
        ).forEach { domains ->
            assertFalse(domains, RuleWeakening.isWeakening(old, old.copy(webDomains = domains)))
        }
    }

    @Test
    fun `adding web domains where there were none is not weakening`() {
        val old = example.copy(mode = "DELAY", webDomains = null)
        val new = example.copy(mode = "DELAY", webDomains = "instagram.com")
        assertFalse(RuleWeakening.isWeakening(old, new))
    }

    @Test
    fun `inheriting web mode follows the app mode, so leaving both alone is not weakening`() {
        val old = example.copy(mode = "HARD_BLOCK", webDomains = "instagram.com", webBlockMode = null)
        val new = example.copy(mode = "HARD_BLOCK", webDomains = "instagram.com", webBlockMode = null)
        assertFalse(RuleWeakening.isWeakening(old, new))
    }

    /**
     * Turning whole-app blocking off while pinning the websites to the SAME mode they inherited
     * does not weaken the web axis — the app-level mode softening is what gets caught, and it is
     * caught on its own dimension.
     */
    @Test
    fun `pinning the inherited mode when whole-app blocking goes off keeps web enforcement equal`() {
        val old = example.copy(mode = "HARD_BLOCK", webDomains = "instagram.com", webBlockMode = null)
        val new = example.copy(mode = "NONE", webDomains = "instagram.com", webBlockMode = "HARD_BLOCK")
        assertTrue("app-level mode softened", RuleWeakening.isWeakening(old, new))

        // …and with the app-level mode held constant, the same web pinning is a no-op.
        val oldNone = example.copy(mode = "NONE", webDomains = "instagram.com", webBlockMode = "HARD_BLOCK")
        assertFalse(RuleWeakening.isWeakening(oldNone, new))
    }

    // ── tabVanish (Tab Vanish, v1.18.0) — turning it off removes the Reels-tab cover, so it is a
    // one-directional weakening axis exactly like `enabled`. followingSteer is NOT an axis: it is
    // a steer, not a block, so flipping it either way must never register as weakening. ──

    @Test
    fun `turning tabVanish off is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(example.copy(tabVanish = true), example.copy(tabVanish = false))
        )
    }

    @Test
    fun `turning tabVanish on is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(example.copy(tabVanish = false), example.copy(tabVanish = true))
        )
    }

    @Test
    fun `leaving tabVanish unchanged is not weakening`() {
        assertFalse(RuleWeakening.isWeakening(example.copy(tabVanish = true), example.copy(tabVanish = true)))
        assertFalse(RuleWeakening.isWeakening(example.copy(tabVanish = false), example.copy(tabVanish = false)))
    }

    @Test
    fun `turning followingSteer on is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(example.copy(followingSteer = false), example.copy(followingSteer = true))
        )
    }

    @Test
    fun `turning followingSteer off is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(example.copy(followingSteer = true), example.copy(followingSteer = false))
        )
    }

    // ── usage reminder (#77): enforces nothing, so it is invisible to the check in BOTH directions ──

    @Test
    fun `adding a reminder is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(example.copy(remindAfterMinutes = null), example.copy(remindAfterMinutes = 20))
        )
    }

    @Test
    fun `lowering a reminder is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(example.copy(remindAfterMinutes = 30), example.copy(remindAfterMinutes = 10))
        )
    }

    @Test
    fun `raising a reminder is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(example.copy(remindAfterMinutes = 10), example.copy(remindAfterMinutes = 30))
        )
    }

    @Test
    fun `removing a reminder is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(example.copy(remindAfterMinutes = 20), example.copy(remindAfterMinutes = null))
        )
    }

    @Test
    fun `removing a reminder from an otherwise unchanged strict rule is not weakening`() {
        val before = example.copy(mode = "HARD_BLOCK", dailyLimitMinutes = 30, autoKickAfterMinutes = 20, remindAfterMinutes = 10)
        val after = example.copy(mode = "HARD_BLOCK", dailyLimitMinutes = 30, autoKickAfterMinutes = 20, remindAfterMinutes = null)

        assertFalse(RuleWeakening.isWeakening(before, after))
    }

    @Test
    fun `removing a reminder while raising the time kick is still weakening`() {
        // The kick axis still bites; the reminder is simply invisible to the check.
        val before = example.copy(autoKickAfterMinutes = 20, remindAfterMinutes = 10)
        val after = example.copy(autoKickAfterMinutes = 40, remindAfterMinutes = null)

        assertTrue(RuleWeakening.isWeakening(before, after))
    }

    // keepPassOnShortTrips (#110): turning it ON lets a waited-out pass survive a trip home, i.e.
    // removes friction, so it is a one-directional weakening axis (the mirror of tabVanish).

    @Test
    fun `turning keepPassOnShortTrips on is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(example.copy(keepPassOnShortTrips = false), example.copy(keepPassOnShortTrips = true))
        )
    }

    @Test
    fun `turning keepPassOnShortTrips off is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(example.copy(keepPassOnShortTrips = true), example.copy(keepPassOnShortTrips = false))
        )
    }

    @Test
    fun `leaving keepPassOnShortTrips unchanged is not weakening`() {
        assertFalse(RuleWeakening.isWeakening(example.copy(keepPassOnShortTrips = true), example.copy(keepPassOnShortTrips = true)))
        assertFalse(RuleWeakening.isWeakening(example.copy(keepPassOnShortTrips = false), example.copy(keepPassOnShortTrips = false)))
    }

    @Test
    fun `turning keepPassOnShortTrips on is weakening even while strengthening the delay`() {
        assertTrue(
            RuleWeakening.isWeakening(
                example.copy(delaySeconds = 15, keepPassOnShortTrips = false),
                example.copy(delaySeconds = 60, keepPassOnShortTrips = true)
            )
        )
    }

    // ── target (spec PR 4) ──

    private fun allApps(
        exceptPackages: String? = null,
        exceptGroupIds: String? = null,
        days: String? = null,
        start: Int? = null,
        end: Int? = null,
        mode: String = "HARD_BLOCK",
        enabled: Boolean = true,
        delaySeconds: Int = 15,
        extras: String? = null
    ) = aBlockRule(
        mode = mode,
        enabled = enabled,
        delaySeconds = delaySeconds,
        allApps = true,
        exceptPackages = exceptPackages,
        exceptGroupIds = exceptGroupIds,
        scheduleDays = days,
        scheduleStartMinute = start,
        scheduleEndMinute = end,
        extraScheduleWindows = extras
    )

    @Test
    fun `changing the target between every pair of kinds is weakening`() {
        val targets = listOf(
            example,
            example.copy(packageName = "com.other"),
            aGroupRule(1),
            aGroupRule(2),
            allApps()
        )
        for (old in targets) for (new in targets) {
            val same = old === new
            assertEquals("$old -> $new", !same, RuleWeakening.isWeakening(old, new))
        }
    }

    @Test
    fun `giving a targetless row a target is not weakening`() {
        val none = aBlockRule(mode = "DELAY")
        assertFalse(RuleWeakening.isWeakening(none, example))
        assertFalse(RuleWeakening.isWeakening(none, allApps()))
        assertTrue(RuleWeakening.isWeakening(example, none))
    }

    // ── All apps except lists ──

    @Test
    fun `adding an allowed app is weakening`() {
        assertTrue(RuleWeakening.isWeakening(allApps("com.a"), allApps("com.a,com.b")))
        assertTrue(RuleWeakening.isWeakening(allApps(), allApps("com.a")))
    }

    @Test
    fun `adding an allowed group is weakening`() {
        assertTrue(RuleWeakening.isWeakening(allApps(exceptGroupIds = "1"), allApps(exceptGroupIds = "1,2")))
        assertTrue(RuleWeakening.isWeakening(allApps(), allApps(exceptGroupIds = "3")))
    }

    @Test
    fun `swapping one allowed app for another is weakening`() {
        assertTrue(RuleWeakening.isWeakening(allApps("com.a"), allApps("com.b")))
    }

    @Test
    fun `removing or reordering allowed apps and groups is free`() {
        assertFalse(RuleWeakening.isWeakening(allApps("com.a,com.b"), allApps("com.a")))
        assertFalse(RuleWeakening.isWeakening(allApps("com.a,com.b"), allApps("com.b,com.a")))
        assertFalse(RuleWeakening.isWeakening(allApps("com.a"), allApps()))
        assertFalse(RuleWeakening.isWeakening(allApps(exceptGroupIds = "1,2"), allApps(exceptGroupIds = "2")))
        assertFalse(RuleWeakening.isWeakening(allApps(exceptGroupIds = "1,2"), allApps(exceptGroupIds = "2,1")))
        assertFalse(RuleWeakening.isWeakening(allApps(exceptGroupIds = "1"), allApps()))
    }

    @Test
    fun `adding an allowed app is weakening even while hardening the mode`() {
        assertTrue(
            RuleWeakening.isWeakening(allApps(mode = "DELAY"), allApps("com.a", mode = "HARD_BLOCK"))
        )
    }

    @Test
    fun `the existing axes apply to All apps rules`() {
        assertTrue(RuleWeakening.isWeakening(allApps(), allApps(enabled = false)))
        assertTrue(RuleWeakening.isWeakening(allApps(mode = "HARD_BLOCK"), allApps(mode = "DELAY")))
        assertTrue(RuleWeakening.isWeakening(allApps(mode = "DELAY", delaySeconds = 30), allApps(mode = "DELAY")))
        assertFalse(RuleWeakening.isWeakening(allApps(mode = "DELAY"), allApps(mode = "HARD_BLOCK")))
        assertFalse(RuleWeakening.isWeakening(allApps(), allApps()))
    }

    // ── All apps window (app and group rules follow the same axis, below) ──

    @Test
    fun `All the time to scheduled is weakening`() {
        assertTrue(RuleWeakening.isWeakening(allApps(), allApps(start = 9 * 60, end = 17 * 60)))
        assertTrue(RuleWeakening.isWeakening(allApps(), allApps(days = "1,2,3,4,5")))
    }

    @Test
    fun `scheduled to All the time is free`() {
        assertFalse(RuleWeakening.isWeakening(allApps(days = "1,2", start = 540, end = 1020), allApps()))
    }

    @Test
    fun `shortening the hours is weakening and lengthening them is free`() {
        assertTrue(RuleWeakening.isWeakening(allApps(start = 540, end = 1020), allApps(start = 600, end = 1020)))
        assertTrue(RuleWeakening.isWeakening(allApps(start = 540, end = 1020), allApps(start = 540, end = 1019)))
        assertFalse(RuleWeakening.isWeakening(allApps(start = 600, end = 1020), allApps(start = 540, end = 1080)))
    }

    @Test
    fun `dropping a day is weakening and adding one is free`() {
        assertTrue(RuleWeakening.isWeakening(allApps(days = "1,2,3"), allApps(days = "1,2")))
        assertFalse(RuleWeakening.isWeakening(allApps(days = "1,2"), allApps(days = "1,2,3")))
        // Reordered days are the same window.
        assertFalse(RuleWeakening.isWeakening(allApps(days = "3,1,2"), allApps(days = "1,2,3")))
    }

    @Test
    fun `an overnight window compares by the minutes it covers`() {
        // 22:00-06:00 every day contains 23:00-05:00, but not the other way round.
        assertTrue(RuleWeakening.isWeakening(allApps(start = 1320, end = 360), allApps(start = 1380, end = 300)))
        assertFalse(RuleWeakening.isWeakening(allApps(start = 1380, end = 300), allApps(start = 1320, end = 360)))
        // Overnight to all day on the same days only adds minutes.
        assertFalse(RuleWeakening.isWeakening(allApps(days = "5", start = 1320, end = 360), allApps(days = "5")))
    }

    @Test
    fun `moving the window to other hours of the same length is weakening`() {
        assertTrue(RuleWeakening.isWeakening(allApps(start = 540, end = 600), allApps(start = 600, end = 660)))
    }

    // ── several windows (#187): the week is the union of every window ──

    @Test
    fun `adding a window to an All apps rule is never weakening`() {
        val one = allApps(days = "1,2,3,4,5", start = 540, end = 960)
        assertFalse(RuleWeakening.isWeakening(one, one.copy(extraScheduleWindows = "6,7|600|720")))
        assertFalse(RuleWeakening.isWeakening(one, one.copy(extraScheduleWindows = "1,2,3,4,5|1200|1320;6,7|600|720")))
    }

    @Test
    fun `removing an All apps window that blocked minutes of its own is weakening`() {
        val two = allApps(days = "1,2,3,4,5", start = 540, end = 960, extras = "6,7|600|720")
        assertTrue(RuleWeakening.isWeakening(two, two.copy(extraScheduleWindows = null)))
    }

    @Test
    fun `removing an All apps window wholly covered by another is free`() {
        // Window 2 (10:00-12:00) sits inside window 1 (9:00-16:00) on the same days: no minute lost.
        val two = allApps(days = "1,2,3,4,5", start = 540, end = 960, extras = "1,2,3|600|720")
        assertFalse(RuleWeakening.isWeakening(two, two.copy(extraScheduleWindows = null)))
    }

    @Test
    fun `narrowing an extra All apps window is weakening, widening it is free`() {
        val two = allApps(days = "1,2,3,4,5", start = 540, end = 960, extras = "6,7|600|720")
        assertTrue(RuleWeakening.isWeakening(two, two.copy(extraScheduleWindows = "6,7|600|719")))
        assertTrue(RuleWeakening.isWeakening(two, two.copy(extraScheduleWindows = "6|600|720")))
        assertFalse(RuleWeakening.isWeakening(two, two.copy(extraScheduleWindows = "6,7|540|780")))
    }

    @Test
    fun `merging two All apps windows into one that covers both is free, splitting with a gap is not`() {
        val split = allApps(start = 540, end = 720, extras = "|720|960")
        val merged = allApps(start = 540, end = 960)
        assertFalse(RuleWeakening.isWeakening(split, merged))
        assertFalse(RuleWeakening.isWeakening(merged, split))
        assertTrue(RuleWeakening.isWeakening(merged, allApps(start = 540, end = 720, extras = "|780|960")))
    }

    @Test
    fun `a stale extras column on a non days-and-times All apps rule changes nothing`() {
        // Extras only count with window 1's times: an "All the time" rule with a leftover column is
        // still every minute, so dropping the column (or keeping it) is no change at all.
        val stale = allApps(extras = "6,7|600|720")
        assertFalse(RuleWeakening.isWeakening(stale, allApps()))
        assertFalse(RuleWeakening.isWeakening(allApps(), stale))
    }

    @Test
    fun `a group rule's extra windows are judged like an All apps rule's`() {
        val two = aGroupRule(1).copy(scheduleDays = "1,2,3,4,5", scheduleStartMinute = 540, scheduleEndMinute = 960, extraScheduleWindows = "6,7|600|720")
        assertTrue(RuleWeakening.isWeakening(two, two.copy(extraScheduleWindows = null)))
        assertTrue(RuleWeakening.isWeakening(two, two.copy(extraScheduleWindows = "6|600|601")))
        assertFalse(RuleWeakening.isWeakening(two, two.copy(extraScheduleWindows = "6,7|600|780")))
        assertFalse(RuleWeakening.isWeakening(two.copy(extraScheduleWindows = null), two))
    }

    @Test
    fun `extra windows keep the schedule kind days-and-times`() {
        // A rule with extra windows is still DAYS_TIMES: adding one is no kind change.
        val days = rule(scheduleDays = "1", scheduleStartMinute = 540, scheduleEndMinute = 600)
        val withExtras = days.copy(extraScheduleWindows = "2|540|600")
        assertFalse(RuleWeakening.isWeakening(days, withExtras))
        // Dropping it loses Tuesday's minutes, so it is weakening as a shorter window, not as a kind.
        assertTrue(RuleWeakening.isWeakening(withExtras, days))
        // Days-and-times (with extras) -> first-unlock is a kind change, as it is with one window.
        assertTrue(RuleWeakening.isWeakening(withExtras, withExtras.copy(firstUnlockMinutes = 30)))
    }

    /** #242: until 1.40.0 these edits were free (F6), so dropping today from a rule switched it off. */
    @Test
    fun `shortening a group or app rule's schedule is weakening`() {
        listOf(aGroupRule(1), example).forEach { always ->
            val hours = always.copy(scheduleDays = "1,2,3", scheduleStartMinute = 540, scheduleEndMinute = 1020)
            assertTrue("all the time to some hours", RuleWeakening.isWeakening(always, hours))
            assertTrue("a day dropped", RuleWeakening.isWeakening(hours, hours.copy(scheduleDays = "1,2")))
            assertTrue("starts later", RuleWeakening.isWeakening(hours, hours.copy(scheduleStartMinute = 600)))
            assertTrue("ends earlier", RuleWeakening.isWeakening(hours, hours.copy(scheduleEndMinute = 960)))
            assertTrue(
                "moved to other hours",
                RuleWeakening.isWeakening(hours, hours.copy(scheduleStartMinute = 1080, scheduleEndMinute = 1260))
            )
        }
    }

    @Test
    fun `lengthening a group or app rule's schedule, or leaving it alone, is free`() {
        listOf(aGroupRule(1), example).forEach { always ->
            val hours = always.copy(scheduleDays = "1,2,3", scheduleStartMinute = 540, scheduleEndMinute = 1020)
            assertFalse(RuleWeakening.isWeakening(hours, hours))
            assertFalse(RuleWeakening.isWeakening(hours, hours.copy(scheduleDays = "3,2,1,4")))
            assertFalse(RuleWeakening.isWeakening(hours, hours.copy(scheduleStartMinute = 480, scheduleEndMinute = 1080)))
            assertFalse(RuleWeakening.isWeakening(hours, always))
        }
    }

    // ── first-unlock schedule (spec 5.6) ──
    //
    // Two axes in one: within the first-unlock kind a SHORTER window is weakening, and any change
    // of schedule kind (first-unlock / days-and-times / all the time) is weakening in either
    // direction. Edits where neither side is a first-unlock rule are the window axis above.

    @Test
    fun `a longer first-unlock window is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                rule(firstUnlockMinutes = 30),
                rule(firstUnlockMinutes = 60)
            )
        )
    }

    @Test
    fun `a shorter first-unlock window is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(
                rule(firstUnlockMinutes = 60),
                rule(firstUnlockMinutes = 30)
            )
        )
    }

    @Test
    fun `adding a first-unlock window to an all-the-time rule is weakening`() {
        assertTrue(
            RuleWeakening.isWeakening(
                rule(firstUnlockMinutes = null),
                rule(firstUnlockMinutes = 15)
            )
        )
    }

    /**
     * The literal spec 5.6 reading: ANY change of schedule kind weakens, even this one. All the
     * time actually blocks more minutes than a 15-minute window does, but the rule has moved off
     * the first-unlock kind, so it challenges. Pinned here so nobody "fixes" it to free later
     * without changing the spec first.
     */
    @Test
    fun `taking a day off a first-unlock rule is weakening, adding one is free`() {
        // The days pick which logical days the window opens on, so dropping today ends a running
        // window with no challenge (review, spec 5.6).
        assertTrue(
            "dropping Friday from a Mon-Fri window",
            RuleWeakening.isWeakening(
                rule(firstUnlockMinutes = 30, scheduleDays = "1,2,3,4,5"),
                rule(firstUnlockMinutes = 30, scheduleDays = "1,2,3,4")
            )
        )
        assertFalse(
            "adding a day only blocks more",
            RuleWeakening.isWeakening(
                rule(firstUnlockMinutes = 30, scheduleDays = "1,2,3,4"),
                rule(firstUnlockMinutes = 30, scheduleDays = "1,2,3,4,5")
            )
        )
        assertTrue(
            "every day to one day",
            RuleWeakening.isWeakening(
                rule(firstUnlockMinutes = 30, scheduleDays = null),
                rule(firstUnlockMinutes = 30, scheduleDays = "1")
            )
        )
        assertFalse(
            "one day to every day",
            RuleWeakening.isWeakening(
                rule(firstUnlockMinutes = 30, scheduleDays = "1"),
                rule(firstUnlockMinutes = 30, scheduleDays = null)
            )
        )
    }

    @Test
    fun `a first-unlock window to all the time is weakening under the literal schedule-kind reading`() {
        assertTrue(
            RuleWeakening.isWeakening(
                rule(firstUnlockMinutes = 15),
                rule(firstUnlockMinutes = null)
            )
        )
    }

    @Test
    fun `an unchanged first-unlock window is not weakening`() {
        assertFalse(
            RuleWeakening.isWeakening(
                rule(firstUnlockMinutes = 15),
                rule(firstUnlockMinutes = 15)
            )
        )
    }

    @Test
    fun `a first-unlock schedule to days and times is weakening`() {
        val old = rule(firstUnlockMinutes = 15)
        val new = rule(scheduleStartMinute = 540, scheduleEndMinute = 600)
        assertTrue(RuleWeakening.isWeakening(old, new))
    }

    /**
     * Existing convention: [RuleWeakening] compares the two versions without looking at `enabled`
     * (disabling is its own axis, and enabling is free). A disabled -> disabled edit therefore
     * still answers the minutes question the same way.
     */
    @Test
    fun `a disabled to disabled first-unlock edit follows the same minutes axis`() {
        assertFalse(
            RuleWeakening.isWeakening(
                rule(enabled = false, firstUnlockMinutes = 30),
                rule(enabled = false, firstUnlockMinutes = 60)
            )
        )
        assertTrue(
            RuleWeakening.isWeakening(
                rule(enabled = false, firstUnlockMinutes = 60),
                rule(enabled = false, firstUnlockMinutes = 30)
            )
        )
    }
}
