package com.astraedus.nudge.ui.guide

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.testing.SourceScan
import com.astraedus.nudge.ui.components.blockModeLabelRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L4 (data gate) for the tour and the guide: the words stay short, and a control the guide names
 * is still called that on the screen that draws it.
 *
 * The guide is prose about other screens, so nothing in the compiler ties "Block the whole app"
 * here to the switch of that name. Renaming the switch would leave the guide sending people to a
 * label that no longer exists. [quotedLabels] is that tie, by source scan because the labels are
 * either string literals inside composables or `R.string` keys they read (no constant to import).
 *
 * Every word is read in English through [EnglishStrings], from the shipped `res/values`, so the
 * lengths and quotes below are the ones an English phone shows.
 */
class GuideContentTest {

    private fun en(id: Int): String = EnglishStrings.string(id)

    private val guideText: String =
        GuideContent.tour.joinToString("\n") { "${en(it.title)}\n${en(it.body)}" } + "\n" +
            GuideContent.topics.joinToString("\n") { topic ->
                en(topic.title) + "\n" + topic.points.joinToString("\n") { point ->
                    "${point.lead?.let { en(it) }.orEmpty()}\n${en(point.text)}"
                }
            }

    /** Every on-screen label the guide tells the user to look for. */
    private val quotedLabels = listOf(
        "Active Apps",
        "Manage Apps",
        "Block several apps",
        "A group of apps",
        "All apps except a few",
        "Keep the pass on short trips",
        "Feature Rules",
        "Block the whole app",
        "Block on web too",
        "Block restricted websites",
        "Days and times",
        "Add another time",
        "After first unlock",
        "Daily 2-minute pass",
        "Trust me, bro",
        "Receipts",
        "Lock my settings",
        "Redirect apps",
        "Auto-kick",
        "Interaction counter",
        "Grayscale"
    )

    private val screenSource: String by lazy {
        SourceScan.kotlinSources("com/astraedus/nudge/ui")
            .filterNot { it.path.contains("/ui/guide/") || it.path.contains("/ui/whatsnew/") }
            .joinToString("\n") { SourceScan.code(it) }
    }

    /** The English of every `R.string.<key>` a screen (outside the guide itself) reads. */
    private val screenResourceEnglish: List<String> by lazy {
        Regex("""\bR\.string\.(\w+)""").findAll(screenSource)
            .map { it.groupValues[1] }
            .distinct()
            .mapNotNull { EnglishStrings.strings[it] }
            .toList()
    }

    /**
     * A screen draws [label] when its source still has it as a literal, or reads a string resource
     * whose English starts with it (the same prefix match the literal check makes: "Grayscale"
     * finds "Grayscale Permission").
     */
    private fun aScreenDraws(label: String): Boolean =
        screenSource.contains("\"$label") || screenResourceEnglish.any { it.startsWith(label) }

    @Test
    fun `every label the guide quotes is in the guide and still on a screen`() {
        quotedLabels.forEach { label ->
            assertTrue("the guide no longer mentions \"$label\"; drop it from this list", guideText.contains(label))
            assertTrue(
                "the guide tells people to look for \"$label\", but no screen draws that label any more. " +
                    "Update GuideContent (res/values/strings.xml) to the new wording.",
                aScreenDraws(label)
            )
        }
    }

    @Test
    fun `the label check finds a label read from a string resource, and only a real one`() {
        // Positive control: "How Nudge works" is the Settings row, which SettingsScreen reads as
        // R.string.guide_title, not as a literal. If the resource half of the check were broken
        // this would be false.
        assertTrue(aScreenDraws("How Nudge works"))
        assertTrue(!screenSource.contains("\"How Nudge works"))
        // Negative control: a label no screen has.
        assertTrue(!aScreenDraws("A switch that was never built"))
    }

