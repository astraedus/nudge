package com.astraedus.nudge.ui.gallery

import com.astraedus.nudge.data.db.entity.UsageEvent
import com.astraedus.nudge.domain.text.raw
import com.astraedus.nudge.domain.usage.UsageArchivePlan
import com.astraedus.nudge.ui.screens.stats.HistoryAppRow
import com.astraedus.nudge.ui.screens.stats.HistoryRange
import com.astraedus.nudge.ui.screens.stats.UsageHistoryCalculator
import com.astraedus.nudge.ui.screens.stats.UsageHistoryUiState
import java.time.LocalDate
import java.time.ZoneId
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import com.astraedus.nudge.data.db.entity.AppGroup
import com.astraedus.nudge.data.db.entity.AppGroupMember
import com.astraedus.nudge.data.db.entity.BlockRule
import com.astraedus.nudge.data.repository.InstalledAppsRepository.AppInfo
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.nuke.NukeClockReading
import com.astraedus.nudge.domain.nuke.NukeKeyKind
import com.astraedus.nudge.domain.nuke.NukeTimer
import com.astraedus.nudge.domain.packages.AppCategory
import com.astraedus.nudge.domain.redirect.RedirectAppPolicy
import com.astraedus.nudge.ui.overlay.NudgeMessages
import com.astraedus.nudge.ui.overlay.OverlayBlockInfo
import com.astraedus.nudge.ui.screens.apps.AppListUiState
import com.astraedus.nudge.ui.screens.apps.buildManageAppsSections
import com.astraedus.nudge.ui.screens.home.HomeCharts
import com.astraedus.nudge.ui.screens.home.HomeUiState
import com.astraedus.nudge.ui.screens.home.NukeSummary
import com.astraedus.nudge.data.repository.TrustReceipt
import com.astraedus.nudge.domain.trust.TrustSession
import com.astraedus.nudge.ui.trust.TrustApp
import com.astraedus.nudge.ui.trust.TrustDoneState
import com.astraedus.nudge.ui.trust.TrustReceiptItem
import com.astraedus.nudge.ui.trust.TrustHome
import com.astraedus.nudge.ui.trust.TrustRunningState
import com.astraedus.nudge.ui.trust.TrustStartState
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.astraedus.nudge.ui.screens.home.TopBlockedApp
import com.astraedus.nudge.ui.screens.nuke.NukeUiState
import com.astraedus.nudge.ui.screens.stats.charts.DayData
import com.astraedus.nudge.ui.screens.stats.charts.TrendDay
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.compactDuration

/**
 * The fixed states [ScreenGalleryTest] renders. Fictional, never real user data, and free of
 * wall-clock reads (every timestamp is pinned), so a golden only changes when the UI does.
 *
 * Where production derives a value (Manage Apps sections, overlay copy), the fixture goes through
 * the production code rather than restating its output, so the golden shows what the app would.
 */
internal object GalleryFixtures {

    const val BLOCKED_PACKAGE = "com.instagram.android"
    const val BLOCKED_LABEL = "Instagram"

    /** A real shipped overlay line, so the golden shows the copy users see. */
    fun hardBlockMessage(): String = EnglishStrings.string(NudgeMessages.hardBlockMessageIds.first())

    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60 * MINUTE_MS

    /** Real shipped delay-screen lines (NudgeMessages), so the golden shows the copy users see. */
    fun delayTitle(): String = EnglishStrings.string(NudgeMessages.delayTitleIds.first())
    fun delaySubtitle(): String = EnglishStrings.string(NudgeMessages.delaySubtitleIds.first())

    /** A 90-minute daily limit with 1h 12m used today, so the two lines beside each other agree. */
    const val DELAY_DAILY_LIMIT_MINUTES = 90
    private const val DELAY_USED_TODAY_MS = 72 * MINUTE_MS
    const val DELAY_REMAINING_TODAY_MS = DELAY_DAILY_LIMIT_MINUTES * MINUTE_MS - DELAY_USED_TODAY_MS

    /** The line through the production function, never retyped copy. */
    fun todayUsageLine(): UiText? = OverlayBlockInfo.todayUsageLine(BLOCKED_LABEL, DELAY_USED_TODAY_MS)

