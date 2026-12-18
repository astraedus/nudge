package com.astraedus.nudge.data.export

import com.astraedus.nudge.data.db.entity.AppGroup
import com.astraedus.nudge.data.db.entity.AppGroupMember
import com.astraedus.nudge.data.db.entity.BlockRule
import com.astraedus.nudge.data.db.entity.UsageEvent
import com.astraedus.nudge.domain.ContentFilterAllowlist
import com.astraedus.nudge.domain.ContentFilterUserList
import com.astraedus.nudge.data.repository.definition
import com.astraedus.nudge.domain.groups.GroupMembershipResolver
import com.astraedus.nudge.domain.groups.OFFERED_CATEGORIES
import com.astraedus.nudge.domain.lock.StrictModeChallenge
import com.astraedus.nudge.domain.nudge.PhoneNudge
import com.astraedus.nudge.domain.packages.AppCategory
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.model.ExceptCsv
import com.astraedus.nudge.domain.model.RuleTarget
import com.astraedus.nudge.domain.model.ScheduleWindow
import com.astraedus.nudge.domain.model.ScheduleWindows
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class ImportResult(
    /**
     * Every readable rule in the file: the `rules` array, then the `extendedRules` array (whose
     * entries have [ExportedRule.allApps] or [ExportedRule.firstUnlockMinutes] set). One list, so
     * every count the user is shown covers both.
     */
    val rules: List<ExportedRule>,
    val groups: List<ExportedGroup>,
    val version: Int,
    val error: String? = null,
    /**
     * Entries (rules or groups) in the file that could not be parsed and were skipped. Every other
     * entry still imports -- see [RuleExporter.importRules].
     */
    val invalidCount: Int = 0,
    /**
     * Human-readable reason per skipped entry, in file order ("Rule 3: ..."). Capped -- these are
     * for display, so [invalidCount] is the authoritative total, not `invalidReasons.size`.
     */
    val invalidReasons: List<String> = emptyList(),
    /**
     * Usage history carried by the file. Empty for a rules-only export (every file written before
     * this existed, and every file written by an older Nudge).
     */
    val history: List<ExportedHistoryEvent> = emptyList(),
    /**
     * History entries that could not be read. Counted SEPARATELY from [invalidCount] because they
     * are a different kind of loss to the user: a dropped rule stops protecting them, a dropped
     * history row only dents a statistic. Merging the two would let a corrupt history array read as
     * "20 of your rules could not be imported".
     */
    val invalidHistoryCount: Int = 0,
    /** Reason per skipped history entry ("History event 3: ..."), capped like [invalidReasons]. */
    val invalidHistoryReasons: List<String> = emptyList(),
    /**
     * App settings carried by the file, or null when it carries none (every backup written before
     * settings existed, and any file whose `settings` object was empty).
     */
    val settings: ExportedSettings? = null,
    /**
     * Individual settings that could not be read and were left out. Counted separately again, for
     * the same reason history is: dropping one setting is not dropping a rule, and must not read
     * like one.
     */
    val invalidSettingsCount: Int = 0,
    /** Reason per skipped setting (`Setting "contentFilterMode": ...`), capped like [invalidReasons]. */
    val invalidSettingsReasons: List<String> = emptyList()
)

@Singleton
class RuleExporter @Inject constructor() {

    companion object {
        private const val CURRENT_VERSION = 1

        /** Cap on how many per-entry reasons an error message quotes, so it stays readable. */
        private const val MAX_REPORTED_REASONS = 3

        /**
         * Cap on how many reasons are retained at all. [ImportResult.invalidCount] still counts
         * every skip; only the explanatory strings are bounded, so a pathological file cannot make
         * the reason list grow with its own entry count.
         */
        private const val MAX_COLLECTED_REASONS = 20

        /**
         * Accepted values for a rule's `mode` on import, derived from [BlockMode] rather than
         * hand-listed. A hardcoded list silently goes stale the moment a mode is added: BlockMode.NONE
         * shipped without updating it, and because [parseRule] throws inside an eager map over the
         * whole array, ONE unrecognized rule aborted the ENTIRE import -- every rule and every group
         * lost, on the app's only backup mechanism. Deriving it means that class of bug cannot recur.
         */
        private val VALID_MODES: Set<String> = BlockMode.entries.mapTo(mutableSetOf()) { it.name }

        /** Rough per-entry size, used only to pre-size the output buffer. */
        private const val ESTIMATED_HISTORY_ENTRY_CHARS = 120

        /**
         * The minutes in a day, as the upper bound for `dayStartMinute` on import. An out-of-range
         * value is skipped rather than clamped: the runtime clamps a corrupt preference on the
         * event path, but a FILE is user input and a silently clamped day start would reorganise
         * the user's first-unlock windows under a number they never chose.
         */
        private const val MINUTES_PER_DAY = 24 * 60
    }

