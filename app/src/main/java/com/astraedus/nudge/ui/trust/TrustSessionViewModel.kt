package com.astraedus.nudge.ui.trust

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.astraedus.nudge.data.preferences.NudgePreferences
import com.astraedus.nudge.data.repository.TrustPhotos
import com.astraedus.nudge.data.repository.TrustSessionRepository
import com.astraedus.nudge.domain.trust.TrustSession
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The "Done?" screen's session. */
@Immutable
data class TrustDoneState(
    val session: TrustSession,
    val apps: List<TrustApp>,
    val notes: List<String>,
    /** Whether to offer a photo at all (Settings, and a camera to take it with). */
    val offerPhoto: Boolean,
    val photo: File?
)

/**
 * The session behind the two screens that come up outside the app: the reminder and "Done?" (#261).
 * Each activity hands over the id its intent carries, again on every new intent.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TrustSessionViewModel @Inject constructor(
    private val sessions: TrustSessionRepository,
    private val photos: TrustPhotos,
    private val resolver: TrustAppResolver,
    preferences: NudgePreferences
) : ViewModel() {

    private val id = MutableStateFlow<Long?>(null)
    private var photoJob: Job? = null

    /** What is typed and not added yet. */
    var note by mutableStateOf("")

    /** The running session, or null as soon as it is over. Never read before [sessions] has loaded. */
    val running = sessions.runningWithTimeLeft()

    val notes: StateFlow<List<String>> = id.filterNotNull().flatMapLatest { sessions.notes(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val done: StateFlow<TrustDoneState?> = id.flatMapLatest { current ->
        if (current == null) return@flatMapLatest flowOf(null)
        // Opening "Done?" is what ends a session that still runs, so nothing is evaluated over the
        // app underneath before this screen is in front.
        sessions.endNow(current)
        combine(
            sessions.observe(current).filterNotNull().map { it to resolver.resolve(it.packages) },
            sessions.notes(current),
            preferences.receiptPhotos
        ) { (session, apps), notes, offerPhoto ->
            TrustDoneState(session, apps, notes, offerPhoto, session.photo?.let(photos::fileFor))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun show(sessionId: Long) {
        if (id.value != sessionId) note = ""
        id.value = sessionId
    }

    fun addNote() {
        val text = note
        note = ""
        val current = id.value ?: return
        viewModelScope.launch { sessions.addNote(current, text) }
    }

    /** Leaves the reminder, keeping what was typed. */
    fun saveNote(then: () -> Unit) = finishWith(then) { sessions.addNote(it, note) }

    /** The end screen is answered: whatever was typed is kept and nothing asks again. */
    fun answer(then: () -> Unit) = finishWith(then) {
        sessions.addNote(it, note)
        sessions.close(it)
    }

    private fun finishWith(then: () -> Unit, work: suspend (Long) -> Unit) {
        viewModelScope.launch {
            // A photo taken a moment ago is still being written, and leaving ends this scope.
            photoJob?.join()
            id.value?.let { work(it) }
            note = ""
            then()
        }
    }

    fun setPhoto(jpeg: ByteArray) {
        val current = id.value ?: return
        photoJob = viewModelScope.launch { sessions.setPhoto(current, jpeg) }
    }

    fun removePhoto() {
        val current = id.value ?: return
        viewModelScope.launch { sessions.removePhoto(current) }
    }
}
