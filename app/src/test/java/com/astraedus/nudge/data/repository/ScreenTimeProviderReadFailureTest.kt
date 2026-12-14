package com.astraedus.nudge.data.repository

import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.BadParcelableException
import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.domain.usage.HourlyUsageAccumulator
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * K022 (Play vitals group 30d5ab9b, 1.34.1 / vc89, Android 16): the Home screen's 30 s screen-time
 * poll crashed the app. `UsageStatsManager.queryEvents` threw `BadParcelableException` from
 * `ParcelableUsageEventList.<init>` (on Android 15+ a large result arrives in slices fetched by a
 * second binder call, and that fetch failed), and every read in [ScreenTimeProvider] caught only
 * `SecurityException`, although `getWeeklyUsage`'s own KDoc promised a zeroed window on a read
 * failure.
 *
 * Each test makes the platform read throw the crash's own exception type and asserts the read's
 * documented failure result comes back instead. On the pre-fix code every test here except the
 * permission pin fails with that exception escaping, which is the crash.
 *
 * Layer: L1 with a stand-in for the binder read. The failure cannot be produced on the bench Pixel
 * (Android 12 has no sliced event list) or an emulator on demand; what has to hold is that the
 * exception stops HERE, and that is a JVM-visible fact.
 */
class ScreenTimeProviderReadFailureTest {

    private val timeTracker = TimeTracker()

    /** The crash's own exception type, as `ParcelableUsageEventList.<init>` throws it. */
    private val badParcel = BadParcelableException("Failed to retrieve parcelable list slice")

    private fun provider(read: () -> Nothing): ScreenTimeProvider {
        val usm = mockk<UsageStatsManager>()
        every { usm.queryEvents(any(), any()) } answers { read() }
        val context = mockk<Context>()
        every { context.getSystemService(Context.USAGE_STATS_SERVICE) } returns usm
        return ScreenTimeProvider(context, timeTracker)
    }

    // A window that has already started, so every read reaches queryEvents.
    private val today = timeTracker.startOfToday()
    private val now = System.currentTimeMillis()

    @Test
    fun `the weekly read returns the zeroed window when the event slices cannot be fetched`() {
        val weekly = provider { throw badParcel }.getWeeklyUsage(today)

        val days = weekly.dailyTotals()
        assertEquals(ScreenTimeProvider.WEEK_DAYS, days.size)
        assertTrue("expected a zeroed window, got $days", days.all { it == 0L })
        assertEquals(0L, weekly.totalOn(today))
    }

    @Test
    fun `the hourly reads return 24 empty hours when the event slices cannot be fetched`() {
        val p = provider { throw badParcel }
        assertEquals(HourlyUsageAccumulator.empty(), p.getHourlyScreenTime(today, now))
        assertEquals(HourlyUsageAccumulator.empty(), p.getPerAppHourlyScreenTime("com.example.app", today, now))
    }

    @Test
    fun `the session read returns no apps when the event slices cannot be fetched`() {
        assertEquals(emptyMap<String, ScreenTimeProvider.SessionStats>(),
            provider { throw badParcel }.getPerAppSessionStats(today, now))
    }

    @Test
    fun `any other runtime failure of the binder read is a read failure too, not a crash`() {
        // A dead system_server or an oversized reply reaches us as other RuntimeExceptions.
        val weekly = provider { throw IllegalStateException("binder died") }.getWeeklyUsage(today)
        assertTrue(weekly.dailyTotals().all { it == 0L })
    }

    @Test
    fun `missing usage access still reads as no usage, as before`() {
        val p = provider { throw SecurityException("no usage access") }
        assertTrue(p.getWeeklyUsage(today).dailyTotals().all { it == 0L })
        assertEquals(emptyMap<String, ScreenTimeProvider.SessionStats>(), p.getPerAppSessionStats(today, now))
    }
}
