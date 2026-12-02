package com.astraedus.nudge.data.repository

import android.content.Context
import android.content.Intent
import com.astraedus.nudge.data.preferences.NudgePreferences
import com.astraedus.nudge.di.IoDispatcher
import com.astraedus.nudge.domain.redirect.RedirectAppPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where [RedirectAppPolicy] meets the device: the saved choice, the rules and groups, the Nuke list,
 * and PackageManager. Every DECISION is the policy's; this class only gathers its inputs.
 *
 * Used by the block overlay (the bubble) and by Settings (the row), through one
 * `RedirectAppController`, so both surfaces offer the same apps and refuse the same ones.
 */
@Singleton
class RedirectAppRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: NudgePreferences,
    private val blockRuleRepository: BlockRuleRepository,
    private val installedAppsRepository: InstalledAppsRepository,
    private val deviceGroupMembers: DeviceGroupMembers,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {

    /**
     * Every package that may not be the redirect app right now. [blockPackages] are the packages of
     * the block on screen (empty from Settings).
     */
    suspend fun excluded(blockPackages: Set<String> = emptySet()): Set<String> {
        val rules = blockRuleRepository.getEnabledRules().first()
        val groupIds = rules.mapNotNull { it.groupId }.toSet()
        // A group's members are resolved (spec 5.2): a category app is in it without a row of its
        // own ([DeviceGroupMembers], which reads the installed apps only when a group checks a category).
        val members = deviceGroupMembers.of(groupIds)
        val targets = RedirectAppPolicy.ruleTargets(
            rules.map { RedirectAppPolicy.RuleTarget(it.packageName, it.groupId, it.enabled) },
            members
        )
        return RedirectAppPolicy.excluded(
            ownPackage = context.packageName,
            ruleTargets = targets,
            nukeList = preferences.nukeState.first().packages,
            blockPackages = blockPackages
        )
    }

    /**
     * The apps the bubbles should show, in the order picked; empty for the empty state. Re-checked
     * on every call, so an app that has since been uninstalled or blocked is skipped instead of
     * crashing or launching into another block.
     */
    suspend fun current(blockPackages: Set<String> = emptySet()): List<InstalledAppsRepository.AppInfo> {
        // Nothing saved is the common case and costs no rule or PackageManager reads at all; the
        // overlay calls this on its render path.
        val saved = preferences.redirectAppPackages.first()
        if (saved.isEmpty()) return emptyList()
        return resolveSaved(saved, excluded(blockPackages)).map { pkg ->
            InstalledAppsRepository.AppInfo(
                packageName = pkg,
                appName = installedAppsRepository.resolveAppName(pkg),
                icon = installedAppsRepository.resolveIcon(pkg)
            )
        }
    }

    /**
     * What the picker starts with as "picked": the saved apps that are still installed and that no
     * rule or Nuke list has claimed since, in order. Deliberately NOT narrowed by the block on
     * screen: an app hidden only there (the browser of a web block) is still one of the user's
     * picks, still counts toward the cap, and survives the next save ([RedirectAppPolicy.sanitize]).
     * Uninstalled or since-blocked apps are not, and the next save drops them.
     */
    suspend fun selection(): List<String> {
        val saved = preferences.redirectAppPackages.first()
        if (saved.isEmpty()) return emptyList()
        return resolveSaved(saved, excluded())
    }

    /** The picker's rows: launchable apps the policy allows, alphabetical. */
    suspend fun candidates(blockPackages: Set<String> = emptySet()): List<InstalledAppsRepository.AppInfo> =
        RedirectAppPolicy.pickerRows(
            installed = installedAppsRepository.getInstalledApps(),
            excluded = excluded(blockPackages),
            query = ""
        ) { RedirectAppPolicy.Candidate(it.packageName, it.appName) }

    /**
     * Save [packages] as the redirect apps, in order. What is written is
     * [RedirectAppPolicy.sanitize]'s answer, never the raw request: the picker already hides every
     * app the policy refuses, this is the same rule at the write. Returns what was saved.
     */
    suspend fun save(packages: List<String>, blockPackages: Set<String> = emptySet()): List<String> {
        // One rule/group read, not two: a category group can mean listing every installed app.
        val always = excluded()
        val kept = RedirectAppPolicy.sanitize(
            requested = packages,
            previouslySaved = preferences.redirectAppPackages.first(),
            excludedAlways = always,
            excludedHere = always + blockPackages.filterTo(mutableSetOf()) { it.isNotBlank() }
        )
        // NonCancellable: the overlay's scope dies with the activity, and a walk-away right after a
        // pick must not leave the screen saying one thing and the preference another.
        withContext(NonCancellable) { preferences.setRedirectAppPackages(kept) }
        return kept
    }

    /** [saved] through [RedirectAppPolicy.resolveAll], with every PackageManager read on IO. */
    private suspend fun resolveSaved(saved: List<String>, excluded: Set<String>): List<String> {
        val launchable = withContext(ioDispatcher) { saved.associateWith { isLaunchable(it) } }
        return RedirectAppPolicy.resolveAll(saved, isLaunchable = { launchable[it] == true }, excluded = excluded)
    }

    /**
     * The intent that opens [packageName] in its own task, or null when it has no launcher entry
     * (uninstalled, disabled). `QUERY_ALL_PACKAGES` is declared in the manifest, so every installed
     * package is visible on API 30+.
     */
    fun launchIntent(packageName: String): Intent? =
        context.packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun isLaunchable(packageName: String): Boolean =
        try {
            launchIntent(packageName) != null
        } catch (_: Exception) {
            false
        }
}
