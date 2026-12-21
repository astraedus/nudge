package com.astraedus.nudge.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.runtime.Composable
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.ContentFilterUserList
import com.astraedus.nudge.domain.lock.ContentFilterBlocklistWeakening
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.plural
import com.astraedus.nudge.domain.text.text

// The rejection messages are shared with the allow list (same control, same words).
internal val BLOCKLIST_INVALID: UiText =
    plural(R.plurals.settings_filter_entry_invalid, ContentFilterUserList.MAX_ENTRY_LENGTH)
internal val BLOCKLIST_DUPLICATE: UiText = text(R.string.settings_filter_entry_duplicate)
internal val BLOCKLIST_FULL: UiText =
    text(R.string.settings_filter_list_full, ContentFilterUserList.MAX_ENTRIES)

/**
 * The block list's words. Under Strict Mode the description gains one sentence saying a removal
 * takes the unlock challenge; two finished sentences, so they are [UiText.Joined].
 */
internal fun blocklistCopy(strictModeEnabled: Boolean): UserListCopy = UserListCopy(
    title = R.string.settings_filter_blocklist_title,
    icon = Icons.Outlined.Block,
    subtitle = if (strictModeEnabled) {
        UiText.Joined(
            listOf(
                text(R.string.settings_filter_blocklist_subtitle),
                text(R.string.settings_filter_blocklist_strict_note)
            )
        )
    } else {
        text(R.string.settings_filter_blocklist_subtitle)
    },
    empty = R.string.settings_filter_blocklist_empty
)

/**
 * The block list editor's one decision, the mirror of [allowlistSubmit]: adding a block is
 * strengthening, so it never needs the challenge. The gated direction is removal, which the host
 * screen handles before it calls the preference writer
 * ([com.astraedus.nudge.domain.lock.ContentFilterBlocklistWeakening]).
 */
internal fun blocklistSubmit(input: String, current: Set<String>): UserListSubmit {
    val entry = ContentFilterUserList.normalize(input)
        ?: return UserListSubmit.Rejected(BLOCKLIST_INVALID)
    if (entry in current) return UserListSubmit.Rejected(BLOCKLIST_DUPLICATE)
    if (current.size >= ContentFilterUserList.MAX_ENTRIES) {
        return UserListSubmit.Rejected(BLOCKLIST_FULL)
    }
    return UserListSubmit.Add(entry = entry, needsUnlock = false)
}

/**
 * Removing one entry from the block list: the host screen's whole decision, pure so it is testable
 * without Compose. A removal that loses a block weakens the filter, so Strict Mode gates it; one
 * that changes nothing (entry absent, or already canonicalised away) does not.
 */
internal fun blocklistRemoveNeedsUnlock(
    entry: String,
    current: Set<String>,
    strictModeEnabled: Boolean
): Boolean = ContentFilterBlocklistWeakening.requiresUnlock(
    current = current,
    next = current - entry,
    strictModeEnabled = strictModeEnabled
)

/**
 * "Blocked words & sites": the user's own additions to the content filter. Shown whenever the
 * filter is on, deliberately independent of "Strict keyword matching", which ships off.
 */
@Composable
internal fun ContentFilterBlocklistEditor(
    entries: Set<String>,
    strictModeEnabled: Boolean,
    onAdd: (entry: String, needsUnlock: Boolean) -> Unit,
    onRemove: (String) -> Unit
) {
    UserListEditor(
        copy = blocklistCopy(strictModeEnabled),
        entries = entries,
        submit = { blocklistSubmit(it, entries) },
        onAdd = onAdd,
        onRemove = onRemove
    )
}
