package com.astraedus.nudge.data.repository

import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.BadParcelableException
import com.astraedus.nudge.domain.engine.TimeTracker
import com.astraedus.nudge.testing.FakeUsageEventDao
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

/**
 * K022's other half: the fix made the SCREEN reads turn a failed `queryEvents` into "no usage"
 * ([ScreenTimeProviderReadFailureTest]); this pins that the ENFORCEMENT read did not follow.
 *
 * Today's foreground time is what a daily limit is spent against. If a failed read came back as
 * 0 ms, every limit would read as unspent for that read: decisions and the "time left" line would
 * be made on a false number. So the real [UsageRepository] over the real [ScreenTimeProvider] must
 * still throw, leaving each enforcement caller's own failure meaning in place (block evaluation
 * abandoned for that one event, auto-kick verdict None, the time-left tick skipped, the
 * countdown's usage line left off).
 *
 * Layer: L1, the platform read stood in by a mocked `UsageStatsManager` (the only seam below us).
 */
class UsageReadFailureEnforcementTest {

    private val timeTracker = TimeTracker()

    private fun repository(read: () -> Nothing): UsageRepository {
        val usm = mockk<UsageStatsManager>()
        every { usm.queryEvents(any(), any()) } answers { read() }
        val context = mockk<Context>()
        every { context.getSystemService(Context.USAGE_STATS_SERVICE) } returns usm
        return UsageRepository(mockk<Context>(), FakeUsageEventDao(), timeTracker, ScreenTimeProvider(context, timeTracker))
    }

    @Test
    fun `a failed read of today's usage is thrown to the enforcement caller, never read as zero`() {
        val badParcel = BadParcelableException("Failed to retrieve parcelable list slice")
        try {
            val ms = repository { throw badParcel }.getDailyForegroundTimeMs("com.example.app")
            fail("a failed usage read came back as $ms ms: every daily limit would read as unspent")
        } catch (e: BadParcelableException) {
            assertSame(badParcel, e)
        }
    }

    @Test
    fun `missing usage access is still no usage on the enforcement read, as before K022`() {
        assertEquals(0L, repository { throw SecurityException("no usage access") }.getDailyForegroundTimeMs("com.example.app"))
    }
}
