package app.softfog.tbdm.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant

/**
 * Keeps the self-check, its spec and the decision log in step (D-105): the catalog, the
 * implementations and the table in spec/21-self-check.md must list the same checks with the same
 * decisions, and every decision a check covers must exist.
 */
class SelfCheckSyncTest {
    private fun spec(name: String): File =
        listOf(File("../spec/$name"), File("spec/$name")).firstOrNull { it.exists() } ?: error("spec/$name not found from ${File(".").absolutePath}")

    /** Rows of the check table: | `id` | section | title | D-001, D-002 | … */
    private fun table(): List<Pair<String, List<String>>> =
        spec("21-self-check.md").readLines()
            .filter { it.startsWith("| `") }
            .map { line ->
                val cells = line.trim('|').split('|').map { it.trim() }
                cells[0].trim('`') to cells[3].split(',').map { it.trim() }.filter { it.isNotEmpty() }
            }

    @Test fun idsAreUnique() {
        assertEquals(SelfCheckCatalog.ids.size, SelfCheckCatalog.ids.toSet().size)
    }

    @Test fun everyCatalogCheckIsImplemented() {
        assertEquals(SelfCheckCatalog.ids.toSet(), SelfChecks.IMPLS.keys)
    }

    @Test fun specTableMatchesCatalog() {
        val rows = table()
        assertEquals("check ids in spec/21-self-check.md", SelfCheckCatalog.ids, rows.map { it.first })
        SelfCheckCatalog.all.zip(rows).forEach { (def, row) -> assertEquals("covers of ${def.id}", def.covers, row.second) }
    }

    @Test fun coveredDecisionsExist() {
        val decided = spec("decisions.md").readLines().mapNotNull { Regex("^## (D-\\d{3})").find(it)?.groupValues?.get(1) }.toSet() +
            // Since D-148, one file per decision, cited by its name.
            spec("decisions").listFiles().orEmpty().map { it.nameWithoutExtension }
        SelfCheckCatalog.all.forEach { def ->
            assertTrue("${def.id} covers at least one decision", def.covers.isNotEmpty())
            def.covers.forEach { d -> assertTrue("${def.id} covers $d, which isn't in spec/decisions/ or decisions.md", d in decided) }
        }
    }

    @Test fun reportIsUtcAndGrouped() {
        val r = listOf(
            CheckResult("version", SelfCheckCatalog.APP, "Version and device", CheckStatus.Info, "v0.6.14", covers = listOf("D-078")),
            CheckResult("leftovers", SelfCheckCatalog.DATA, "Leftover temporary files", CheckStatus.Warn, "1 file", FixKind.RemoveTemp, listOf("D-079")),
        )
        val text = SelfCheckReport.text("tablet", r, Instant.parse("2026-12-12T10:00:00.500Z"))
        assertTrue(text.startsWith("TBxDM self-check · tablet · 2026-12-12T10:00:00Z"))
        assertTrue(text.contains("1 Check, 1 Info"))
        assertTrue(text.contains("## Data\n[Check] Leftover temporary files (D-079)"))
        assertTrue(text.contains("    Fix: Remove leftovers"))
    }
}