    @Test
    fun `the block modes topic names every mode the way the picker does`() {
        val leads = GuideContent.topics.first { it.title == R.string.guide_topic_block_modes }.points.map { it.lead }
        val modes = BlockMode.entries.filter { it != BlockMode.NONE }.map { blockModeLabelRes(it) }
        assertEquals(modes.sorted(), leads.filterNotNull().sorted())
        // and in English that is still the picker's words
        assertEquals(
            listOf("Breathing", "Delay", "Hard Block", "Hold", "Mirror"),
            leads.filterNotNull().map { en(it) }.sorted()
        )
        assertEquals("Block modes", en(R.string.guide_topic_block_modes))
    }

    @Test
    fun `tour pages are a title and a sentence or two`() {
        assertTrue("the tour is 4 to 6 pages", GuideContent.tour.size in 4..6)
        assertEquals("one page per picture", GuideContent.tour.size, GuideContent.tour.map { it.picture }.distinct().size)
        GuideContent.tour.forEach { page ->
            val title = en(page.title)
            val body = en(page.body)
            assertTrue("title too long (max 40): $title", title.length in 1..40)
            assertTrue("body too long (max 100): $body", body.length in 1..100)
        }
    }

    @Test
    fun `topics stay short`() {
        val titles = GuideContent.topics.map { en(it.title) }
        assertEquals("no two topics share a title", titles.size, titles.distinct().size)
        GuideContent.topics.forEach { topic ->
            val title = en(topic.title)
            assertTrue("$title: 1 to 6 points", topic.points.size in 1..6)
            topic.points.forEach { point ->
                val text = en(point.text)
                assertTrue("$title: point too long (max 150): $text", text.length in 1..150)
            }
        }
    }

    /**
     * The setup walks (`scripts/emulator-smoke.sh`, `.maestro/nudge-setup.yaml`) get past the tour
     * by waiting for its first title and tapping Skip. They find both by text, so rewording either
     * here without the scripts leaves every setup run stuck on the tour.
     */
    @Test
    fun `the setup walks wait for the tour's first title and tap its Skip`() {
        val firstTitle = en(GuideContent.tour.first().title)
        val skip = en(TourLabels.SKIP)
        assertEquals("Pick the apps that pull you in", firstTitle)
        assertEquals("Skip", skip)
        listOf("scripts/emulator-smoke.sh", ".maestro/nudge-setup.yaml").forEach { path ->
            val script = SourceScan.rootFile(path).readText()
            assertTrue("$path must wait for \"$firstTitle\"", script.contains("\"$firstTitle\""))
            assertTrue("$path must tap \"$skip\"", script.contains("\"$skip\""))
        }
    }

    @Test
    fun `the tour's buttons keep their words`() {
        assertEquals("Next", en(TourLabels.NEXT))
        assertEquals("Done", en(TourLabels.DONE))
        assertEquals("Pick my apps", en(TourLabels.PICK_APPS))
    }

    @Test
    fun `the guide and the note have one name each`() {
        assertEquals("How Nudge works", en(R.string.guide_title))
        assertEquals("What's new", en(R.string.whats_new_title))
    }

    @Test
    fun `the tour card counts its pages in a plural`() {
        assertEquals("The basics in 5 short pages", EnglishStrings.plural(R.plurals.guide_tour_pages, 5))
        assertEquals("The basics in 1 short page", EnglishStrings.plural(R.plurals.guide_tour_pages, 1))
    }

    @Test
    fun `the limits picture reads as it did before its words became resources`() {
        assertEquals("30 minutes a day", EnglishStrings.plural(R.plurals.tour_picture_minutes_a_day, 30))
        assertEquals("1 minute a day", EnglishStrings.plural(R.plurals.tour_picture_minutes_a_day, 1))
        assertEquals(
            "12m left today",
            EnglishStrings.string(R.string.tour_picture_left_today, EnglishStrings.string(R.string.duration_compact_minutes, 12))
        )
        assertEquals("9:00 to 17:00", EnglishStrings.string(R.string.tour_picture_time_range, "9:00", "17:00"))
    }
}