    /**
     * Exports rules, groups and usage [history] to a JSON string.
     *
     * Rules and groups stay pretty-printed (a backup a human can read and hand-edit was the point);
     * the history array is written COMPACTLY, one object per line-less entry, because it is machine
     * data whose row count is unbounded -- pretty-printing tens of thousands of events would inflate
     * the file several-fold for nobody's benefit. See [serializeToJson].
     */
    fun exportRules(
        rules: List<BlockRule>,
        groups: List<AppGroup>,
        groupMembers: Map<Long, List<AppGroupMember>>,
        history: List<UsageEvent> = emptyList(),
        settings: ExportedSettings? = null,
        installed: Map<String, AppCategory> = emptyMap(),
        essentials: Set<String> = emptySet(),
        browsers: Set<String> = emptySet()
    ): String {
        val groupIdToName = groups.associateBy({ it.id }, { it.name })

        // An All apps rule goes to `extendedRules`, never `rules` (spec 5.8): an older Nudge would
        // import it from `rules` as a rule with no target. Decided by the engine's own reading of
        // the row, so a corrupt row that also names an app is exported as the app rule it acts as.
        //
        // A first-unlock rule goes there too, whatever its target (spec 5.8). An older Nudge does
        // not know `firstUnlockMinutes`, so from `rules` it would import the rule with no window at
        // all -- always on, the opposite of the "for a few minutes after you unlock" window the
        // user wrote. In `extendedRules` that Nudge skips it and restores everything else, so the
        // user loses one rule on that phone rather than gaining a lock that never ends.
        val (extendedRules, targetedRules) = rules.partition { rule ->
            rule.firstUnlockMinutes != null || isAllAppsRule(rule)
        }

        val export = NudgeExport(
            rules = targetedRules.map { exportedRule(it, groupIdToName) },
            groups = groups.map { group ->
                val definition = group.definition(groupMembers[group.id].orEmpty())
                ExportedGroup(
                    name = group.name,
                    members = GroupMembershipResolver.membersOf(definition, installed, essentials, browsers).toList(),
                    categories = OFFERED_CATEGORIES.filter { it in definition.categories }.map { it.name },
                    includes = definition.includes.toList(),
                    excluded = definition.excludes.toList(),
                    hasDefinition = true
                )
            },
            extendedRules = extendedRules.map { rule ->
                if (isAllAppsRule(rule)) {
                    exportedRule(rule, groupIdToName).copy(
                        packageName = null,
                        groupName = null,
                        allApps = true,
                        exceptPackages = ExceptCsv.packages(rule.exceptPackages).toList(),
                        // A stale id (its group deleted) has no name and allows nothing: dropped.
                        exceptGroups = ExceptCsv.groupIds(rule.exceptGroupIds).mapNotNull { groupIdToName[it] }
                    )
                } else {
                    // A first-unlock app or group rule: it names its target normally. Only the
                    // window makes it extended.
                    exportedRule(rule, groupIdToName)
                }
            },
            history = history.map(HistoryMerge::toExported),
            settings = settings?.takeIf { !it.isEmpty }
        )

        return serializeToJson(export)
    }

    /** The engine's own reading, so export and evaluation can never disagree about the target. */
    private fun isAllAppsRule(rule: BlockRule): Boolean =
        RuleTarget.of(rule.packageName, rule.groupId, rule.allApps, emptySet(), emptySet()) is RuleTarget.AllApps

    private fun exportedRule(rule: BlockRule, groupIdToName: Map<Long, String>): ExportedRule =
        ExportedRule(
            packageName = rule.packageName,
            groupName = rule.groupId?.let { groupIdToName[it] },
            mode = rule.mode,
            delaySeconds = rule.delaySeconds,
            dailyLimitMinutes = rule.dailyLimitMinutes,
            enabled = rule.enabled,
            scheduleDays = rule.scheduleDays,
            scheduleStartMinute = rule.scheduleStartMinute,
            scheduleEndMinute = rule.scheduleEndMinute,
            inAppFeatures = rule.inAppFeatures,
            grayscale = rule.grayscale,
            showCounter = rule.showCounter,
            autoKickAfter = rule.autoKickAfter,
            showTimeRemaining = rule.showTimeRemaining,
            autoKickCooldownSeconds = rule.autoKickCooldownSeconds,
            webDomains = rule.webDomains,
            autoKickAfterMinutes = rule.autoKickAfterMinutes,
            remindAfterMinutes = rule.remindAfterMinutes,
            webBlockMode = rule.webBlockMode,
            tabVanish = rule.tabVanish,
            followingSteer = rule.followingSteer,
            keepPassOnShortTrips = rule.keepPassOnShortTrips,
            firstUnlockMinutes = rule.firstUnlockMinutes,
            // Only windows that count: a stale column on a rule of another kind is not carried.
            extraScheduleWindows = ScheduleWindows.effective(
                rule.extraScheduleWindows, rule.firstUnlockMinutes, rule.scheduleStartMinute, rule.scheduleEndMinute
            )
        )