    /**
     * A typical mid-week dashboard: protection on, usage permission granted, a week of history
     * with today (Sun, the last entry) part-way through. Hand-written: the chart builder reads the
     * clock and the database, and a golden needs neither.
     */
    fun home(): HomeUiState {
        val screenTime = listOf(
            DayData("Mon", 2 * HOUR_MS + 40 * MINUTE_MS),
            DayData("Tue", 3 * HOUR_MS + 5 * MINUTE_MS),
            DayData("Wed", 1 * HOUR_MS + 50 * MINUTE_MS),
            DayData("Thu", 2 * HOUR_MS + 10 * MINUTE_MS),
            DayData("Fri", 2 * HOUR_MS + 55 * MINUTE_MS),
            DayData("Sat", 1 * HOUR_MS + 38 * MINUTE_MS),
            DayData("Sun", 2 * HOUR_MS + 14 * MINUTE_MS)
        )
        val trend = listOf(
            TrendDay("Mon", blockedCount = 9, walkedAwayCount = 3),
            TrendDay("Tue", blockedCount = 12, walkedAwayCount = 4),
            TrendDay("Wed", blockedCount = 6, walkedAwayCount = 3),
            TrendDay("Thu", blockedCount = 8, walkedAwayCount = 2),
            TrendDay("Fri", blockedCount = 11, walkedAwayCount = 5),
            TrendDay("Sat", blockedCount = 4, walkedAwayCount = 2),
            TrendDay("Sun", blockedCount = 7, walkedAwayCount = 3)
        )
        return HomeUiState(
            isGlobalEnabled = true,
            todayTotalUsageFormatted = compactDuration(2 * HOUR_MS + 14 * MINUTE_MS),
            activeAppCount = 6,
            blockedCountToday = 7,
            changedMindCountToday = 3,
            allTimeBlockedCount = 412,
            allTimeChangedMindCount = 138,
            hasUsagePermission = true,
            charts = HomeCharts(
                weeklyScreenTime = screenTime,
                weeklyTrend = trend,
                weekTotalMs = screenTime.sumOf { it.totalMs },
                weekBlocked = trend.sumOf { it.blockedCount },
                weekWalkedAway = trend.sumOf { it.walkedAwayCount }
            ),
            weekTotalFormatted = compactDuration(screenTime.sumOf { it.totalMs }),
            // icon = null: the card's generic glyph. A launcher icon would need a real
            // PackageManager, which is exactly what this JVM render does not have.
            topBlocked = listOf(
                TopBlockedApp(BLOCKED_PACKAGE, BLOCKED_LABEL, icon = null, count = 21),
                TopBlockedApp("com.google.android.youtube", "YouTube", icon = null, count = 18),
                TopBlockedApp("com.reddit.frontpage", "Reddit", icon = null, count = 12)
            )
        )
    }

    /** Nuke set up (a key exists) but idle, guarding four apps. */
    fun nukeSummary(): NukeSummary = NukeSummary(active = false, hasKey = true, appCount = 4)

    /** The Nuke screen's off card with a key paired and a custom 16-hour code lock picked (#198). */
    fun nukeOffCustomLock(): NukeUiState = NukeUiState(
        loading = false,
        active = false,
        hasKey = true,
        keyKind = NukeKeyKind.GENERATED_QR,
        nukedCount = 3,
        timerChoiceMinutes = 16 * 60
    )

    /** The Nuke screen's ON card, three apps nuked. */
    fun nukeOn(): NukeUiState = nukeOffCustomLock().copy(active = true, timerChoiceMinutes = NukeTimer.MAX_CHOICE_MINUTES)

    /**
     * Time left on a 7-day code lock (#198) after 4 days 21 hours of phone time: 2 days 3 hours,
     * computed by the production timer on pinned clock readings, never the wall clock.
     */
    fun nukeLongLockLeftMs(): Long {
        val hour = 60 * 60_000L
        val start = NukeClockReading(elapsedMs = 0, bootCount = 1)
        return NukeTimer.start(NukeTimer.MAX_CHOICE_MINUTES, start)!!
            .remainingMs(NukeClockReading(elapsedMs = (4 * 24 + 21) * hour, bootCount = 1))
    }

