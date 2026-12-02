package com.astraedus.nudge.ui.redirect

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.astraedus.nudge.data.repository.InstalledAppsRepository
import com.astraedus.nudge.data.repository.RedirectAppRepository
import com.astraedus.nudge.domain.redirect.RedirectAppPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The redirect apps' UI state, shared by the block overlay (the bubbles) and Settings (the row), so
 * both surfaces open the same picker over the same list and save through the same refusal.
 *
 * Plain state holder, not a ViewModel: the overlay builds one per block delivery (with the block's
 * own packages excluded and the current choice already resolved, so the bubbles are right on the
 * first frame), Settings keeps one in its ViewModel.
 *
 * @param blockPackages the packages of the block on screen, never offered and never accepted.
 */
@Stable
class RedirectAppController(
    private val repository: RedirectAppRepository,
    private val scope: CoroutineScope,
    private val blockPackages: Set<String> = emptySet(),
    initialTargets: List<InstalledAppsRepository.AppInfo> = emptyList()
) {
    /** What the bubbles show, in order; empty is the empty state. */
    var targets: List<InstalledAppsRepository.AppInfo> by mutableStateOf(initialTargets)
        private set

    var pickerOpen: Boolean by mutableStateOf(false)
        private set

    /** The picker's rows; null while loading. */
    var candidates: List<InstalledAppsRepository.AppInfo>? by mutableStateOf(null)
        private set

    /** The picker's ticked apps, in the order picked (see [RedirectAppRepository.selection]). */
    var selected: List<String> by mutableStateOf(emptyList())
        private set

    private var loadJob: Job? = null

    /**
     * One save at a time, each writing the NEWEST [selected]. Two quick taps launch two saves; each
     * reads the rules before writing, so without this the first could land last and undo the second.
     */
    private val writeLock = Mutex()

    /** True once the user picked or removed an app here; a late first-frame answer never overrides that. */
    private var changedHere = false

    /**
     * The first frame went out before the saved choice resolved (a slow phone, see
     * [FirstFrameLookup]): show it as soon as [resolve] answers, unless the user has already picked
     * or removed one on this screen in the meantime.
     */
    fun showWhenResolved(resolve: suspend () -> List<InstalledAppsRepository.AppInfo>) {
        scope.launch {
            val late = resolve()
            if (!changedHere) targets = late
        }
    }

    fun openPicker() {
        pickerOpen = true
        loadJob?.cancel()
        loadJob = scope.launch {
            // The ticks before the rows: no row is tappable until both are in. Behind the write
            // lock, so a reopen right after a tap reads that tap's save, not the list before it.
            selected = writeLock.withLock { repository.selection() }
            candidates = repository.candidates(blockPackages)
        }
    }

    fun dismissPicker() {
        pickerOpen = false
    }

    /** Tick or untick [packageName] ([RedirectAppPolicy.toggle]), saved at once. */
    fun toggle(packageName: String) {
        val next = RedirectAppPolicy.toggle(selected, packageName)
        if (next == selected) return
        selected = next
        changedHere = true
        scope.launch {
            writeLock.withLock {
                repository.save(selected, blockPackages)
                targets = repository.current(blockPackages)
            }
        }
    }

    /** Re-read the saved choice (Settings, on entry). */
    fun refresh() {
        scope.launch { targets = repository.current(blockPackages) }
    }
}
