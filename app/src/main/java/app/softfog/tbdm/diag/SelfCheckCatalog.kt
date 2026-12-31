package app.softfog.tbdm.diag

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.temporal.ChronoUnit

/** A check's outcome. The screen shows its icon (spec 14-ui-conventions.md, Glyphs, D-106); the report says the word. */
@Serializable
enum class CheckStatus(val word: String) {
    Pass("OK"),
    Warn("Check"),
    Fail("Problem"),
    Info("Info"),
    Skipped("Skipped"),
}

/**
 * What a Fix button does. [headless] fixes run inside the app without a screen, so an attached
 * device can apply them on the host; the others open an Android settings page or a picker on the
 * device that runs the check.
 */
@Serializable
enum class FixKind(val label: String, val headless: Boolean = false) {
    AllFilesAccess("Allow all files access"),
    StoragePermission("Allow storage"),
    Notifications("Notification settings"),
    BatteryOptimization("Don't optimize"),
    AppDetails("App settings"),
    UnknownSources("Allow installs"),
    PickFolder("Grant folder"),
    WriteBackup("Write backup now"),
    RewriteArchive("Rewrite archive file", headless = true),
    RemoveTemp("Remove leftovers", headless = true),
}

/** One check's result: what was found, in words, and the fix when there is one. */
@Serializable
data class CheckResult(
    val id: String,
    val section: String,
    val title: String,
    val status: CheckStatus,
    val detail: String,
    val fix: FixKind? = null,
    /** Decision ids this check covers (spec 21-self-check.md). */
    val covers: List<String> = emptyList(),
)

/** A check in the catalog: the single list the code, the spec table and the sync test agree on. */
data class CheckDef(val id: String, val section: String, val title: String, val covers: List<String>)

/**
 * Self-check catalog (spec 21-self-check.md, D-105). Every check names the decisions it covers.
 * A unit test fails when this list, the implementations in [SelfChecks] and the spec's table
 * disagree, so the self-check changes together with the features it checks.
 */
object SelfCheckCatalog {
    const val APP = "App"
    const val PERMISSIONS = "Permissions"
    const val STORAGE = "Storage"
    const val DATA = "Data"
    const val NETWORK = "Network and account"
    const val QUEUE = "Queue"
    const val SESSIONS = "Sessions"

    val all: List<CheckDef> = listOf(
        CheckDef("version", APP, "Version and device", listOf("D-022", "D-078")),
        CheckDef("storage-permission", PERMISSIONS, "Storage access", listOf("D-031", "D-040")),
        CheckDef("notifications", PERMISSIONS, "Notifications", listOf("D-028", "D-048")),
        CheckDef("battery", PERMISSIONS, "Battery and background", listOf("D-002", "D-093", "D-095", "D-096")),
        CheckDef("install-updates", PERMISSIONS, "Installing updates", listOf("D-043", "D-056", "D-116", "D-117", "D-146", "20261230T0732Z-card-mounted-and-host-shizuku", "20261231T0730Z-shizuku-timeout-is-no-cancel")),
        CheckDef("write-test", STORAGE, "Download folders: write, rename, free space", listOf("D-040", "D-069", "D-079", "D-138", "20261230T0630Z-download-again-detached-card", "20261230T0732Z-card-mounted-and-host-shizuku", "20261230T0742Z-added-files-write-test-self-check")),
        CheckDef("sd-grants", STORAGE, "SD card grants (Android 10)", listOf("D-031", "D-038", "D-067")),
        CheckDef("backups", DATA, "Queue backup and archive file", listOf("D-032", "D-039", "D-071", "D-099", "20261230T1009Z-backup-folder")),
        CheckDef("leftovers", DATA, "Leftover temporary files", listOf("D-003", "D-079", "20261230T1009Z-backup-folder")),
        CheckDef("show-folders", DATA, "Show folders", listOf("D-137", "D-139", "D-142", "D-143", "20261230T0801Z-tidy-names-lose-nothing", "20261230T1024Z-show-rule-tester")),
        CheckDef("api-key", NETWORK, "API key", listOf("D-007")),
        CheckDef("network", NETWORK, "Connection and TorBox", listOf("D-009", "D-104")),
        CheckDef("queue-health", QUEUE, "Queue health", listOf("D-033", "D-064", "D-104", "D-118")),
        CheckDef("hosting", SESSIONS, "Hosting", listOf("D-074", "D-075", "D-076", "D-085", "D-107", "20261230T0742Z-added-files-write-test-self-check")),
    )

    val ids: List<String> get() = all.map { it.id }

    fun def(id: String): CheckDef = all.first { it.id == id }
}

/** The plain-text report for Copy report (UTC with Z, like every written timestamp). */
object SelfCheckReport {
    fun text(device: String, results: List<CheckResult>, at: Instant = Instant.now()): String = buildString {
        appendLine("TBxDM self-check · $device · ${at.truncatedTo(ChronoUnit.SECONDS)}")
        val counts = CheckStatus.entries.mapNotNull { s -> results.count { it.status == s }.takeIf { it > 0 }?.let { "$it ${s.word}" } }
        appendLine(counts.joinToString(", "))
        var section = ""
        for (r in results) {
            if (r.section != section) { section = r.section; appendLine(); appendLine("## $section") }
            appendLine("[${r.status.word}] ${r.title} (${r.covers.joinToString(", ")})")
            r.detail.lines().forEach { appendLine("    $it") }
            r.fix?.let { appendLine("    Fix: ${it.label}") }
        }
    }.trimEnd()
}