    /**
     * A typical Manage Apps list, built by the production [buildManageAppsSections]:
     * a "Social" category group on Delay, YouTube on Breathing with a 30-minute limit, Reddit with
     * a switched-off Hard Block, and unruled apps (one without an icon, to show the fallback).
     */
    fun manageApps(): AppListUiState {
        val installed = listOf(
            app(BLOCKED_PACKAGE, BLOCKED_LABEL, AppCategory.SOCIAL, 0xFFC13584),
            app("com.zhiliaoapp.musically", "TikTok", AppCategory.SOCIAL, 0xFF111111),
            app("com.google.android.youtube", "YouTube", AppCategory.VIDEO, 0xFFFF0000),
            app("com.reddit.frontpage", "Reddit", AppCategory.NEWS, 0xFFFF4500),
            app("com.android.chrome", "Chrome", AppCategory.PRODUCTIVITY, 0xFF4285F4),
            app("com.spotify.music", "Spotify", AppCategory.AUDIO, 0xFF1DB954),
            app("com.duolingo", "Duolingo", AppCategory.UNDEFINED, null)
        )
        val social = AppGroup(id = 1, name = "Social", categories = AppCategory.SOCIAL.name)
        val rules = listOf(
            BlockRule(id = 1, groupId = social.id, mode = BlockMode.DELAY.name, createdAt = 0),
            BlockRule(
                id = 2,
                packageName = "com.google.android.youtube",
                mode = BlockMode.BREATHING.name,
                dailyLimitMinutes = 30,
                createdAt = 0
            ),
            BlockRule(
                id = 3,
                packageName = "com.reddit.frontpage",
                mode = BlockMode.HARD_BLOCK.name,
                enabled = false,
                createdAt = 0
            )
        )
        return AppListUiState(
            sections = buildManageAppsSections(
                installed = installed,
                groups = listOf(social),
                members = emptyList<AppGroupMember>(),
                rules = rules,
                essentials = emptySet(),
                browsers = setOf("com.android.chrome"),
                query = "",
                titleText = EnglishStrings::resolve
            ),
            isLoading = false
        )
    }

    /**
     * A full list of redirect apps (#197), in the order picked: one name long enough to be cut
     * short under its bubble, and one app without an icon, to show the initial it falls back to.
     */
    fun redirectApps(): List<AppInfo> = listOf(
        app("org.wikipedia", "Wikipedia", AppCategory.NEWS, 0xFF333333),
        app("com.duolingo", "Duolingo", AppCategory.UNDEFINED, null),
        app("com.google.android.calendar", "Google Calendar", AppCategory.PRODUCTIVITY, 0xFF1A73E8),
        app("com.spotify.music", "Spotify", AppCategory.AUDIO, 0xFF1DB954)
    ).take(RedirectAppPolicy.MAX_APPS)

    /** The redirect picker's rows: the picked apps plus two more, which the cap leaves disabled. */
    fun redirectPickerCandidates(): List<AppInfo> = redirectApps() + listOf(
        app("org.tasks", "Tasks", AppCategory.PRODUCTIVITY, 0xFF6750A4),
        app("com.android.chrome", "Chrome", AppCategory.PRODUCTIVITY, 0xFF4285F4)
    )

    private fun trustApp(app: AppInfo) = TrustApp(app.packageName, app.appName, app.icon?.toBitmap(96, 96)?.asImageBitmap())

    private fun trustApps() = listOf(
        app("com.twitter.android", "Twitter", AppCategory.SOCIAL, 0xFF1D9BF0),
        app(BLOCKED_PACKAGE, BLOCKED_LABEL, AppCategory.SOCIAL, 0xFFE1306C)
    ).map(::trustApp)

    const val TRUST_REASON = "Message people about the meetup"
    val trustNotes = listOf("Wrote to 12 people", "Posted the photos from Saturday")
    const val TRUST_LEFT_MS = 35 * MINUTE_MS

    /** The Override form filled in, with a Reels block to keep (#261). */
    fun trustStart() = TrustStartState(isLoading = false, apps = trustApps(), features = setOf("REELS"))

    fun trustRunning() = TrustRunningState(1L, TRUST_REASON, TRUST_LEFT_MS, trustApps(), trustNotes)

