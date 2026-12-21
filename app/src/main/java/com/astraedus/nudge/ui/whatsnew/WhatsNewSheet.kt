package com.astraedus.nudge.ui.whatsnew

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.BuildConfig
import com.astraedus.nudge.R
import kotlinx.coroutines.launch

/**
 * Shows the "What's new" sheet on Home, once, the first time the app is opened after an update
 * that has a note ([WhatsNew.unseen]). Closing it any way (the button, a swipe, a tap outside,
 * back) calls [onSeen], which records this build as seen so it does not come back.
 *
 * [seenVersion] is `NudgePreferences.whatsNewSeenVersion`, or null while it has not been read yet.
 * Null draws nothing: "not loaded" must not be mistaken for "never seen" and flash a sheet at
 * someone who dismissed it yesterday.
 *
 * [onSeen] must write from a scope that outlives this composable. [onOpenGuide] navigates away
 * from Home, which removes this from the screen, and a write launched from here would be cancelled
 * with it and the sheet would come back.
 */
@Composable
fun WhatsNewAfterUpdate(
    seenVersion: Int?,
    onSeen: () -> Unit,
    onOpenGuide: () -> Unit,
    currentVersion: Int = BuildConfig.VERSION_CODE
) {
    val notes = seenVersion?.let { WhatsNew.unseen(it, currentVersion) }.orEmpty()
    if (notes.isEmpty()) return

    WhatsNewSheet(
        notes = notes,
        onDismiss = onSeen,
        onOpenGuide = {
            onSeen()
            onOpenGuide()
        }
    )
}

/**
 * The sheet itself. [onDismiss] runs once the sheet is gone, however it was closed. [onOpenGuide],
 * when given, adds a button to the guide under a note that is about the guide.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewSheet(
    notes: List<ReleaseNote>,
    onDismiss: () -> Unit,
    onOpenGuide: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        WhatsNewBody(
            notes = notes,
            // Slide the sheet away before telling the caller, so the button closes it the same way
            // a swipe does instead of cutting it off mid-screen.
            onDismiss = {
                scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
            },
            onOpenGuide = onOpenGuide
        )
    }
}

/** The sheet's contents from plain data (the gallery renders this). */
@Composable
fun WhatsNewBody(
    notes: List<ReleaseNote>,
    onDismiss: () -> Unit,
    onOpenGuide: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, bottom = 24.dp)
    ) {
        Text(
            stringResource(R.string.whats_new_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(20.dp))

        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            notes.forEach { note ->
                // The version is only worth a line when there is more than one to tell apart.
                if (notes.size > 1) {
                    Text(
                        note.versionName,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                note.items.forEach { item ->
                    Column {
                        Text(
                            stringResource(item.title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            stringResource(item.detail),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(28.dp))
        Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.common_got_it))
        }
        if (onOpenGuide != null && notes.any { note -> note.items.any { it.opensGuide } }) {
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = onOpenGuide, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.guide_title))
            }
        }
    }
}
