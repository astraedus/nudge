package com.astraedus.nudge.domain.health

import kotlinx.coroutines.flow.Flow

/** Provides global enabled state. Extracted for testability. */
interface GlobalEnabledProvider {
    val isGlobalEnabled: Flow<Boolean>
}
