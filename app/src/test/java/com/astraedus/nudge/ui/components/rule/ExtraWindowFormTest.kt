package com.astraedus.nudge.ui.components.rule

import com.astraedus.nudge.domain.model.ScheduleWindows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Layer L1 (pure unit): the group and All apps editors' extra windows (#187). What a saved rule
 * opens with, what a save writes, and what "Add another time" makes.
 */
class ExtraWindowFormTest {

    private val weekdays = setOf(1, 2, 3, 4, 5)
    private val evening = ExtraWindowForm(weekdays, 20 * 60, 22 * 60)
    private val weekend = ExtraWindowForm(setOf(6, 7), 10 * 60, 12 * 60)

    @Test
    fun `windows round-trip through the column`() {
        val column = ExtraWindowForm.column(listOf(evening, weekend))
        assertEquals("1,2,3,4,5|1200|1320;6,7|600|720", column)
        assertEquals(listOf(evening, weekend), ExtraWindowForm.listFrom(column, null, 540, 960))
        assertNull(ExtraWindowForm.column(emptyList()))
    }

    @Test
    fun `every day opens as all seven chips`() {
        assertEquals(listOf(ExtraWindowForm((1..7).toSet(), 0, 60)), ExtraWindowForm.listFrom("|0|60", null, 540, 960))
    }

    @Test
    fun `a rule of another kind opens with no extra windows, whatever the column holds`() {
        val column = "6,7|600|720"
        assertTrue(ExtraWindowForm.listFrom(column, 30, 540, 960).isEmpty())
        assertTrue(ExtraWindowForm.listFrom(column, null, null, null).isEmpty())
    }

    @Test
    fun `a new window takes window 1's days and starts where the last window ends, two hours long`() {
        val first = emptyList<ExtraWindowForm>().plusNext(weekdays, 9 * 60, 16 * 60)
        assertEquals(listOf(ExtraWindowForm(weekdays, 16 * 60, 18 * 60)), first)
        val second = listOf(weekend).plusNext(weekdays, 9 * 60, 16 * 60)
        assertEquals(ExtraWindowForm(weekdays, 12 * 60, 14 * 60), second.last())
    }

    @Test
    fun `a new window wraps past midnight`() {
        val late = listOf(ExtraWindowForm(weekdays, 21 * 60, 23 * 60)).plusNext(weekdays, 9 * 60, 16 * 60)
        assertEquals(ExtraWindowForm(weekdays, 23 * 60, 60), late.last())
    }

    @Test
    fun `four windows in all, then the add button goes and adding changes nothing`() {
        var windows = emptyList<ExtraWindowForm>()
        repeat(ScheduleWindows.MAX_EXTRA) {
            assertTrue(windows.canAddWindow())
            windows = windows.plusNext(weekdays, 540, 960)
        }
        assertEquals(3, windows.size)
        assertFalse(windows.canAddWindow())
        assertSame(windows, windows.plusNext(weekdays, 540, 960))
    }

    @Test
    fun `edit and remove touch only the window named, and an index off the list changes nothing`() {
        val windows = listOf(evening, weekend)
        val moved = evening.copy(endMinute = 23 * 60)
        assertEquals(listOf(moved, weekend), windows.replacing(0, moved))
        assertEquals(listOf(evening), windows.removing(1))
        assertEquals(windows, windows.replacing(2, moved))
        assertEquals(windows, windows.removing(-1))
    }

    @Test
    fun `a window with no day picked holds the save`() {
        assertTrue(listOf(evening, weekend).allHaveDays())
        assertFalse(listOf(evening, weekend.copy(days = emptySet())).allHaveDays())
    }
}
