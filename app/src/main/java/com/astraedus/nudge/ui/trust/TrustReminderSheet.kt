package com.astraedus.nudge.ui.trust

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.trust.TrustLimits
import com.astraedus.nudge.ui.text.asString

/** "You're here to ...", drawn as a sheet over the app it interrupts. */
@Composable
fun TrustReminderSheet(
    reason: String,
    leftMs: Long,
    notes: List<String>,
    note: String,
    onNoteChange: (String) -> Unit,
    onKeepGoing: () -> Unit,
    onDone: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).statusBarsPadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp),
            // Not one of the scheme's own colours, so Surface cannot work the text colour out itself.
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(Modifier.imePadding().navigationBarsPadding().padding(24.dp)) {
                // The words scroll when they are long; the two buttons are always there.
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    ReasonHeader(reason, leftMs)
                    if (notes.isNotEmpty()) {
                        SectionLabel(stringResource(R.string.trust_so_far))
                        NoteBullets(notes)
                    }
                    Spacer(Modifier.height(16.dp))
                    NoteField(note, onNoteChange, onAdd = null, hint = stringResource(R.string.trust_note_hint))
                }
                Spacer(Modifier.height(20.dp))
                Button(onClick = onKeepGoing, modifier = Modifier.fillMaxWidth().height(BUTTON_HEIGHT)) {
                    Text(stringResource(R.string.trust_keep_going))
                }
                TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(stringResource(R.string.trust_im_done))
                }
            }
        }
    }
}

/** What the user said they came for, and how long is left of it. */
@Composable
internal fun ReasonHeader(reason: String, leftMs: Long) {
    Text(
        stringResource(R.string.trust_here_to),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(4.dp))
    Text(reason, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(8.dp))
    Text(
        TrustCopy.left(leftMs).asString(),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
internal fun NoteBullets(notes: List<String>) {
    notes.forEach { note ->
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .padding(start = 6.dp, top = 9.dp)
                    .size(6.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
            )
            Spacer(Modifier.width(12.dp))
            Text(note, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** @param onAdd what the keyboard's Done does, or null: it only closes the keyboard. */
@Composable
internal fun NoteField(value: String, onValueChange: (String) -> Unit, onAdd: (() -> Unit)?, hint: String) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.replace('\n', ' ').take(TrustLimits.MAX_NOTE_CHARS)) },
        placeholder = { Text(hint) },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done
        ),
        keyboardActions = KeyboardActions(onDone = {
            if (onAdd != null && value.isNotBlank()) onAdd() else defaultKeyboardAction(ImeAction.Done)
        }),
        maxLines = 3,
        modifier = Modifier.fillMaxWidth()
    )
}
