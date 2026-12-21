package com.astraedus.nudge.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import com.astraedus.nudge.data.preferences.NudgePreferences
import com.astraedus.nudge.domain.apps.InAppFeature
import com.astraedus.nudge.domain.interaction.SyntheticClickWindow
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.model.BlockDecision
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.surfaces.FollowingSteer
import com.astraedus.nudge.domain.surfaces.HostSurface
import com.astraedus.nudge.domain.surfaces.PlatformSurfaces
import com.astraedus.nudge.domain.surfaces.PlatformSurfacesRegistry
import com.astraedus.nudge.domain.surfaces.SteerAction
import com.astraedus.nudge.domain.surfaces.SteerRecipe
import com.astraedus.nudge.domain.surfaces.TabCoverDecider
import com.astraedus.nudge.domain.surfaces.TabCoverEffect
import com.astraedus.nudge.domain.surfaces.TabCoverPlacement
import com.astraedus.nudge.domain.usecase.EvaluateBlockUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What Nudge does INSIDE a supported host app, beyond blocking it: the Reels tab cover (Tab Vanish)
 * and the Following steer. The selectors are `domain/surfaces`, the decisions are [TabCoverDecider]
 * and [FollowingSteer]; this class reads the node tree, asks them, and acts.
 *
 * [followingSteer] and [syntheticClicks] are the accessibility service's own instances, not this
 * class's: the service resets them when the visit ends and reads them on the counting path.
 */
