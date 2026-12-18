package com.astraedus.nudge.domain.model

/**
 * One "Days and times" window of a rule (#187): the days it runs on and a start and end minute of
 * the day. Same semantics as the rule's own schedule fields, which stay window 1:
 *  - [days] are ISO days, 1=Mon..7=Sun. Null or empty = every day.
 *  - [startMinute] and [endMinute] are minutes from midnight, 0..1439. An end before the start is an
 *    overnight window that runs from the start into the next morning of the same listed day, exactly
 *    like window 1 (`ScheduleEvaluator.isScheduledAt`).
 *
 * The extra windows (window 2 onwards) are stored in ONE nullable column,
 * `BlockRule.extraScheduleWindows`, and are read and written only through [ScheduleWindows].
 */
data class ScheduleWindow(
    val days: List<Int>?,
    val startMinute: Int,
    val endMinute: Int
)

/**
 * The codec and rules for a rule's extra days-and-times windows. The one place that knows the
 * column's text format, the cap, and when extra windows count at all.
 *
 * ## Format
 *
 * `days|start|end` per window, windows joined by `;`, days comma-separated:
 * `1,2,3,4,5|540|960;6,7|600|720`. An empty days part means every day.
 *
 * ## When extra windows count
 *
 * Only on a days-and-times rule: [effective] is empty for a first-unlock rule and for a rule whose
 * window 1 has no start and end ("All the time", or days only). Every reader goes through it, so a
 * stale column left behind by an older write can never switch a rule on.
 */
object ScheduleWindows {

    /**
     * At most four windows per rule: window 1 plus [MAX_EXTRA]. Four covers the shapes people asked
     * for (a split work day, an evening, a weekend block) and keeps the editor one short screen. It
     * also bounds the schedule walk, which tests every window at each minute of an eight-day span
     * (`ScheduleWalk`), so the cost of a boundary lookup stays a small fixed multiple of today's.
     */
    const val MAX_WINDOWS = 4

    /** Extra windows a rule can hold besides window 1 (the legacy schedule columns). */
    const val MAX_EXTRA = MAX_WINDOWS - 1

    /** How long a newly added window runs by default, in minutes. */
    const val DEFAULT_LENGTH_MINUTES = 120

    private const val MINUTES_PER_DAY = 24 * 60
    private const val WINDOW_SEPARATOR = ";"
    private const val FIELD_SEPARATOR = "|"

    /**
     * The extra windows stored in [column], in order, at most [MAX_EXTRA]. Fails soft: an entry that
     * does not parse (wrong field count, a day outside 1..7, a minute outside 0..1439) is dropped on
     * its own. Nothing here can touch window 1, which lives in its own columns.
     */
    fun decode(column: String?): List<ScheduleWindow> {
        if (column.isNullOrBlank()) return emptyList()
        return column.split(WINDOW_SEPARATOR)
            .mapNotNull(::decodeOne)
            .take(MAX_EXTRA)
    }

    /** [windows] as the column text, or null for none. Clamped to [MAX_EXTRA], days sorted. */
    fun encode(windows: List<ScheduleWindow>): String? {
        val kept = sanitize(windows)
        if (kept.isEmpty()) return null
        return kept.joinToString(WINDOW_SEPARATOR) { window ->
            val days = window.days.orEmpty().joinToString(",")
            "$days$FIELD_SEPARATOR${window.startMinute}$FIELD_SEPARATOR${window.endMinute}"
        }
    }

    /**
     * [windows] as the column can hold them: invalid windows dropped, days sorted and unique (an
     * empty day list read as every day), at most [MAX_EXTRA]. The same check [decode] applies, for
     * windows that arrive some other way (a backup file).
     */
    fun sanitize(windows: List<ScheduleWindow>): List<ScheduleWindow> =
        windows.filter(::isValid)
            .map { it.copy(days = it.days?.distinct()?.sorted()?.ifEmpty { null }) }
            .take(MAX_EXTRA)

    /**
     * The extra windows that COUNT for a rule: [extras] when the rule is days-and-times (no
     * [firstUnlockMinutes], window 1 has both a start and an end), else none.
     */
    fun effective(
        extras: List<ScheduleWindow>,
        firstUnlockMinutes: Int?,
        startMinute: Int?,
        endMinute: Int?
    ): List<ScheduleWindow> =
        if (countsExtras(firstUnlockMinutes, startMinute, endMinute)) extras.take(MAX_EXTRA) else emptyList()

    /** [effective] straight from the stored column. */
    fun effective(
        column: String?,
        firstUnlockMinutes: Int?,
        startMinute: Int?,
        endMinute: Int?
    ): List<ScheduleWindow> =
        if (countsExtras(firstUnlockMinutes, startMinute, endMinute)) decode(column) else emptyList()

    /** True when a rule with these fields is the days-and-times kind, the only kind with extras. */
    fun countsExtras(firstUnlockMinutes: Int?, startMinute: Int?, endMinute: Int?): Boolean =
        firstUnlockMinutes == null && startMinute != null && endMinute != null

    /**
     * The window "Add another time" creates: window 1's days, starting where the last window ends
     * and running [DEFAULT_LENGTH_MINUTES], wrapping past midnight. [last] is the last window on
     * screen (window 1 when there are no extras yet).
     */
    fun nextDefault(firstDays: List<Int>?, last: ScheduleWindow): ScheduleWindow {
        val start = last.endMinute
        return ScheduleWindow(
            days = firstDays,
            startMinute = start,
            endMinute = (start + DEFAULT_LENGTH_MINUTES) % MINUTES_PER_DAY
        )
    }

    private fun decodeOne(entry: String): ScheduleWindow? {
        val fields = entry.split(FIELD_SEPARATOR)
        if (fields.size != 3) return null
        val dayTokens = fields[0].split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val days = dayTokens.map { it.toIntOrNull() ?: return null }
        val window = ScheduleWindow(
            days = days.distinct().sorted().ifEmpty { null },
            startMinute = fields[1].trim().toIntOrNull() ?: return null,
            endMinute = fields[2].trim().toIntOrNull() ?: return null
        )
        return window.takeIf(::isValid)
    }

    private fun isValid(window: ScheduleWindow): Boolean =
        window.startMinute in 0 until MINUTES_PER_DAY &&
            window.endMinute in 0 until MINUTES_PER_DAY &&
            window.days.orEmpty().all { it in 1..7 }
}
