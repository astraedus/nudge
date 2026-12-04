package com.astraedus.nudge.domain.usage

/** Provides usage data. Extracted for testability. */
interface UsageProvider {
    fun getDailyForegroundTimeMs(packageName: String): Long
}