    /**
     * Parses and validates a JSON string into an ImportResult.
     *
     * Entry-level failures are ISOLATED: a rule or group that cannot be parsed is skipped and
     * counted in [ImportResult.invalidCount], and every other entry still imports. Export/import is
     * the app's only backup path, so one bad entry must never cost the user the whole file (the
     * original eager `map` threw out of the loop and the catch returned an empty list -- issue #20).
     *
     * ENVELOPE-level failures still fail loudly via [ImportResult.error]: not JSON, a bad version,
     * a `rules`/`groups`/`history` key that is present but is not an array, or a file in which
     * literally nothing was importable. "Imported 0 rules" is never reported as a success.
     *
     * UNKNOWN top-level keys are ignored, and always have been -- only `version`, `rules`, `groups`
     * and now `history`, `settings` and `extendedRules` are read by name. That is precisely why
     * history (and later `extendedRules`) could be added at envelope version 1: an older Nudge
     * skips it, where a version bump would have made it reject the file outright and lose the user
     * their rules too.
     */
    fun importRules(json: String): ImportResult {
        return try {
            val root = JSONObject(json)

            val version = root.optInt("version", 0)
            if (version < 1) {
                return ImportResult(
                    rules = emptyList(),
                    groups = emptyList(),
                    version = 0,
                    error = "Invalid or missing version field"
                )
            }
            if (version > CURRENT_VERSION) {
                return ImportResult(
                    rules = emptyList(),
                    groups = emptyList(),
                    version = version,
                    error = "Export version $version is newer than supported ($CURRENT_VERSION). Please update the app."
                )
            }

            // Count every skip but retain only the first few reasons: the reason list is driven by
            // file content, and a wrong-file pick (a big JSON of anything else) must not turn into
            // a million strings on a 3GB device.
            var invalidCount = 0
            val reasons = mutableListOf<String>()
            val onSkip: (String) -> Unit = { reason ->
                invalidCount++
                if (reasons.size < MAX_COLLECTED_REASONS) reasons.add(reason)
            }

            // History skips are tallied on their own counter: losing a rule and losing a statistic
            // are not the same event, and the UI reports them as separate lines.
            var invalidHistoryCount = 0
            val historyReasons = mutableListOf<String>()
            val onHistorySkip: (String) -> Unit = { reason ->
                invalidHistoryCount++
                if (historyReasons.size < MAX_COLLECTED_REASONS) historyReasons.add(reason)
            }

            // Settings skips get their own counter for the same reason history does: losing one
            // toggle out of a backup is not losing a rule, and must not be reported as one.
            var invalidSettingsCount = 0
            val settingsReasons = mutableListOf<String>()
            val onSettingSkip: (String) -> Unit = { reason ->
                invalidSettingsCount++
                if (settingsReasons.size < MAX_COLLECTED_REASONS) settingsReasons.add(reason)
            }

            val rules = parseEach(root.arrayOrEmpty("rules"), "Rule", onSkip, ::parseRule) +
                parseEach(root.arrayOrEmpty("extendedRules"), "Extended rule", onSkip, ::parseExtendedRule)
            val groups = parseEach(root.arrayOrEmpty("groups"), "Group", onSkip, ::parseGroup)
            val history = parseEach(
                root.arrayOrEmpty("history"),
                "History event",
                onHistorySkip,
                ::parseHistoryEvent
            )
            val settings = parseSettings(root.objectOrNull("settings"), onSettingSkip)

            // Nothing survived. Skipping every entry is not a successful import of zero rules --
            // report it as a failure so the user sees why instead of a silent "Imported: 0".
            // History and settings count as something surviving: a file whose rules are all
            // unreadable but whose history or settings restore cleanly still did something.
            val nothingImportable =
                rules.isEmpty() && groups.isEmpty() && history.isEmpty() && settings == null
            val totalInvalid = invalidCount + invalidHistoryCount + invalidSettingsCount
            val error = if (nothingImportable && totalInvalid > 0) {
                allInvalidMessage(totalInvalid, reasons + historyReasons + settingsReasons)
            } else {
                null
            }

            // Everything is empty/null whenever `error` is set, so they need no special-casing.
            ImportResult(
                rules = rules,
                groups = groups,
                version = version,
                error = error,
                invalidCount = invalidCount,
                invalidReasons = reasons,
                history = history,
                invalidHistoryCount = invalidHistoryCount,
                invalidHistoryReasons = historyReasons,
                settings = settings,
                invalidSettingsCount = invalidSettingsCount,
                invalidSettingsReasons = settingsReasons
            )
        } catch (e: JSONException) {
            ImportResult(
                rules = emptyList(),
                groups = emptyList(),
                version = 0,
                error = "Invalid JSON format: ${e.message}"
            )
        } catch (e: IllegalArgumentException) {
            ImportResult(
                rules = emptyList(),
                groups = emptyList(),
                version = 0,
                error = "Invalid data: ${e.message}"
            )
        }
    }

    private fun serializeToJson(export: NudgeExport): String {
        val root = JSONObject()
        root.put("version", export.version)
        root.put("exportedAt", export.exportedAt)

        val rulesArray = JSONArray()
        export.rules.forEach { rulesArray.put(ruleJson(it)) }
        root.put("rules", rulesArray)

        val groupsArray = JSONArray()
        export.groups.forEach { group ->
            val obj = JSONObject()
            obj.put("name", group.name)
            val membersArr = JSONArray()
            group.members.forEach { membersArr.put(it) }
            obj.put("members", membersArr)
            if (group.hasDefinition) {
                obj.put("categories", JSONArray(group.categories))
                obj.put("includes", JSONArray(group.includes))
                obj.put("excluded", JSONArray(group.excluded))
            }
            groupsArray.put(obj)
        }
        root.put("groups", groupsArray)

        if (export.extendedRules.isNotEmpty()) {
            val extendedArray = JSONArray()
            export.extendedRules.forEach { rule ->
                val obj = ruleJson(rule)
                    .put("allApps", rule.allApps)
                    .put("exceptPackages", JSONArray(rule.exceptPackages))
                    .put("exceptGroups", JSONArray(rule.exceptGroups))
                // Written only when set, never as JSON null: absent is the format's word for "not
                // carried" (see [ExportedSettings]). `armedAt` is deliberately NOT written -- it is
                // this phone's clock, and the importing repository stamps its own on write.
                rule.firstUnlockMinutes?.let { obj.put("firstUnlockMinutes", it) }
                extendedArray.put(obj)
            }
            root.put("extendedRules", extendedArray)
        }

        export.settings?.let { root.put("settings", settingsJson(it)) }

        return spliceHistory(root.toString(2), export.history)
    }

