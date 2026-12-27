package com.astraedus.nudge.ui.trust

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.astraedus.nudge.R
import com.astraedus.nudge.data.repository.TrustPhotos
import com.astraedus.nudge.data.repository.TrustSessionRepository
import com.astraedus.nudge.domain.trust.TrustSession
import com.astraedus.nudge.ui.text.asString
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class ReceiptsViewModel @Inject constructor(
    private val sessions: TrustSessionRepository,
    private val photos: TrustPhotos,
    resolver: TrustAppResolver
) : ViewModel() {

    /** Every finished session, newest first; null while the first read is on its way. */
    val receipts: StateFlow<List<TrustReceiptItem>?> = sessions.receipts
        .map { list ->
            list.map { TrustReceiptItem(it, resolver.resolve(it.session.packages.take(RECEIPT_ICONS_MAX))) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        // A session that ran out with the service off is over, so it belongs in the list.
        viewModelScope.launch { sessions.settle() }
    }

    fun photo(name: String): File = photos.fileFor(name)

    fun removePhoto(id: Long) {
        viewModelScope.launch { sessions.removePhoto(id) }
    }

    fun delete(id: Long) {
        viewModelScope.launch { sessions.delete(id) }
    }
}

/** What each timed session was for and what came of it, newest first (#261). */
@Composable
fun ReceiptsScreen(viewModel: ReceiptsViewModel, onNavigateBack: () -> Unit) {
    val receipts by viewModel.receipts.collectAsStateWithLifecycle()
    ReceiptsContent(
        receipts = receipts,
        onNavigateBack = onNavigateBack,
        onRemovePhoto = viewModel::removePhoto,
        onDelete = viewModel::delete,
        whenText = { receiptWhen(it) },
        photo = { ReceiptPhoto(viewModel.photo(it)) }
    )
}

/**
 * @param whenText the date line of a session; it reads the clock, so a fixture passes its own.
 * @param photo draws the stored photo of that name.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptsContent(
    receipts: List<TrustReceiptItem>?,
    onNavigateBack: () -> Unit,
    onRemovePhoto: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    whenText: @Composable (TrustSession) -> String,
    photo: @Composable (String) -> Unit
) {
    var deleting by remember { mutableStateOf<Long?>(null) }
    deleting?.let { id ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.receipts_delete_title)) },
            text = { Text(stringResource(R.string.receipts_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    onDelete(id)
                }) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.receipts_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        if (receipts?.isEmpty() == true) {
            Box(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                Text(
                    stringResource(R.string.receipts_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(receipts.orEmpty(), key = { _, item -> item.receipt.session.id }) { index, item ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                Receipt(
                    item = item,
                    onRemovePhoto = { onRemovePhoto(item.receipt.session.id) },
                    onDelete = { deleting = item.receipt.session.id },
                    date = whenText(item.receipt.session),
                    photo = photo
                )
            }
        }
    }
}

@Composable
private fun Receipt(
    item: TrustReceiptItem,
    onRemovePhoto: () -> Unit,
    onDelete: () -> Unit,
    date: String,
    photo: @Composable (String) -> Unit
) {
    val session = item.receipt.session
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                date,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            ReceiptMenu(hasPhoto = session.photo != null, onRemovePhoto = onRemovePhoto, onDelete = onDelete)
        }
        Column(Modifier.padding(end = 16.dp)) {
            Text(session.reason, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item.apps.forEach { TrustAppIcon(it, RECEIPT_ICON) }
                Text(
                    TrustCopy.used(session).asString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (item.receipt.notes.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                NoteBullets(item.receipt.notes)
            }
            session.photo?.let { name ->
                Spacer(Modifier.height(12.dp))
                photo(name)
            }
        }
    }
}

@Composable
private fun ReceiptMenu(hasPhoto: Boolean, onRemovePhoto: () -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                Icons.Default.MoreVert,
                contentDescription = stringResource(R.string.receipts_menu_description),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (hasPhoto) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.trust_photo_remove)) },
                    onClick = {
                        open = false
                        onRemovePhoto()
                    }
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.receipts_delete)) },
                onClick = {
                    open = false
                    onDelete()
                }
            )
        }
    }
}

/** "Today, 2:15 PM", "14 December, 2:15 PM", and "12 – 14 December" for one that crossed a day. */
@Composable
private fun receiptWhen(session: TrustSession): String {
    val context = LocalContext.current
    val nowMs = System.currentTimeMillis()
    val end = session.endedAtMs ?: session.startedAtMs
    if (session.isLong && !sameDay(session.startedAtMs, end)) {
        return DateUtils.formatDateRange(context, session.startedAtMs, end, DateUtils.FORMAT_SHOW_DATE)
    }
    val time = DateUtils.formatDateTime(context, session.startedAtMs, DateUtils.FORMAT_SHOW_TIME)
    return when {
        sameDay(session.startedAtMs, nowMs) -> stringResource(R.string.receipts_today_at, time)
        sameDay(session.startedAtMs, nowMs - DateUtils.DAY_IN_MILLIS) ->
            stringResource(R.string.receipts_yesterday_at, time)
        else -> DateUtils.formatDateTime(
            context,
            session.startedAtMs,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME
        )
    }
}

private fun sameDay(a: Long, b: Long): Boolean {
    val zone = java.time.ZoneId.systemDefault()
    fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    return day(a) == day(b)
}
