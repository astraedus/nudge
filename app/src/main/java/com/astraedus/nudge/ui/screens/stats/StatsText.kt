package com.astraedus.nudge.ui.screens.stats

import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.compactDuration
import com.astraedus.nudge.domain.text.lessThanAMinute

/** A day's total: "< 1m" for any real but sub-minute use, otherwise [compactDuration]. */
fun dayTotal(ms: Long): UiText =
    if (ms in 1L until 60_000L) lessThanAMinute() else compactDuration(ms)