    /** The fields every rule entry carries, in `rules` and `extendedRules` alike. */
    private fun ruleJson(rule: ExportedRule): JSONObject {
        val obj = JSONObject()
        obj.put("packageName", rule.packageName ?: JSONObject.NULL)
        obj.put("groupName", rule.groupName ?: JSONObject.NULL)
        obj.put("mode", rule.mode)
        obj.put("delaySeconds", rule.delaySeconds)
        obj.put("dailyLimitMinutes", rule.dailyLimitMinutes ?: JSONObject.NULL)
        obj.put("enabled", rule.enabled)
        obj.put("scheduleDays", rule.scheduleDays ?: JSONObject.NULL)
        obj.put("scheduleStartMinute", rule.scheduleStartMinute ?: JSONObject.NULL)
        obj.put("scheduleEndMinute", rule.scheduleEndMinute ?: JSONObject.NULL)
        obj.put("inAppFeatures", rule.inAppFeatures ?: JSONObject.NULL)
        obj.put("grayscale", rule.grayscale)
        obj.put("showCounter", rule.showCounter)
        obj.put("autoKickAfter", rule.autoKickAfter ?: JSONObject.NULL)
        obj.put("showTimeRemaining", rule.showTimeRemaining)
        obj.put("autoKickCooldownSeconds", rule.autoKickCooldownSeconds)
        obj.put("webDomains", rule.webDomains ?: JSONObject.NULL)
        obj.put("autoKickAfterMinutes", rule.autoKickAfterMinutes ?: JSONObject.NULL)
        obj.put("remindAfterMinutes", rule.remindAfterMinutes ?: JSONObject.NULL)
        obj.put("webBlockMode", rule.webBlockMode ?: JSONObject.NULL)
        obj.put("tabVanish", rule.tabVanish)
        obj.put("followingSteer", rule.followingSteer)
        obj.put("keepPassOnShortTrips", rule.keepPassOnShortTrips)
        // Written only when the rule has more than one window, so every one-window entry is
        // byte-for-byte what it was before #187.
        if (rule.extraScheduleWindows.isNotEmpty()) {
            obj.put("extraScheduleWindows", JSONArray(rule.extraScheduleWindows.map(::windowJson)))
        }
        return obj
    }

    /** One extra window, in the same three keys a rule uses for window 1. */
    private fun windowJson(window: ScheduleWindow): JSONObject = JSONObject()
        .put("scheduleDays", window.days?.joinToString(",") ?: JSONObject.NULL)
        .put("scheduleStartMinute", window.startMinute)
        .put("scheduleEndMinute", window.endMinute)

    /**
     * A rule entry's extra windows (#187), or none. Fails soft like the column: an entry that is not
     * a window (a missing or non-whole minute, a day that is not a number) is dropped on its own and
     * never fails the rule, whose window 1 is read as always. Then the same validation and cap the
     * editor writes through ([ScheduleWindows.sanitize]): minutes 0..1439, days 1..7, at most three.
     */
    private fun JSONObject.extraScheduleWindows(): List<ScheduleWindow> {
        val array = opt("extraScheduleWindows") as? JSONArray ?: return emptyList()
        val windows = (0 until array.length()).mapNotNull { index ->
            (array.opt(index) as? JSONObject)?.let(::windowOrNull)
        }
        return ScheduleWindows.sanitize(windows)
    }

    private fun windowOrNull(entry: JSONObject): ScheduleWindow? {
        val start = entry.opt("scheduleStartMinute") as? Int ?: return null
        val end = entry.opt("scheduleEndMinute") as? Int ?: return null
        val days = when (val text = entry.opt("scheduleDays")) {
            null, JSONObject.NULL -> null
            is String -> text.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                .map { it.toIntOrNull() ?: return null }
            else -> return null
        }
        return ScheduleWindow(days, start, end)
    }

    /**
     * Writes only the settings this file actually carries. A null field is OMITTED rather than
     * written as JSON null, because absent is the format's word for "not carried, leave the
     * importing device's own value alone" -- see [ExportedSettings].
     */
    private fun settingsJson(settings: ExportedSettings): JSONObject = JSONObject().apply {
        settings.contentFilterEnabled?.let { put("contentFilterEnabled", it) }
        settings.contentFilterMode?.let { put("contentFilterMode", it) }
        settings.contentFilterStrictKeywords?.let { put("contentFilterStrictKeywords", it) }
        settings.contentFilterAllowlist?.let { put("contentFilterAllowlist", JSONArray(it)) }
        settings.contentFilterBlocklist?.let { put("contentFilterBlocklist", JSONArray(it)) }
        settings.strictModeEnabled?.let { put("strictModeEnabled", it) }
        settings.strictModeChallengeLength?.let { put("strictModeChallengeLength", it) }
        settings.emergencyPassEnabled?.let { put("emergencyPassEnabled", it) }
        settings.bounceCheckInEnabled?.let { put("bounceCheckInEnabled", it) }
        settings.cameraOnBlockScreens?.let { put("cameraOnBlockScreens", it) }
        settings.phoneNudgeEnabled?.let { put("phoneNudgeEnabled", it) }
        settings.phoneNudgeThresholdMinutes?.let { put("phoneNudgeThresholdMinutes", it) }
        settings.phoneNudgePauseSeconds?.let { put("phoneNudgePauseSeconds", it) }
        settings.customDelayTitles?.let { put("customDelayTitles", it) }
        settings.customDelaySubtitles?.let { put("customDelaySubtitles", it) }
        settings.customHardBlockMessages?.let { put("customHardBlockMessages", it) }
        // The logical day's start, 0..1439 minutes from midnight. Written only when carried, like
        // every other setting here.
        settings.dayStartMinute?.let { put("dayStartMinute", it) }
    }

