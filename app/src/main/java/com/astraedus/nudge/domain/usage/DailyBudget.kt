package com.astraedus.nudge.domain.usage

/**
 * The daily limit that applies to what is on screen right now, with the time it has left (#190):
 * what the "42m left" readout draws and what the daily-limit clock enforces.
 *
 * @property limitMinutes the limit.
 * @property remainingMs time left today on it, never negative; 0 means spent.
 * @property surfaceOnly the limit counts only time on features or websites, not the whole app.
 */
data class DailyBudget(
    val limitMinutes: Int,
    val remainingMs: Long,
    val surfaceOnly: Boolean
) {
    val spent: Boolean get() = remainingMs <= 0L

    companion object {
        /** The one with the least time left; with equal time, the smaller limit. Null for none. */
        fun tightest(budgets: Iterable<DailyBudget?>): DailyBudget? =
            budgets.filterNotNull().minWithOrNull(compareBy<DailyBudget> { it.remainingMs }.thenBy { it.limitMinutes })
    }
}
