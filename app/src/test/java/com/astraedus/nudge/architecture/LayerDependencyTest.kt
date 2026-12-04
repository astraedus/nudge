package com.astraedus.nudge.architecture

import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The dependency direction from `CLAUDE.md`, enforced: `ui -> domain <- data`, `service -> domain`,
 * and `domain` has no Android imports.
 *
 * A source scan because nothing else can see it: this is one Gradle module, so the compiler accepts
 * any import. It is a ratchet. The files that break a rule today are listed by name in
 * [DOMAIN_FILES_USING_DATA] and [DATA_FILES_USING_SERVICE]; a new offender fails, and so does a
 * listed file that has stopped offending, so the lists can only get shorter.
 *
 * `service -> ui` is not a rule here: the accessibility service starts the overlay activities, and
 * that edge is by design. Neither is `ui -> data`: view models inject repositories.
 */
class LayerDependencyTest {

    private val root = "com/astraedus/nudge"

    /** Files under [layer] whose code (comments stripped) matches [reference], as repo-style paths. */
    private fun offenders(layer: String, reference: Regex): Set<String> {
        val base = SourceScan.kotlinFile(root)
        return SourceScan.kotlinSources("$root/$layer")
            .filter { reference.containsMatchIn(SourceScan.code(it)) }
            .map { it.relativeTo(base).invariantSeparatorsPath }
            .toSet()
    }

    /** A reference to one of our own top-level packages, imported or fully qualified. */
    private fun ownPackage(vararg layers: String) =
        Regex("""com\.astraedus\.nudge\.(${layers.joinToString("|")})\.""")

    @Test
    fun `domain has no Android imports`() {
        // `android.` / `androidx.` as a package root, not the tail of a string like "com.android.x".
        val android = Regex("""(?<![\w.])androidx?\.[a-z]""")
        assertEquals(
            "domain/ is pure Kotlin so it runs in JVM tests. Put the Android call behind a port " +
                "implemented in service/ or data/.",
            emptySet<String>(),
            offenders("domain", android)
        )
    }

    @Test
    fun `domain does not depend on service, ui or di`() {
        assertEquals(
            "domain/ is the layer the others depend on; it may not point back at them.",
            emptySet<String>(),
            offenders("domain", ownPackage("service", "ui", "di"))
        )
    }

    @Test
    fun `only the listed domain files depend on data`() {
        assertExactly(
            DOMAIN_FILES_USING_DATA,
            offenders("domain", ownPackage("data")),
            "domain -> data"
        )
    }

    @Test
    fun `data does not depend on ui`() {
        assertEquals(
            "data/ may not reach into ui/.",
            emptySet<String>(),
            offenders("data", ownPackage("ui"))
        )
    }

    @Test
    fun `only the listed data files depend on service`() {
        assertExactly(
            DATA_FILES_USING_SERVICE,
            offenders("data", ownPackage("service")),
            "data -> service"
        )
    }

    @Test
    fun `every listed exception is a real file`() {
        val base = SourceScan.kotlinFile(root)
        (DOMAIN_FILES_USING_DATA + DATA_FILES_USING_SERVICE).forEach {
            assertTrue("$it is listed as an exception but does not exist", File(base, it).isFile)
        }
    }

    private fun assertExactly(allowed: Set<String>, actual: Set<String>, edge: String) {
        assertEquals(
            "New $edge dependency. Depend on a domain type or port instead; do not add to the list.",
            emptySet<String>(),
            actual - allowed
        )
        assertEquals(
            "These files no longer have a $edge dependency. Remove them from the exception list.",
            emptySet<String>(),
            allowed - actual
        )
    }

    private companion object {

        /** Use cases and weakening checks that take repositories, entities or export models directly. */
        val DOMAIN_FILES_USING_DATA = setOf(
            "domain/lock/GroupWeakening.kt",
            "domain/lock/ImportedGroupMerge.kt",
            "domain/lock/ImportedGroupsWeakening.kt",
            "domain/lock/ImportedSettingsWeakening.kt",
            "domain/lock/RuleWeakening.kt",
            "domain/usecase/AddBlockRuleUseCase.kt",
            "domain/usecase/EvaluateBlockUseCase.kt",
            "domain/usecase/ExportRulesUseCase.kt",
            "domain/usecase/ImportRulesUseCase.kt",
            "domain/usecase/RecordWalkAwayUseCase.kt",
            "domain/usecase/RemoveBlockRuleUseCase.kt",
            "domain/usecase/SetDayStartMinuteUseCase.kt"
        )

        /** Each imports an interface or helper that is declared in service/ and belongs in domain/. */
        val DATA_FILES_USING_SERVICE = setOf(
            "data/preferences/NudgePreferences.kt",
            "data/repository/InstalledAppsRepository.kt",
            "data/repository/UsageRepository.kt"
        )
    }
}