    /**
     * Appends the compact `history` array as the last member of an already pretty-printed envelope.
     *
     * org.json pretty-prints a whole document or none of it, and history must not be pretty-printed:
     * it is machine data with an unbounded row count (retention is not enforced anywhere), so four
     * lines and ~30 bytes of indentation per event would multiply a heavy user's backup several
     * times over. Rules and groups stay readable; history is one dense line.
     *
     * Splicing by the closing brace is index-of-'}' arithmetic rather than string parsing, and is
     * independent of member ORDER -- which matters, because Android's org.json preserves insertion
     * order while the desktop implementation the unit tests run against does not. The round-trip
     * tests are what prove the result is valid JSON.
     */
    private fun spliceHistory(pretty: String, history: List<ExportedHistoryEvent>): String {
        if (history.isEmpty()) return pretty
        val close = pretty.lastIndexOf('}')
        if (close < 0) return pretty // not an object; unreachable for an envelope we just built

        val body = pretty.substring(0, close).trimEnd()
        val separator = if (body.endsWith("{")) "" else ","
        return buildString(body.length + history.size * ESTIMATED_HISTORY_ENTRY_CHARS + 32) {
            append(body)
            append(separator)
            append("\n  \"history\": ")
            appendHistoryArray(history)
            append("\n}")
        }
    }

    /**
     * Writes `[{...},{...}]` straight into [this] instead of building a `JSONArray` of
     * `JSONObject`s first. One buffer, no intermediate object graph -- the difference between a
     * 50k-event export being a few MB of text and being a few MB of text plus 50k live objects on
     * a 3GB device. Every string still goes through [JSONObject.quote], so escaping is not
     * hand-rolled.
     */
    private fun StringBuilder.appendHistoryArray(history: List<ExportedHistoryEvent>) {
        append('[')
        history.forEachIndexed { index, event ->
            if (index > 0) append(',')
            append("{\"packageName\":").append(JSONObject.quote(event.packageName))
            append(",\"timestamp\":").append(event.timestamp)
            append(",\"wasBlocked\":").append(event.wasBlocked)
            append(",\"blockMode\":")
            append(event.blockMode?.let { JSONObject.quote(it) } ?: "null")
            append(",\"userChangedMind\":").append(event.userChangedMind)
            append('}')
        }
        append(']')
    }

    /**
     * Parses every element of [array] independently, collecting a reason into [skipped] for each
     * one that fails instead of aborting the whole array. Shared by rules and groups so the two can
     * never drift in how tolerant they are.
     */
    private fun <T> parseEach(
        array: JSONArray,
        label: String,
        onSkip: (String) -> Unit,
        parse: (JSONObject) -> T
    ): List<T> {
        val parsed = ArrayList<T>(array.length())
        for (i in 0 until array.length()) {
            try {
                parsed.add(parse(array.getJSONObject(i)))
            } catch (e: JSONException) {
                onSkip("$label ${i + 1}: ${e.skipReason()}")
            } catch (e: IllegalArgumentException) {
                onSkip("$label ${i + 1}: ${e.skipReason()}")
            }
        }
        return parsed
    }

    private fun Exception.skipReason(): String =
        message?.takeIf { it.isNotBlank() } ?: "could not be read"

    private fun allInvalidMessage(invalidCount: Int, reasons: List<String>): String {
        val shown = reasons.take(MAX_REPORTED_REASONS).joinToString("\n")
        val extra = invalidCount - MAX_REPORTED_REASONS
        val more = if (extra > 0) "\n...and $extra more" else ""
        return "No valid rules or groups found. All $invalidCount entries were invalid:\n$shown$more"
    }

    /**
     * A key that is absent or null means "none" (older exports omit `groups` entirely); a key that
     * is present but is NOT an array means the file is not a Nudge export, which must fail loudly
     * rather than quietly importing zero rules.
     */
    private fun JSONObject.arrayOrEmpty(key: String): JSONArray {
        if (!has(key) || isNull(key)) return JSONArray()
        return optJSONArray(key) ?: throw JSONException("\"$key\" must be an array")
    }

    /**
     * Same contract as [arrayOrEmpty], for an object-valued key: absent or null is legitimately
     * "none", present-but-wrong-shape means this is not a Nudge export and fails the envelope.
     *
     * Deliberately consistent with `rules`/`groups`/`history` rather than tolerant: a top-level key
     * of the wrong SHAPE is evidence about the whole file, not about one entry. Failures INSIDE the
     * object are a different matter and are isolated per key -- see [parseSettings].
     */
    private fun JSONObject.objectOrNull(key: String): JSONObject? {
        if (!has(key) || isNull(key)) return null
        return optJSONObject(key) ?: throw JSONException("\"$key\" must be an object")
    }

