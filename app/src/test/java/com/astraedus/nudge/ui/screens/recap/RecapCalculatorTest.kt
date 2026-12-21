package com.astraedus.nudge.ui.screens.recap

import com.astraedus.nudge.R
import com.astraedus.nudge.data.db.entity.UsageEvent
import com.astraedus.nudge.domain.text.raw
import com.astraedus.nudge.testing.EnglishStrings
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The recap's numbers, over real zones and real year ends. Every expectation is worked out by
 * hand from the rows the test writes, never by calling the calculator a second way.
 */
class RecapCalculatorTest {

    private val calc = RecapCalculator()
    private val zone = ZoneId.of("Australia/Brisbane")

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0, z: ZoneId = zone): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(z).toInstant().toEpochMilli()

    /** One block screen the user waited out. */
    private fun shown(pkg: String, ts: Long) =
        listOf(UsageEvent(packageName = pkg, timestamp = ts, wasBlocked = true, blockMode = "DELAY"))

    /** One block screen the user walked away from: the show row plus the walk-away row. */
    private fun walked(pkg: String, ts: Long) = shown(pkg, ts) +
        UsageEvent(packageName = pkg, timestamp = ts + 4_000, wasBlocked = true, blockMode = "DELAY", userChangedMind = true)

    private fun summarize(events: List<UsageEvent>, now: Long = at(2026, 12, 21, 10)) =
        calc.summarize(events, calc.window(now, zone), zone)

    @Test
    fun `in december the recap is this year and in january it is last year`() {
        assertEquals(2026, calc.window(at(2026, 12, 21, 10), zone).year)
        assertEquals(2026, calc.window(at(2027, 1, 9, 10), zone).year)
        assertEquals(2027, calc.window(at(2027, 2, 1, 0), zone).year)
    }

    @Test
    fun `the window is the calendar year in the users zone not in utc`() {
        val w = calc.window(at(2026, 12, 21, 10), zone)
        assertEquals(at(2026, 1, 1, 0), w.startMs)
        assertEquals(at(2027, 1, 1, 0), w.endMs)
        // 23:30 on New Year's Eve in Brisbane is still 2026 there, and already counted; the same
        // instant read as UTC would be 13:30, so a UTC window would also keep it, but 00:30 on
        // 1 January Brisbane time is 2026-12-31T14:30Z and must NOT be in the 2026 recap.
        val s = summarize(shown("a", at(2026, 12, 31, 23, 30)) + shown("a", at(2027, 1, 1, 0, 30)))
        assertEquals(1, s.attempts)
    }

    @Test
    fun `a walk-away is one attempt not two`() {
        val s = summarize(walked("a", at(2026, 9, 1, 9)) + shown("a", at(2026, 9, 1, 10)))
        assertEquals(2, s.attempts)
        assertEquals(1, s.walkAways)
        assertEquals(1, s.wentThrough)
        assertEquals(0.5f, s.rate, 0.0001f)
    }

    @Test
    fun `allowed opens and last years rows are not counted`() {
        val allowed = UsageEvent(packageName = "a", timestamp = at(2026, 9, 1, 9), wasBlocked = false)
        val s = summarize(listOf(allowed) + shown("a", at(2025, 12, 31, 23)))
        assertEquals(0, s.attempts)
        assertNull(s.firstEventMs)
        assertFalse(s.hasEnough)
    }

    @Test
    fun `a walk-away whose show row is gone still counts once and the rate stays at most one`() {
        val orphan = UsageEvent(packageName = "a", timestamp = at(2026, 9, 1, 9), wasBlocked = true, userChangedMind = true)
        val s = summarize(listOf(orphan))
        assertEquals(1, s.attempts)
        assertEquals(1, s.walkAways)
        assertEquals(1f, s.rate, 0.0001f)
    }

    @Test
    fun `apps are ranked by block screens and the total is their sum`() {
        val events = (1..3).flatMap { shown("insta", at(2026, 9, it, 9)) } +
            (1..2).flatMap { walked("tube", at(2026, 9, it, 10)) } +
            shown("mail", at(2026, 9, 1, 11))
        val s = summarize(events)
        assertEquals(listOf("insta" to 3, "tube" to 2, "mail" to 1), s.apps.map { it.packageName to it.attempts })
        assertEquals(6, s.attempts)
        assertEquals(2, s.walkAways)
    }

    @Test
    fun `the weak hour is where most block screens were gone through`() {
        val events = (1..6).flatMap { shown("a", at(2026, 9, it, 23)) } +
            (1..9).flatMap { walked("a", at(2026, 9, it, 9)) } +
            (1..2).flatMap { shown("a", at(2026, 9, it, 9, 30)) }
        val s = summarize(events)
        assertEquals(23, s.weakHour?.hour)
        assertEquals(6, s.weakHour?.wentThrough)
        // 9 am: 11 block screens, 9 walked away. It is the strong hour, not the weak one.
        assertEquals(9, s.strongHour?.hour)
        assertEquals(9f / 11f, s.strongHour!!.rate, 0.0001f)
    }

    @Test
    fun `the strong hour is not the weak hour when another hour qualifies`() {
        // 21:00 leads BOTH counts (10 walked, 12 gone through); 8:00 has fewer but a better rate.
        val events = (1..10).flatMap { walked("a", at(2026, 9, it, 21)) } +
            (1..12).flatMap { shown("a", at(2026, 9, it, 21, 30)) } +
            (1..4).flatMap { walked("a", at(2026, 9, it, 8)) } +
            shown("a", at(2026, 9, 1, 8, 30))
        val s = summarize(events)
        assertEquals(21, s.weakHour?.hour)
        assertEquals(8, s.strongHour?.hour)
    }

    @Test
    fun `an hour with too few block screens is never the strong hour`() {
        val events = walked("a", at(2026, 9, 1, 6)) + (1..6).flatMap { shown("a", at(2026, 9, it, 22)) }
        assertNull(summarize(events).strongHour)
    }

    @Test
    fun `an hour below the users own average is never called strong`() {
        // The bench phone, 1.37.0: 10 am is the weak hour (3 of 14 walked away), 11 am is the
        // only other hour (1 of 9, 11%). Overall is 4 of 23, 17%. 11 am is not a strong hour.
        val events = (1..3).flatMap { walked("a", at(2026, 12, it, 10)) } +
            (4..14).flatMap { shown("a", at(2026, 12, it, 10)) } +
            walked("a", at(2026, 12, 1, 11)) +
            (2..9).flatMap { shown("a", at(2026, 12, it, 11)) }
        val s = summarize(events)
        assertEquals(10, s.weakHour?.hour)
        assertNull(s.strongHour)
    }

    @Test
    fun `nobody who never walked away gets a strong hour`() {
        assertNull(summarize((1..30).flatMap { shown("a", at(2026, 9, it, 22)) }).strongHour)
    }

    @Test
    fun `the roughest day is the local day with the most block screens`() {
        val events = (0..4).flatMap { shown("a", at(2026, 10, 14, 8 + it)) } +
            (0..1).flatMap { shown("a", at(2026, 10, 15, 8 + it)) }
        val s = summarize(events)
        assertEquals(RecapDay(LocalDate.of(2026, 10, 14), 5), s.busiestDay)
        assertEquals(2, s.activeDays)
    }

    @Test
    fun `months run from the first active month to the last with gaps kept`() {
        val s = summarize(shown("a", at(2026, 8, 3, 9)) + shown("a", at(2026, 10, 3, 9)))
        assertEquals(listOf(8 to 1, 9 to 0, 10 to 1), s.months.map { it.month to it.attempts })
        assertEquals(at(2026, 8, 3, 9), s.firstEventMs)
    }

    @Test
    fun `the trend compares the first and last months that have enough to compare`() {
        val events = (1..10).flatMap { shown("a", at(2026, 8, it, 9)) } +                 // Aug: 0 of 10
            (1..3).flatMap { walked("a", at(2026, 9, it, 9)) } +                           // Sep: too few
            (1..5).flatMap { walked("a", at(2026, 11, it, 9)) } +
            (6..10).flatMap { shown("a", at(2026, 11, it, 9)) }                            // Nov: 5 of 10
        val (first, last) = summarize(events).trend!!
        assertEquals(8, first.month)
        assertEquals(11, last.month)
        assertEquals(0f, first.rate, 0.0001f)
        assertEquals(0.5f, last.rate, 0.0001f)
    }

    @Test
    fun `one solid month is not a trend`() {
        assertNull(summarize((1..12).flatMap { shown("a", at(2026, 8, it, 9)) }).trend)
    }

    // ------------------------------------------------------------- persona

    @Test
    fun `under twenty block screens the type is newcomer whatever the pattern`() {
        val s = summarize((1..19).flatMap { walked("a", at(2026, 9, it, 23)) })
        assertEquals(RecapPersona.NEWCOMER, s.persona)
        assertFalse(s.hasEnough)
    }

    @Test
    fun `walking away at least half the time is iron will even at night`() {
        val s = summarize((1..10).flatMap { walked("a", at(2026, 9, it, 23)) } + (1..10).flatMap { shown("a", at(2026, 10, it, 23)) })
        assertTrue(s.hasEnough)
        assertEquals(RecapPersona.IRON_WILL, s.persona)
    }

    @Test
    fun `mostly after ten at night is night scroller and midnight counts as night`() {
        val events = (1..5).flatMap { shown("a", at(2026, 9, it, 23)) } +
            (1..5).flatMap { shown("b", at(2026, 9, it, 0, 30)) } +
            (1..10).flatMap { shown("c", at(2026, 9, it, 15)) }
        assertEquals(RecapPersona.NIGHT_SCROLLER, summarize(events).persona)
    }

    @Test
    fun `morning and lunch bands`() {
        val morning = (1..10).flatMap { shown("a", at(2026, 9, it, 7)) } + (1..10).flatMap { shown("b", at(2026, 9, it, 16)) }
        assertEquals(RecapPersona.EARLY_REACHER, summarize(morning).persona)
        val lunch = (1..10).flatMap { shown("a", at(2026, 9, it, 12)) } + (1..10).flatMap { shown("b", at(2026, 9, it, 16)) }
        assertEquals(RecapPersona.LUNCH_BREAKER, summarize(lunch).persona)
    }

    @Test
    fun `one app with most of the block screens is one-track mind`() {
        val events = (1..14).flatMap { shown("insta", at(2026, 9, it, 15 + it % 3)) } +
            (1..6).flatMap { shown("tube", at(2026, 9, it, 19)) }
        assertEquals(RecapPersona.ONE_TRACK_MIND, summarize(events).persona)
    }

    @Test
    fun `spread over the day and over apps is all-day regular`() {
        val events = (0..23).flatMap { h -> shown("app${h % 4}", at(2026, 9, 1 + h % 20, h)) }
        assertEquals(RecapPersona.ALL_DAY_REGULAR, summarize(events).persona)
    }

    // --------------------------------------------------------------- pages

    private fun state(events: List<UsageEvent>): RecapUiState {
        val s = summarize(events)
        return RecapUiState(false, s, s.apps.take(3).map { RecapAppRow(raw(it.packageName), it.attempts, it.walkAways) })
    }

    @Test
    fun `too little history gets the short recap with nothing to share`() {
        val pages = RecapPages.build(state(shown("a", at(2026, 12, 1, 9))), zone, Locale.ENGLISH)
        assertEquals(
            listOf(RecapPage.Intro::class, RecapPage.NotEnough::class, RecapPage.End::class),
            pages.map { it::class }
        )
        assertFalse((pages.last() as RecapPage.End).canShare)
    }

    @Test
    fun `a full year gets every card in order`() {
        val events = (1..15).flatMap { shown("insta", at(2026, 8, it, 23)) } +
            (1..15).flatMap { walked("tube", at(2026, 11, it, 9)) }
        val pages = RecapPages.build(state(events), zone, Locale.ENGLISH)
        assertEquals(
            listOf(
                RecapPage.Intro::class, RecapPage.Total::class, RecapPage.WalkAways::class, RecapPage.TopApp::class,
                RecapPage.WeakHour::class, RecapPage.StrongHour::class, RecapPage.RoughDay::class,
                RecapPage.Months::class, RecapPage.Type::class, RecapPage.End::class
            ),
            pages.map { it::class }
        )
        assertEquals("Since 1 August", EnglishStrings.resolve((pages[0] as RecapPage.Intro).since!!))
        assertEquals(
            "You walked away 0% of the time in August and 100% in November. Getting stronger.",
            EnglishStrings.resolve((pages[7] as RecapPage.Months).trend!!)
        )
    }

    @Test
    fun `cards with nothing to say are left out`() {
        // One month, never walked away: no strong hour, no month card.
        val pages = RecapPages.build(state((1..25).flatMap { shown("a", at(2026, 9, it, 22)) }), zone, Locale.ENGLISH)
        assertFalse(pages.any { it is RecapPage.StrongHour || it is RecapPage.Months })
        assertTrue(pages.any { it is RecapPage.WeakHour })
    }

    @Test
    fun `someone who started in january is not told since when`() {
        val pages = RecapPages.build(state((1..25).flatMap { shown("a", at(2026, 1, it, 22)) }), zone, Locale.ENGLISH)
        assertNull((pages[0] as RecapPage.Intro).since)
    }

    @Test
    fun `hours follow the phones clock setting`() {
        assertEquals("12 am", EnglishStrings.resolve(RecapPages.hourLabel(0, is24Hour = false)))
        assertEquals("12 pm", EnglishStrings.resolve(RecapPages.hourLabel(12, is24Hour = false)))
        assertEquals("11 pm", EnglishStrings.resolve(RecapPages.hourLabel(23, is24Hour = false)))
        assertEquals("23:00", EnglishStrings.resolve(RecapPages.hourLabel(23, is24Hour = true)))
        assertEquals("09:00", EnglishStrings.resolve(RecapPages.hourLabel(9, is24Hour = true)))
    }

    @Test
    fun `the share card says the same numbers as the cards`() {
        val events = (1..15).flatMap { shown("insta", at(2026, 8, it, 23)) } +
            (1..5).flatMap { walked("tube", at(2026, 11, it, 9)) }
        val lines = RecapShare.lines(summarize(events), topAppLabel = "Instagram", is24Hour = false)
        assertEquals(
            listOf(
                "20" to "times Nudge stepped in",
                "25%" to "of the time I walked away",
                "Instagram" to "is what I reached for most",
                "11 pm" to "is my weak hour"
            ),
            lines.map { (figure, caption) -> EnglishStrings.resolve(figure) to EnglishStrings.resolve(caption) }
        )
        assertEquals("nudge-recap-2026.png", RecapShare.fileName(2026))
    }

    // -------------------------------------------------------------- season

    @Test
    fun `home offers the recap from 1 december to 15 january only`() {
        assertNull(RecapSeason.yearOnHome(at(2026, 11, 30, 23, 59), zone))
        assertEquals(2026, RecapSeason.yearOnHome(at(2026, 12, 1, 0), zone))
        assertEquals(2026, RecapSeason.yearOnHome(at(2027, 1, 15, 23, 59), zone))
        assertNull(RecapSeason.yearOnHome(at(2027, 1, 16, 0), zone))
    }

    // ------------------------------------------------- copy through resources

    @Test
    fun `the rough day and the since line use the locale's names in english word order`() {
        val events = (1..15).flatMap { shown("insta", at(2026, 8, it, 23)) } +
            (1..15).flatMap { walked("tube", at(2026, 11, it, 9)) }
        val pages = RecapPages.build(state(events), zone, Locale.ENGLISH)
        val rough = pages.filterIsInstance<RecapPage.RoughDay>().single()
        // Every day ties on one block screen, and a tie goes to the latest date: Sunday 15 November 2026.
        assertEquals("Sunday 15 November", EnglishStrings.resolve(rough.date))
    }

    @Test
    fun `the trend verdicts and the day plural read as before`() {
        assertEquals("Getting stronger.", EnglishStrings.string(R.string.recap_trend_stronger))
        assertEquals("A slip. January is a fresh start.", EnglishStrings.string(R.string.recap_trend_slip))
        assertEquals("Holding steady.", EnglishStrings.string(R.string.recap_trend_steady))
        assertEquals("All on one day.", EnglishStrings.plural(R.plurals.recap_total_days, 1, "1"))
        assertEquals("Across 12 days.", EnglishStrings.plural(R.plurals.recap_total_days, 12, "12"))
        assertEquals("time Nudge stepped in", EnglishStrings.plural(R.plurals.recap_not_enough_times, 1))
        assertEquals("times Nudge stepped in", EnglishStrings.plural(R.plurals.recap_not_enough_times, 5))
    }

    @Test
    fun `every persona keeps its title and line`() {
        val english = RecapPersona.values().associate {
            it to (EnglishStrings.string(it.titleRes) to EnglishStrings.string(it.lineRes))
        }
        assertEquals("Iron Will" to "You walked away more often than not.", english[RecapPersona.IRON_WILL])
        assertEquals("Night Scroller" to "Most of your reaching happens after 10 pm.", english[RecapPersona.NIGHT_SCROLLER])
        assertEquals("Early Reacher" to "Your phone gets you before breakfast does.", english[RecapPersona.EARLY_REACHER])
        assertEquals("Lunch Breaker" to "Midday is when you reach for it.", english[RecapPersona.LUNCH_BREAKER])
        assertEquals("One-Track Mind" to "One app got most of your attention.", english[RecapPersona.ONE_TRACK_MIND])
        assertEquals("All-Day Regular" to "No single weak spot. You reach all day.", english[RecapPersona.ALL_DAY_REGULAR])
        assertEquals("Just Getting Started" to "Not enough yet to say. Next year will tell.", english[RecapPersona.NEWCOMER])
    }
}
