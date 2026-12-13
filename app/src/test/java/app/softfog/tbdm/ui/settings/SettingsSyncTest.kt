package app.softfog.tbdm.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps Settings in step with the app (D-108, spec 22-settings.md): every value the app stores is
 * a registered setting or listed as internal state, every registered setting has a row on the
 * Settings screen, only quick actions appear in ⋮ menus, and the spec's table matches the registry.
 */
class SettingsSyncTest {
    private fun repoFile(path: String): File =
        listOf(File("../$path"), File(path)).firstOrNull { it.exists() } ?: error("$path not found from ${File(".").absolutePath}")

    private val sources: List<File> by lazy {
        repoFile("app/src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    /** Every stored key the main sources read or write, as `prefs:<file>/<key>`, `datastore:<key>` or `meta:<key>`. */
    private fun storedKeys(): Map<String, String> {
        val found = sortedMapOf<String, String>()
        sources.forEach { f ->
            val text = f.readText()
            Regex("""\w+PreferencesKey\("([^"]+)"\)""").findAll(text).forEach { found["datastore:${it.groupValues[1]}"] = f.name }
            Regex("""const val META_\w+ = "([^"]+)"""").findAll(text).forEach { found["meta:${it.groupValues[1]}"] = f.name }
            val files = Regex("""getSharedPreferences\("([^"]+)"""").findAll(text).map { it.groupValues[1] }.toSet()
            if (files.isEmpty()) return@forEach
            assertEquals("${f.name} opens one shared preferences file (else this test can't tell keys apart)", 1, files.size)
            val prefsFile = files.single()
            val keys = Regex("""\.(?:get|put)(?:Int|Long|Boolean|String|Float|StringSet)\("([^"]+)"""").findAll(text).map { it.groupValues[1] } +
                Regex("""const val KEY_\w+ = "([^"]+)"""").findAll(text).map { it.groupValues[1] }
            keys.forEach { found["prefs:$prefsFile/$it"] = f.name }
        }
        return found
    }

    @Test fun idsAndTitlesAreUnique() {
        val all = SettingsRegistry.all
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.title }.toSet().size)
    }

    @Test fun everyStoredValueIsASettingOrInternal() {
        val registered = SettingsRegistry.all.flatMap { it.stores }.toSet() + SettingsRegistry.internal.keys
        val missing = storedKeys().filterKeys { it !in registered }
        assertTrue(
            "Stored values not in SettingsRegistry (add a setting, or list them in SettingsRegistry.internal with why): $missing",
            missing.isEmpty(),
        )
    }

    @Test fun everyRegisteredStoreExists() {
        val stored = storedKeys().keys
        val stale = (SettingsRegistry.all.flatMap { it.stores } + SettingsRegistry.internal.keys).filter { it !in stored }
        assertTrue("SettingsRegistry names stores the code no longer uses: $stale", stale.isEmpty())
    }

    @Test fun everySettingHasARow() {
        val screen = sources.first { it.name == "SettingsScreen.kt" }.readText()
        val missing = SettingsRegistry.all.map { it.id }.filter { "\"$it\" ->" !in screen }
        assertTrue("SettingsScreen has no row for: $missing", missing.isEmpty())
    }

    @Test fun onlyQuickActionsInOverflowMenus() {
        val notQuick = SettingsRegistry.all.filter { !it.quickAction }.map { it.title } +
            // Old menu labels of settings that moved into Settings (D-108), and Settings itself, now in the drawer (D-115).
            listOf("Retries…", "Sort into Shows, Movies…", "Download location…", "About", "Settings")
        val item = Regex("""DropdownMenuItem\(\s*text = \{ Text\("([^"]+)"\)""")
        val offenders = sources.flatMap { f ->
            item.findAll(f.readText()).map { it.groupValues[1] }.filter { it in notQuick }.map { "${f.name}: $it" }
        }
        assertTrue("Settings in an ⋮ menu (move them to Settings, or mark quickAction): $offenders", offenders.isEmpty())
    }

    /** Rows of the settings table: | `id` | section | scope | title | stores | remote | */
    @Test fun specTableMatchesRegistry() {
        val rows = repoFile("spec/22-settings.md").readLines().filter { it.startsWith("| `") }.map { line ->
            line.trim().trim('|').split('|').map { it.trim() }
        }
        assertEquals("setting ids in spec/22-settings.md", SettingsRegistry.all.map { it.id }, rows.map { it[0].trim('`') })
        SettingsRegistry.all.zip(rows).forEach { (def, row) ->
            assertEquals("section of ${def.id}", def.section.title, row[1])
            assertEquals("scope of ${def.id}", def.scope.name, row[2])
            assertEquals("title of ${def.id}", def.title, row[3])
            assertEquals("remote of ${def.id}", if (def.remote) "yes" else "no", row[5])
        }
    }
}
