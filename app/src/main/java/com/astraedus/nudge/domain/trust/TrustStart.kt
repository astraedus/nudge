package com.astraedus.nudge.domain.trust

import com.astraedus.nudge.domain.lock.RuleWeakening

/** What it takes to start an Override. All but [INSTANT] are block modes of the same name. */
enum class TrustStartMode { HOLD, DELAY, BREATHING, INSTANT }

/**
 * How an Override starts, chosen on its own page: what the user does, and for how many [seconds].
 * [INSTANT] keeps the seconds so that switching back finds them again.
 */
data class TrustStart(val mode: TrustStartMode, val seconds: Int) {

    companion object {
        const val MIN_SECONDS = 1
        const val MAX_SECONDS = 300

        /** A 30 second hold. */
        val DEFAULT = TrustStart(TrustStartMode.HOLD, 30)

        /** From storage. Anything missing or unreadable falls back to [DEFAULT], never to something easier. */
        fun of(mode: String?, seconds: Int?): TrustStart = TrustStart(
            mode = TrustStartMode.entries.firstOrNull { it.name == mode } ?: DEFAULT.mode,
            seconds = seconds?.takeIf { it in MIN_SECONDS..MAX_SECONDS } ?: DEFAULT.seconds
        )

        /**
         * True when [new] is an easier way in than [old]: fewer seconds, or a softer mode in the order
         * rules are already judged by (Hold and Delay alike, Breathing softer, Instant nothing at all).
         * Strict Mode asks for the code first.
         */
        fun isWeakening(old: TrustStart, new: TrustStart): Boolean =
            strength(new.mode) < strength(old.mode) || waitSeconds(new) < waitSeconds(old)

        private fun strength(mode: TrustStartMode): Int =
            if (mode == TrustStartMode.INSTANT) 0 else RuleWeakening.modeStrength(mode.name)

        private fun waitSeconds(start: TrustStart): Int =
            if (start.mode == TrustStartMode.INSTANT) 0 else start.seconds
    }
}