    /**
     * Reads the settings block, isolating each key.
     *
     * A key that is ABSENT stays null, which the importer reads as "this file does not carry that
     * setting" and leaves the device's own value alone. A key that is PRESENT but unreadable (wrong
     * type, unknown block mode, an out-of-range challenge length) is skipped with a reason and the
     * other eight still apply -- one bad toggle must not cost the user their custom block messages,
     * let alone the rules in the same file (issue #20's failure shape, one level down).
     *
     * Returns null when the file carried no settings object at all, or when it carried one that
     * yielded nothing usable -- both mean "do not touch this device's settings".
     */
    private fun parseSettings(obj: JSONObject?, onSkip: (String) -> Unit): ExportedSettings? {
        if (obj == null) return null
        val settings = ExportedSettings(
            contentFilterEnabled = obj.setting("contentFilterEnabled", onSkip) { booleanValue(it) },
            contentFilterMode = obj.setting("contentFilterMode", onSkip) { key ->
                stringValue(key).also { mode ->
                    require(mode in VALID_MODES) { "unknown block mode: $mode" }
                }
            },
            contentFilterStrictKeywords =
                obj.setting("contentFilterStrictKeywords", onSkip) { booleanValue(it) },
            contentFilterAllowlist =
                obj.setting("contentFilterAllowlist", onSkip) { entryListValue(it, onSkip) },
            contentFilterBlocklist =
                obj.setting("contentFilterBlocklist", onSkip) { entryListValue(it, onSkip) },
            strictModeEnabled = obj.setting("strictModeEnabled", onSkip) { booleanValue(it) },
            strictModeChallengeLength = obj.setting("strictModeChallengeLength", onSkip) { key ->
                intValue(key).also { length ->
                    // A file must not be able to install a challenge nobody can finish typing.
                    // That is a permanent lockout, not a commitment lock, and it would break the
                    // Strict Mode safety invariant that the challenge is ALWAYS solvable -- on a
                    // path where the value never passed through the app's own difficulty picker.
                    require(length in 1..StrictModeChallenge.MAX_LENGTH) {
                        "challenge length $length is outside 1..${StrictModeChallenge.MAX_LENGTH}"
                    }
                }
            },
            emergencyPassEnabled = obj.setting("emergencyPassEnabled", onSkip) { booleanValue(it) },
            bounceCheckInEnabled = obj.setting("bounceCheckInEnabled", onSkip) { booleanValue(it) },
            cameraOnBlockScreens = obj.setting("cameraOnBlockScreens", onSkip) { booleanValue(it) },
            phoneNudgeEnabled = obj.setting("phoneNudgeEnabled", onSkip) { booleanValue(it) },
            phoneNudgeThresholdMinutes =
                obj.setting("phoneNudgeThresholdMinutes", onSkip) { key ->
                    intValue(key).also { minutes ->
                        require(minutes in PhoneNudge.MIN_THRESHOLD_MINUTES..PhoneNudge.MAX_THRESHOLD_MINUTES) {
                            "phone nudge threshold $minutes is outside " +
                                "${PhoneNudge.MIN_THRESHOLD_MINUTES}..${PhoneNudge.MAX_THRESHOLD_MINUTES}"
                        }
                    }
                },
            phoneNudgePauseSeconds = obj.setting("phoneNudgePauseSeconds", onSkip) { key ->
                intValue(key).also { seconds ->
                    require(seconds in PhoneNudge.MIN_PAUSE_SECONDS..PhoneNudge.MAX_PAUSE_SECONDS) {
                        "phone nudge pause $seconds is outside " +
                            "${PhoneNudge.MIN_PAUSE_SECONDS}..${PhoneNudge.MAX_PAUSE_SECONDS}"
                    }
                }
            },
            customDelayTitles = obj.setting("customDelayTitles", onSkip) { stringValue(it) },
            customDelaySubtitles = obj.setting("customDelaySubtitles", onSkip) { stringValue(it) },
            customHardBlockMessages =
                obj.setting("customHardBlockMessages", onSkip) { stringValue(it) },
            dayStartMinute = obj.setting("dayStartMinute", onSkip) { key ->
                val minute = intValue(key)
                // `intValue` truncates a fractional Number, which is harmless for a length but
                // not for a clock time: 12.5 would silently become 12:00 and move the user's
                // logical day. Refuse it instead -- the brief treats a non-int as a skipped key.
                require((opt(key) as? Number)?.toDouble() == minute.toDouble()) {
                    "is not a whole number of minutes"
                }
                // 0..1439 is a real minute of a day. Anything else would be clamped at runtime,
                // so importing it would silently reorganise the user's logical day around a
                // number the file does not really describe.
                require(minute in 0 until MINUTES_PER_DAY) {
                    "day start $minute is outside 0..${MINUTES_PER_DAY - 1}"
                }
                minute
            }
        )
        return settings.takeIf { !it.isEmpty }
    }

    /**
     * Reads one setting, or null when it is absent or unreadable. [read] throws the same two
     * exception types the entry parsers throw, and they are caught here so a single bad key is a
     * skip rather than the end of the settings block.
     */
    private fun <T> JSONObject.setting(
        key: String,
        onSkip: (String) -> Unit,
        read: JSONObject.(String) -> T
    ): T? {
        if (!has(key) || isNull(key)) return null
        return try {
            read(key)
        } catch (e: JSONException) {
            onSkip("Setting \"$key\": ${e.skipReason()}")
            null
        } catch (e: IllegalArgumentException) {
            onSkip("Setting \"$key\": ${e.skipReason()}")
            null
        }
    }

