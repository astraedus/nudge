package com.astraedus.nudge.domain.usage

/**
 * Which finished days of a just-read week get written to the long-range history, and with what.
 * Pure: the platform read and the database write are the caller's.
 *
 * Three rules, each because of how the platform's usage log behaves:
 *
 * 1. **Only finished days.** The caller reads a window that ends yesterday; today is still
 *    moving and is always read live.
 * 2. **Only days newer than the newest stored day.** A stored day was written while the platform
 *    still held all of it. Re-reading it later can only give the same or less.
 * 3. **The oldest day with any usage is left out when the window does not join onto stored
 *    history.** The platform drops its log from the old end, mid-day, so on a first run (or after
 *    a gap longer than the window) the oldest day it still returns may be a fragment. Storing a
 *    fragment would put a short bar in the history forever. When the window does join onto stored
 *    history, every day in it was read whole and none is dropped.
 */
object UsageArchivePlan {

    data class Row(val dayStartMs: Long, val packageName: String, val ms: Long)

    /**
     * @param finishedWeek a window whose last day is yesterday.
     * @param latestStoredDayStartMs the newest stored day, or null when nothing is stored.
     */
    fun rows(finishedWeek: WeeklyUsage, latestStoredDayStartMs: Long?): List<Row> {
        val candidates = (0 until finishedWeek.days)
            .filter { index ->
                val dayStart = finishedWeek.dayStartsMs[index]
                (latestStoredDayStartMs == null || dayStart > latestStoredDayStartMs) &&
                    finishedWeek.perApp(index).values.any { it > 0L }
            }
        if (candidates.isEmpty()) return emptyList()

        // Joined: the newest stored day is the window's first day or later, so the days after it
        // were all inside the platform's log when stored history last ended.
        val joined = latestStoredDayStartMs != null &&
            latestStoredDayStartMs >= finishedWeek.firstDayStartMs
        val kept = if (joined) candidates else candidates.drop(1)

        return kept.flatMap { index ->
            val dayStart = finishedWeek.dayStartsMs[index]
            finishedWeek.perApp(index)
                .filter { it.value > 0L }
                .map { (packageName, ms) -> Row(dayStart, packageName, ms) }
        }
    }

    /**
     * Stored days with the live week laid over them, from [sinceDayStartMs] on.
     *
     * For a day the platform still holds, the live read is the number the week chart shows, and
     * it is the only source for today, so it wins. A live day with no usage never erases a stored
     * one: a failed platform read returns an empty week, and that must not blank the history.
     */
    fun withLiveWeek(stored: List<Row>, liveWeek: WeeklyUsage, sinceDayStartMs: Long): List<Row> {
        val byKey = LinkedHashMap<Pair<Long, String>, Row>()
        stored.filter { it.dayStartMs >= sinceDayStartMs }
            .forEach { byKey[it.dayStartMs to it.packageName] = it }
        liveWeek.dayStartsMs.forEachIndexed { index, dayStart ->
            if (dayStart < sinceDayStartMs) return@forEachIndexed
            liveWeek.perApp(index).forEach { (packageName, ms) ->
                if (ms > 0L) byKey[dayStart to packageName] = Row(dayStart, packageName, ms)
            }
        }
        return byKey.values.toList()
    }
}
