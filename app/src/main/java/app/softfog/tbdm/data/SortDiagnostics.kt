package app.softfog.tbdm.data

import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Copy sort diagnostics (D-127, spec 17-auto-sorting.md): one torrent's auto-sort facts as plain
 * text the user can paste back, so the rules are refined against real file lists. Built from
 * [Categorizer.explain], so every rule and signal the detector measures is printed without a
 * second copy of the rules here. Pure, covered by `CategorizerTest`.
 */
object SortDiagnostics {
    /** Files listed in full up to this count; above it, the first and last ones and a count between. */
    const val MAX_FILES = 120
    private const val HEAD = 80
    private const val TAIL = 20

    data class Input(
        val torrentName: String,
        val torrentId: Long,
        val torrentKey: String?,
        val files: List<Categorizer.Entry>,
        val stored: TorrentCategoryEntity?,
        val autoSort: Boolean,
        val appVersion: String,
        /** Show folders (D-137): the setting and where the torrent goes inside Shows/, with why. */
        val showFolders: Boolean = true,
        val show: ShowPlace? = null,
    )

    fun text(input: Input, at: Instant = Instant.now()): String = buildString {
        val v = Categorizer.explain(input.files)
        appendLine("TBxDM sort diagnostics · ${input.appVersion} · ${at.truncatedTo(ChronoUnit.SECONDS)}")
        appendLine("Torrent: ${input.torrentName}")
        appendLine("id ${input.torrentId}" + (input.torrentKey?.let { " · key $it" } ?: ""))
        appendLine("Auto-sorting: ${if (input.autoSort) "on" else "off"}")
        val stored = input.stored?.let { "${Category.of(it.category)?.label ?: it.category} (${it.source}, ${it.setAt})" } ?: "none"
        appendLine("Stored: $stored")
        appendLine("Detected: ${v.category.label}" + (v.decidedBy?.let { " by ${it.id}" } ?: ""))
        val showStored = input.stored?.show?.let { s -> if (s.isEmpty()) "none" else s } ?: "not decided"
        appendLine("Show folders: ${if (input.showFolders) "on" else "off"} · stored: $showStored (${input.stored?.showSource ?: "-"})")
        appendLine("Show folder now: " + (input.show?.let { it.folder + (if (it.flat) " (single episode, no torrent folder)" else "") + (it.why.takeIf { w -> w.isNotEmpty() }?.let { w -> " · $w" } ?: "") } ?: "none"))
        appendLine()
        appendLine("## Rules (first match wins)")
        var rule: Categorizer.Rule? = null
        for (c in v.checks) {
            if (c.rule != rule) {
                rule = c.rule
                appendLine("${c.rule.ordinal + 1}. ${c.rule.id} → ${c.rule.category.label}" + if (c.rule == v.decidedBy) "  ◀ decided" else "")
            }
            appendLine("   ${if (c.holds) "✓" else "✗"} ${c.signal}" + if (c.found.isNotEmpty()) ": ${c.found}" else "")
        }
        appendLine()
        val total = input.files.sumOf { it.size }
        appendLine("## Files: ${input.files.size} · $total bytes")
        input.files.groupBy { Categorizer.ext(it.path).ifEmpty { "(none)" } }
            .entries.sortedByDescending { e -> e.value.sumOf { it.size } }
            .forEach { (ext, fs) -> appendLine("   .$ext ×${fs.size} · ${fs.sumOf { it.size }} bytes") }
        appendLine()
        val shown = if (input.files.size <= MAX_FILES) input.files else input.files.take(HEAD)
        shown.forEach { appendLine("${it.size}\t${it.path}") }
        if (input.files.size > MAX_FILES) {
            appendLine("… ${input.files.size - HEAD - TAIL} more files …")
            input.files.takeLast(TAIL).forEach { appendLine("${it.size}\t${it.path}") }
        }
    }.trimEnd()
}