    /**
     * One entry of `rules`: an app rule or a group rule, exactly one of the two. An entry naming
     * neither (or both) is skipped with a reason: it used to import as a row with no target, which
     * blocks nothing and can not be edited, and the repository now refuses to write one. Any
     * `allApps` or `firstUnlockMinutes` key here is ignored (see [ExportedRule.allApps] and
     * [ExportedRule.firstUnlockMinutes]): those shapes live only in `extendedRules`, so a
     * hand-edited key can not turn an ordinary rule into a lock on everything or give it a window.
     */
    private fun parseRule(obj: JSONObject): ExportedRule {
        val rule = parseRuleFields(obj)
        require(rule.packageName != null || rule.groupName != null) { "Names no app and no group" }
        require(rule.packageName == null || rule.groupName == null) { "Names both an app and a group" }
        return rule
    }

    /**
     * One entry of `extendedRules`: an All apps rule or a first-unlock rule (spec 5.8).
     *
     * An All apps entry must name no app and no group, exactly as before. A first-unlock entry may
     * name an app OR a group -- that is the new shape -- and must carry a positive
     * `firstUnlockMinutes`. An entry that is neither was written by a newer Nudge for a rule kind
     * this build does not know, and is skipped with a reason rather than imported without the part
     * that made it extended.
     *
     * Unreadable or blank entries in the except lists are dropped rather than failing the rule: a
     * shorter except list only blocks more, while losing the rule would block less.
     */
    private fun parseExtendedRule(obj: JSONObject): ExportedRule {
        val rule = parseRuleFields(obj)
        val firstUnlockMinutes = obj.firstUnlockMinutesValue()
        val allApps = obj.opt("allApps") == true

        if (allApps) {
            require(rule.packageName == null && rule.groupName == null) {
                "Names an app or a group as well as all apps"
            }
        } else {
            require(firstUnlockMinutes != null) { "Needs a newer version of Nudge" }
            // Same invariant `rules` enforces: exactly one target. A row naming both would be
            // refused by the repository on write, and a row naming NEITHER would be written as a
            // rule that targets nothing, which the repository now refuses too.
            require(rule.packageName != null || rule.groupName != null) {
                "Names no app and no group"
            }
            require(rule.packageName == null || rule.groupName == null) {
                "Names both an app and a group"
            }
        }

        return rule.copy(
            allApps = allApps,
            exceptPackages = obj.textList("exceptPackages"),
            exceptGroups = obj.textList("exceptGroups"),
            firstUnlockMinutes = firstUnlockMinutes
        )
    }

    /**
     * A rule's first-unlock window, or null when the entry does not carry one.
     *
     * Only `extendedRules` ever asks: `rules` never reads the key, so a hand-edited
     * `"firstUnlockMinutes"` there can not add a schedule this reader would then act on.
     *
     * `<= 0`, a non-number and a fractional value are refused rather than clamped. The runtime
     * clamps a corrupt preference because it must not throw on the event path, but a file is user
     * input on the one write path that bypasses every screen: a silently adjusted window is a rule
     * the user never wrote.
     */
    private fun JSONObject.firstUnlockMinutesValue(): Int? {
        if (!has("firstUnlockMinutes") || isNull("firstUnlockMinutes")) return null
        val number = opt("firstUnlockMinutes") as? Number
            ?: throw JSONException("\"firstUnlockMinutes\" is not a number")
        val minutes = number.toInt()
        require(number.toDouble() == minutes.toDouble()) {
            "\"firstUnlockMinutes\" is not a whole number of minutes"
        }
        require(minutes > 0) { "\"firstUnlockMinutes\" must be a positive number of minutes" }
        return minutes
    }