    fun trustHomeRunning() = TrustHome.Running(TRUST_REASON, TRUST_LEFT_MS)

    private fun trustSession(id: Long, plannedMs: Long, usedMs: Long, reason: String = TRUST_REASON) = TrustSession(
        id = id,
        reason = reason,
        packages = trustApps().map { it.packageName },
        startedAtMs = 0L,
        plannedMs = plannedMs,
        remindEveryMinutes = 25,
        openFeatures = false,
        startedElapsedMs = 0L,
        bootCount = 1,
        endedAtMs = plannedMs,
        usedMs = usedMs,
        closed = true
    )

    fun trustDone() = TrustDoneState(
        session = trustSession(1, HOUR_MS, 41 * MINUTE_MS),
        apps = trustApps(),
        notes = trustNotes,
        offerPhoto = true,
        photo = null
    )

    fun receipts(): List<TrustReceiptItem> = listOf(
        TrustReceiptItem(TrustReceipt(trustSession(2, HOUR_MS, 41 * MINUTE_MS), trustNotes), trustApps()),
        TrustReceiptItem(
            TrustReceipt(
                trustSession(1, 72 * HOUR_MS, 320 * MINUTE_MS, "Keep up with the conference")
                    .copy(photo = "1.jpg"),
                listOf("Met the people from the Tuesday talk")
            ),
            trustApps()
        )
    )

    /** Stands in for a stored photo: a flat picture, 4:3. */
    fun receiptPhoto(): Bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        .apply { eraseColor(0xFF8AA399.toInt()) }

    /** A flat brand-coloured tile standing in for a launcher icon; null = no icon at all. */
    private fun app(pkg: String, name: String, category: AppCategory, color: Long?): AppInfo {
        val icon: Drawable? = color?.let {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24f
                setColor(it.toInt())
                setSize(96, 96)
            }
        }
        return AppInfo(packageName = pkg, appName = name, icon = icon, category = category)
    }

    /**
     * A fictional year for the History screen: a slow improvement, heavier weekends, a little
     * noise. [daysKept] is how far back screen time was saved (block history always covers it all).
     */
    fun usageHistory(range: HistoryRange, selected: Int? = null, daysKept: Int = 400): UsageHistoryUiState {
        val zone = ZoneId.of("Australia/Brisbane")
        val today = LocalDate.of(2026, 12, 21)
        val now = today.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
        val apps = listOf("Instagram" to 70, "YouTube" to 55, "Reddit" to 30, "TikTok" to 22, "Chrome" to 18, "Maps" to 6)
        val rows = ArrayList<UsageArchivePlan.Row>()
        val events = ArrayList<UsageEvent>()
        for (back in 0 until 400) {
            val day = today.minusDays(back.toLong())
            val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
            // A slow improvement over the year, heavier weekends, and a little day-to-day noise.
            val trend = 0.75 + 0.5 * back / 400.0
            val weekend = if (day.dayOfWeek.value >= 6) 1.3 else 1.0
            val noise = 0.8 + ((back * 37) % 40) / 100.0
            if (back < daysKept) {
                apps.forEachIndexed { i, (name, minutes) ->
                    val wobble = 0.7 + ((back * (i + 3) * 13) % 60) / 100.0
                    rows += UsageArchivePlan.Row(start, name, (minutes * 60_000L * trend * weekend * noise * wobble).toLong())
                }
            }
            val shown = (6 * trend * weekend * noise).toInt()
            repeat(shown) { n ->
                val at = start + (8 + n) * 3_600_000L
                events += UsageEvent(packageName = "Instagram", timestamp = at, wasBlocked = true, blockMode = "DELAY")
                if ((n + back) % 3 == 0) {
                    events += UsageEvent(packageName = "Instagram", timestamp = at + 1, wasBlocked = true, blockMode = "DELAY", userChangedMind = true)
                }
            }
        }
        val built = UsageHistoryCalculator().build(rows, events, range, now, zone)
        return UsageHistoryUiState(
            isLoading = false,
            history = built,
            apps = built.topApps.map { HistoryAppRow(it.packageName, raw(it.packageName), null, it.ms) },
            selectedBucket = selected
        )
    }
}
