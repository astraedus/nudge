package com.astraedus.nudge.ui.trust

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.astraedus.nudge.R
import com.astraedus.nudge.data.preferences.NudgePreferences
import com.astraedus.nudge.data.repository.InstalledAppsRepository
import com.astraedus.nudge.data.repository.TrustSessionRepository
import com.astraedus.nudge.di.IoDispatcher
import com.astraedus.nudge.domain.lock.ChallengeState
import com.astraedus.nudge.domain.nuke.NukePolicy
import com.astraedus.nudge.domain.text.text
import com.astraedus.nudge.domain.trust.TrustLimits
import com.astraedus.nudge.domain.trust.TrustRequest
import com.astraedus.nudge.domain.trust.TrustStart
import com.astraedus.nudge.domain.usecase.EvaluateBlockUseCase
import com.astraedus.nudge.service.EssentialApps
import com.astraedus.nudge.ui.lock.StrictModeGate
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The start screen's form. The reason is kept apart: a text field's value must not travel a flow. */
@Immutable
data class TrustStartState(
    val isLoading: Boolean = true,
    val apps: List<TrustApp> = emptyList(),
    val lengthMinutes: Int = TrustLimits.DEFAULT_LENGTH_MINUTES,
    val remindMinutes: Int = TrustLimits.DEFAULT_REMIND_MINUTES,
    val openFeatures: Boolean = false,
    /** The parts of the picked apps a rule blocks ("REELS"). Empty: there is nothing to offer. */
    val features: Set<String> = emptySet(),
    /** Picked apps a running Nuke blocks anyway. */
    val nuked: List<TrustApp> = emptyList(),
    /** Installed apps minus the essentials, sorted by name. */
    val pickerApps: List<InstalledAppsRepository.AppInfo> = emptyList(),
    val showPicker: Boolean = false
)

/** The session running now, as the start screen shows it instead of the form. */
@Immutable
data class TrustRunningState(
    val sessionId: Long,
    val reason: String,
    val leftMs: Long,
    val apps: List<TrustApp>,
    val notes: List<String>
)

/**
 * Override (#261): pick the apps, say what for and for how long, then do what [howToStart] says: a 30
 * second hold unless the user chose something else on this page. That is the whole price, with Strict
 * Mode on too: the rules come back by themselves. Strict Mode only guards making the start easier. Who
 * would rather not have this at all turns it off in Settings ([enabled]).
 *
 * Opens on the apps of the last session, which is also what "I need longer" relies on.
 */
@HiltViewModel
class TrustStartViewModel @Inject constructor(
    private val sessions: TrustSessionRepository,
    private val installedAppsRepository: InstalledAppsRepository,
    private val essentialApps: EssentialApps,
    private val evaluateBlock: EvaluateBlockUseCase,
    private val preferences: NudgePreferences,
    private val resolver: TrustAppResolver,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {

    private val _state = MutableStateFlow(TrustStartState())
    val state: StateFlow<TrustStartState> = _state.asStateFlow()

    var reason by mutableStateOf("")
        private set

    /** The switch in Settings; null until it has been read. "I need longer" can open this page while off. */
    val enabled: StateFlow<Boolean?> =
        preferences.overrideEnabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** How an Override starts; null until it has been read. */
    val howToStart: StateFlow<TrustStart?> =
        preferences.overrideStart.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Whether a finished wait asks before it goes on, as on the block screens. */
    val askFirst: StateFlow<Boolean> =
        preferences.askBeforeOpening.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    private val strictModeGate = StrictModeGate(preferences)
    val challenge: StateFlow<ChallengeState?> = strictModeGate.challenge

    @OptIn(ExperimentalCoroutinesApi::class)
    val running: StateFlow<TrustRunningState?> = sessions.runningWithTimeLeft().flatMapLatest { current ->
        if (current == null) return@flatMapLatest flowOf(null)
        val apps = resolver.resolve(current.session.packages)
        sessions.notes(current.session.id).map { notes ->
            TrustRunningState(current.session.id, current.session.reason, current.leftMs, apps, notes)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        viewModelScope.launch {
            val installed = installedAppsRepository.getInstalledApps()
            val essentials = withContext(ioDispatcher) { essentialApps.packages() }
            val pickable = installed.filterNot { it.packageName in essentials }
                .sortedBy { it.appName.lowercase() }
            val names = pickable.mapTo(HashSet()) { it.packageName }
            _state.update { it.copy(isLoading = false, pickerApps = pickable) }
            setApps(sessions.last()?.packages.orEmpty().filter { it in names })
        }
    }

    fun editReason(value: String) {
        reason = value.replace('\n', ' ').take(TrustLimits.MAX_REASON_CHARS)
    }

    fun setLength(minutes: Int) = _state.update { it.copy(lengthMinutes = minutes) }

    fun setRemind(minutes: Int) = _state.update { it.copy(remindMinutes = minutes) }

    fun setOpenFeatures(open: Boolean) = _state.update { it.copy(openFeatures = open) }

    fun openPicker() = _state.update { it.copy(showPicker = true) }

    fun dismissPicker() = _state.update { it.copy(showPicker = false) }

    fun applyPicked(picked: Set<String>) {
        _state.update { it.copy(showPicker = false) }
        // Kept in the order they were picked: the ones already there first.
        val kept = _state.value.apps.map { it.packageName }.filter { it in picked }
        viewModelScope.launch { setApps(kept + (picked - kept.toSet())) }
    }

    fun removeApp(packageName: String) {
        viewModelScope.launch { setApps(_state.value.apps.map { it.packageName } - packageName) }
    }

    private suspend fun setApps(packages: List<String>) {
        val apps = resolver.resolve(packages)
        val features = packages.flatMapTo(LinkedHashSet()) { evaluateBlock.blockedFeaturesIn(it) }
        val nuke = preferences.nukeState.first()
        val essentials = withContext(ioDispatcher) { essentialApps.packages() }
        _state.update { state ->
            state.copy(
                apps = apps,
                features = features,
                openFeatures = state.openFeatures && features.isNotEmpty(),
                nuked = apps.filter { NukePolicy.isNuked(it.packageName, nuke, essentials) }
            )
        }
    }

    /** Changes how an Override starts, from now on. Something easier needs the code while Strict Mode is on. */
    fun setHowToStart(start: TrustStart) {
        viewModelScope.launch {
            if (TrustStart.isWeakening(preferences.overrideStart.first(), start)) {
                strictModeGate.run(text(R.string.settings_unlock_prompt_override_start)) {
                    preferences.setOverrideStart(start)
                }
            } else {
                preferences.setOverrideStart(start)
            }
        }
    }

    fun verifyChallenge(input: String) {
        viewModelScope.launch { strictModeGate.verifyAndRun(input) }
    }

    fun cancelChallenge() = strictModeGate.cancel()

    /** The hold or the wait was finished, or Start was tapped when it opens at once. */
    fun start() {
        val form = _state.value
        val request = TrustRequest.of(
            reason = reason,
            packages = form.apps.map { it.packageName },
            lengthMinutes = form.lengthMinutes,
            remindEveryMinutes = form.remindMinutes,
            openFeatures = form.openFeatures
        ) ?: return
        viewModelScope.launch {
            if (!preferences.overrideEnabled.first()) return@launch
            sessions.start(request)
            reason = ""
        }
    }
}
