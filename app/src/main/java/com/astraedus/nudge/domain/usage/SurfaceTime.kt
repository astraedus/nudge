package com.astraedus.nudge.domain.usage

/**
 * Today's recorded time on surfaces ([SurfaceKey]), the number a feature or website daily limit is
 * spent against (#190). Implemented by `SurfaceTimeRecorder`: the rows written for today plus what
 * has been counted since the last write, so a read never lags the clock by a batch.
 */
interface SurfaceTime {
    /** Total milliseconds today across [surfaces]. 0 for an empty set or a surface never seen. */
    suspend fun todayMs(surfaces: Set<String>): Long
}
