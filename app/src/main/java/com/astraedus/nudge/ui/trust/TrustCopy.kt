package com.astraedus.nudge.ui.trust

import com.astraedus.nudge.R
import com.astraedus.nudge.data.repository.TrustReceipt
import com.astraedus.nudge.domain.apps.InAppFeature
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.listText
import com.astraedus.nudge.domain.text.plural
import com.astraedus.nudge.domain.text.raw
import com.astraedus.nudge.domain.text.text
import com.astraedus.nudge.domain.trust.TrustLimits
import com.astraedus.nudge.domain.trust.TrustSession
import com.astraedus.nudge.ui.nuke.NukeTimerCopy

/** The words of the timed session screens (#261) that depend on a value, as pure functions. */
object TrustCopy {

    /** "35 min left", "2 days 3 h left". */
    fun left(ms: Long): UiText = text(R.string.trust_left, NukeTimerCopy.timeLeft(ms))

    /** A chip: "30 min", "1 h", and a custom length exactly ("1 h 30 min", "2 days"). */
    fun lengthLabel(minutes: Int): UiText =
        if (minutes in TrustLimits.LENGTH_CHOICES_MINUTES || minutes in TrustLimits.REMIND_CHOICES_MINUTES) {
            NukeTimerCopy.timeLeft(minutes * MINUTE_MS)
        } else {
            NukeTimerCopy.choiceLabel(minutes)
        }

    /** The blocked parts of the picked apps, each name once: "Reels, Shorts". */
    fun featureNames(keys: Collection<String>): UiText = listText(
        keys.map { key ->
            InAppFeature.forKey(key)?.let { text(it.shortLabelRes) }
                ?: raw(key.lowercase().replaceFirstChar { it.uppercaseChar() })
        }.distinct()
    )

    /** The line above "Done?". [names] is the apps already joined ("Twitter and Instagram"). */
    fun blockedAgain(session: TrustSession, names: String): UiText = plural(
        if (ranOut(session)) R.plurals.trust_times_up else R.plurals.trust_blocked_again,
        session.packages.size,
        names
    )

    /** Its time ran out, as opposed to the user saying "I'm done" early. */
    fun ranOut(session: TrustSession): Boolean =
        session.endedAtMs != null && session.endedAtMs - session.startedAtMs >= session.plannedMs - 1_000

    /**
     * "41 min used of 1 h", or over several days "5 h 20 min used over 3 days". Just the length when the
     * time used is not known (no usage access). To the nearest minute: [NukeTimerCopy.timeLeft] rounds up,
     * which is right for a countdown and wrong for what somebody did.
     */
    fun used(session: TrustSession): UiText {
        val planned = NukeTimerCopy.timeLeft(session.plannedMs)
        val used = session.usedMs?.let(::usedTime) ?: return planned
        val lastedMs = (session.endedAtMs ?: session.startedAtMs) - session.startedAtMs
        if (session.plannedMs <= DAY_MS || lastedMs <= DAY_MS) return text(R.string.receipts_used_of, used, planned)
        val days = ((lastedMs + DAY_MS - 1) / DAY_MS).toInt()
        return text(R.string.receipts_used_over, used, plural(R.plurals.duration_days, days))
    }

    private fun usedTime(ms: Long): UiText {
        val minutes = (ms + MINUTE_MS / 2) / MINUTE_MS
        return if (minutes == 0L) text(R.string.duration_min, 0) else NukeTimerCopy.timeLeft(minutes * MINUTE_MS)
    }

    /** The Home card for a session that is running, or over but not answered. */
    fun homeCard(state: TrustHome.Live): Pair<UiText, UiText> = when (state) {
        is TrustHome.Running -> raw(state.reason) to left(state.leftMs)
        is TrustHome.Unanswered -> text(R.string.trust_done_title) to raw(state.reason)
    }

    private const val MINUTE_MS = 60_000L
    private const val DAY_MS = 24 * 60 * MINUTE_MS
}

/** What Home has to say about timed sessions. */
sealed interface TrustHome {
    /** Switched off in Settings, or not read yet: Home shows nothing. */
    data object Off : TrustHome

    /** Nothing running: only the plain row at the bottom of Home. */
    data object Idle : TrustHome

    /** Something the user is in the middle of: the card near the top. */
    sealed interface Live : TrustHome
    data class Running(val reason: String, val leftMs: Long) : Live
    data class Unanswered(val sessionId: Long, val reason: String) : Live
}

/** One line of the Receipts list, with its apps ready to draw. */
data class TrustReceiptItem(val receipt: TrustReceipt, val apps: List<TrustApp>)