    /** The text entries of an optional array, trimmed, blanks and non-text dropped, in order. */
    private fun JSONObject.textList(key: String): List<String> {
        val array = opt(key) as? JSONArray ?: return emptyList()
        return (0 until array.length())
            .mapNotNull { (array.opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }
            .distinct()
    }

    private fun parseRuleFields(obj: JSONObject): ExportedRule {
        val mode = obj.getString("mode")
        require(mode in VALID_MODES) {
            "Unknown block mode: $mode"
        }

        return ExportedRule(
            packageName = obj.optStringOrNull("packageName"),
            groupName = obj.optStringOrNull("groupName"),
            mode = mode,
            delaySeconds = obj.optInt("delaySeconds", 15),
            dailyLimitMinutes = obj.optIntOrNull("dailyLimitMinutes"),
            enabled = obj.optBoolean("enabled", true),
            scheduleDays = obj.optStringOrNull("scheduleDays"),
            scheduleStartMinute = obj.optIntOrNull("scheduleStartMinute"),
            scheduleEndMinute = obj.optIntOrNull("scheduleEndMinute"),
            inAppFeatures = obj.optStringOrNull("inAppFeatures"),
            grayscale = obj.optBoolean("grayscale", false),
            showCounter = obj.optBoolean("showCounter", false),
            autoKickAfter = obj.optIntOrNull("autoKickAfter"),
            showTimeRemaining = obj.optBoolean("showTimeRemaining", false),
            autoKickCooldownSeconds = obj.optInt("autoKickCooldownSeconds", 60),
            webDomains = obj.optStringOrNull("webDomains"),
            autoKickAfterMinutes = obj.optIntOrNull("autoKickAfterMinutes"),
            remindAfterMinutes = obj.optIntOrNull("remindAfterMinutes"),
            // Null (absent, or written by an older Nudge) = inherit the app-level mode, which is
            // exactly what those exports meant. An unrecognized value is tolerated rather than
            // failing the import: WebBlockMode falls back to the app-level mode for it.
            webBlockMode = obj.optStringOrNull("webBlockMode"),
            // Absent (pre-v1.18.0 file) reads as tabVanish=true / followingSteer=false -- see the
            // KDoc on ExportedRule for why those are the correct restore values, not just the
            // entity's code-level defaults reused for convenience.
            tabVanish = obj.optBoolean("tabVanish", true),
            followingSteer = obj.optBoolean("followingSteer", false),
            // Absent (written before #110) = off: the pass ends at Home, as it did when exported.
            keepPassOnShortTrips = obj.optBoolean("keepPassOnShortTrips", false),
            // Absent (written before #187) = one window, exactly the rule that was exported.
            extraScheduleWindows = obj.extraScheduleWindows()
        )
    }

    /**
     * Parses one history row. Anything that fails here is skipped and counted -- one corrupt event
     * out of forty thousand must never cost the user the rules in the same file.
     *
     * Type checks are EXACT (`opt(key) as? T`) rather than org.json's coercing `getString` /
     * `optBoolean`, for two reasons. Android's org.json coerces where the desktop implementation
     * the unit tests run against throws, so a coercing read would mean the tests and the device
     * disagree about which entries are valid. And a `"wasBlocked": "yes"` quietly coerced to
     * `false` would not be a skipped row, it would be a silently WRONG row -- history feeds the
     * stat tiles, so mis-reading one is worse than dropping it.
     */
    private fun parseHistoryEvent(obj: JSONObject): ExportedHistoryEvent {
        val packageName = obj.requiredString("packageName")
        require(packageName.isNotBlank()) { "Package name is blank" }
        val timestamp = obj.requiredLong("timestamp")
        require(timestamp > 0L) { "Timestamp is not a positive epoch-millisecond value" }

        return ExportedHistoryEvent(
            packageName = packageName,
            timestamp = timestamp,
            wasBlocked = obj.strictBoolean("wasBlocked"),
            blockMode = obj.strictStringOrNull("blockMode"),
            userChangedMind = obj.strictBoolean("userChangedMind")
        )
    }

    private fun parseGroup(obj: JSONObject): ExportedGroup {
        val name = obj.getString("name")
        require(name.isNotBlank()) { "Group name is blank" }
        val membersArr = obj.optJSONArray("members") ?: JSONArray()
        val members = (0 until membersArr.length()).map { membersArr.getString(it) }
        return ExportedGroup(
            name = name,
            members = members,
            categories = obj.textList("categories"),
            includes = obj.textList("includes"),
            excluded = obj.textList("excluded"),
            hasDefinition = listOf("categories", "includes", "excluded").any { obj.has(it) }
        )
    }

    /**
     * Extension: returns null for JSONObject.NULL or missing keys, otherwise the string value.
     */
    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return getString(key)
    }

    /**
     * Extension: returns null for JSONObject.NULL or missing keys, otherwise the int value.
     */
    private fun JSONObject.optIntOrNull(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        return getInt(key)
    }

    // --- Exact-type readers, used by the history parser (see [parseHistoryEvent]) ---

    private fun JSONObject.requiredString(key: String): String =
        opt(key) as? String ?: throw JSONException("\"$key\" is missing or is not text")

    private fun JSONObject.requiredLong(key: String): Long =
        (opt(key) as? Number)?.toLong()
            ?: throw JSONException("\"$key\" is missing or is not a number")

    private fun JSONObject.strictBoolean(key: String, default: Boolean = false): Boolean {
        if (!has(key) || isNull(key)) return default
        return opt(key) as? Boolean ?: throw JSONException("\"$key\" is not true or false")
    }

    private fun JSONObject.strictStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return opt(key) as? String ?: throw JSONException("\"$key\" is not text")
    }

    // --- Exact-type readers for the settings block. Same strictness as the history readers (a
    // coerced value would be a silently WRONG setting rather than a skipped one), but their
    // messages omit the key: `setting` already prefixes it. ---

    private fun JSONObject.booleanValue(key: String): Boolean =
        opt(key) as? Boolean ?: throw JSONException("is not true or false")

    private fun JSONObject.stringValue(key: String): String =
        opt(key) as? String ?: throw JSONException("is not text")

    private fun JSONObject.intValue(key: String): Int =
        (opt(key) as? Number)?.toInt() ?: throw JSONException("is not a number")

    /**
     * A user-owned word/site list, isolated per ENTRY as well as per key: one unreadable word must
     * not cost the user the rest of their entries. Both the allow list and the block list come
     * through here. Each entry goes through the same [ContentFilterUserList.normalize] the Settings
     * screen uses, so a hand-edited file cannot store a form the app itself would refuse, and the
     * [ContentFilterUserList.MAX_ENTRIES] cap holds.
     */
    private fun JSONObject.entryListValue(key: String, onSkip: (String) -> Unit): List<String> {
        val array = opt(key) as? JSONArray ?: throw JSONException("is not a list")
        val accepted = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val raw = array.opt(i) as? String
            when {
                raw == null -> onSkip("Setting \"$key\": entry ${i + 1} is not text")
                ContentFilterUserList.normalize(raw) == null ->
                    onSkip("Setting \"$key\": entry ${i + 1} is not a word or site")
                else -> accepted.add(raw)
            }
        }
        val canonical = ContentFilterUserList.canonicalize(accepted)
        val distinct = accepted.mapNotNullTo(HashSet()) { ContentFilterUserList.normalize(it) }.size
        if (distinct > canonical.size) {
            onSkip(
                "Setting \"$key\": only the first ${ContentFilterUserList.MAX_ENTRIES} " +
                    "entries were kept"
            )
        }
        return canonical
    }
}
