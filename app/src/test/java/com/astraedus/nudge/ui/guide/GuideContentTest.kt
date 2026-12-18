package com.astraedus.nudge.ui.guide

import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.testing.SourceScan
import com.astraedus.nudge.ui.components.blockModeLabel
import com.astraedus.nudge.ui.whatsnew.WHATS_NEW_TITLE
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
 * string literals inside composables (no constant to import).
 */
class GuideContentTest {

    private val guideText: String =
        GuideContent.tour.joinToString("\n") { "${it.title}\n${it.body}" } + "\n" +
            GuideContent.topics.joinToString("\n") { topic ->
                topic.title + "\n" + topic.points.joinToString("\n") { "${it.lead.orEmpty()}\n${it.text}" }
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

    @Test
    fun `every label the guide quotes is in the guide and still on a screen`() {
        quotedLabels.forEach { label ->
            assertTrue("the guide no longer mentions \"$label\"; drop it from this list", guideText.contains(label))
            assertTrue(
                "the guide tells people to look for \"$label\", but no screen draws that label any more. " +
                    "Update GuideContent to the new wording.",
                screenSource.contains("\"$label")
            )
        }
    }

    @Test
    fun `the block modes topic names every mode the way the picker does`() {
        val leads = GuideContent.topics.first { it.title == "Block modes" }.points.map { it.lead }
        val modes = BlockMode.entries.filter { it != BlockMode.NONE }.map { blockModeLabel(it) }
        assertEquals(modes.sorted(), leads.filterNotNull().sorted())
    }

    @Test
    fun `tour pages are a title and a sentence or two`() {
        assertTrue("the tour is 4 to 6 pages", GuideContent.tour.size in 4..6)
        assertEquals("one page per picture", GuideContent.tour.size, GuideContent.tour.map { it.picture }.distinct().size)
        GuideContent.tour.forEach { page ->
            assertTrue("title too long (max 40): ${page.title}", page.title.length in 1..40)
            assertTrue("body too long (max 100): ${page.body}", page.body.length in 1..100)
        }
    }

    @Test
    fun `topics stay short`() {
        assertEquals("no two topics share a title", GuideContent.topics.size, GuideContent.topics.map { it.title }.distinct().size)
        GuideContent.topics.forEach { topic ->
            assertTrue("${topic.title}: 1 to 6 points", topic.points.size in 1..6)
            topic.points.forEach { point ->
                assertTrue("${topic.title}: point too long (max 150): ${point.text}", point.text.length in 1..150)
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
        val firstTitle = GuideContent.tour.first().title
        listOf("scripts/emulator-smoke.sh", ".maestro/nudge-setup.yaml").forEach { path ->
            val script = SourceScan.rootFile(path).readText()
            assertTrue("$path must wait for \"$firstTitle\"", script.contains("\"$firstTitle\""))
            assertTrue("$path must tap \"${TourLabels.SKIP}\"", script.contains("\"${TourLabels.SKIP}\""))
        }
    }

    @Test
    fun `the guide and the note have one name each`() {
        assertEquals("How Nudge works", GUIDE_TITLE)
        assertEquals("What's new", WHATS_NEW_TITLE)
    }
}
