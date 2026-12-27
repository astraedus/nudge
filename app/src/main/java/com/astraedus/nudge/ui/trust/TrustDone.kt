package com.astraedus.nudge.ui.trust

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.R
import com.astraedus.nudge.ui.text.asString

/**
 * "Done?": the end of a timed session (#261). Nothing here is required; leaving any way at all keeps
 * what was typed.
 *
 * @param photo draws the picture taken for this session, or null when there is none.
 */
@Composable
fun TrustDoneContent(
    state: TrustDoneState,
    note: String,
    onNoteChange: (String) -> Unit,
    onAddNote: () -> Unit,
    onTakePhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onSave: () -> Unit,
    onNeedLonger: () -> Unit,
    cameraNote: @Composable () -> Unit = {},
    photo: (@Composable () -> Unit)? = null
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.systemBarsPadding().imePadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(16.dp))
                Text(
                    TrustCopy.blockedAgain(state.session, joinedNames(state.apps.map { it.label })).asString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.trust_done_title),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    state.session.reason,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                SectionLabel(stringResource(R.string.trust_got_done))
                NoteBullets(state.notes)
                Spacer(Modifier.height(8.dp))
                NoteField(
                    value = note,
                    onValueChange = onNoteChange,
                    onAdd = onAddNote,
                    hint = stringResource(if (state.notes.isEmpty()) R.string.trust_note_hint else R.string.trust_add_another)
                )

                if (photo != null) {
                    SectionLabel(stringResource(R.string.trust_photo_label_taken))
                    photo()
                    TextButton(onClick = onRemovePhoto) { Text(stringResource(R.string.trust_photo_remove)) }
                } else if (state.offerPhoto) {
                    SectionLabel(stringResource(R.string.trust_photo_label))
                    PhotoCard(onTakePhoto)
                    cameraNote()
                }
                Spacer(Modifier.height(16.dp))
            }
            Button(onClick = onSave, modifier = Modifier.fillMaxWidth().height(BUTTON_HEIGHT)) {
                Text(stringResource(R.string.common_save))
            }
            TextButton(onClick = onNeedLonger, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(stringResource(R.string.trust_need_longer))
            }
        }
    }
}

@Composable
private fun PhotoCard(onClick: () -> Unit) {
    val outline = MaterialTheme.colorScheme.outline
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .drawBehind {
                val stroke = 1.dp.toPx()
                drawRoundRect(
                    color = outline,
                    topLeft = Offset(stroke / 2, stroke / 2),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(16.dp.toPx()),
                    style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                )
            }
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Outlined.PhotoCamera,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp)
        )
        Spacer(Modifier.width(16.dp))
        Column {
            Text(stringResource(R.string.trust_photo_title), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.trust_photo_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
