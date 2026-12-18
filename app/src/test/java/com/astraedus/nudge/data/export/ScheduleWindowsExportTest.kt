package com.astraedus.nudge.data.export

import com.astraedus.nudge.data.db.entity.BlockRule
import com.astraedus.nudge.domain.model.ScheduleWindow
import com.astraedus.nudge.testing.aBlockRule
import com.astraedus.nudge.testing.aGroupMember
import com.astraedus.nudge.testing.anAppGroup
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L4. The backup format for a rule's extra days-and-times windows (#187): an optional
 * `extraScheduleWindows` array on the rule's entry, written only when the rule has one, read fail-soft
 * through the same validation and cap as the editor. Window 1 stays in the rule's own three keys, so
 * an older Nudge (which reads entries by known key) restores the rule with window 1 only.
 */
class ScheduleWindowsExportTest {

    private val exporter = RuleExporter()
    private val social = anAppGroup(id = 2, name = "Social")
    private val members = mapOf(2L to listOf(aGroupMember(2, "com.insta")))

    private val weekdays = listOf(1, 2, 3, 4, 5)

    private val groupRule = aBlockRule(
        id = 11, groupId = 2, mode = "HARD_BLOCK",
        scheduleDays = "1,2,3,4,5", scheduleStartMinute = 540, scheduleEndMinute = 960,
        extraScheduleWindows = "1,2,3,4,5|1200|1320;6,7|600|720"
    )
    private val allAppsRule = aBlockRule(
        id = 12, mode = "HARD_BLOCK", allApps = true,
        scheduleStartMinute = 1320, scheduleEndMinute = 360,
        extraScheduleWindows = "|720|780"
    )

    private fun export(vararg rules: BlockRule): JSONObject =
        JSONObject(exporter.exportRules(rules.toList(), listOf(social), members))

    @Test
    fun `a group rule's windows round-trip through rules, and an All apps rule's through extendedRules`() {
        val root = export(groupRule, allAppsRule)

        val group = root.getJSONArray("rules").getJSONObject(0).getJSONArray("extraScheduleWindows")
        assertEquals(2, group.length())
        assertEquals("1,2,3,4,5", group.getJSONObject(0).getString("scheduleDays"))
        assertEquals(1200, group.getJSONObject(0).getInt("scheduleStartMinute"))
        assertEquals(1320, group.getJSONObject(0).getInt("scheduleEndMinute"))
        val allApps = root.getJSONArray("extendedRules").getJSONObject(0).getJSONArray("extraScheduleWindows")
        assertTrue("every day is null days", allApps.getJSONObject(0).isNull("scheduleDays"))

        val parsed = exporter.importRules(root.toString()).rules
        assertEquals(
            listOf(ScheduleWindow(weekdays, 1200, 1320), ScheduleWindow(listOf(6, 7), 600, 720)),
            parsed.single { it.groupName == "Social" }.extraScheduleWindows
        )
        assertEquals(listOf(ScheduleWindow(null, 720, 780)), parsed.single { it.allApps }.extraScheduleWindows)
    }

    @Test
    fun `window 1 keeps its own keys, so an older reader restores window 1 unchanged`() {
        val entry = export(groupRule).getJSONArray("rules").getJSONObject(0)
        assertEquals("1,2,3,4,5", entry.getString("scheduleDays"))
        assertEquals(540, entry.getInt("scheduleStartMinute"))
        assertEquals(960, entry.getInt("scheduleEndMinute"))
        // What an older Nudge sees: the same entry without the key it does not know.
        entry.remove("extraScheduleWindows")
        val old = exporter.importRules(JSONObject().put("version", 1).put("rules", JSONArray().put(entry)).toString())
        val rule = old.rules.single()
        assertEquals(listOf(540, 960), listOf(rule.scheduleStartMinute, rule.scheduleEndMinute))
        assertTrue(rule.extraScheduleWindows.isEmpty())
    }

    @Test
    fun `a one-window rule's entry has no new key and is the same as before`() {
        val oneWindow = groupRule.copy(extraScheduleWindows = null)
        val entry = export(oneWindow).getJSONArray("rules").getJSONObject(0)
        assertFalse(entry.has("extraScheduleWindows"))
        // A stale column on a rule of another kind is not carried either.
        val allTime = groupRule.copy(scheduleDays = null, scheduleStartMinute = null, scheduleEndMinute = null)
        val firstUnlock = groupRule.copy(firstUnlockMinutes = 30)
        assertFalse(export(allTime).getJSONArray("rules").getJSONObject(0).has("extraScheduleWindows"))
        // A first-unlock rule rides in extendedRules.
        assertFalse(export(firstUnlock).getJSONArray("extendedRules").getJSONObject(0).has("extraScheduleWindows"))
    }

    @Test
    fun `a backup written before the field imports with no extra windows`() {
        val json = """{"version": 1, "rules": [{"groupName": "Social", "mode": "HARD_BLOCK",
            "scheduleDays": "1,2", "scheduleStartMinute": 540, "scheduleEndMinute": 600}]}"""
        val result = exporter.importRules(json)
        assertNull(result.error)
        assertTrue(result.rules.single().extraScheduleWindows.isEmpty())
    }

    @Test
    fun `malformed windows are dropped one by one, the rule is kept, and the cap applies`() {
        val json = """{"version": 1, "rules": [{"groupName": "Social", "mode": "HARD_BLOCK",
            "scheduleStartMinute": 540, "scheduleEndMinute": 600,
            "extraScheduleWindows": [
                "not an object",
                {"scheduleStartMinute": 60},
                {"scheduleStartMinute": "60", "scheduleEndMinute": 120},
                {"scheduleStartMinute": 60, "scheduleEndMinute": 1440},
                {"scheduleDays": "8", "scheduleStartMinute": 60, "scheduleEndMinute": 120},
                {"scheduleDays": "x", "scheduleStartMinute": 60, "scheduleEndMinute": 120},
                {"scheduleDays": 3, "scheduleStartMinute": 60, "scheduleEndMinute": 120},
                {"scheduleDays": "7,6,6", "scheduleStartMinute": 60, "scheduleEndMinute": 120},
                {"scheduleDays": null, "scheduleStartMinute": 700, "scheduleEndMinute": 760},
                {"scheduleDays": "", "scheduleStartMinute": 800, "scheduleEndMinute": 860},
                {"scheduleDays": "1", "scheduleStartMinute": 900, "scheduleEndMinute": 960}
            ]}]}"""
        val result = exporter.importRules(json)
        assertNull(result.error)
        assertEquals(0, result.invalidCount)
        assertEquals(
            listOf(ScheduleWindow(listOf(6, 7), 60, 120), ScheduleWindow(null, 700, 760), ScheduleWindow(null, 800, 860)),
            result.rules.single().extraScheduleWindows
        )
        // Not an array at all: no windows, the rule still imports.
        val notArray = exporter.importRules(
            """{"version": 1, "rules": [{"groupName": "Social", "mode": "HARD_BLOCK",
            "scheduleStartMinute": 540, "scheduleEndMinute": 600, "extraScheduleWindows": "6|0|60"}]}"""
        )
        assertTrue(notArray.rules.single().extraScheduleWindows.isEmpty())
    }
}