internal class HostSurfaceActuator(
    private val service: AccessibilityService,
    private val log: NudgeLog,
    private val scope: CoroutineScope,
    private val steerExecutor: FollowingSteerExecutor,
    private val tabCover: TabCoverOverlayManager,
    private val evaluateBlock: EvaluateBlockUseCase,
    private val preferences: NudgePreferences,
    private val followingSteer: FollowingSteer,
    private val syntheticClicks: SyntheticClickWindow
) {

    /**
     * Show / move / hide / leave-alone for the Reels tab cover. Pure; holds no state of its own
     * beyond what it is handed, so the "is a cover up, and where" question has exactly one owner
     * ([TabCoverOverlayManager]).
     */
    private val tabCoverDecider = TabCoverDecider()

    /**
     * Maintain the two IN-HOST-APP surfaces for [packageName]: the Reels tab cover (Tab Vanish) and
     * the Following steer. Called from the service's `detectAndEvaluateFeature` with the tree read it already did.
     *
     * ## Everything the node tree is asked is asked HERE, synchronously, before anything suspends
     *
     * Both features need a database read (the block decision, the per-rule steer toggle) and an
     * [AccessibilityNodeInfo] is only valid while its window is. So this function converts the tree
     * into PURE VALUES on the event thread -- a classified [HostSurface], a boolean, a
     * [TabCoverPlacement] -- and everything past the `launch` reasons about those values. It is the
     * same boundary `AccessibilityEventRecord` draws for the event pipeline, and for the same
     * reason: what crosses a suspend point has to be data, not a handle.
     *
     * The one exception is the steer's tap, which needs a live node and therefore re-reads the tree
     * on the main thread -- but only on the rare tick where a tap is actually due (once per arrival),
     * never in the steady state.
     */
    fun maintain(packageName: String, rootNode: AccessibilityNodeInfo) {
        val surfaces = PlatformSurfacesRegistry.forPackage(packageName) ?: return

        val executor = steerExecutor
        val surface = surfaces.classify(executor.observe(rootNode, surfaces))
        val menuVisible = surfaces.followingSteer?.let { executor.isMenuVisible(rootNode, it) } ?: false

        // The tab we would cover, if any is on screen at all. Absent inside the reel player, a
        // story, a DM thread and the Following screen -- all of which drop the nav bar entirely.
        val vanishable = surfaces.vanishableTabs.entries.firstNotNullOfOrNull { (feature, locator) ->
            HostNodeFinder.findPlacement(rootNode, locator)?.let { feature to it }
        }

        scope.launch {
            if (!preferences.isGlobalEnabled.first()) return@launch
            maintainTabCover(packageName, surfaces, vanishable)
            maintainFollowingSteer(packageName, surfaces, surface, menuVisible)
        }
    }

    /**
     * Draw, move or drop the cover over [packageName]'s vanishable tab.
     *
     * The cover is wanted only where the decision for that FEATURE is a hard block and the deciding
     * rule opted in -- which is what makes Anti's headline behaviour fall out of the existing rule
     * model rather than needing a mechanism of its own: a `NONE` + daily-limit rule evaluates to
     * `HARD_BLOCK` the moment the budget is spent, so the tab goes on its own, on the same tick the
     * limit is crossed, with nothing here that knows what a daily limit is.
     *
     * DELAY / HOLD / BREATHING deliberately do not qualify. Those modes are friction with a choice
     * at the end of it, and the tab has to stay tappable to reach the interstitial -- covering it
     * would remove the choice the mode exists to offer.
     */
    private suspend fun maintainTabCover(
        packageName: String,
        surfaces: PlatformSurfaces,
        vanishable: Pair<String, TabCoverPlacement>?
    ) {
        val cover = tabCover

        val requested = vanishable != null && run {
            val decision = evaluateBlock.invoke(
                packageName = packageName,
                detectedFeature = vanishable.first
            )
            decision is BlockDecision.Block &&
                decision.mode == BlockMode.HARD_BLOCK &&
                decision.tabVanish
        }

        val effect = tabCoverDecider.decide(
            vanishRequested = requested,
            bounds = vanishable?.second,
            shown = cover.shownPlacement()
        )
        if (effect is TabCoverEffect.None) return

        cover.apply(
            packageName = packageName,
            effect = effect,
            color = surfaces.navBarColor(isNightMode()),
            label = coverLabel(vanishable?.first)
        )
    }

    /**
     * Steer [packageName]'s home feed to its Following feed, at most once per arrival.
     *
     * The decision is [FollowingSteer]'s; this function only supplies the observation and performs
     * whatever it asks for. When the per-rule toggle is off the state machine is RESET rather than
     * simply skipped, so switching the toggle on mid-session starts from a clean arrival instead of
     * inheriting an "already steered" that was recorded while the feature was inert.
     */
    private suspend fun maintainFollowingSteer(
        packageName: String,
        surfaces: PlatformSurfaces,
        surface: HostSurface,
        menuVisible: Boolean
    ) {
        val recipe = surfaces.followingSteer ?: return

        if (!evaluateBlock.isFollowingSteerEnabled(packageName)) {
            followingSteer.reset()
            return
        }

        val action = followingSteer.onObservation(
            surface = surface,
            inHostApp = true,
            menuVisible = menuVisible,
            // Monotonic, for the reason `sittingClock` is: this measures "how long have we been
            // waiting for the menu", and an epoch clock can jump backwards mid-wait.
            nowMs = android.os.SystemClock.elapsedRealtime()
        )
        if (action is SteerAction.None) return

        withContext(Dispatchers.Main) { performSteerAction(action, recipe, packageName) }
    }

    /**
     * Resolve a steer attempt that is ALREADY in flight, off the debounced feature path.
     *
     * Asks only "is the menu up", which is the one thing a caller here can actually vouch for, and
     * lets [FollowingSteer.resolvePending] decide. Main thread, no suspend, no database read: the
     * toggle was already checked when the attempt was started, and re-reading it here would put a
     * Room query on the burst of content changes the opening menu produces.
     */
    fun completePendingSteer(packageName: String) {
        val surfaces = PlatformSurfacesRegistry.forPackage(packageName) ?: return
        val recipe = surfaces.followingSteer ?: return

        val menuRoot = findMenuRoot(recipe)
        val action = followingSteer.resolvePending(
            menuVisible = menuRoot != null,
            nowMs = android.os.SystemClock.elapsedRealtime()
        )
        if (action is SteerAction.None) return
        performSteerAction(action, recipe, packageName, menuRoot)
    }

    /**
     * The root of whichever window currently holds the dropdown, or null when it is not up.
     *
     * Checks the active window first and then every other window, because a dropdown is a POPUP and
     * we cannot assume which window `rootInActiveWindow` will hand back while one is open -- the
     * recorded device dump of that moment contains the popup alone, with none of the activity's own
     * chrome. Searching one window would make this feature depend on an ordering nobody controls.
     * `flagRetrieveInteractiveWindows` is already set in the service config, so the list is available.
     *
     * Only ever called while an attempt is pending, so the per-window `root` binder reads are paid
     * for a few hundred milliseconds once per home-feed arrival, not on the hot path.
     */
    private fun findMenuRoot(recipe: SteerRecipe): AccessibilityNodeInfo? {
        val executor = steerExecutor
        try {
            service.rootInActiveWindow?.let { if (executor.isMenuVisible(it, recipe)) return it }
        } catch (_: Exception) {
            // fall through to the full window sweep
        }
        return try {
            service.windows.orEmpty().firstNotNullOfOrNull { window ->
                val root = try { window.root } catch (_: Exception) { null }
                root?.takeIf { executor.isMenuVisible(it, recipe) }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Perform one steer action on the main thread, and mark it as OURS so the interaction counter
     * does not attribute our click to the user.
     */
    private fun performSteerAction(
        action: SteerAction,
        recipe: SteerRecipe,
        packageName: String,
        knownMenuRoot: AccessibilityNodeInfo? = null
    ) {
        if (action is SteerAction.CloseMenu) {
            // We opened this dropdown and could not finish; leaving it hanging over the user's feed
            // is a half-performed interaction in someone else's app, which is worse than not acting.
            //
            // BUT THE BACK PRESS IS GUARDED, and this is the important half. `CloseMenu` is emitted
            // on TIMEOUT, i.e. precisely when we could NOT see the menu -- which covers two very
            // different situations: the menu is open and we failed to find it, or the user already
            // dismissed it themselves. Pressing back blindly is only correct in the first. In the
            // second it is a back navigation the user did not ask for, inside their app, possibly
            // out of the feed or out of Instagram entirely. So we look ONE more time, across every
            // window, and press back only with the menu actually in front of us. No evidence, no
            // action: the same fail-toward-doing-nothing this whole feature is built on.
            val stillOpen = findMenuRoot(recipe) != null
            if (!stillOpen) {
                log.i(
                    "following steer gave up, menu already gone package=$packageName"
                )
                return
            }
            val dismissed = try {
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            } catch (e: Exception) {
                log.w("following steer menu dismiss failed", e)
                false
            }
            log.i(
                "following steer gave up and closed the menu dismissed=$dismissed package=$packageName"
            )
            return
        }

        val root = knownMenuRoot
            ?: try { service.rootInActiveWindow } catch (_: Exception) { null }
        if (root == null) {
            log.d("following steer skipped action=$action reason=no_root")
            return
        }

        // BEFORE the click, not after: the accessibility event our own click produces can be
        // delivered before `execute` returns.
        syntheticClicks.onDispatch(android.os.SystemClock.elapsedRealtime())
        val performed = steerExecutor.execute(root, recipe, action)

        // `i`, not `d`, and this is the one line in the feature that earns it: this is Nudge
        // performing a CLICK inside somebody else's app. Debug logging is off by default, so a
        // `d` here would make the only action this app takes in another app invisible in every
        // field report -- the failure this repo has paid for twice ("a surface you cannot
        // observe cannot be debugged"). At most two lines per home-feed arrival, so it cannot
        // flood. `performed=false` is the interesting half: the node was absent and the steer
        // silently did nothing, which is the designed failure and otherwise looks identical to
        // never having run.
        log.i(
            "following steer action=$action performed=$performed package=$packageName"
        )
    }

    /**
     * Whether the device is in dark mode, which is what the host app's nav-bar colour follows.
     *
     * Read per call rather than cached: the user can flip the system theme (or cross a scheduled
     * light/dark boundary) while sitting in the app, and a cached white rectangle on a black nav bar
     * is the single most visible way this feature can look broken.
     */
    private fun isNightMode(): Boolean =
        (service.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    /**
     * What TalkBack says about the covered tab.
     *
     * DERIVED from the feature enum rather than written out: this app's own accessibility service
     * is what puts a blank region over somebody's navigation bar, so leaving it unlabelled would be
     * the wrong end of that -- and a hand-typed "Reels" here would be a second name for a thing that
     * already has one (`docs/TESTING.md`, fixture honesty).
     */
    private fun coverLabel(featureKey: String?): String {
        // Only the feature's name: the cover adds "blocked by Nudge" itself
        // ([TabCoverOverlayManager.describeCover]). Saying it here as well made TalkBack read
        // "Instagram Reels blocked by Nudge blocked by Nudge". Unknown feature: blank, and the cover
        // says "Blocked by Nudge".
        val feature = InAppFeature.forKey(featureKey) ?: return ""
        return service.getString(feature.nameRes)
    }
}
